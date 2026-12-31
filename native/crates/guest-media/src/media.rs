use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::Arc;

use gio::glib::variant::ObjectPath;
use gio::glib::{Variant, VariantDict, VariantTy};
use gio::prelude::*;
use gio::{DBusError, DBusNodeInfo, DBusSignalFlags};
use guest_media::policy::*;
use guest_media::wire::*;
use rustix::time::{clock_gettime, ClockId};

use crate::art::{Downloads, Request};
use crate::bus::{self, call, flag, string, Inbox, Worker, PROPERTIES};
use crate::Session;

const ROOT: &str = "org.mpris.MediaPlayer2";
const PREFIX: &str = "org.mpris.MediaPlayer2.";
const PLAYER: &str = "org.mpris.MediaPlayer2.Player";
const PATH: &str = "/org/mpris/MediaPlayer2";
const NO_TRACK: &str = "/org/mpris/MediaPlayer2/TrackList/NoTrack";

fn elapsed_ms() -> i64 {
    let now = clock_gettime(ClockId::Boottime);
    now.tv_sec * 1000 + now.tv_nsec / 1_000_000
}

struct Source {
    session: Rc<Session>,
    downloads: Rc<RefCell<Downloads>>,
    token: u32,
    name: String,
    owner: String,
    identity_changed: Cell<bool>,
    revision: Cell<u32>,
    url: RefCell<Option<Arc<String>>>,
}

impl Source {
    fn remove(&self) {
        self.downloads.borrow_mut().cancel(self.token);
        self.session.send(REMOVE, self.token, |_| {}, &[]);
    }

    fn request(&self, revision: u64) {
        if revision != u64::from(self.revision.get()) {
            return;
        }
        if let Some(url) = self.url.borrow().clone() {
            Downloads::request(
                self.downloads.clone(),
                self.session.clone(),
                Request {
                    name: self.name.clone(),
                    owner: self.owner.clone(),
                    token: self.token,
                    revision: self.revision.get(),
                    url,
                },
            );
        }
    }

    async fn identity(&self) -> String {
        let reply = call(
            &self.session.bus,
            &self.owner,
            PATH,
            PROPERTIES,
            "Get",
            (ROOT, "Identity").to_variant(),
            "(v)",
        )
        .await;
        reply
            .ok()
            .and_then(|reply| reply.child_value(0).as_variant())
            .filter(|v| v.is_type(VariantTy::STRING))
            .and_then(|v| v.get())
            .unwrap_or_else(|| self.name[PREFIX.len()..].to_owned())
    }

    async fn writable(&self) -> (bool, bool) {
        let reply = call(
            &self.session.bus,
            &self.owner,
            PATH,
            "org.freedesktop.DBus.Introspectable",
            "Introspect",
            ().to_variant(),
            "(s)",
        )
        .await;
        let info = reply
            .ok()
            .and_then(|v| DBusNodeInfo::for_xml(v.child_value(0).str()?).ok())
            .and_then(|node| node.lookup_interface(PLAYER));
        let writable = |key| {
            info.as_ref()
                .and_then(|i| i.lookup_property(key))
                .is_some_and(|property| {
                    // SAFETY: the boxed GDBusPropertyInfo owns a reference for this read.
                    // gtk-rs exposes lookup_property but not its public flags field.
                    unsafe {
                        (*property.as_ptr()).flags & gio::ffi::G_DBUS_PROPERTY_INFO_FLAGS_WRITABLE
                            != 0
                    }
                })
        };
        (writable("LoopStatus"), writable("Shuffle"))
    }

    async fn observe(&self, mut inbox: Inbox<Event>) {
        let (identity, (loop_rw, shuffle_rw), props) = futures_util::join!(
            self.identity(),
            self.writable(),
            bus::properties(&self.session.bus, &self.owner, PATH, PLAYER)
        );
        let mut player = Player {
            identity,
            loop_rw,
            shuffle_rw,
            ..Player::default()
        };
        player.publish(self, props);
        while let Some(event) = inbox.next().await {
            match event {
                Some(Event::Seeked(position, time)) => {
                    self.session.send(
                        SEEKED,
                        self.token,
                        |out| {
                            out.i64(position);
                            out.i64(time);
                        },
                        &[],
                    );
                    continue;
                }
                Some(Event::Control(cmd)) => {
                    if bus::owner(&self.session.bus, &self.name).await.as_deref()
                        != Some(&self.owner)
                        || !player.control(self, cmd).await
                    {
                        continue;
                    }
                }
                None if self.identity_changed.replace(false) => {
                    player.identity = self.identity().await
                }
                None => {}
            }
            let props = bus::properties(&self.session.bus, &self.owner, PATH, PLAYER).await;
            player.publish(self, props);
        }
    }
}

enum Event {
    Seeked(i64, i64),
    Control(Command),
}

#[derive(Default)]
struct Player {
    identity: String,
    caps: u32,
    can_pause: bool,
    loop_rw: bool,
    shuffle_rw: bool,
    modes: Modes,
    track: Option<ObjectPath>,
}

