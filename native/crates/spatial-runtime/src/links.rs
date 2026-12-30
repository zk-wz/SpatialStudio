use core::{ffi::CStr, mem, mem::MaybeUninit, ptr, slice};

use crate::vfs::{
    file_type, mount_store, path_length, setup_unlink_store, target_store, Probe, Resolved,
};
use crate::{PATH_MAX, SYS_BIT};

const CWD: i64 = libc::AT_FDCWD as i64;
const NO_ENTRY: i64 = -(libc::ENOENT as i64);
const EXISTS: i64 = -(libc::EEXIST as i64);
const NOT_LINK: i64 = -(libc::EINVAL as i64);
const TOO_LONG: i64 = -(libc::ENAMETOOLONG as i64);
const NAME_MAX: usize = 255;
const RENAME_NOREPLACE: i64 = 1;
const RENAME_EXCHANGE: i64 = 2;

pub(crate) struct LinkStore {
    pub(crate) path: &'static CStr,
    pub(crate) create: bool,
}

// Only the initialized name and its terminator are ever exposed. These buffers
// are local to one dispatcher invocation, including during signal reentry.
struct Name<const N: usize> {
    buf: [MaybeUninit<u8>; N],
    len: usize,
}

type Path = Name<PATH_MAX>;
type Leaf = Name<{ NAME_MAX + 1 }>;

impl<const N: usize> Name<N> {
    fn new() -> Self {
        let mut buf = [MaybeUninit::uninit(); N];
        buf[0].write(0);
        Self { buf, len: 0 }
    }

    fn as_ptr(&self) -> *const u8 {
        self.buf.as_ptr().cast()
    }

    fn bytes(&self) -> &[u8] {
        unsafe { slice::from_raw_parts(self.as_ptr(), self.len) }
    }

    fn set(&mut self, base: &[u8], suffix: &[u8]) -> Result<(), i64> {
        let len = base.len() + suffix.len();
        if len >= N {
            return Err(TOO_LONG);
        }
        let dst = self.buf.as_mut_ptr().cast::<u8>();
        unsafe {
            ptr::copy_nonoverlapping(base.as_ptr(), dst, base.len());
            ptr::copy_nonoverlapping(suffix.as_ptr(), dst.add(base.len()), suffix.len());
        }
        self.buf[len].write(0);
        self.len = len;
        Ok(())
    }

    fn read(&mut self, dir: i64, name: *const u8) -> i64 {
        let dst = self.buf.as_mut_ptr().cast::<u8>();
        let n = unsafe { sys!(libc::SYS_readlinkat, dir, name, dst, N - 1) };
        self.len = n.max(0) as usize;
        self.buf[self.len].write(0);
        n
    }

    fn in_store(&self, store: *const LinkStore) -> bool {
        self.len > 0 && unsafe { target_store(self.as_ptr()) == store }
    }
}

pub(crate) unsafe fn stored_count(path: *const u8) -> i64 {
    if target_store(path).is_null() {
        return 0;
    }
    let len = path_length(path);
    if len < 5 || *path.add(len - 5) != b'.' {
        return 0;
    }
    let mut count = 0;
    for i in len - 4..len {
        let c = *path.add(i);
        if !c.is_ascii_digit() {
            return 0;
        }
        count = count * 10 + i64::from(c - b'0');
    }
    count
}

fn digits(mut count: i64) -> [u8; 4] {
    let mut suffix = [0; 4];
    for c in suffix.iter_mut().rev() {
        *c = b'0' + (count % 10) as u8;
        count /= 10;
    }
    suffix
}

fn status(rc: i64) -> Result<(), i64> {
    if rc == 0 {
        Ok(())
    } else {
        Err(rc)
    }
}

fn move_file(dir: i64, from: *const u8, to: *const u8, flags: i64) -> Result<(), i64> {
    status(unsafe { sys!(libc::SYS_renameat2, dir, from, dir, to, flags) })
}

fn make_alias(name: *const u8, target: *const u8) -> Result<(), i64> {
    status(unsafe { sys!(libc::SYS_symlinkat, target, CWD, name) })
}

