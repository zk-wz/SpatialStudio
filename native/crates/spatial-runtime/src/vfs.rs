use core::{ffi::CStr, mem, mem::MaybeUninit, ptr, slice};

use crate::links::LinkStore;
use crate::PATH_MAX;

pub(crate) const KEEP_SYMLINKS: i32 = 2;
const TOO_LONG: i64 = -(libc::ENAMETOOLONG as i64);

pub(crate) struct Binding {
    guest: &'static [u8],
    host: &'static CStr,
    native: bool,
    nested: bool,
    next: Option<usize>,
}

struct Paths {
    root: &'static CStr,
    args: &'static [*const u8],
    mounts: &'static [Binding],
    by_initial: [Option<usize>; 256],
    home: *const Binding,
    root_links: Option<LinkStore>,
    home_links: Option<LinkStore>,
}

// Both setup paths finish before any dispatch. The loader owns the options
// on its original stack and duplicates the cwd before abandoning its frame.
static mut PATHS: Paths = Paths {
    root: c"",
    args: &[],
    mounts: &[],
    by_initial: [None; 256],
    home: ptr::null(),
    root_links: None,
    home_links: None,
};

fn paths() -> &'static Paths {
    unsafe { &*(&raw const PATHS) }
}

// Host paths produced in loader scratch buffers have to outlive the stack
// that prepared them. All setup allocations are owned by this image.
unsafe fn permanent_path(path: *const u8) -> &'static CStr {
    let name = unsafe { libc::strdup(path.cast()) };
    if name.is_null() {
        unsafe { crate::fail(b"path\0".as_ptr()) };
    }
    unsafe { CStr::from_ptr(name) }
}

unsafe fn backing_directory(host: &'static CStr) -> &'static CStr {
    let flags = libc::O_DIRECTORY | libc::O_PATH | libc::O_CLOEXEC;
    let fd = sys!(libc::SYS_openat, libc::AT_FDCWD, host.as_ptr(), flags, 0);
    if fd < 0 {
        return host;
    }
    let mut scratch = [MaybeUninit::<u8>::uninit(); PATH_MAX];
    let name = scratch.as_mut_ptr().cast();
    let n = directory_name(fd, name);
    sys!(libc::SYS_close, fd);
    if n > 0 {
        permanent_path(name)
    } else {
        host
    }
}

unsafe fn home_storage(host: &CStr) -> LinkStore {
    // Home survives rootfs replacement. Its store is a sibling, not a guest entry.
    let suffix = b".srt-links\0";
    let base = host.to_bytes();
    let size = base.len() + suffix.len();
    let storage = libc::malloc(size).cast::<u8>();
    if storage.is_null() {
        crate::fail(b"links\0".as_ptr());
    }
    ptr::copy_nonoverlapping(base.as_ptr(), storage, base.len());
    ptr::copy_nonoverlapping(suffix.as_ptr(), storage.add(base.len()), suffix.len());
    LinkStore {
        path: CStr::from_bytes_with_nul_unchecked(slice::from_raw_parts(storage, size)),
        create: true,
    }
}

pub(crate) unsafe fn setup_paths(root: *const u8, args: *const *const u8, count: usize) {
    let args = slice::from_raw_parts(args, count);
    let root_links = LinkStore {
        path: CStr::from_ptr(args[0].add(b"--links=".len()).cast()),
        create: false,
    };
    // Each entry is fully initialized below, including its chain link.
    let mounts = libc::malloc(count * mem::size_of::<Binding>()).cast::<Binding>();
    if mounts.is_null() {
        crate::fail(b"mounts\0".as_ptr());
    }
    let mut home = None;
    for (i, &arg) in args[1..].iter().enumerate() {
        let option = CStr::from_ptr(arg.cast()).to_bytes();
        let native = option.starts_with(b"--bind=");
        let pair = &option[if native { 7 } else { 8 }..];
        let colon = pair.iter().position(|&c| c == b':').unwrap();
        let guest = &pair[..colon];
        let host = CStr::from_ptr(pair.as_ptr().add(colon + 1).cast());
        let host = if native {
            host
        } else {
            backing_directory(host)
        };
        let binding = mounts.add(i);
        binding.write(Binding {
            guest,
            host,
            nested: false,
            next: None,
            native,
        });
        if !native && guest == b"/home" {
            home = Some(i);
        }
    }
    // A native leaf (/sys, /proc, ...) need never look for nested mounts.
    // Build immutable chains backwards so equal-length ties keep argv order.
    let mounts = slice::from_raw_parts_mut(mounts, count - 1);
    for i in 0..mounts.len() {
        let name = mounts[i].guest;
        mounts[i].nested = mounts[i].native
            && mounts
                .iter()
                .any(|b| b.guest.len() > name.len() && beneath(b.guest, name));
    }
    let mut by_initial = [None; 256];
    for (i, binding) in mounts.iter_mut().enumerate().rev() {
        let chain = &mut by_initial[initial(binding.guest)];
        binding.next = *chain;
        *chain = Some(i);
    }
    let home = home.map(|i| &mounts[i]);
    PATHS = Paths {
        root: permanent_path(root),
        args,
        mounts,
        by_initial,
        home: home.map_or(ptr::null(), ptr::from_ref),
        root_links: Some(root_links),
        home_links: home.map(|b| home_storage(b.host)),
    };
}

// The standalone host unlink command has no guest mounts or right to create a store.
pub(crate) unsafe fn setup_unlink_store(path: &'static CStr) -> *const LinkStore {
    PATHS.home_links = Some(LinkStore {
        path,
        create: false,
    });
    ptr::from_ref(paths().home_links.as_ref().unwrap())
}

pub(crate) fn root_path() -> *const u8 {
    paths().root.as_ptr().cast()
}

pub(crate) fn mount_args() -> &'static [*const u8] {
    paths().args
}