impl Player {
    fn publish(&mut self, source: &Source, props: Option<VariantDict>) {
        let props = props.unwrap_or_default();
        let status = string(&props, "PlaybackStatus");
        if status.is_empty() {
            self.caps = 0;
            self.modes = Modes::default();
            source.remove();
            return;
        }
        let metadata = props.lookup_value("Metadata", Some(VariantTy::VARDICT));
        let meta = VariantDict::new(metadata.as_ref());
        let track = meta
            .lookup::<ObjectPath>("mpris:trackid")
            .ok()
            .flatten()
            .filter(|path| path.as_str() != NO_TRACK);
        let url = meta.lookup_value("mpris:artUrl", Some(VariantTy::STRING));
        let url = url.as_ref().and_then(Variant::str).unwrap_or_default();
        let changed = source
            .url
            .borrow()
            .as_ref()
            .is_none_or(|old| old.as_str() != url);
        if changed || self.track != track {
            source.downloads.borrow_mut().cancel(source.token);
            source.revision.set(source.revision.get().wrapping_add(1));
            if changed {
                *source.url.borrow_mut() = Some(Arc::new(url.to_owned()));
            }
            self.track = track;
        }
        let duration = meta
            .lookup::<i64>("mpris:length")
            .ok()
            .flatten()
            .unwrap_or(-1);
        let position = props.lookup::<i64>("Position").ok().flatten().unwrap_or(-1);
        let rate = props.lookup::<f64>("Rate").ok().flatten().unwrap_or(1.0);
        let playing = status == "Playing";
        let control = flag(&props, "CanControl");
        self.can_pause = flag(&props, "CanPause");
        self.caps = if playing { PLAYING } else { 0 };
        if control {
            if flag(&props, "CanGoPrevious") {
                self.caps |= PREV_OK;
            }
            if flag(&props, "CanGoNext") {
                self.caps |= NEXT_OK;
            }
            if if playing {
                self.can_pause
            } else {
                flag(&props, "CanPlay")
            } {
                self.caps |= TOGGLE_OK;
            }
            if self.track.is_some() && position >= 0 && duration > 0 && flag(&props, "CanSeek") {
                self.caps |= SEEK_OK;
            }
        }
        let repeat = string(&props, "LoopStatus");
        let shuffle = props.lookup::<bool>("Shuffle").ok().flatten();
        self.modes = Modes {
            repeat: match repeat.as_str() {
                "Track" => TRACK,
                "Playlist" => PLAYLIST,
                _ => LIST,
            },
            shuffle: shuffle.unwrap_or(false),
            writable_repeat: control && !repeat.is_empty() && self.loop_rw,
            writable_shuffle: control && shuffle.is_some() && self.shuffle_rw,
        };
        source.session.send(
            UPDATE,
            source.token,
            |out| {
                out.text(&source.name);
                out.text(&self.identity);
                out.text(self.track.as_deref().unwrap_or_default());
                let title = meta.lookup_value("xesam:title", Some(VariantTy::STRING));
                out.text(title.as_ref().and_then(Variant::str).unwrap_or_default());
                let artists = meta.lookup_value("xesam:artist", Some(VariantTy::STRING_ARRAY));
                out.joined(
                    artists
                        .as_ref()
                        .and_then(|v| v.array_iter_str().ok())
                        .into_iter()
                        .flatten(),
                );
                let album = meta.lookup_value("xesam:album", Some(VariantTy::STRING));
                out.text(album.as_ref().and_then(Variant::str).unwrap_or_default());
                out.i64(duration);
                out.i64(position);
                out.i64(elapsed_ms());
                out.i64(rate.to_bits() as i64);
                out.u32(self.caps);
                out.u32(if self.modes.shuffle {
                    SHUFFLE
                } else {
                    self.modes.repeat
                });
                out.u32(self.modes.available());
                out.u32(if url.is_empty() {
                    0
                } else {
                    source.revision.get()
                });
            },
            &[],
        );
    }

    // Return whether a new observation is required. Never echo a requested value as success.
    async fn control(&mut self, source: &Source, cmd: Command) -> bool {
        let number = cmd.number;
        let unit = ().to_variant();
        let (method, args) = match cmd.kind {
            PREVIOUS if self.caps & PREV_OK != 0 => ("Previous", unit),
            NEXT if self.caps & NEXT_OK != 0 => ("Next", unit),
            TOGGLE if self.caps & TOGGLE_OK != 0 => {
                (if self.can_pause { "PlayPause" } else { "Play" }, unit)
            }
            SEEK if self.caps & SEEK_OK != 0 && number <= i64::MAX as u64 => {
                let Some(track) = &self.track else {
                    return false;
                };
                if track.as_bytes() != cmd.track {
                    return false;
                }
                ("SetPosition", (track, number as i64).to_variant())
            }
            MODE if number <= SHUFFLE as u64 && self.modes.available() & (1 << number) != 0 => {
                let shuffle = number == SHUFFLE as u64;
                let repeat = if shuffle { LIST } else { number as u32 };
                let labels = ["None", "Track", "Playlist"];
                if self.modes.repeat != repeat
                    && !set(
                        source,
                        "LoopStatus",
                        labels[repeat as usize].to_variant(),
                        &mut self.loop_rw,
                    )
                    .await
                {
                    return true;
                }
                if self.modes.shuffle != shuffle {
                    set(
                        source,
                        "Shuffle",
                        shuffle.to_variant(),
                        &mut self.shuffle_rw,
                    )
                    .await;
                }
                return true;
            }
            _ => return false,
        };
        let result = call(
            &source.session.bus,
            &source.owner,
            PATH,
            PLAYER,
            method,
            args,
            "()",
        )
        .await;
        cmd.kind == SEEK && result.is_ok()
    }
}