fn remove_file(dir: i64, name: *const u8) -> Result<(), i64> {
    status(unsafe { sys!(libc::SYS_unlinkat, dir, name, 0) })
}

// A guest signal handler can itself enter the filesystem dispatcher. Block
// guest signals before flock, and restore the previous mask only after close.
struct StoreGuard {
    fd: i64,
    mask: u64,
    shared: bool,
}

impl StoreGuard {
    fn acquire(store: &LinkStore, shared: bool) -> Result<Self, i64> {
        let path = store.path.as_ptr();
        let flags = libc::O_RDONLY | libc::O_DIRECTORY | libc::O_CLOEXEC;
        let mut fd = unsafe { sys!(libc::SYS_openat, CWD, path, flags, 0) };
        if fd == NO_ENTRY && store.create && !shared {
            let made = unsafe { sys!(libc::SYS_mkdirat, CWD, path, 0o700) };
            if made != 0 && made != EXISTS {
                return Err(made);
            }
            fd = unsafe { sys!(libc::SYS_openat, CWD, path, flags, 0) };
        }
        if fd < 0 {
            return Err(fd);
        }
        let block = !SYS_BIT;
        let mut mask = 0u64;
        let rc = unsafe {
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_BLOCK,
                &raw const block,
                &raw mut mask,
                mem::size_of::<u64>()
            )
        };
        if rc != 0 {
            unsafe { sys!(libc::SYS_close, fd) };
            return Err(rc);
        }
        let guard = Self { fd, mask, shared };
        let mode = if shared { libc::LOCK_SH } else { libc::LOCK_EX };
        status(unsafe { sys!(libc::SYS_flock, fd, mode) })?;
        Ok(guard)
    }
}

impl Drop for StoreGuard {
    fn drop(&mut self) {
        unsafe {
            sys!(libc::SYS_flock, self.fd, libc::LOCK_UN);
            sys!(libc::SYS_close, self.fd);
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_SETMASK,
                &raw const self.mask,
                0,
                mem::size_of::<u64>()
            );
        }
    }
}

// Keep the installed .l2s format: each visible alias names a stable intermediary,
// which in turn names the data inode with its four-digit link count.
struct SavedLink {
    middle: Path,
    data: Path,
}

impl SavedLink {
    fn new() -> Self {
        Self {
            middle: Path::new(),
            data: Path::new(),
        }
    }

    fn read(&mut self, store: *const LinkStore, name: *const u8) -> i64 {
        self.middle.read(CWD, name);
        if !self.middle.in_store(store) {
            return 0;
        }
        self.data.read(CWD, self.middle.as_ptr());
        if !self.data.in_store(store) {
            return 0;
        }
        unsafe { stored_count(self.data.as_ptr()) }
    }

    fn sibling_count(&self, path: &Path) -> i64 {
        if path.len != self.middle.len + 5 || !path.bytes().starts_with(self.middle.bytes()) {
            return 0;
        }
        unsafe { stored_count(path.as_ptr()) }
    }

