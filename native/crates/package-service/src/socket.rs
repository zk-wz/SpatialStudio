use crate::protocol::{failure, Error, Reply, Request, BODY_LIMIT};
use rustix::{
    event::{poll, PollFd, PollFlags, Timespec},
    io::Errno,
    net::sockopt::socket_peercred,
};
use std::{
    fs,
    io::{self, BufRead, BufReader, Write},
    net::Shutdown,
    os::{
        fd::AsFd,
        unix::net::{UnixListener, UnixStream},
    },
    path::Path,
    time::{Duration, Instant},
};

pub const TIMEOUT: Duration = Duration::from_secs(5);

pub fn proc_uid(path: &Path) -> Option<u32> {
    // The process name is not necessarily UTF-8. Only the numeric Uid line matters.
    let status = fs::read(path).ok()?;
    let uid = status
        .split(|b| *b == b'\n')
        .find_map(|s| s.strip_prefix(b"Uid:"))?;
    std::str::from_utf8(uid)
        .ok()?
        .split_ascii_whitespace()
        .next()?
        .parse()
        .ok()
}

pub fn real_uid() -> u32 {
    proc_uid(Path::new("/proc/self/status")).unwrap_or_else(|| rustix::process::getuid().as_raw())
}

pub fn wait(fd: &impl AsFd, events: PollFlags, until: Option<Instant>) -> io::Result<()> {
    let mut fds = [PollFd::new(fd, events)];
    loop {
        let timeout = until.map(|deadline| {
            Timespec::try_from(deadline.saturating_duration_since(Instant::now())).unwrap()
        });
        match poll(&mut fds, timeout.as_ref()) {
            Err(Errno::INTR) => continue,
            Err(e) => return Err(e.into()),
            Ok(0) => return Err(io::ErrorKind::TimedOut.into()),
            _ if fds[0]
                .revents()
                .intersects(PollFlags::ERR | PollFlags::NVAL) =>
            {
                return Err(io::ErrorKind::BrokenPipe.into())
            }
            // POLLHUP may accompany a final frame, so try the read.
            _ => return Ok(()),
        }
    }
}

pub struct Server {
    listener: UnixListener,
    pub uid: u32,
}
impl Server {
    pub fn bind(path: &Path) -> io::Result<Self> {
        let _ = fs::remove_file(path);
        let listener = UnixListener::bind(path)?;
        listener.set_nonblocking(true)?;
        Ok(Self {
            listener,
            uid: real_uid(),
        })
    }
    pub fn run(&self, mut serve: impl FnMut(&Peer, Request)) -> io::Result<()> {
        loop {
            wait(&self.listener, PollFlags::IN, None)?;
            if let Ok(Some(peer)) = self.accept() {
                peer.receive(Instant::now() + TIMEOUT, 32, &mut serve);
            }
        }
    }
    pub fn controls(&self, mut serve: impl FnMut(&Peer, Request)) {
        let deadline = Instant::now() + Duration::from_millis(200);
        for _ in 0..8 {
            if Instant::now() >= deadline {
                break;
            }
            match self.accept() {
                Ok(Some(peer)) => peer.receive(deadline, 1, &mut serve),
                Ok(None) => continue,
                Err(_) => break,
            }
        }
    }
    fn accept(&self) -> io::Result<Option<Peer>> {
        let (stream, _) = self.listener.accept()?;
        if socket_peercred(&stream)?.uid.as_raw() != self.uid {
            return Ok(None);
        }
        stream.set_nonblocking(true)?;
        Ok(Some(Peer(stream)))
    }
}

