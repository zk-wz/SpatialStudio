use std::cell::RefCell;
use std::ffi::OsStr;
use std::fs::File;
use std::io::Read;
use std::os::unix::ffi::OsStrExt;
use std::rc::Rc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

use gio::glib::{self, MainContext};
use guest_media::wire::{ARTWORK, MAX_ART};
use rustix::fs::{open, openat, Mode, OFlags};

use crate::{bus, http, Session};

pub struct Request {
    pub name: String,
    pub owner: String,
    pub token: u32,
    pub revision: u32,
    pub url: Arc<String>,
}

#[derive(Default)]
pub struct Downloads {
    running: Option<(u32, Arc<AtomicBool>)>,
    next: Option<Request>,
}

impl Downloads {
    pub fn cancel(&mut self, token: u32) {
        if let Some((current, flag)) = &self.running {
            if token == 0 || token == *current {
                flag.store(true, Ordering::Relaxed);
            }
        }
        if token == 0 || self.next.as_ref().is_some_and(|r| r.token == token) {
            self.next = None;
        }
    }

    // Only the selected cover can be consumed. Replace queued work rather than
    // starting a new blocking transfer for every change of selection.
    pub fn request(slot: Rc<RefCell<Self>>, session: Rc<Session>, request: Request) {
        let mut state = slot.borrow_mut();
        state.cancel(0);
        if state.running.is_some() {
            state.next = Some(request);
            return;
        }
        let cancel = Arc::new(AtomicBool::new(false));
        state.running = Some((request.token, cancel.clone()));
        drop(state);
        MainContext::ref_thread_default().spawn_local(async move {
            let Request {
                name,
                owner,
                token,
                revision,
                url,
            } = request;
            if bus::owner(&session.bus, &name).await.as_deref() == Some(&owner)
                && !cancel.load(Ordering::Relaxed)
            {
                let flag = cancel.clone();
                let bytes = gio::spawn_blocking(move || read(&url, &flag))
                    .await
                    .ok()
                    .flatten()
                    .unwrap_or_default();
                if !cancel.load(Ordering::Relaxed) {
                    session.send(
                        ARTWORK,
                        token,
                        |out| {
                            out.u32(revision);
                            out.u32(bytes.len() as u32);
                        },
                        &bytes,
                    );
                }
            }
            let mut state = slot.borrow_mut();
            state.running = None;
            let next = state.next.take();
            drop(state);
            if let Some(request) = next {
                Self::request(slot, session, request);
            }
        });
    }
}

fn read(url: &str, cancel: &AtomicBool) -> Option<Vec<u8>> {
    if ["http://", "https://"].iter().any(|scheme| {
        url.get(..scheme.len())
            .is_some_and(|prefix| prefix.eq_ignore_ascii_case(scheme))
    }) {
        return http::read(url, cancel);
    }
    if url.starts_with("data:image/") {
        let (_, data) = url.split_once(";base64,")?;
        if data.len() > MAX_ART * 4 / 3 + 4 {
            return None;
        }
        let bytes = glib::base64_decode(data);
        return (bytes.len() <= MAX_ART).then_some(bytes);
    }
    let (path, host) = glib::filename_from_uri(url).ok()?;
    if !matches!(host.as_deref(), None | Some("" | "localhost")) {
        return None;
    }
    // Split the raw bytes, not Path::components(): normalization would erase
    // rejected dot/empty segments. Pin each directory without following links.
    let path = path.as_os_str().as_bytes();
    if !path.starts_with(b"/home/")
        && !path.starts_with(b"/tmp/")
        && !path.starts_with(b"/usr/share/")
    {
        return None;
    }
    let flags = OFlags::RDONLY | OFlags::CLOEXEC;
    let mut fd = open("/", flags | OFlags::DIRECTORY, Mode::empty()).ok()?;
    let mut parts = path[1..].split(|&c| c == b'/').peekable();
    while let Some(part) = parts.next() {
        if matches!(part, b"" | b"." | b"..") {
            return None;
        }
        let mut access = flags | OFlags::NOFOLLOW | OFlags::NONBLOCK;
        if parts.peek().is_some() {
            access |= OFlags::DIRECTORY;
        }
        fd = openat(&fd, OsStr::from_bytes(part), access, Mode::empty()).ok()?;
    }
    let mut file = File::from(fd);
    let metadata = file.metadata().ok()?;
    if !metadata.is_file() || !(1..=MAX_ART as u64).contains(&metadata.len()) {
        return None;
    }
    let mut bytes = vec![0; metadata.len() as usize];
    file.read_exact(&mut bytes).ok()?;
    Some(bytes)
}
