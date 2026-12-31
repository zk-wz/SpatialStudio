//! One process, independent observers of the existing bus. Never activate apps or log media data.
use std::cell::{Cell, RefCell};
use std::env;
use std::io::{Read, Write};
use std::net::Shutdown;
use std::os::fd::AsRawFd;
use std::os::linux::net::SocketAddrExt;
use std::os::unix::ffi::OsStrExt;
use std::os::unix::net::{SocketAddr, UnixStream};
use std::process::ExitCode;
use std::rc::Rc;
use std::time::{Duration, Instant};

use futures_channel::mpsc::{self, UnboundedSender};
use futures_util::future::{select, Either};
use futures_util::StreamExt;
use gio::glib::{self, thread_guard::ThreadGuard, ControlFlow, IOCondition, MainContext, MainLoop};
use gio::{DBusConnection, DBusConnectionFlags};
use guest_media::wire::{Command, Frame, MEDIA, TRAY};

mod art;
mod bus;
mod http;
mod media;
mod tray;

const CONTROL: u32 = 0x53424331; // SBC1
const PING: u32 = 0x53425031; // SBP1

struct Session {
    bus: DBusConnection,
    peer: UnixStream,
    main_loop: MainLoop,
    next_token: Cell<u32>,
    frame: RefCell<Frame>,
}

impl Session {
    fn token(&self) -> u32 {
        let next = self.next_token.get().wrapping_add(1);
        self.next_token.set(next);
        next
    }

    // The GLib context is the sole writer. Never copy image bytes into the frame buffer.
    fn send(&self, kind: u8, token: u32, encode: impl FnOnce(&mut Frame), body: &[u8]) {
        let mut frame = self.frame.borrow_mut();
        frame.start(kind, token);
        encode(&mut frame);
        let mut stream = &self.peer;
        if stream.write_all(frame.bytes()).is_err() || stream.write_all(body).is_err() {
            self.main_loop.quit();
        }
    }

    fn listen(self: &Rc<Self>, tray: bool, dispatch: impl Fn(Command) + 'static) {
        let session = self.clone();
        let errors = IOCondition::HUP | IOCondition::ERR;
        // This source is attached, dispatched and destroyed on the channel's own thread.
        let receive = ThreadGuard::new(move |condition: IOCondition| {
            if !condition.intersects(errors) {
                if let Ok(cmd) = Command::read(&session.peer, tray) {
                    dispatch(cmd);
                    return ControlFlow::Continue;
                }
            }
            session.main_loop.quit();
            ControlFlow::Break
        });
        let source = glib_unix::fd_source_new(
            self.peer.as_raw_fd(),
            IOCondition::IN | errors,
            None,
            glib::Priority::DEFAULT,
            move |_, condition| receive.get_ref()(condition),
        );
        source.attach(Some(&self.main_loop.context()));
        self.main_loop.run();
        source.destroy();
    }
}

fn flags() -> DBusConnectionFlags {
    DBusConnectionFlags::AUTHENTICATION_CLIENT | DBusConnectionFlags::MESSAGE_BUS_CONNECTION
}

fn connect(address: &str) -> Result<DBusConnection, u8> {
    // SRT can register the helper just before bind(). Retry only that explicit address.
    let deadline = Instant::now() + Duration::from_secs(3);
    loop {
        match DBusConnection::for_address_sync(address, flags(), None, None::<&gio::Cancellable>) {
            Ok(bus) => return Ok(bus),
            Err(_) if Instant::now() >= deadline => return Err(6),
            Err(_) => std::thread::sleep(Duration::from_millis(50)),
        }
    }
}

fn observe(address: &str, peer: UnixStream, tray: bool) -> Result<(), u8> {
    let bus = connect(address)?;
    let main_loop = MainLoop::new(Some(&MainContext::ref_thread_default()), false);
    let stop = main_loop.clone();
    bus.connect_closed(move |_, _, _| stop.quit());
    let session = Rc::new(Session {
        bus,
        peer,
        main_loop,
        next_token: Cell::new(0),
        frame: RefCell::default(),
    });
    let result = if tray {
        tray::run(session.clone())
    } else {
        media::run(session.clone())
    };
    // Late GIO callbacks may still own the session. Revoke its transport immediately.
    let _ = session.peer.shutdown(Shutdown::Both);
    let _ = session.bus.close_sync(None::<&gio::Cancellable>);
    result
}

