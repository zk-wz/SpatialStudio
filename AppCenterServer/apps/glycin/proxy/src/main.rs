//! Trusted bounded byte transport. Image parsing occurs only in Android isolatedProcess.
use glycin_utils::{
    BinaryData, Frame, FrameRequest, ImageDetails, InitializationDetails, LoaderImplementation,
    MemoryFormat, ProcessError,
};
use std::io::{Read, Write};
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd, RawFd};
use std::os::unix::net::UnixStream;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};
use futures_util::StreamExt;

const INPUT_LIMIT: usize = 32 * 1024 * 1024;
const OUTPUT_LIMIT: u64 = 64 * 1024 * 1024;
const MAGIC: u32 = 0x53494d47;
const SEALS: i32 = libc::F_SEAL_WRITE | libc::F_SEAL_GROW | libc::F_SEAL_SHRINK | libc::F_SEAL_SEAL;
static PEER_UID: OnceLock<u32> = OnceLock::new();

fn failed(message: &str) -> ProcessError {
    ProcessError::expected(&message)
}
fn io<T>(result: std::io::Result<T>) -> Result<T, ProcessError> {
    result.map_err(|_| failed("Host image transport failed"))
}
fn sys(result: i32) -> std::io::Result<i32> {
    if result < 0 {
        Err(std::io::Error::last_os_error())
    } else {
        Ok(result)
    }
}
fn peer_uid(fd: RawFd) -> std::io::Result<u32> {
    let mut value: libc::ucred = unsafe { std::mem::zeroed() };
    let mut length = std::mem::size_of_val(&value) as libc::socklen_t;
    sys(unsafe {
        libc::getsockopt(
            fd,
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            (&mut value as *mut libc::ucred).cast(),
            &mut length,
        )
    })?;
    if length as usize != std::mem::size_of_val(&value) {
        return Err(std::io::Error::other("peer identity size"));
    }
    Ok(value.uid)
}
// SO_PEERCRED.uid is virtualized for Guest peers. The product binds real Host
// procfs; its status data supplies the actual kernel identity used by the Host.
fn actual_parent_uid(fd: RawFd) -> std::io::Result<u32> {
    let mut peer: libc::ucred = unsafe { std::mem::zeroed() };
    let mut length = std::mem::size_of_val(&peer) as libc::socklen_t;
    sys(unsafe {
        libc::getsockopt(
            fd,
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            (&mut peer as *mut libc::ucred).cast(),
            &mut length,
        )
    })?;
    if length as usize != std::mem::size_of_val(&peer) || peer.pid <= 0 {
        return Err(std::io::Error::other("parent identity rejected"));
    }
    fn effective_uid(path: &str) -> std::io::Result<u32> {
        let file = std::fs::File::open(path)?;
        let mut text = String::new();
        file.take(65536).read_to_string(&mut text)?;
        text.lines()
            .find(|line| line.starts_with("Uid:"))
            .and_then(|line| line.split_whitespace().nth(2))
            .and_then(|uid| uid.parse::<u32>().ok())
            .ok_or_else(|| std::io::Error::other("kernel identity unavailable"))
    }
    let parent = effective_uid(&format!("/proc/{}/status", peer.pid))?;
    if parent != effective_uid("/proc/self/status")? {
        return Err(std::io::Error::other("parent identity mismatch"));
    }
    Ok(parent)
}