    // .next without a pending alias records a committed change. Never replay a
    // write through a symlink-provided path: use siblings under the locked fd.
    fn current(
        &mut self,
        store: *const LinkStore,
        name: *const u8,
        guard: &mut StoreGuard,
    ) -> Result<i64, i64> {
        let dir = guard.fd;
        let mut staging = Leaf::new();
        let mut next = Path::new();
        loop {
            let count = self.read(store, name);
            if count == 0 {
                return Ok(0);
            }
            let base = self.middle.bytes().rsplit(|&c| c == b'/').next().unwrap();
            if base.len() + 5 > NAME_MAX {
                return Ok(count);
            }
            staging.set(base, b".next")?;
            let bytes = next.read(dir, staging.as_ptr());
            if bytes < 0 && bytes != NO_ENTRY {
                return Err(bytes);
            }
            if bytes == NO_ENTRY && guard.shared {
                return Ok(count);
            }
            let target = self.sibling_count(&next);
            if bytes > 0
                && (target == 0
                    || (target != count + 1 && target != count - 1)
                    || self.sibling_count(&self.data) != count)
            {
                return Ok(count);
            }
            if guard.shared {
                status(unsafe { sys!(libc::SYS_flock, dir, libc::LOCK_EX) })?;
                guard.shared = false;
                // Upgrading a flock can briefly drop it. Re-read both names.
                continue;
            }
            let mut pending = Leaf::new();
            pending.set(base, b".op")?;
            let mut original = Path::new();
            let size = original.read(dir, pending.as_ptr());
            if size > 0 {
                let mut cancel = bytes <= 0 || target > count;
                if !cancel {
                    // The affected name is evidence only, never a replay destination.
                    let mut alias = Path::new();
                    let len = alias.read(CWD, original.as_ptr());
                    if len > 0 {
                        cancel = alias.bytes() == self.middle.bytes();
                    } else if len != NO_ENTRY && len != NOT_LINK {
                        return Err(len);
                    }
                }
                if cancel && bytes > 0 {
                    remove_file(dir, staging.as_ptr())?;
                }
                remove_file(dir, pending.as_ptr())?;
                if cancel {
                    return Ok(count);
                }
            } else if size < 0 && size != NO_ENTRY {
                return Err(size);
            }
            if bytes <= 0 {
                return Ok(count);
            }
            // Both paths were verified to be the intermediary plus .dddd.
            let offset = self.middle.len - base.len();
            let old = self.data.as_ptr().wrapping_add(offset);
            let new = next.as_ptr().wrapping_add(offset);
            match move_file(dir, old, new, RENAME_NOREPLACE) {
                Err(NO_ENTRY) => {
                    unsafe { file_type(dir, new, libc::AT_SYMLINK_NOFOLLOW) }?;
                }
                result => result?,
            }
            move_file(dir, staging.as_ptr(), base.as_ptr(), 0)?;
            return Ok(self.read(store, name));
        }
    }
}

#[derive(Clone, Copy)]
enum Change {
    Add {
        to: *const u8,
    },
    Unlink {
        leaf: *const u8,
        absolute: *const u8,
    },
    Rename {
        from: *const u8,
        to: *const u8,
        flags: i64,
    },
}

impl Change {
    fn publish(self, pending: *const u8) -> Result<(), i64> {
        match self {
            Self::Add { to } => move_file(CWD, pending, to, RENAME_NOREPLACE),
            Self::Unlink { leaf, .. } => remove_file(CWD, leaf),
            Self::Rename { from, to, flags } => move_file(CWD, from, to, flags),
        }
    }
}

impl SavedLink {
    fn update(&self, count: i64, change: Change) -> Result<(), i64> {
        // For additions .op is the alias itself. For removals it records the
        // absolute name to observe, even when the host unlinks a pinned leaf.
        let middle = self.middle.as_ptr();
        let data = self.data.as_ptr();
        let (new_count, affected) = match change {
            Change::Add { .. } => (count + 1, middle),
            Change::Unlink { absolute, .. } => (count - 1, absolute),
            Change::Rename { to, .. } => (count - 1, to),
        };
        if new_count == 0 {
            change.publish(ptr::null())?;
            remove_file(CWD, data)?;
            return remove_file(CWD, middle);
        }
        if new_count > 9999 {
            return Err(-(libc::EMLINK as i64));
        }
        let mut next = Path::new();
        next.set(&self.data.bytes()[..self.data.len - 4], &digits(new_count))?;
        let mut staging = Path::new();
        staging.set(self.middle.bytes(), b".next")?;
        let mut pending = Path::new();
        pending.set(self.middle.bytes(), b".op")?;
        make_alias(pending.as_ptr(), affected)?;
        if let Err(rc) = make_alias(staging.as_ptr(), next.as_ptr()) {
            let _ = remove_file(CWD, pending.as_ptr());
            return Err(rc);
        }
        if let Err(rc) = change.publish(pending.as_ptr()) {
            if remove_file(CWD, staging.as_ptr()).is_ok() {
                let _ = remove_file(CWD, pending.as_ptr());
            }
            return Err(rc);
        }
        // Never undo a visible unlink. If either rename fails, the next
        // accessor finishes the operation from .next under the same lock.
        if !matches!(change, Change::Add { .. }) {
            remove_file(CWD, pending.as_ptr())?;
        }
        move_file(CWD, data, next.as_ptr(), RENAME_NOREPLACE)?;
        move_file(CWD, staging.as_ptr(), middle, 0)
    }

