use crate::editing::{display_number, environment_display, Delete, Focus, Surrounding};
use crate::peer;
use crate::protocol::{encode, Failure};
use crate::{DBUS, DBUS_PATH, IC, INPUT_METHOD};
use futures_util::StreamExt;
use serde::Serialize;
use serde_json::Value;
use std::collections::HashMap;
use std::fs;
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncWriteExt, BufReader};
use tokio::net::unix::OwnedWriteHalf;
use tokio::sync::Mutex;
use tokio::time::timeout;
use uuid::Uuid;
use zbus::message::{Header, Type};
use zbus::zvariant::OwnedObjectPath;
use zbus::{fdo, Connection, MatchRule, MessageStream, ObjectServer};

const PORTAL: &str = "org.freedesktop.portal.Fcitx";

struct Editor {
    owner: String,
    display: String,
    flags: u64,
    rect: Option<[i32; 4]>,
    surrounding: Surrounding,
}

struct Session {
    editors: HashMap<String, Editor>,
    focus: Focus,
    output: OwnedWriteHalf,
    frame: Vec<u8>,
}

type Shared = Arc<Mutex<Session>>;

fn unavailable() -> fdo::Error {
    fdo::Error::Failed("Input service unavailable".into())
}

fn sender<'a>(header: &'a Header<'_>) -> fdo::Result<&'a str> {
    header
        .sender()
        .map(|name| name.as_str())
        .ok_or_else(|| fdo::Error::AccessDenied("Context owner".into()))
}

async fn client_display(
    bus: &Connection,
    sender: &str,
    options: Vec<(&str, &str)>,
) -> fdo::Result<String> {
    let display = options
        .into_iter()
        .rev()
        .find(|(key, _)| *key == "display")
        .map_or("", |(_, value)| value);
    let display = display.strip_prefix("x11:").unwrap_or(display);
    if !display.is_empty() {
        return Ok(display_number(display).to_owned());
    }
    // Older plugins report just "x11:". Query the caller, never the Host's DISPLAY.
    let pid = bus.call_method(
        Some(DBUS),
        DBUS_PATH,
        Some(DBUS),
        "GetConnectionUnixProcessID",
        &sender,
    );
    let pid: u32 = timeout(Duration::from_secs(1), pid)
        .await
        .map_err(|_| unavailable())??
        .body()
        .deserialize()?;
    let Ok(environ) = fs::read(format!("/proc/{pid}/environ")) else {
        return Ok(String::new());
    };
    Ok(display_number(&environment_display(&environ)).to_owned())
}

struct InputMethod(Shared);

// Qt posts a sequence of asynchronous setters before FocusIn. Dispatch in
// receive order rather than racing independently spawned method tasks.
#[zbus::interface(name = "org.fcitx.Fcitx.InputMethod1", spawn = false)]
impl InputMethod {
    async fn create_input_context(
        &self,
        options: Vec<(&str, &str)>,
        #[zbus(header)] header: Header<'_>,
        #[zbus(connection)] bus: &Connection,
    ) -> fdo::Result<(OwnedObjectPath, Vec<u8>)> {
        let owner = sender(&header)?;
        let mut session = self.0.lock().await;
        let display = client_display(bus, owner, options).await?;
        let id = Uuid::new_v4();
        let path = OwnedObjectPath::try_from(format!("/inputcontext/{}", id.simple()))
            .map_err(|_| unavailable())?;
        let context = Context {
            path: path.to_string(),
            session: self.0.clone(),
        };
        bus.object_server().at(&path, context).await?;
        session.editors.insert(
            path.to_string(),
            Editor {
                owner: owner.to_owned(),
                display,
                flags: 0,
                rect: None,
                surrounding: Surrounding::default(),
            },
        );
        Ok((path, id.as_bytes().to_vec()))
    }
}

struct Context {
    path: String,
    session: Shared,
}

enum Change<'a> {
    FocusIn,
    FocusOut,
    Reset,
    Capability(u64),
    Rect([i32; 4]),
    Text(&'a str, u32, u32),
    Position(u32, u32),
}

