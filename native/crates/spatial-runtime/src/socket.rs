//! Guest Unix addresses do not include the host root prefix. When a mapped
//! pathname no longer fits sun_path, look up the parent without changing cwd.
#![deny(unsafe_op_in_unsafe_fn)]
use crate::{identity, peers, vfs, write_id, PATH_MAX};
use core::{
    mem::{offset_of, size_of},
    ptr,
};

#[repr(C)]
struct Address {
    family: u16,
    path: [u8; 108],
}
const HEADER: usize = offset_of!(Address, path);

impl Address {
    fn new() -> Self {
        Self {
            family: libc::AF_UNIX as u16,
            path: [0; 108],
        }
    }

    fn call(&self, nr: i64, fd: i64, bytes: usize) -> i64 {
        // bind/connect copy exactly this address prefix before returning.
        unsafe { sys!(nr, fd, ptr::from_ref(self), HEADER + bytes) }
    }
}

struct Descriptor(i64);
impl Drop for Descriptor {
    fn drop(&mut self) {
        unsafe {
            sys!(libc::SYS_close, self.0);
        }
    }
}

fn at_parent(nr: i64, fd: i64, path: &mut [u8; PATH_MAX]) -> i64 {
    let end = path.iter().position(|&c| c == 0).unwrap_or(path.len());
    let last = path[..end].iter().rposition(|&c| c == b'/').unwrap_or(0);
    path[last] = 0;
    let dir = unsafe {
        sys!(
            libc::SYS_openat,
            libc::AT_FDCWD,
            path.as_ptr(),
            libc::O_DIRECTORY | libc::O_PATH | libc::O_CLOEXEC
        )
    };
    if dir < 0 {
        return dir;
    }
    let dir = Descriptor(dir);
    let mut addr = Address::new();
    let prefix = b"/proc/self/fd/";
    addr.path[..prefix.len()].copy_from_slice(prefix);
    let start = addr.path.as_mut_ptr();
    // The prefix and an fd (at most ten digits) fit in sun_path.
    let used = unsafe {
        let cursor = write_id(start.add(prefix.len()), dir.0 as u32);
        *cursor.sub(1) = b'/';
        cursor.offset_from(start) as usize
    };
    let base = &path[last + 1..end];
    if used + base.len() > addr.path.len() {
        return -i64::from(libc::ENAMETOOLONG);
    }
    addr.path[used..used + base.len()].copy_from_slice(base);
    addr.call(nr, fd, (used + base.len() + 1).min(addr.path.len()))
}

pub(crate) unsafe fn named(nr: i64, fd: i64, address: i64, len: usize) -> Result<i64, i64> {
    unsafe { peers::publish_identity() };
    let peer = address as *const Address;
    if peer.is_null()
        || len <= HEADER
        || len > size_of::<Address>()
        || unsafe { ptr::read_unaligned(&raw const (*peer).family) } != libc::AF_UNIX as u16
        || unsafe { *peer.cast::<u8>().add(HEADER) } != b'/'
    {
        return Ok(unsafe { sys!(nr, fd, peer, len) });
    }
    // A full-length Unix address need not have a NUL at the end.
    let mut original = [0; 109];
    // The length check above bounds the guest copy and leaves a terminator.
    unsafe {
        ptr::copy_nonoverlapping(
            (peer as *const u8).add(HEADER),
            original.as_mut_ptr(),
            len - HEADER,
        );
    }
    let mut mapped = [0; PATH_MAX];
    let name = unsafe {
        vfs::map_name(
            libc::AT_FDCWD as i64,
            original.as_ptr(),
            mapped.as_mut_ptr(),
            (nr == libc::SYS_connect) as i32,
        )?
    }
    .path;
    let mut addr = Address::new();
    // map_name returns a path in either original or mapped, both still live.
    let bytes = unsafe { vfs::path_length(name) };
    if bytes >= addr.path.len() {
        return Ok(if name == mapped.as_ptr() {
            at_parent(nr, fd, &mut mapped)
        } else {
            unsafe { sys!(nr, fd, peer, len) }
        });
    }
    unsafe { ptr::copy_nonoverlapping(name, addr.path.as_mut_ptr(), bytes) };
    Ok(addr.call(nr, fd, bytes + 1))
}

pub(crate) fn create(domain: i32, kind: i64, protocol: i32) -> i64 {
    let rc = unsafe { sys!(libc::SYS_socket, domain, kind, protocol) };
    if domain == libc::AF_NETLINK
        && protocol == libc::NETLINK_AUDIT
        && identity::current_identity().user.effective == 0
        && (rc == -i64::from(libc::EPERM) || rc == -i64::from(libc::EACCES))
    {
        return -i64::from(libc::EPROTONOSUPPORT);
    }
    rc
}

/// Landlock may deny /proc to a download worker. Ask the existing leader for
/// the actual calling thread's count. Its TID travels in the abstract address.
#[inline(never)]
pub(crate) fn query_thread_filters() -> u32 {
    let path = b"/run/spatialdesktop/control.sock";
    let runtime = vfs::binding_at(path);
    let mut mapped = [0; PATH_MAX];
    // runtime is the binding looked up for this exact path.
    if runtime.is_null() || unsafe { vfs::host_name(mapped.as_mut_ptr(), path, runtime) } != 0 {
        return 0;
    }
    let fd = unsafe {
        sys!(
            libc::SYS_socket,
            libc::AF_UNIX,
            libc::SOCK_STREAM | libc::SOCK_CLOEXEC | libc::SOCK_NONBLOCK,
            0
        )
    };
    if fd < 0 {
        return 0;
    }
    let fd = Descriptor(fd);
    let mut client = Address::new();
    let prefix = b"\0srt-fc:";
    let tid = unsafe { sys!(libc::SYS_gettid) } as u32;
    let len = prefix.len() + size_of::<u32>();
    client.path[..prefix.len()].copy_from_slice(prefix);
    client.path[prefix.len()..len].copy_from_slice(&tid.to_ne_bytes());
    if client.call(libc::SYS_bind, fd.0, len) != 0
        || at_parent(libc::SYS_connect, fd.0, &mut mapped) != 0
    {
        return 0;
    }
    let mut peer = libc::ucred {
        pid: 0,
        uid: 0,
        gid: 0,
    };
    let mut length = size_of::<libc::ucred>() as u32;
    let rc = unsafe {
        sys!(
            libc::SYS_getsockopt,
            fd.0,
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            &raw mut peer,
            &raw mut length
        )
    };
    if rc != 0 || peer.pid as u32 != identity::session_leader() {
        return 0;
    }
    let mut reply = libc::pollfd {
        fd: fd.0 as i32,
        events: libc::POLLIN,
        revents: 0,
    };
    let mut timeout = libc::timespec {
        tv_sec: 0,
        tv_nsec: 100_000_000,
    };
    let mut count = 0u32;
    // Both output buffers are stack locals and the socket is nonblocking.
    if unsafe { sys!(libc::SYS_ppoll, &raw mut reply, 1, &raw mut timeout) } == 1
        && unsafe { sys!(libc::SYS_read, fd.0, &raw mut count, size_of::<u32>()) }
            == size_of::<u32>() as i64
    {
        count
    } else {
        0
    }
}