pub(crate) unsafe fn prefix_at(s: *const u8, prefix: *const u8, n: usize) -> bool {
    for i in 0..n {
        let c = *s.add(i);
        if c == 0 || c != *prefix.add(i) {
            return false;
        }
    }
    matches!(*s.add(n), 0 | b'/')
}

unsafe fn under(path: *const u8, base: &CStr) -> bool {
    prefix_at(path, base.as_ptr().cast(), base.to_bytes().len())
}

pub(crate) unsafe fn path_length(s: *const u8) -> usize {
    let mut n = 0;
    while n < PATH_MAX && *s.add(n) != 0 {
        n += 1;
    }
    n
}

unsafe fn append(out: *mut u8, used: &mut usize, src: *const u8, len: usize) -> Result<(), i64> {
    if len >= PATH_MAX - *used {
        return Err(TOO_LONG);
    }
    ptr::copy_nonoverlapping(src, out.add(*used), len);
    *used += len;
    *out.add(*used) = 0;
    Ok(())
}

fn initial(path: &[u8]) -> usize {
    path.get(1).copied().unwrap_or(0) as usize
}

fn beneath(path: &[u8], prefix: &[u8]) -> bool {
    path.starts_with(prefix) && matches!(path.get(prefix.len()), None | Some(b'/'))
}

pub(crate) fn binding_at(guest: &[u8]) -> *const Binding {
    let mut best: Option<&Binding> = None;
    let mut next = paths().by_initial[initial(guest)];
    while let Some(index) = next {
        let b = &paths().mounts[index];
        next = b.next;
        if best.is_none_or(|prev| prev.guest.len() < b.guest.len()) && beneath(guest, b.guest) {
            if b.guest.len() == guest.len() {
                return ptr::from_ref(b);
            }
            best = Some(b);
        }
    }
    best.map_or(ptr::null(), ptr::from_ref)
}