impl Context {
    async fn owned(
        &self,
        header: &Header<'_>,
    ) -> fdo::Result<tokio::sync::MutexGuard<'_, Session>> {
        let session = self.session.lock().await;
        let editor = session
            .editors
            .get(&self.path)
            .ok_or_else(|| fdo::Error::UnknownObject("Input context".into()))?;
        if sender(header)? != editor.owner {
            return Err(fdo::Error::AccessDenied("Context owner".into()));
        }
        Ok(session)
    }

    async fn change(&self, header: Header<'_>, change: Change<'_>) -> fdo::Result<()> {
        let mut session = self.owned(&header).await?;
        let Session { editors, focus, .. } = &mut *session;
        let editor = editors.get_mut(&self.path).ok_or_else(unavailable)?;
        let active = focus.current.as_ref() == Some(&self.path);
        let publish = match change {
            Change::FocusIn => focus.enter(&self.path, false),
            Change::FocusOut => focus.leave(&self.path),
            Change::Reset => focus.enter(&self.path, true),
            Change::Capability(flags) => {
                editor.flags = flags;
                active
            }
            Change::Rect(rect) => {
                editor.rect = Some(rect);
                active
            }
            Change::Text(text, cursor, anchor) => {
                editor.surrounding.update(text, cursor, anchor);
                false
            }
            Change::Position(cursor, anchor) => {
                editor.surrounding.cursor = cursor;
                editor.surrounding.anchor = anchor;
                false
            }
        };
        if publish {
            session.publish().await.map_err(|_| unavailable())?;
        }
        Ok(())
    }
}

#[zbus::interface(name = "org.fcitx.Fcitx.InputContext1", spawn = false)]
impl Context {
    async fn focus_in(&self, #[zbus(header)] h: Header<'_>) -> fdo::Result<()> {
        self.change(h, Change::FocusIn).await
    }

    async fn focus_out(&self, #[zbus(header)] h: Header<'_>) -> fdo::Result<()> {
        self.change(h, Change::FocusOut).await
    }

    async fn reset(&self, #[zbus(header)] h: Header<'_>) -> fdo::Result<()> {
        self.change(h, Change::Reset).await
    }

    #[zbus(name = "DestroyIC")]
    async fn destroy_ic(
        &self,
        #[zbus(header)] h: Header<'_>,
        #[zbus(object_server)] server: &ObjectServer,
    ) -> fdo::Result<()> {
        self.owned(&h)
            .await?
            .close(server, &self.path)
            .await
            .map_err(|_| unavailable())
    }

    async fn set_capability(&self, flags: u64, #[zbus(header)] h: Header<'_>) -> fdo::Result<()> {
        self.change(h, Change::Capability(flags)).await
    }

    async fn set_cursor_rect(
        &self,
        x: i32,
        y: i32,
        w: i32,
        height: i32,
        #[zbus(header)] h: Header<'_>,
    ) -> fdo::Result<()> {
        self.change(h, Change::Rect([x, y, w, height])).await
    }

    async fn set_surrounding_text(
        &self,
        text: &str,
        cursor: u32,
        anchor: u32,
        #[zbus(header)] h: Header<'_>,
    ) -> fdo::Result<()> {
        self.change(h, Change::Text(text, cursor, anchor)).await
    }

    async fn set_surrounding_text_position(
        &self,
        cursor: u32,
        anchor: u32,
        #[zbus(header)] h: Header<'_>,
    ) -> fdo::Result<()> {
        self.change(h, Change::Position(cursor, anchor)).await
    }

    async fn process_key_event(
        &self,
        _sym: u32,
        _code: u32,
        _state: u32,
        _release: bool,
        _time: u32,
        #[zbus(header)] h: Header<'_>,
    ) -> fdo::Result<bool> {
        drop(self.owned(&h).await?);
        // The Host already filtered raw events through its selected input method.
        Ok(false)
    }
}