async fn set(source: &Source, key: &str, value: Variant, writable: &mut bool) -> bool {
    let result = call(
        &source.session.bus,
        &source.owner,
        PATH,
        PROPERTIES,
        "Set",
        (PLAYER, key, value).to_variant(),
        "()",
    )
    .await;
    if let Err(error) = &result {
        if [
            DBusError::PropertyReadOnly,
            DBusError::NotSupported,
            DBusError::UnknownProperty,
        ]
        .iter()
        .any(|kind| error.matches(*kind))
        {
            *writable = false;
        }
    }
    result.is_ok()
}

fn visible_change(args: &Variant) -> Option<bool> {
    if args.type_().as_str() != "(sa{sv}as)" {
        return None;
    }
    let root = match args.child_value(0).str()? {
        ROOT => true,
        PLAYER => false,
        _ => return None,
    };
    let visible = |key: &str| {
        if root {
            key == "Identity"
        } else {
            matches!(
                key,
                "PlaybackStatus"
                    | "Metadata"
                    | "Position"
                    | "Rate"
                    | "LoopStatus"
                    | "Shuffle"
                    | "CanGoNext"
                    | "CanGoPrevious"
                    | "CanSeek"
                    | "CanPlay"
                    | "CanPause"
                    | "CanControl"
            )
        }
    };
    let changed = args
        .child_value(1)
        .iter()
        .any(|entry| entry.child_value(0).str().is_some_and(visible));
    (changed || args.child_value(2).array_iter_str().ok()?.any(visible)).then_some(root)
}

pub fn run(session: Rc<Session>) -> Result<(), u8> {
    let sources = Rc::new(RefCell::new(
        HashMap::<String, (Rc<Source>, Worker<Event>)>::new(),
    ));
    let downloads = Rc::new(RefCell::new(Downloads::default()));
    let routes = sources.clone();
    let _properties = session.bus.subscribe_to_signal(
        None,
        Some(PROPERTIES),
        Some("PropertiesChanged"),
        Some(PATH),
        None,
        DBusSignalFlags::empty(),
        move |signal| {
            let Some(root) = visible_change(signal.parameters) else {
                return;
            };
            for (source, worker) in routes.borrow().values() {
                if source.owner == signal.sender_name {
                    if root {
                        source.identity_changed.set(true);
                    }
                    worker.refresh();
                }
            }
        },
    );
    let routes = sources.clone();
    let _seeked = session.bus.subscribe_to_signal(
        None,
        Some(PLAYER),
        Some("Seeked"),
        Some(PATH),
        None,
        DBusSignalFlags::empty(),
        move |signal| {
            if !signal.parameters.is::<(i64,)>() {
                return;
            }
            let position = signal.parameters.child_get::<i64>(0);
            for (source, worker) in routes.borrow().values() {
                if source.owner == signal.sender_name {
                    if position < 0 {
                        worker.refresh();
                    } else {
                        worker.post(Event::Seeked(position, elapsed_ms()));
                    }
                }
            }
        },
    );
    let routes = sources.clone();
    let context = session.clone();
    let images = downloads.clone();
    let _names = bus::watch_names(
        &session.bus,
        Some(ROOT),
        |name| name.starts_with(PREFIX),
        move |name, _, next| {
            if !name.starts_with(PREFIX) {
                return;
            }
            let mut routes = routes.borrow_mut();
            if routes
                .get(name)
                .is_some_and(|(source, _)| source.owner == next)
            {
                return;
            }
            if let Some((old, _)) = routes.remove(name) {
                old.remove();
            }
            if !next.is_empty() {
                let source = Rc::new(Source {
                    session: context.clone(),
                    token: context.token(),
                    name: name.to_owned(),
                    owner: next.to_owned(),
                    downloads: images.clone(),
                    identity_changed: Cell::new(false),
                    revision: Cell::new(0),
                    url: RefCell::default(),
                });
                let target = source.clone();
                let worker = Worker::new(move |inbox| async move { target.observe(inbox).await });
                routes.insert(name.to_owned(), (source, worker));
            }
        },
    )?;
    let pending = downloads.clone();
    session.listen(false, move |cmd| {
        if cmd.kind == READ_ART && cmd.token == 0 {
            downloads.borrow_mut().cancel(0);
            return;
        }
        for (source, worker) in sources.borrow().values() {
            if source.token == cmd.token {
                if cmd.kind == READ_ART {
                    source.request(cmd.number);
                } else {
                    worker.post(Event::Control(cmd));
                }
                break;
            }
        }
    });
    pending.borrow_mut().cancel(0);
    Ok(())
}