    fn add(
        &mut self,
        store: &LinkStore,
        from: *const u8,
        to: *const u8,
        count: i64,
    ) -> Result<(), i64> {
        let flags = if count == 0 {
            libc::AT_SYMLINK_NOFOLLOW
        } else {
            0
        };
        match unsafe { file_type(CWD, from, flags) }? {
            // map_name already handled AT_SYMLINK_FOLLOW. A relative symlink
            // cannot be moved to the store without changing its meaning.
            libc::S_IFLNK => {
                return status(unsafe { sys!(libc::SYS_linkat, CWD, from, CWD, to, 0) })
            }
            libc::S_IFDIR => return Err(-(libc::EPERM as i64)),
            _ => {}
        }
        match unsafe { file_type(CWD, to, libc::AT_SYMLINK_NOFOLLOW) } {
            Ok(_) => return Err(EXISTS),
            Err(NO_ENTRY) => {}
            Err(rc) => return Err(rc),
        }
        if count != 0 {
            return self.update(count, Change::Add { to });
        }
        self.middle.set(store.path.to_bytes(), b"/.l2s.srt0000")?;
        let end = self.middle.len;
        if end + 5 >= PATH_MAX {
            return Err(TOO_LONG);
        }
        for index in 1..=9999 {
            for (dst, digit) in self.middle.buf[end - 4..end].iter_mut().zip(digits(index)) {
                dst.write(digit);
            }
            self.data.set(self.middle.bytes(), b".0001")?;
            let middle = self.middle.as_ptr();
            let data = self.data.as_ptr();
            match make_alias(middle, data) {
                Err(EXISTS) => continue,
                result => result?,
            }
            // The exchange leaves one reachable alias. Publishing a second
            // uses the same transaction as every subsequent link.
            if let Err(rc) = make_alias(data, middle) {
                let _ = remove_file(CWD, middle);
                return Err(rc);
            }
            if let Err(rc) = move_file(CWD, from, data, RENAME_EXCHANGE) {
                let _ = remove_file(CWD, data);
                let _ = remove_file(CWD, middle);
                return Err(rc);
            }
            return self.update(1, Change::Add { to });
        }
        Err(-(libc::ENOSPC as i64))
    }
}

fn change_locked(
    store: &LinkStore,
    nr: i64,
    from: *const u8,
    to: *const u8,
    flags: i64,
) -> Result<(), i64> {
    let mut guard = StoreGuard::acquire(store, false)?;
    let mut saved = SavedLink::new();
    if nr == libc::SYS_linkat {
        let count = saved.current(store, from, &mut guard)?;
        return saved.add(store, from, to, count);
    }
    if nr == libc::SYS_unlinkat {
        let count = saved.current(store, from, &mut guard)?;
        if count == 0 {
            return remove_file(CWD, from);
        }
        return saved.update(
            count,
            Change::Unlink {
                leaf: from,
                absolute: from,
            },
        );
    }
    let count = saved.current(store, to, &mut guard)?;
    if count != 0 && flags == 0 {
        let mut original = Path::new();
        original.read(CWD, from);
        if original.in_store(store) && original.bytes() == saved.middle.bytes() {
            return Ok(());
        }
    }
    if count != 0 && flags & RENAME_EXCHANGE == 0 {
        saved.update(count, Change::Rename { from, to, flags })
    } else {
        move_file(CWD, from, to, flags)
    }
}

#[inline(never)]
pub(crate) unsafe fn change_names(
    store: *const LinkStore,
    nr: i64,
    from: *const u8,
    to: *const u8,
    flags: i64,
) -> i64 {
    change_locked(&*store, nr, from, to, flags)
        .err()
        .unwrap_or(0)
}