pub struct Peer(pub UnixStream);
impl Peer {
    pub fn receive(&self, until: Instant, count: usize, mut serve: impl FnMut(&Self, Request)) {
        let mut reader = BufReader::new(&self.0);
        let mut bytes = Vec::new();
        for _ in 0..count {
            bytes.clear();
            let Ok(line) = read_frame(&mut reader, &mut bytes, until) else {
                break;
            };
            match Request::parse(line) {
                Some(request) => serve(self, request),
                None => self.reply("", Err(Error::BAD)),
            }
        }
        let _ = self.0.shutdown(Shutdown::Both);
    }
    pub fn reply(&self, id: &str, result: Reply) {
        let _ = self.send(result.unwrap_or_else(|e| failure(id, &e)), false);
    }
    /// Drop an optional sample only before its first byte. Never expose a partial line
    /// as a prefix of the next one. A lost observer does not own the transaction.
    pub fn send(&self, mut line: Vec<u8>, optional: bool) -> io::Result<bool> {
        let result = if line.len() <= BODY_LIMIT {
            line.push(b'\n');
            self.write(&line, optional, Instant::now() + TIMEOUT)
        } else {
            Err(io::ErrorKind::InvalidData.into())
        };
        if result.is_err() {
            let _ = self.0.shutdown(Shutdown::Both);
        }
        result
    }
    fn write(&self, line: &[u8], optional: bool, until: Instant) -> io::Result<bool> {
        let mut sent = 0;
        while sent < line.len() {
            if Instant::now() >= until {
                return Err(io::ErrorKind::TimedOut.into());
            }
            match (&self.0).write(&line[sent..]) {
                Ok(0) => return Err(io::ErrorKind::WriteZero.into()),
                Ok(n) => sent += n,
                Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
                Err(e) if e.kind() == io::ErrorKind::WouldBlock => {
                    if optional && sent == 0 {
                        return Ok(false);
                    }
                    wait(&self.0, PollFlags::OUT, Some(until))?;
                }
                Err(e) => return Err(e),
            }
        }
        Ok(true)
    }
}