impl Session {
    async fn publish(&mut self) -> Result<(), Failure> {
        #[derive(Serialize)]
        struct State<'a> {
            v: u8,
            epoch: u64,
            active: bool,
            #[serde(flatten)]
            editor: Option<Active<'a>>,
        }
        #[derive(Serialize)]
        struct Active<'a> {
            display: &'a str,
            password: bool,
            rect: &'a [i32],
        }
        let editor = self.focus.current.as_ref().map(|path| {
            let editor = &self.editors[path];
            Active {
                display: &editor.display,
                password: editor.flags & (1 << 3) != 0,
                rect: editor.rect.as_ref().map_or(&[], |rect| &rect[..]),
            }
        });
        encode(
            &mut self.frame,
            &State {
                v: 1,
                epoch: self.focus.epoch,
                active: editor.is_some(),
                editor,
            },
        )?;
        self.output.write_all(&self.frame).await?;
        Ok(())
    }

    async fn close(&mut self, server: &ObjectServer, path: &str) -> Result<(), Failure> {
        if self.focus.leave(path) {
            self.publish().await?;
        }
        server.remove::<Context, _>(path).await?;
        self.editors.remove(path);
        Ok(())
    }

    async fn vanished(&mut self, server: &ObjectServer, owner: &str) -> Result<(), Failure> {
        let paths = self
            .editors
            .iter()
            .filter(|(_, editor)| editor.owner == owner)
            .map(|(path, _)| path.clone())
            .collect::<Vec<_>>();
        for path in paths {
            self.close(server, &path).await?;
        }
        Ok(())
    }

    async fn deliver(&self, bus: &Connection, r: &Value) -> Result<(), Failure> {
        let Some(path) = r["epoch"]
            .as_u64()
            .and_then(|epoch| self.focus.target(epoch))
        else {
            return Ok(());
        };
        let editor = &self.editors[path];
        let destination = Some(editor.owner.as_str());
        let int = |field: &str| {
            r[field]
                .as_i64()
                .and_then(|n| n.try_into().ok())
                .ok_or(Failure::Value)
        };
        if r["op"] == "delete" {
            match editor.surrounding.delete(int("before")?, int("after")?) {
                Some(Delete::Key(key)) => {
                    for release in [false, true] {
                        bus.emit_signal(destination, path, IC, "ForwardKey", &(key, 0u32, release))
                            .await?;
                    }
                }
                Some(Delete::Range(offset, count)) => {
                    bus.emit_signal(
                        destination,
                        path,
                        IC,
                        "DeleteSurroundingText",
                        &(offset, count),
                    )
                    .await?;
                }
                None => {}
            }
        } else {
            let text = r["text"].as_str().ok_or(Failure::Type)?;
            if r["op"] == "commit" {
                bus.emit_signal(destination, path, IC, "CommitString", &text)
                    .await?;
            } else {
                let part = [(text, 8i32)];
                let parts = if text.is_empty() {
                    &part[..0]
                } else {
                    &part[..]
                };
                bus.emit_signal(
                    destination,
                    path,
                    IC,
                    "UpdateFormattedPreedit",
                    &(parts, int("cursor")?),
                )
                .await?;
            }
        }
        Ok(())
    }
}

async fn serve(bus: Connection, peer: tokio::net::UnixStream) -> Result<(), Failure> {
    let (input, output) = peer.into_split();
    let mut input = BufReader::new(input);
    let session = Arc::new(Mutex::new(Session {
        editors: HashMap::new(),
        focus: Focus::default(),
        output,
        frame: Vec::new(),
    }));
    let rule = MatchRule::builder()
        .msg_type(Type::Signal)
        .sender(DBUS)?
        .interface(DBUS)?
        .member("NameOwnerChanged")?
        .build();
    let mut owners = MessageStream::for_match_rule(rule, &bus, None).await?;
    bus.object_server()
        .at(INPUT_METHOD, InputMethod(session.clone()))
        .await?;
    // G_BUS_NAME_OWNER_FLAGS_NONE: queue for the name, never replace another provider.
    bus.call_method(
        Some(DBUS),
        DBUS_PATH,
        Some(DBUS),
        "RequestName",
        &(PORTAL, 0u32),
    )
    .await?;
    let mut line = Vec::new();
    loop {
        tokio::select! {
            result = peer::read_frame(&mut input, &mut line) => {
                if !result? {
                    return Ok(());
                }
                let request = serde_json::from_slice(&line).map_err(|_| Failure::Json)?;
                session.lock().await.deliver(&bus, &request).await?;
                line.clear();
            }
            change = owners.next() => {
                let message = change.ok_or(Failure::Bus(None))??;
                if message.header().sender().map(|n| n.as_str()) == Some(DBUS) {
                    let body = message.body();
                    let (name, _, new): (&str, &str, &str) = body.deserialize()?;
                    if new.is_empty() {
                        session.lock().await.vanished(bus.object_server(), name).await?;
                    }
                }
            }
        }
    }
}

pub async fn run(uid: u32) -> Result<(), Failure> {
    let bus = Connection::session().await?;
    let listener = peer::listen(peer::QT)?;
    let (client, _) = listener.accept().await?;
    if !peer::same_uid(&client, uid)? {
        return Err(Failure::Io);
    }
    drop(listener);
    fs::remove_file(peer::QT)?;
    serve(bus, client).await
}

#[cfg(test)]
mod tests;
