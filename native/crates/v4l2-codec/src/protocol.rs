//! codec-bridge v2. The worker owns the transport through each request/reply.
use super::{errno, Dimensions, Hooks, Result};
use libc::{EACCES, EAGAIN, EINTR, EINVAL, EIO, ENOMEM, ENOTSUP, EPIPE, EPROTO, ETIMEDOUT};
use std::cell::Cell;
use std::mem::{offset_of, size_of, zeroed};
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd, RawFd};
use std::time::{Duration, Instant};

pub struct Endpoint {
    address: libc::sockaddr_un,
    length: libc::socklen_t,
    uid: u32,
    fps: u32,
}

pub struct Link {
    pub fd: OwnedFd,
    pub name: [u8; 256],
    last_io: Cell<Instant>,
}

pub struct Wire<'a> {
    link: &'a Link,
    hooks: Hooks,
}

pub enum Output {
    Busy,
    Frame(i64),
    Eos,
}

impl Endpoint {
    pub fn new(name: &[u8], uid: u32, fps: u32) -> Result<Self> {
        // SAFETY: sockaddr_un contains only integers; leading zero selects abstract namespace.
        let mut address: libc::sockaddr_un = unsafe { zeroed() };
        if name.is_empty() || name.len() > address.sun_path.len() - 2 || !(1..=120).contains(&fps) {
            return Err(EINVAL);
        }
        address.sun_family = libc::AF_UNIX as _;
        for (slot, byte) in address.sun_path[1..].iter_mut().zip(name) {
            *slot = *byte as _;
        }
        let length = (offset_of!(libc::sockaddr_un, sun_path) + 1 + name.len()) as _;
        Ok(Self {
            address,
            length,
            uid,
            fps,
        })
    }

    pub fn connect(&self, size: Dimensions, hooks: Hooks) -> Result<Link> {
        let flags = libc::SOCK_STREAM | libc::SOCK_CLOEXEC | libc::SOCK_NONBLOCK;
        // SAFETY: socket returns a fresh fd. Both address and credentials have the
        // target libc layouts and their exact initialized lengths are passed.
        let fd = unsafe {
            let raw = libc::socket(libc::AF_UNIX, flags, 0);
            if raw < 0 {
                return Err(errno());
            }
            let fd = OwnedFd::from_raw_fd(raw);
            if libc::connect(raw, (&raw const self.address).cast(), self.length) < 0 {
                return Err(errno());
            }
            let mut peer: libc::ucred = zeroed();
            let mut len = size_of::<libc::ucred>() as libc::socklen_t;
            if libc::getsockopt(
                raw,
                libc::SOL_SOCKET,
                libc::SO_PEERCRED,
                (&raw mut peer).cast(),
                &mut len,
            ) < 0
            {
                return Err(errno());
            }
            if len as usize != size_of::<libc::ucred>() || peer.uid != self.uid {
                return Err(EACCES);
            }
            fd
        };
        let mut link = Link {
            fd,
            name: [0; 256],
            last_io: Cell::new(Instant::now()),
        };
        let wire = link.wire(hooks);
        let hello = [0x53434431, 2, 1, size.width, size.height, 8, self.fps, 0];
        wire.send(&hello.map(u32::to_be_bytes).as_flattened()[..])?;
        if wire.status()? != 0 {
            return Err(EPROTO);
        }
        let len = u32::from_be_bytes(wire.read()?) as usize;
        if len == 0 || len >= link.name.len() {
            return Err(EPROTO);
        }
        // Borrow the identity separately; publish it only after the entire handshake.
        let mut name = [0; 256];
        wire.receive(&mut name[..len])?;
        link.name = name;
        Ok(link)
    }
}

impl Link {
    pub fn wire(&self, hooks: Hooks) -> Wire<'_> {
        Wire { link: self, hooks }
    }
}