pub(crate) unsafe fn host_name(dst: *mut u8, guest: &[u8], b: *const Binding) -> i64 {
    // Both lengths are already known. In particular, don't rescan the
    // growing path from its first byte on each component lookup.
    let (base, mut tail) = match b.as_ref() {
        Some(binding) => (binding.host, &guest[binding.guest.len()..]),
        None => (paths().root, guest),
    };
    if tail.first() == Some(&b'/') && base.to_bytes() == b"/" {
        tail = &tail[1..];
    }
    let mut used = 0;
    if append(dst, &mut used, base.as_ptr().cast(), base.to_bytes().len()).is_err()
        || append(dst, &mut used, tail.as_ptr(), tail.len()).is_err()
    {
        return TOO_LONG;
    }
    0
}

pub(crate) unsafe fn directory_name(dir: i64, out: *mut u8) -> i64 {
    let mut fd = dir as i32;
    if fd == libc::AT_FDCWD {
        return sys!(libc::SYS_getcwd, out, PATH_MAX);
    }
    if fd < 0 {
        return -(libc::EBADF as i64);
    }
    let prefix = b"/proc/self/fd/";
    let mut buf = [0u8; 32];
    let mut pos = buf.len() - 1;
    loop {
        pos -= 1;
        buf[pos] = b'0' + (fd % 10) as u8;
        fd /= 10;
        if fd == 0 {
            break;
        }
    }
    pos -= prefix.len();
    buf[pos..pos + prefix.len()].copy_from_slice(prefix);
    let name = buf.as_ptr().add(pos);
    let n = sys!(libc::SYS_readlinkat, libc::AT_FDCWD, name, out, PATH_MAX);
    if n >= PATH_MAX as i64 {
        return TOO_LONG;
    }
    if n >= 0 {
        *out.add(n as usize) = 0;
    }
    n
}

// The longest backing directory wins, including nested shared-memory mounts.
pub(crate) unsafe fn guest_name(out: *mut u8, host: *const u8) -> i64 {
    let host = slice::from_raw_parts(host, path_length(host));
    let root = paths().root;
    let mut prefix = if beneath(host, root.to_bytes()) {
        root.to_bytes().len()
    } else {
        0
    };
    let mut best = None;
    for b in paths().mounts {
        let len = b.host.to_bytes().len();
        if len > prefix && beneath(host, b.host.to_bytes()) {
            best = Some(b);
            prefix = len;
        }
    }
    if prefix == 0 {
        return -(libc::ENOENT as i64);
    }
    let mut used = 0;
    if let Some(b) = best {
        if append(out, &mut used, b.guest.as_ptr(), b.guest.len()).is_err() {
            return TOO_LONG;
        }
    }
    let tail = &host[prefix..];
    if append(out, &mut used, tail.as_ptr(), tail.len()).is_err() {
        return TOO_LONG;
    }
    used as i64
}

pub(crate) fn mount_store(mount: Option<*const Binding>) -> *const LinkStore {
    let store = match mount {
        Some(b) if b.is_null() => paths().root_links.as_ref(),
        Some(b) if b == paths().home => paths().home_links.as_ref(),
        _ => None,
    };
    store.map_or(ptr::null(), ptr::from_ref)
}

pub(crate) unsafe fn target_store(path: *const u8) -> *const LinkStore {
    if let Some(home) = &paths().home_links {
        if under(path, home.path) {
            return home;
        }
    }
    if let Some(root) = &paths().root_links {
        let base = paths().root;
        if under(path, root.path)
            || (under(path, base)
                && prefix_at(path.add(base.to_bytes().len()), b"/.l2s".as_ptr(), 5))
        {
            return root;
        }
    }
    ptr::null()
}

// Ownership metadata belongs only to the private filesystems, not Android
// storage, procfs, devpts or the host runtime mounted inside the guest.
pub(crate) unsafe fn private_name(path: *const u8, guest: *mut u8) -> *const u8 {
    if path.is_null() || *path != b'/' {
        return ptr::null();
    }
    if under(path, paths().root) {
        return path.add(paths().root.to_bytes().len());
    }
    if let Some(home) = &paths().home_links {
        if under(path, home.path) {
            return b"/home\0".as_ptr();
        }
    }
    let len = guest_name(guest, path);
    if len < 0 {
        return ptr::null();
    }
    let Some(b) = binding_at(slice::from_raw_parts(guest, len as usize)).as_ref() else {
        return ptr::null();
    };
    if b.native || prefix_at(guest, b"/run/spatialdesktop".as_ptr(), 19) {
        return ptr::null();
    }
    guest
}