// FileRepository launches this command in the authorized parent directory.
// Match its physical name, then unlink only the leaf under the guest writer lock.
pub(crate) unsafe fn unlink_home(path: *const u8, middle: *const u8) -> i32 {
    let absolute = CStr::from_ptr(path.cast()).to_bytes();
    let expected = CStr::from_ptr(middle.cast()).to_bytes();
    let Some(leaf) = absolute.iter().rposition(|&c| c == b'/') else {
        return libc::EINVAL;
    };
    let Some(base) = expected.iter().rposition(|&c| c == b'/') else {
        return libc::EINVAL;
    };
    let mut parent = [MaybeUninit::<u8>::uninit(); PATH_MAX];
    let cwd = libc::getcwd(parent.as_mut_ptr().cast(), PATH_MAX);
    if cwd.is_null() || CStr::from_ptr(cwd).to_bytes() != &absolute[..leaf] {
        return libc::EINVAL;
    }
    let storage = libc::strndup(middle.cast(), base);
    if storage.is_null() {
        return libc::ENOMEM;
    }
    let store = setup_unlink_store(CStr::from_ptr(storage));
    let leaf = path.add(leaf + 1);
    let mut guard = match StoreGuard::acquire(&*store, false) {
        Ok(guard) => guard,
        Err(rc) => return -rc as i32,
    };
    let mut saved = SavedLink::new();
    let count = match saved.current(store, leaf, &mut guard) {
        Ok(count) => count,
        Err(rc) => return -rc as i32,
    };
    if count == 0 || saved.middle.bytes() != expected || saved.sibling_count(&saved.data) != count {
        return libc::ESTALE;
    }
    let change = Change::Unlink {
        leaf,
        absolute: path,
    };
    -saved.update(count, change).err().unwrap_or(0) as i32
}

pub(crate) struct LinkLock {
    pub(crate) store: *const LinkStore,
    pub(crate) was_file: bool,
    guard: Option<StoreGuard>,
}

impl LinkLock {
    pub(crate) fn new(target: Resolved) -> Self {
        Self {
            store: mount_store(target.mount),
            was_file: false,
            guard: None,
        }
    }

    pub(crate) unsafe fn link_data(&mut self, target: Resolved, dest: *mut u8) -> Result<i64, i64> {
        if self.store.is_null() || target.path != dest {
            return Ok(0);
        }
        match target.probe {
            Probe::Missing => Ok(0),
            Probe::NotLink => {
                self.was_file = true;
                Ok(0)
            }
            Probe::Stored => self.lookup(dest, false),
            Probe::Unchecked => self.lookup(dest, true),
        }
    }

    // path and dest can be the same buffer. Resolve completely before writing
    // through dest, and keep the guard alive through the caller's syscall.
    #[inline(never)]
    pub(crate) unsafe fn lookup(&mut self, dest: *mut u8, probe: bool) -> Result<i64, i64> {
        let path = dest.cast_const();
        let mut saved = SavedLink::new();
        if probe {
            self.was_file = saved.middle.read(CWD, path) == NOT_LINK;
            if !saved.middle.in_store(self.store) {
                return Ok(0);
            }
        }
        let mut guard = StoreGuard::acquire(&*self.store, true)?;
        let count = saved.current(self.store, path, &mut guard)?;
        if count > 0 {
            ptr::copy_nonoverlapping(saved.data.as_ptr(), dest, saved.data.len + 1);
        }
        self.guard = Some(guard);
        Ok(count)
    }

    pub(crate) unsafe fn invoke_link(
        &mut self,
        nr: i64,
        dir: i64,
        path: *const u8,
        flags: i64,
        arg: i64,
        last: i64,
    ) -> i64 {
        // A FIFO reader can block on a writer that first needs to rename a file.
        if self.guard.is_some()
            && (nr == libc::SYS_openat || nr == libc::SYS_openat2)
            && file_type(CWD, path, libc::AT_SYMLINK_NOFOLLOW) != Ok(libc::S_IFREG)
        {
            self.guard = None;
        }
        sys!(nr, dir, path, flags, arg, last)
    }
}