// No active MPRIS subscription or connection between cards. Keep the thread's context
// dispatching cancellation callbacks while it waits for the next independent epoch.
fn observer(address: String, tray: bool) -> UnboundedSender<UnixStream> {
    let (send, mut receive) = mpsc::unbounded();
    let _ = std::thread::Builder::new().spawn(move || {
        let context = MainContext::new();
        context
            .with_thread_default(|| {
                if !tray && http::init().is_err() {
                    return;
                }
                while let Some(peer) = context.block_on(receive.next()) {
                    let _ = observe(&address, peer, tray);
                }
            })
            .expect("private observer context");
    });
    send
}

// Use a fresh authenticated connection, not the observer's already-open bus.
async fn ping(address: &str) -> bool {
    let probe = async {
        let bus = DBusConnection::for_address_future(address, flags(), None).await?;
        bus.call_future(
            Some(bus::DBUS),
            "/",
            "org.freedesktop.DBus.Peer",
            "Ping",
            None,
            Some(glib::VariantTy::UNIT),
            bus::FLAGS,
            1000,
        )
        .await
    };
    let limit = glib::timeout_future(Duration::from_secs(2));
    matches!(
        select(std::pin::pin!(probe), limit).await,
        Either::Left((Ok(_), _))
    )
}

fn channel(name: &[u8], uid: u32, magic: u32) -> Result<UnixStream, u8> {
    let address = SocketAddr::from_abstract_name(name).map_err(|_| 3u8)?;
    let mut peer = UnixStream::connect_addr(&address).map_err(|_| 3u8)?;
    let cred = rustix::net::sockopt::socket_peercred(&peer).map_err(|_| 4u8)?;
    if uid != cred.uid.as_raw() {
        return Err(4);
    }
    let timeout = Some(Duration::from_secs(5));
    let _ = peer.set_write_timeout(timeout);
    let _ = peer.set_read_timeout(timeout);
    peer.write_all(&magic.to_be_bytes()).map_err(|_| 5u8)?;
    Ok(peer)
}

fn run() -> Result<(), u8> {
    let args: Vec<_> = env::args_os().skip(1).collect();
    if args.len() != 2 || args[0].len() > 100 {
        return Err(2);
    }
    let uid = args[1].to_str().and_then(|s| s.parse().ok()).ok_or(4u8)?;
    let address = env::var("DBUS_SESSION_BUS_ADDRESS").map_err(|_| 6u8)?;
    let mut control = channel(args[0].as_bytes(), uid, CONTROL)?;
    let mut tray = None;
    let mut media = None;
    let main_loop = MainLoop::new(None, false);
    let stop = main_loop.clone();
    glib_unix::unix_fd_add_local(control.as_raw_fd(), IOCondition::IN, move |_, _| {
        let mut header = [0; 5];
        let mut name = [0; 255];
        if control.read_exact(&mut header).is_err()
            || control.read_exact(&mut name[..header[4] as usize]).is_err()
        {
            stop.quit();
            return ControlFlow::Break;
        }
        let magic = u32::from_be_bytes(header[..4].try_into().unwrap());
        if let Ok(mut peer) = channel(&name[..header[4] as usize], uid, magic) {
            match magic {
                MEDIA | TRAY => {
                    let slot = if magic == TRAY { &mut tray } else { &mut media };
                    let worker =
                        slot.get_or_insert_with(|| observer(address.clone(), magic == TRAY));
                    let _ = worker.unbounded_send(peer);
                }
                PING => {
                    let address = address.clone();
                    MainContext::default().spawn_local(async move {
                        let _ = peer.write_all(&[u8::from(ping(&address).await)]);
                    });
                }
                _ => {}
            }
        }
        ControlFlow::Continue
    });
    main_loop.run();
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(code) => ExitCode::from(code),
    }
}