pub(crate) unsafe fn file_type(dir: i64, name: *const u8, flags: i32) -> Result<libc::mode_t, i64> {
    let mut st = MaybeUninit::<libc::stat>::uninit();
    let rc = sys!(libc::SYS_newfstatat, dir, name, st.as_mut_ptr(), flags);
    if rc != 0 {
        return Err(rc);
    }
    Ok((*st.as_ptr()).st_mode & libc::S_IFMT)
}

unsafe fn skip_slashes(mut p: *const u8) -> *const u8 {
    while *p == b'/' {
        p = p.add(1);
    }
    p
}

unsafe fn component_len(p: *const u8) -> usize {
    let mut n = 0;
    while !matches!(*p.add(n), 0 | b'/') {
        n += 1;
    }
    n
}

unsafe fn parents(mut p: *const u8) -> bool {
    while *p != 0 {
        let len = component_len(p);
        if len == 2 && *p == b'.' && *p.add(1) == b'.' {
            return true;
        }
        p = skip_slashes(p.add(len));
    }
    false
}

// A native directory can contain a guest mount. Stop delegating to the kernel
// only if the next component can enter such a subtree.
unsafe fn enters_mount(guest: &[u8], mut tail: *const u8) -> bool {
    loop {
        tail = skip_slashes(tail);
        if *tail != b'.' || *tail.add(1) != b'/' {
            break;
        }
        tail = tail.add(1);
    }
    let len = component_len(tail);
    if len == 0 {
        return false;
    }
    let component = slice::from_raw_parts(tail, len);
    let mut next = paths().by_initial[initial(guest)];
    while let Some(index) = next {
        let b = &paths().mounts[index];
        if b.guest.len() > guest.len()
            && beneath(b.guest, guest)
            && beneath(&b.guest[guest.len() + 1..], component)
        {
            return true;
        }
        next = b.next;
    }
    false
}

// This describes the final component only, never a directory or symlink
// traversed on the way. A store hit still requires a fresh read under lock.
#[derive(Clone, Copy)]
pub(crate) enum Probe {
    Unchecked,
    NotLink,
    Missing,
    Stored,
}

#[derive(Clone, Copy)]
pub(crate) struct Resolved {
    pub(crate) path: *const u8,
    // None leaves resolution to the kernel. Some(null) is the guest root,
    // distinct from every bind even when two mounts share a host filesystem.
    pub(crate) mount: Option<*const Binding>,
    pub(crate) probe: Probe,
}