fn sealed(bytes: &[u8]) -> std::io::Result<OwnedFd> {
    let fd = sys(unsafe {
        libc::memfd_create(
            c"image-proxy".as_ptr(),
            libc::MFD_CLOEXEC | libc::MFD_ALLOW_SEALING,
        )
    })?;
    let mut file = std::fs::File::from(unsafe { OwnedFd::from_raw_fd(fd) });
    file.write_all(bytes)?;
    sys(unsafe { libc::fcntl(file.as_raw_fd(), libc::F_ADD_SEALS, SEALS) })?;
    Ok(file.into())
}
fn validate(fd: RawFd, length: u64) -> std::io::Result<()> {
    let seals = sys(unsafe { libc::fcntl(fd, libc::F_GET_SEALS) })?;
    let mut stat: libc::stat = unsafe { std::mem::zeroed() };
    sys(unsafe { libc::fstat(fd, &mut stat) })?;
    if seals & SEALS != SEALS || stat.st_size < 0 || stat.st_size as u64 != length {
        return Err(std::io::Error::other(
            "unsealed or incorrect sized image FD",
        ));
    }
    Ok(())
}
struct Decoded {
    fd: OwnedFd,
    width: u32,
    height: u32,
}
fn decode(input: &OwnedFd, kind: u32, scale: Option<(u32, u32)>) -> Result<Decoded, ProcessError> {
    let fd = io(sys(unsafe {
        libc::socket(libc::AF_UNIX, libc::SOCK_SEQPACKET | libc::SOCK_CLOEXEC, 0)
    }))?;
    let socket = unsafe { OwnedFd::from_raw_fd(fd) };
    let timeout = libc::timeval {
        tv_sec: 12,
        tv_usec: 0,
    };
    for option in [libc::SO_SNDTIMEO, libc::SO_RCVTIMEO] {
        io(sys(unsafe {
            libc::setsockopt(
                fd,
                libc::SOL_SOCKET,
                option,
                (&timeout as *const libc::timeval).cast(),
                std::mem::size_of_val(&timeout) as _,
            )
        }))?;
    }
    let mut address: libc::sockaddr_un = unsafe { std::mem::zeroed() };
    address.sun_family = libc::AF_UNIX as _;
    let path = b"/run/spatialdesktop/image-decode.sock";
    for (dest, src) in address.sun_path.iter_mut().zip(path.iter()) {
        *dest = *src as _;
    }
    io(sys(unsafe {
        libc::connect(
            fd,
            (&address as *const libc::sockaddr_un).cast(),
            std::mem::size_of_val(&address) as _,
        )
    }))?;
    if io(peer_uid(fd))?
        != *PEER_UID
            .get()
            .ok_or_else(|| failed("Missing actual parent identity"))?
    {
        return Err(failed("Host image peer rejected"));
    }
    let (width, height) = scale.unwrap_or((0, 0));
    let mut request = Vec::with_capacity(20);
    for value in [MAGIC, 1, kind, width, height] {
        request.extend_from_slice(&value.to_be_bytes());
    }
    let mut vector = libc::iovec {
        iov_base: request.as_mut_ptr().cast(),
        iov_len: request.len(),
    };
    let control_size = unsafe { libc::CMSG_SPACE(std::mem::size_of::<RawFd>() as _) } as usize;
    // usize alignment is required for cmsghdr on every supported architecture.
    let mut control = vec![0usize; control_size.div_ceil(std::mem::size_of::<usize>())];
    let mut message: libc::msghdr = unsafe { std::mem::zeroed() };
    message.msg_iov = &mut vector;
    message.msg_iovlen = 1;
    message.msg_control = control.as_mut_ptr().cast();
    message.msg_controllen = control_size;
    unsafe {
        let header = libc::CMSG_FIRSTHDR(&message);
        (*header).cmsg_level = libc::SOL_SOCKET;
        (*header).cmsg_type = libc::SCM_RIGHTS;
        (*header).cmsg_len = libc::CMSG_LEN(std::mem::size_of::<RawFd>() as _) as usize;
        std::ptr::write_unaligned(libc::CMSG_DATA(header).cast::<RawFd>(), input.as_raw_fd());
    }
    let sent = unsafe { libc::sendmsg(fd, &message, libc::MSG_NOSIGNAL) };
    if sent != request.len() as isize {
        return Err(failed("Host image send failed"));
    }
    let mut reply = [0u8; 25];
    let mut receive_vector = libc::iovec {
        iov_base: reply.as_mut_ptr().cast(),
        iov_len: reply.len(),
    };
    message.msg_iov = &mut receive_vector;
    control.fill(0);
    message.msg_controllen = control_size;
    message.msg_flags = 0;
    let received = unsafe { libc::recvmsg(fd, &mut message, libc::MSG_CMSG_CLOEXEC) };
    let mut descriptors = Vec::new();
    unsafe {
        let mut header = libc::CMSG_FIRSTHDR(&message);
        while !header.is_null() {
            if (*header).cmsg_level == libc::SOL_SOCKET && (*header).cmsg_type == libc::SCM_RIGHTS {
                let base = libc::CMSG_LEN(0) as usize;
                let count = (*header).cmsg_len.saturating_sub(base) / std::mem::size_of::<RawFd>();
                for index in 0..count {
                    descriptors.push(OwnedFd::from_raw_fd(std::ptr::read_unaligned(
                        libc::CMSG_DATA(header).cast::<RawFd>().add(index),
                    )));
                }
            }
            header = libc::CMSG_NXTHDR(&message, header);
        }
    }
    if received != 24 || message.msg_flags & (libc::MSG_TRUNC | libc::MSG_CTRUNC) != 0 {
        return Err(failed("Host image response truncated"));
    }
    let fields: Vec<u32> = reply[..24]
        .chunks_exact(4)
        .map(|b| u32::from_be_bytes(b.try_into().unwrap()))
        .collect();
    if fields[0] != MAGIC || fields[1] != 1 || fields[2] != 0 || descriptors.len() != 1 {
        return Err(failed("Host image decode rejected"));
    }
    let (width, height, stride) = (fields[3], fields[4], fields[5]);
    let length = (stride as u64) * (height as u64);
    if width == 0
        || height == 0
        || width > 8192
        || height > 8192
        || stride != width * 4
        || length > OUTPUT_LIMIT
    {
        return Err(failed("Host image dimensions rejected"));
    }
    let fd = descriptors.pop().unwrap();
    io(validate(fd.as_raw_fd(), length))?;
    drop(socket);
    Ok(Decoded { fd, width, height })
}
struct Proxy {
    input: OwnedFd,
    kind: u32,
    initial: Option<Decoded>,
    emitted: bool,
}
impl LoaderImplementation for Proxy {
    fn init(
        mut stream: UnixStream,
        mime: String,
        _details: InitializationDetails,
    ) -> Result<(Self, ImageDetails), ProcessError> {
        let kind = match mime.as_str() {
            "image/png" => 1,
            "image/svg+xml" => 2,
            _ => return Err(ProcessError::UnsupportedImageFormat(mime)),
        };
        io(stream.set_read_timeout(Some(std::time::Duration::from_secs(10))))?;
        let mut bytes = Vec::new();
        io(Read::by_ref(&mut stream)
            .take(INPUT_LIMIT as u64 + 1)
            .read_to_end(&mut bytes))?;
        if bytes.is_empty() || bytes.len() > INPUT_LIMIT {
            return Err(failed("Host image input limit"));
        }
        let input = io(sealed(&bytes))?;
        drop(bytes);
        let initial = decode(&input, kind, None)?;
        let mut details = ImageDetails::new(initial.width, initial.height);
        details.info_format_name = Some(if kind == 1 { "PNG" } else { "SVG" }.into());
        Ok((
            Self {
                input,
                kind,
                initial: Some(initial),
                emitted: false,
            },
            details,
        ))
    }
    fn frame(&mut self, request: FrameRequest) -> Result<Frame, ProcessError> {
        if request.clip.is_some() {
            return Err(failed("Host image clipping is not supported"));
        }
        if self.emitted && !request.loop_animation {
            return Err(ProcessError::NoMoreFrames);
        }
        let decoded = if request.scale.is_none() {
            match self.initial.take() {
                Some(frame) => frame,
                None => decode(&self.input, self.kind, None)?,
            }
        } else {
            decode(&self.input, self.kind, request.scale)?
        };
        self.emitted = true;
        Frame::new(
            decoded.width,
            decoded.height,
            MemoryFormat::R8g8b8a8,
            BinaryData::from(decoded.fd),
        )
        .map_err(Into::into)
    }
}
// This FD-only broker uses a single-thread event loop. Image work runs in the Host
// isolatedProcess. No glibc worker thread/robust-list registration is required.
struct Loader {
    next_image: AtomicU64,
}
#[zbus::interface(name = "org.gnome.glycin.Loader")]
impl Loader {
    async fn init(
        &self,
        request: glycin_utils::InitRequest,
        #[zbus(connection)] connection: &zbus::Connection,
    ) -> Result<glycin_utils::RemoteImage, glycin_utils::RemoteError> {
        let stream = UnixStream::from(OwnedFd::from(request.fd));
        let (loader, details) = Proxy::init(stream, request.mime_type, request.details)
            .map_err(ProcessError::into_loader_error)?;
        let id = self.next_image.fetch_add(1, Ordering::Relaxed);
        let path =
            zbus::zvariant::OwnedObjectPath::try_from(format!("/org/gnome/glycin/image/{id}"))
                .map_err(|_| {
                    glycin_utils::RemoteError::InternalLoaderError("Image identity rejected".into())
                })?;
        connection
            .object_server()
            .at(
                &path,
                Image {
                    loader: Mutex::new(loader),
                    path: path.clone(),
                },
            )
            .await?;
        Ok(glycin_utils::RemoteImage::new(details, path))
    }
}
struct Image {
    loader: Mutex<Proxy>,
    path: zbus::zvariant::OwnedObjectPath,
}
#[zbus::interface(name = "org.gnome.glycin.Image")]
impl Image {
    async fn frame(&self, request: FrameRequest) -> Result<Frame, glycin_utils::RemoteError> {
        self.loader
            .lock()
            .map_err(|_| {
                glycin_utils::RemoteError::InternalLoaderError("Image state unavailable".into())
            })?
            .frame(request)
            .map_err(ProcessError::into_loader_error)
    }
    async fn done(
        &self,
        #[zbus(object_server)] server: &zbus::ObjectServer,
    ) -> Result<(), glycin_utils::RemoteError> {
        server.remove::<Image, _>(&self.path).await?;
        Ok(())
    }
}
async fn serve(dbus: RawFd) -> Result<(), zbus::Error> {
    let stream = UnixStream::from(unsafe { OwnedFd::from_raw_fd(dbus) });
    stream.set_nonblocking(true)?;
    let stream = tokio::net::UnixStream::from_std(stream)?;
    let connection = zbus::connection::Builder::unix_stream(stream)
        .p2p()
        .auth_mechanism(zbus::AuthMechanism::Anonymous)
        .serve_at(
            "/org/gnome/glycin",
            Loader {
                next_image: AtomicU64::new(1),
            },
        )?
        .build()
        .await?;
    // Poll the connection until its owner disconnects. An unbounded pending future
    // kept the byte proxy alive after normal parent exit.
    let mut messages = zbus::MessageStream::from(connection);
    while let Some(message) = messages.next().await {
        message?;
    }
    Ok(())
}

