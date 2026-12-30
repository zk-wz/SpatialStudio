//! Trusted bounded byte transport. Image parsing occurs only in Android isolatedProcess.
use futures_util::StreamExt;
use glycin_utils::{
    BinaryData, Frame, FrameRequest, ImageDetails, InitializationDetails, LoaderImplementation,
    MemoryFormat, ProcessError,
};
use std::io::{Read, Write};
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd, RawFd};
use std::os::unix::net::UnixStream;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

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

fn sealed_input(mut source: impl Read, limit: usize) -> Result<OwnedFd, ProcessError> {
    let fd = io(sys(unsafe {
        libc::memfd_create(
            c"image-proxy".as_ptr(),
            libc::MFD_CLOEXEC | libc::MFD_ALLOW_SEALING,
        )
    }))?;
    // The memfd is private until all input has arrived and all seals are installed.
    // Stick to read/write under Glycin's seccomp policy, not splice/copy_file_range.
    let mut file = unsafe { std::fs::File::from_raw_fd(fd) };
    let mut buffer = [0; 16 * 1024];
    let mut remaining = limit;
    loop {
        // At the limit, still read one byte to distinguish EOF from overflow.
        let capacity = buffer.len().min(remaining + 1);
        let count = match source.read(&mut buffer[..capacity]) {
            Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
            result => io(result)?,
        };
        if count == 0 {
            break;
        }
        if count > remaining {
            return Err(failed("Host image input limit"));
        }
        io(file.write_all(&buffer[..count]))?;
        remaining -= count;
    }
    if remaining == limit {
        return Err(failed("Host image input limit"));
    }
    io(sys(unsafe { libc::fcntl(fd, libc::F_ADD_SEALS, SEALS) }))?;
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
    let mut request = [MAGIC, 1, kind, width, height].map(u32::to_be);
    let mut vector = libc::iovec {
        iov_base: request.as_mut_ptr().cast(),
        iov_len: std::mem::size_of_val(&request),
    };
    const CONTROL_SIZE: usize =
        unsafe { libc::CMSG_SPACE(std::mem::size_of::<RawFd>() as _) } as usize;
    // usize alignment is required for cmsghdr on every supported architecture.
    let mut control = [0usize; CONTROL_SIZE.div_ceil(std::mem::size_of::<usize>())];
    let mut message: libc::msghdr = unsafe { std::mem::zeroed() };
    message.msg_iov = &mut vector;
    message.msg_iovlen = 1;
    message.msg_control = control.as_mut_ptr().cast();
    message.msg_controllen = CONTROL_SIZE;
    unsafe {
        let header = libc::CMSG_FIRSTHDR(&message);
        (*header).cmsg_level = libc::SOL_SOCKET;
        (*header).cmsg_type = libc::SCM_RIGHTS;
        (*header).cmsg_len = libc::CMSG_LEN(std::mem::size_of::<RawFd>() as _) as usize;
        std::ptr::write_unaligned(libc::CMSG_DATA(header).cast::<RawFd>(), input.as_raw_fd());
    }
    let sent = unsafe { libc::sendmsg(fd, &message, libc::MSG_NOSIGNAL) };
    if sent != vector.iov_len as isize {
        return Err(failed("Host image send failed"));
    }
    let mut reply = [0u8; 25];
    let mut receive_vector = libc::iovec {
        iov_base: reply.as_mut_ptr().cast(),
        iov_len: reply.len(),
    };
    message.msg_iov = &mut receive_vector;
    control.fill(0);
    message.msg_controllen = CONTROL_SIZE;
    message.msg_flags = 0;
    let received = unsafe { libc::recvmsg(fd, &mut message, libc::MSG_CMSG_CLOEXEC) };
    if received < 0 {
        return Err(failed("Host image receive failed"));
    }
    let mut output = None;
    let mut extra = false;
    // Adopt every installed FD even on a malformed or truncated packet. SCM_RIGHTS
    // padding can accommodate a second descriptor on a 64-bit host.
    unsafe {
        let mut header = libc::CMSG_FIRSTHDR(&message);
        while !header.is_null() {
            if (*header).cmsg_level == libc::SOL_SOCKET && (*header).cmsg_type == libc::SCM_RIGHTS {
                let base = libc::CMSG_LEN(0) as usize;
                let count = (*header).cmsg_len.saturating_sub(base) / std::mem::size_of::<RawFd>();
                for index in 0..count {
                    let fd = OwnedFd::from_raw_fd(std::ptr::read_unaligned(
                        libc::CMSG_DATA(header).cast::<RawFd>().add(index),
                    ));
                    extra |= output.replace(fd).is_some();
                }
            }
            header = libc::CMSG_NXTHDR(&message, header);
        }
    }
    if received != 24 || message.msg_flags & (libc::MSG_TRUNC | libc::MSG_CTRUNC) != 0 {
        return Err(failed("Host image response truncated"));
    }
    let (words, _) = reply.as_chunks::<4>();
    let [magic, version, status, width, height, stride] =
        std::array::from_fn(|index| u32::from_be_bytes(words[index]));
    if magic != MAGIC || version != 1 || extra {
        return Err(failed("Host image response rejected"));
    }
    if status != 0 {
        return Err(failed(match status {
            2 => "Host image content rejected",
            3 => "Host image resource limit",
            _ => "Host image decode failed",
        }));
    }
    let fd = output.ok_or_else(|| failed("Host image response missing FD"))?;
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
impl Proxy {
    fn take_initial(&mut self, scale: Option<(u32, u32)>) -> Option<Decoded> {
        // A different target must release the unused natural frame before
        // requesting another one. Keep the input for later looping requests.
        self.initial.take().filter(|frame| {
            scale.is_none_or(|size| size == (frame.width, frame.height) || size == (0, 0))
        })
    }
}
impl LoaderImplementation for Proxy {
    fn init(
        stream: UnixStream,
        mime: String,
        _details: InitializationDetails,
    ) -> Result<(Self, ImageDetails), ProcessError> {
        let kind = match mime.as_str() {
            "image/png" => 1,
            "image/svg+xml" => 2,
            _ => return Err(ProcessError::UnsupportedImageFormat(mime)),
        };
        io(stream.set_read_timeout(Some(std::time::Duration::from_secs(10))))?;
        let input = sealed_input(stream, INPUT_LIMIT)?;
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
        let decoded = match self.take_initial(request.scale) {
            Some(frame) => frame,
            None => decode(&self.input, self.kind, request.scale)?,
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

#[cfg(test)]
mod tests {
    use super::*;
    use std::os::unix::fs::FileExt;

    #[test]
    fn seal_only_complete_bounded_streams() {
        let data = [0x6d; 16 * 1024 + 3];
        let limit = data.len();
        assert!(sealed_input(std::io::empty(), limit).is_err());
        assert!(sealed_input(data.as_slice(), limit - 1).is_err());
        let fd = sealed_input(data.as_slice(), limit).unwrap();
        validate(fd.as_raw_fd(), limit as u64).unwrap();
        let file = std::fs::File::from(fd);
        let mut actual = [0; 16 * 1024 + 3];
        file.read_exact_at(&mut actual, 0).unwrap();
        assert_eq!(actual, data);
        assert!(file.write_at(&[0], 0).is_err());
        assert!(file.set_len(0).is_err());
    }

    #[test]
    fn partial_transport_error_never_publishes_a_truncated_image() {
        let (mut source, mut writer) = UnixStream::pair().unwrap();
        source.set_nonblocking(true).unwrap();
        writer.write_all(b"partial").unwrap();
        assert!(sealed_input(&mut source, 32).is_err());
    }

    #[test]
    fn matching_initial_frame_is_transferred_once_and_mismatches_are_released() {
        for scale in [None, Some((2, 1)), Some((1, 2))] {
            let (fd, mut peer) = UnixStream::pair().unwrap();
            peer.set_nonblocking(true).unwrap();
            let mut proxy = Proxy {
                input: sealed_input(&b"input"[..], 5).unwrap(),
                kind: 1,
                initial: Some(Decoded {
                    fd: fd.into(),
                    width: 2,
                    height: 1,
                }),
                emitted: false,
            };
            let initial = proxy.take_initial(scale);
            assert_eq!(initial.is_some(), scale != Some((1, 2)));
            assert!(proxy.take_initial(None).is_none());
            drop(initial);
            assert_eq!(peer.read(&mut [0; 1]).unwrap(), 0);
        }
    }
}