#[inline(never)]
pub(crate) unsafe fn map_name(
    dir: i64,
    path: *const u8,
    out: *mut u8,
    follow: i32,
) -> Result<Resolved, i64> {
    let original = Resolved {
        path,
        mount: None,
        probe: Probe::Unchecked,
    };
    let mapped = |mount, probe| Resolved {
        path: out,
        mount: Some(mount),
        probe,
    };
    if path.is_null() || *path == 0 {
        return Ok(original);
    }
    let mut logical = [MaybeUninit::<u8>::uninit(); PATH_MAX];
    let guest = logical.as_mut_ptr().cast::<u8>();
    let mut used = 0;
    *guest = 0;
    if *path != b'/' {
        if directory_name(dir, out) < 0 {
            return Ok(original);
        }
        let base = guest_name(guest, out);
        if base == -(libc::ENOENT as i64) {
            return Ok(original);
        }
        if base < 0 {
            return Err(base);
        }
        used = base as usize;
        let base = slice::from_raw_parts(guest, used);
        let mount = binding_at(base);
        if mount
            .as_ref()
            .is_some_and(|b| b.native && !parents(path) && (!b.nested || !enters_mount(base, path)))
        {
            return Ok(Resolved {
                mount: Some(mount),
                ..original
            });
        }
        if used != 0
            && dir != libc::AT_FDCWD as i64
            && file_type(dir, b"\0".as_ptr(), libc::AT_EMPTY_PATH) != Ok(libc::S_IFDIR)
        {
            return Ok(original);
        }
    }

    // Alternate the expansion buffers: a relative target replaces just the
    // component we read, and the unconsumed suffix is copied once, not twice.
    let mut first = [MaybeUninit::<u8>::uninit(); PATH_MAX];
    let mut second = [MaybeUninit::<u8>::uninit(); PATH_MAX];
    let mut link = first.as_mut_ptr().cast::<u8>();
    let mut spare = second.as_mut_ptr().cast::<u8>();
    let mut hops = 0;
    let mut p = path;
    loop {
        p = skip_slashes(p);
        if *p == 0 {
            break;
        }
        let start = p;
        let len = component_len(start);
        p = p.add(len);
        if len == 1 && *start == b'.' {
            continue;
        }
        if len == 2 && *start == b'.' && *start.add(1) == b'.' {
            while used != 0 {
                used -= 1;
                if *guest.add(used) == b'/' {
                    break;
                }
            }
            *guest.add(used) = 0;
            continue;
        }
        let parent = used;
        append(guest, &mut used, b"/".as_ptr(), 1)?;
        append(guest, &mut used, start, len)?;
        if (follow < 0 && *skip_slashes(p) == 0) || (follow == 0 && *p == 0) {
            break;
        }
        let current = slice::from_raw_parts(guest, used);
        let b = binding_at(current);
        if b.as_ref().is_some_and(|b| {
            b.native
                && b.guest.len() == used
                && !parents(p)
                && (!b.nested || !enters_mount(current, p))
        }) {
            append(guest, &mut used, p, path_length(p))?;
            if host_name(out, slice::from_raw_parts(guest, used), b) != 0 {
                return Err(TOO_LONG);
            }
            return Ok(mapped(b, Probe::Unchecked));
        }
        if host_name(out, current, b) != 0 {
            return Err(TOO_LONG);
        }
        let n = sys!(libc::SYS_readlinkat, libc::AT_FDCWD, out, link, PATH_MAX);
        if n == -(libc::EINVAL as i64) {
            if *p == 0 {
                return Ok(mapped(b, Probe::NotLink));
            }
            if matches!(*p.add(1), b'.' | b'/' | 0)
                && file_type(libc::AT_FDCWD as i64, out, 0)? != libc::S_IFDIR
            {
                return Err(-(libc::ENOTDIR as i64));
            }
            continue;
        }
        if n < 0 {
            if *p == 0 && n == -(libc::ENOENT as i64) {
                return Ok(mapped(b, Probe::Missing));
            }
            return Err(n);
        }
        let n = n as usize;
        if n < PATH_MAX {
            *link.add(n) = 0;
            let store = mount_store(Some(b));
            if !store.is_null() && target_store(link) == store {
                if *p != 0 {
                    return Err(-(libc::ENOTDIR as i64));
                }
                return Ok(mapped(b, Probe::Stored));
            }
        }
        if follow == KEEP_SYMLINKS {
            append(guest, &mut used, p, path_length(p))?;
            break;
        }
        hops += 1;
        if hops > 40 {
            return Err(-(libc::ELOOP as i64));
        }
        let rest = path_length(p);
        if n + rest >= PATH_MAX {
            return Err(TOO_LONG);
        }
        ptr::copy_nonoverlapping(p, link.add(n), rest + 1);
        used = if *link == b'/' { 0 } else { parent };
        *guest.add(used) = 0;
        p = link;
        mem::swap(&mut link, &mut spare);
    }
    let current = slice::from_raw_parts(guest, used);
    let mount = binding_at(current);
    if host_name(out, current, mount) != 0 {
        return Err(TOO_LONG);
    }
    Ok(mapped(mount, Probe::Unchecked))
}