impl Wire<'_> {
    fn transfer(
        &self,
        mut size: usize,
        writing: bool,
        mut io: impl FnMut(RawFd, usize, usize) -> isize,
    ) -> Result<()> {
        let fd = self.link.fd.as_raw_fd();
        self.hooks.unlocked(|| {
            let deadline = Instant::now() + Duration::from_secs(2);
            let mut offset = 0;
            let mut poll = libc::pollfd {
                fd,
                events: if writing { libc::POLLOUT } else { libc::POLLIN },
                revents: 0,
            };
            while size > 0 {
                let left = deadline
                    .checked_duration_since(Instant::now())
                    .ok_or(ETIMEDOUT)?;
                // SAFETY: a single, initialized pollfd valid for this call.
                match unsafe {
                    libc::poll(&mut poll, 1, left.as_nanos().div_ceil(1_000_000) as i32)
                } {
                    -1 if errno() == EINTR => continue,
                    -1 => return Err(errno()),
                    0 => return Err(ETIMEDOUT),
                    _ => (),
                }
                match io(fd, offset, size) {
                    -1 if matches!(errno(), EINTR | EAGAIN) => continue,
                    -1 => return Err(errno()),
                    0 => return Err(EPIPE),
                    n => {
                        offset += n as usize;
                        size -= n as usize;
                    }
                }
            }
            Ok(())
        })?;
        self.link.last_io.set(Instant::now());
        Ok(())
    }

    fn send(&self, data: &[u8]) -> Result<()> {
        self.transfer(data.len(), true, |fd, offset, count| {
            // SAFETY: offset + count stays equal to the original slice length.
            unsafe {
                libc::send(
                    fd,
                    data.as_ptr().add(offset).cast(),
                    count,
                    libc::MSG_NOSIGNAL,
                )
            }
        })
    }

    fn receive(&self, data: &mut [u8]) -> Result<()> {
        self.transfer(data.len(), false, |fd, offset, count| {
            // SAFETY: the unfilled suffix is exclusively writable by recv.
            unsafe { libc::recv(fd, data.as_mut_ptr().add(offset).cast(), count, 0) }
        })
    }

    fn read<const N: usize>(&self) -> Result<[u8; N]> {
        let mut bytes = [0; N];
        self.receive(&mut bytes)?;
        Ok(bytes)
    }

    fn status(&self) -> Result<i32> {
        let status = i32::from_be_bytes(self.read()?);
        if status < 0 {
            Err(EIO)
        } else {
            Ok(status)
        }
    }

    fn command(&self, op: u32) -> Result<()> {
        match self.send(&op.to_be_bytes()).and_then(|()| self.status()) {
            Ok(0) => Ok(()),
            _ => Err(EIO),
        }
    }

    pub fn flush(&self) -> Result<()> {
        self.command(3)
    }

    pub fn keep_alive(&self) -> Result<()> {
        if self.link.last_io.get().elapsed() >= Duration::from_secs(5) {
            self.command(5)?;
        }
        Ok(())
    }

    pub fn submit(&self, packet: &[u8], pts: i64) -> Result<bool> {
        let mut header = [0; 16];
        header[..4].copy_from_slice(&1u32.to_be_bytes());
        header[4..8].copy_from_slice(&(packet.len() as u32).to_be_bytes());
        header[8..].copy_from_slice(&pts.to_be_bytes());
        self.send(&header)?;
        if !packet.is_empty() {
            self.send(packet)?;
        }
        match self.status()? {
            0 => Ok(true),
            2 => Ok(false),
            _ => Err(EPROTO),
        }
    }

    pub fn output(&self, size: Dimensions, frame: &mut Vec<u8>) -> Result<Output> {
        self.send(&[0, 0, 0, 2, 0, 0, 0, 0])?;
        match self.status()? {
            2 => return Ok(Output::Busy),
            4 => return Ok(Output::Eos),
            3 => (),
            _ => return Err(EPROTO),
        }
        let header = self.read::<32>()?;
        let word = |i: usize| u32::from_be_bytes(header[i..i + 4].try_into().unwrap());
        let len = word(28) as usize;
        if word(0) != size.width
            || word(4) != size.height
            || len != size.bytes()
            || len > 4096 * 2160 * 3 / 2
        {
            return Err(EPIPE);
        }
        if word(16) != 2 || word(20) > 1 {
            return Err(ENOTSUP);
        }
        frame.clear();
        frame.try_reserve_exact(len).map_err(|_| ENOMEM)?;
        self.transfer(len, false, |fd, offset, count| {
            // SAFETY: the reservation covers offset + count; set_len is reached
            // only once the last byte is initialized, never on a short read.
            unsafe { libc::recv(fd, frame.as_mut_ptr().add(offset).cast(), count, 0) }
        })?;
        unsafe { frame.set_len(len) };
        Ok(Output::Frame(i64::from_be_bytes(
            header[8..16].try_into().unwrap(),
        )))
    }
}
