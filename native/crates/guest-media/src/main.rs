//! One observer of the existing Guest session bus. Never activate applications or log media data.
use std::cell::{Cell, RefCell};
use std::env;
use std::io::Write;
use std::os::fd::AsRawFd;
use std::os::linux::net::SocketAddrExt;
use std::os::unix::ffi::OsStrExt;
use std::os::unix::net::{SocketAddr, UnixStream};
use std::process::ExitCode;
use std::rc::Rc;
use std::time::{Duration, Instant};

use gio::glib::{ControlFlow, IOCondition, MainLoop};
use gio::{DBusConnection, DBusConnectionFlags};
use guest_media::wire::{Command, Frame, MEDIA, TRAY};

mod art;
mod bus;
mod http;
mod media;
mod tray;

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
        let source = glib_unix::unix_fd_add_local(
            self.peer.as_raw_fd(),
            IOCondition::IN | errors,
            move |_, condition| {
                if !condition.intersects(errors) {
                    if let Ok(cmd) = Command::read(&session.peer, tray) {
                        dispatch(cmd);
                        return ControlFlow::Continue;
                    }
                }
                session.main_loop.quit();
                ControlFlow::Continue
            },
        );
        self.main_loop.run();
        source.remove();
    }
}

fn connect() -> Result<DBusConnection, u8> {
    let address = env::var("DBUS_SESSION_BUS_ADDRESS").map_err(|_| 6u8)?;
    let flags =
        DBusConnectionFlags::AUTHENTICATION_CLIENT | DBusConnectionFlags::MESSAGE_BUS_CONNECTION;
    // SRT can register the helper just before bind(). Retry only that explicit address.
    let deadline = Instant::now() + Duration::from_secs(3);
    loop {
        match DBusConnection::for_address_sync(&address, flags, None, None::<&gio::Cancellable>) {
            Ok(bus) => return Ok(bus),
            Err(_) if Instant::now() >= deadline => return Err(6),
            Err(_) => std::thread::sleep(Duration::from_millis(50)),
        }
    }
}

fn run() -> Result<(), u8> {
    let args: Vec<_> = env::args_os().skip(1).collect();
    let tray = args.len() == 3 && args[2] == "--tray";
    if (!tray && args.len() != 2) || args[0].len() > 100 {
        return Err(2);
    }
    let address = SocketAddr::from_abstract_name(args[0].as_bytes()).map_err(|_| 3u8)?;
    let mut peer = UnixStream::connect_addr(&address).map_err(|_| 3u8)?;
    let cred = rustix::net::sockopt::socket_peercred(&peer).map_err(|_| 4u8)?;
    if args[1].to_str().and_then(|s| s.parse().ok()) != Some(cred.uid.as_raw()) {
        return Err(4);
    }
    let timeout = Some(Duration::from_secs(5));
    let _ = peer.set_write_timeout(timeout);
    let _ = peer.set_read_timeout(timeout);
    let magic = if tray { TRAY } else { MEDIA };
    peer.write_all(&magic.to_be_bytes()).map_err(|_| 5u8)?;
    let bus = connect()?;
    let main_loop = MainLoop::new(None, false);
    let stop = main_loop.clone();
    bus.connect_closed(move |_, _, _| stop.quit());
    let session = Rc::new(Session {
        bus,
        peer,
        main_loop,
        next_token: Cell::new(0),
        frame: RefCell::default(),
    });
    if tray {
        tray::run(session)
    } else {
        http::init()?;
        media::run(session)
    }
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(code) => ExitCode::from(code),
    }
}