fn read_frame<'a>(
    reader: &mut BufReader<&UnixStream>,
    bytes: &'a mut Vec<u8>,
    until: Instant,
) -> io::Result<&'a str> {
    loop {
        if Instant::now() >= until {
            return Err(io::ErrorKind::TimedOut.into());
        }
        let buf = match reader.fill_buf() {
            Ok([]) => return Err(io::ErrorKind::UnexpectedEof.into()),
            Ok(b) => b,
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            Err(e) if e.kind() == io::ErrorKind::WouldBlock => {
                wait(*reader.get_ref(), PollFlags::IN, Some(until))?;
                continue;
            }
            Err(e) => return Err(e),
        };
        let lf = buf.iter().position(|b| *b == b'\n');
        let n = lf.unwrap_or(buf.len());
        if bytes.len() + n > BODY_LIMIT || buf[..n].contains(&0) {
            return Err(io::ErrorKind::InvalidData.into());
        }
        bytes.extend_from_slice(&buf[..n]);
        reader.consume(n + usize::from(lf.is_some()));
        if lf.is_some() {
            let line = std::str::from_utf8(bytes).map_err(|_| io::ErrorKind::InvalidData)?;
            if Instant::now() >= until {
                return Err(io::ErrorKind::TimedOut.into());
            }
            return Ok(line);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{
        io::{ErrorKind, Read},
        thread,
    };
    fn pair() -> (Peer, UnixStream) {
        let (a, b) = UnixStream::pair().unwrap();
        a.set_nonblocking(true).unwrap();
        (Peer(a), b)
    }
    #[test]
    fn framing_never_reuses_a_rejected_suffix() {
        for invalid in [
            b"\xC0\xAF\n".as_slice(),
            b"\xe0\x80\xaf\n",
            b"\xed\xa0\x80\n",
            b"\xf4\x90\x80\x80\n",
            b"\x80\n",
            b"\xc2\n",
            b"\xf5\x80\x80\x80\n",
            b"{}\0tail\n",
            &[b'x'; BODY_LIMIT + 1],
        ] {
            let (a, mut b) = pair();
            b.write_all(invalid).unwrap();
            b.write_all(b"\n{}\n").unwrap();
            b.shutdown(Shutdown::Write).unwrap();
            assert_eq!(
                read_frame(
                    &mut BufReader::new(&a.0),
                    &mut Vec::new(),
                    Instant::now() + TIMEOUT
                )
                .unwrap_err()
                .kind(),
                ErrorKind::InvalidData
            );
        }
        for partial in [b"{\"v\":5}".as_slice(), b""] {
            let (a, mut b) = pair();
            b.write_all(partial).unwrap();
            b.shutdown(Shutdown::Write).unwrap();
            assert_eq!(
                read_frame(
                    &mut BufReader::new(&a.0),
                    &mut Vec::new(),
                    Instant::now() + TIMEOUT
                )
                .unwrap_err()
                .kind(),
                ErrorKind::UnexpectedEof
            );
        }
        let (a, mut b) = pair();
        let body = "x".repeat(BODY_LIMIT);
        writeln!(b, "{body}\n中\u{1f642}\n").unwrap();
        b.shutdown(Shutdown::Write).unwrap();
        let mut r = BufReader::with_capacity(1, &a.0);
        let until = Instant::now() + TIMEOUT;
        for expected in [&body, "中\u{1f642}", ""] {
            assert_eq!(
                read_frame(&mut r, &mut Vec::new(), until).unwrap(),
                expected
            );
        }
    }
    #[test]
    fn queued_and_dripping_frames_share_a_deadline() {
        let (a, mut b) = pair();
        b.write_all(b"one\ntwo\n").unwrap();
        let mut reader = BufReader::new(&a.0);
        assert_eq!(
            read_frame(&mut reader, &mut Vec::new(), Instant::now() + TIMEOUT).unwrap(),
            "one"
        );
        assert_eq!(
            read_frame(&mut reader, &mut Vec::new(), Instant::now())
                .unwrap_err()
                .kind(),
            ErrorKind::TimedOut
        );
        assert_eq!(
            read_frame(&mut reader, &mut Vec::new(), Instant::now() + TIMEOUT).unwrap(),
            "two"
        );
        thread::scope(|scope| {
            scope.spawn(move || {
                for _ in 0..12 {
                    thread::sleep(Duration::from_millis(10));
                    if b.write_all(b"x").is_err() {
                        break;
                    }
                }
            });
            let start = Instant::now();
            assert_eq!(
                read_frame(
                    &mut reader,
                    &mut Vec::new(),
                    start + Duration::from_millis(45)
                )
                .unwrap_err()
                .kind(),
                ErrorKind::TimedOut
            );
            assert!(start.elapsed() >= Duration::from_millis(45));
        });
    }
    #[test]
    fn send_ceiling_timeout_and_pipeline() {
        let (a, mut b) = pair();
        a.send(vec![b'x'; BODY_LIMIT], false).unwrap();
        assert!(a.send(vec![b'x'; BODY_LIMIT + 1], false).is_err());
        let mut out = Vec::new();
        b.read_to_end(&mut out).unwrap();
        assert_eq!(out.len(), BODY_LIMIT + 1);
        assert_eq!(out.last(), Some(&b'\n'));
        let (a, _b) = pair();
        assert_eq!(
            a.write(
                &vec![b'x'; 2 << 20],
                false,
                Instant::now() + Duration::from_millis(30)
            )
            .unwrap_err()
            .kind(),
            ErrorKind::TimedOut
        );
        assert!(!a.send(b"{}".to_vec(), true).unwrap());
        let (a, mut b) = pair();
        b.write_all(
            b"{\"v\":5,\"op\":\"get_tx\",\"id\":\"t\"}\n"
                .repeat(35)
                .as_slice(),
        )
        .unwrap();
        let mut count = 0;
        a.receive(Instant::now() + TIMEOUT, 32, |_, _| count += 1);
        assert_eq!(count, 32);
    }
}