// Install the exact policy exported by Glycin before accepting D-Bus/untrusted input.
fn install_policy(policy: RawFd) -> std::io::Result<()> {
    let file = std::fs::File::from(unsafe { OwnedFd::from_raw_fd(policy) });
    let size = file.metadata()?.len();
    if size == 0 || size > 4096 * 8 || size % 8 != 0 {
        return Err(std::io::Error::other("invalid policy size"));
    }
    validate(file.as_raw_fd(), size)?;
    let mut bytes = vec![0u8; size as usize];
    use std::os::unix::fs::FileExt;
    file.read_exact_at(&mut bytes, 0)?;
    let mut instructions: Vec<libc::sock_filter> = Vec::new();
    for bytes in bytes.chunks_exact(8) {
        instructions.push(libc::sock_filter {
            code: u16::from_ne_bytes(bytes[..2].try_into().unwrap()),
            jt: bytes[2],
            jf: bytes[3],
            k: u32::from_ne_bytes(bytes[4..].try_into().unwrap()),
        });
    }
    let program = libc::sock_fprog {
        len: instructions.len() as _,
        filter: instructions.as_mut_ptr(),
    };
    sys(unsafe { libc::prctl(libc::PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) })?;
    sys(unsafe {
        libc::syscall(
            libc::SYS_seccomp,
            libc::SECCOMP_SET_MODE_FILTER,
            0,
            &program,
        )
    } as i32)?;
    Ok(())
}
fn main() {
    let args: Vec<String> = std::env::args().collect();
    let parse = |flag: &str| {
        args.windows(2)
            .find(|pair| pair[0] == flag)
            .and_then(|pair| pair[1].parse::<i32>().ok())
    };
    let policy = parse("--policy-fd")
        .filter(|fd| *fd >= 3)
        .expect("sealed policy FD required");
    let dbus = parse("--dbus-fd")
        .filter(|fd| *fd >= 3 && *fd != policy)
        .expect("D-Bus FD required");
    PEER_UID
        .set(actual_parent_uid(dbus).expect("real parent credentials required"))
        .unwrap();
    glycin_utils::pre_main();
    install_policy(policy).expect("kernel image transport policy required");
    tokio::runtime::Builder::new_current_thread()
        .enable_io()
        .enable_time()
        .build()
        .expect("single-thread image transport runtime required")
        .block_on(serve(dbus))
        .expect("image transport connection failed");
}
