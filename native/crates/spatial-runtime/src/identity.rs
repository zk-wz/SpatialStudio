//! Linux credentials belong to a task, not the process. The guest owns TLS.
#![deny(unsafe_op_in_unsafe_fn)]

use core::mem::size_of;
use core::ptr;
use core::sync::atomic::{AtomicPtr, AtomicU32, Ordering};

use crate::{disposition::GuestAction, signals::SpawnArea, write_id};

const NGROUPS_MAX: usize = 65_536;
const UNCHANGED: u32 = u32::MAX;

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) struct Ids {
    pub(crate) real: u32,
    pub(crate) effective: u32,
    pub(crate) saved: u32,
    pub(crate) fs: u32,
}

impl Ids {
    const fn on_exec(real: u32, effective: u32) -> Self {
        Self {
            real,
            effective,
            saved: effective,
            fs: effective,
        }
    }

    fn selectable(&self, id: u32) -> bool {
        id == UNCHANGED || id == self.real || id == self.effective || id == self.saved
    }
}

#[derive(Clone, Copy)]
pub(crate) struct Identity {
    pub(crate) user: Ids,
    pub(crate) group: Ids,
    pub(crate) keep: u32,
    pub(crate) no_new_privs: u32,
    pub(crate) groups: &'static [u32],
    // Immutable task membership, not a copy of the mutable signal action.
    pub(crate) signals: &'static GuestAction,
}

impl Identity {
    fn privileged(&self) -> bool {
        self.user.effective == 0 || self.keep != 0
    }

    pub(crate) fn member_of(&self, primary: u32, group: u32) -> bool {
        primary == group || self.groups.contains(&group)
    }

    fn matches(&self, next: &Self, groups: GroupInput) -> bool {
        self.user == next.user
            && self.group == next.group
            && self.keep == next.keep
            && self.no_new_privs == next.no_new_privs
            && ptr::eq(self.signals, next.signals)
            && groups.matches(self.groups)
    }
}

// A pending setgroups buffer belongs to the guest. It must never enter an
// Identity or be borrowed as a slice, even transiently (it may be unaligned).
#[derive(Clone, Copy)]
struct GroupInput {
    ptr: *const u32,
    count: usize,
}

impl GroupInput {
    fn matches(self, groups: &[u32]) -> bool {
        self.count == groups.len()
            && (self.ptr == groups.as_ptr()
                || groups.iter().enumerate().all(|(i, &gid)| {
                    // GroupInput is live for this credential syscall only.
                    gid == unsafe { self.ptr.add(i).read_unaligned() }
                }))
    }
}

// Configured by the single-threaded loader. Only the immutable snapshot
// escapes; no guest task mutates the startup allocation.
struct Session {
    host_uid: u32,
    host_gid: u32,
    account_uid: u32,
    account_gid: u32,
    initial: Identity,
}

static mut SESSION: Session = Session {
    host_uid: 0,
    host_gid: 0,
    account_uid: 0,
    account_gid: 0,
    initial: Identity {
        user: Ids::on_exec(0, 0),
        group: Ids::on_exec(0, 0),
        keep: 0,
        no_new_privs: 0,
        groups: &[],
        signals: &crate::signals::GUEST,
    },
};

fn session() -> &'static Session {
    // setup_identity completes before publication by peers or clone.
    unsafe { &*(&raw const SESSION) }
}

static SESSION_LEADER: AtomicU32 = AtomicU32::new(0);
static SESSION_FILTERS: AtomicU32 = AtomicU32::new(0);

pub(crate) fn host_uid() -> u32 {
    session().host_uid
}

pub(crate) fn host_gid() -> u32 {
    session().host_gid
}

pub(crate) fn account_uid() -> u32 {
    session().account_uid
}

pub(crate) fn account_gid() -> u32 {
    session().account_gid
}

pub(crate) fn session_leader() -> u32 {
    SESSION_LEADER.load(Ordering::Relaxed)
}

pub(crate) fn session_filters() -> u32 {
    SESSION_FILTERS.load(Ordering::Relaxed)
}

pub(crate) fn set_session(leader: u32, filters: u32) {
    SESSION_LEADER.store(leader, Ordering::Relaxed);
    SESSION_FILTERS.store(filters, Ordering::Relaxed);
}

fn parse_id(state: &mut &[u8]) -> u32 {
    let mut id = 0u32;
    while let Some((&digit, rest)) = state.split_first() {
        *state = rest;
        if digit == b',' {
            break;
        }
        id = id.wrapping_mul(10).wrapping_add((digit - b'0') as u32);
    }
    id
}

pub(crate) unsafe fn setup_identity(state: *const u8) -> [u64; 4] {
    // Startup argv contains the loader's comma-delimited decimal record.
    let mut state = unsafe { core::ffi::CStr::from_ptr(state.cast()) }.to_bytes();
    let user = Ids::on_exec(parse_id(&mut state), parse_id(&mut state));
    let group = Ids::on_exec(parse_id(&mut state), parse_id(&mut state));
    let flags = parse_id(&mut state);
    let account_uid = parse_id(&mut state);
    let account_gid = parse_id(&mut state);
    let filters = parse_id(&mut state);
    let leader = if filters != 0 {
        parse_id(&mut state)
    } else {
        0
    };
    set_session(leader, filters);

    // The serialized group list is part of argv; retain its parsed storage
    // for the same image lifetime without a maximum-sized mutable static.
    let count = state.iter().filter(|&&c| c == b',').count()
        + usize::from(!state.is_empty() && !state.ends_with(b","));
    let groups = if count == 0 {
        &[]
    } else {
        let storage = unsafe { libc::malloc(count * size_of::<u32>()) }.cast::<u32>();
        if storage.is_null() {
            unsafe { crate::fail(b"groups\0".as_ptr()) };
        }
        // Exactly count fields. Never free or modify the storage after the
        // read-only slice is published as part of the initial snapshot.
        for index in 0..count {
            unsafe { storage.add(index).write(parse_id(&mut state)) };
        }
        unsafe { core::slice::from_raw_parts(storage, count) }
    };
    let session = Session {
        host_uid: unsafe { libc::getuid() },
        host_gid: unsafe { libc::getgid() },
        account_uid,
        account_gid,
        initial: Identity {
            user,
            group,
            keep: flags & 1,
            no_new_privs: (flags >> 1) & 1,
            groups,
            signals: &crate::signals::GUEST,
        },
    };
    // Single-threaded initialization precedes every call to session().
    unsafe { SESSION = session };
    [
        user.real as u64,
        user.effective as u64,
        group.real as u64,
        group.effective as u64,
    ]
}

pub(crate) unsafe fn export_identity(mut p: *mut u8, who: &Identity) {
    let fields = [
        who.user.real,
        who.user.effective,
        who.group.real,
        who.group.effective,
        who.keep | (who.no_new_privs << 1),
        account_uid(),
        account_gid(),
        session_filters(),
    ];
    let leader = (fields[7] != 0).then(session_leader);
    // exec reserved eleven bytes per field. Terminate the last field
    // instead of appending an extra separator.
    for field in fields
        .into_iter()
        .chain(leader)
        .chain(who.groups.iter().copied())
    {
        p = unsafe { write_id(p, field) };
    }
    unsafe { p.sub(1).write(0) };
}

// A clone can still carry a snapshot in a register after the parent has
// switched identities. Intern immutable values for the whole address space.
struct Snapshot {
    previous: *mut Snapshot,
    value: Identity,
    // Supplementary groups follow in the same private mapping.
}

static SNAPSHOTS: AtomicPtr<Snapshot> = AtomicPtr::new(ptr::null_mut());

// One word per Linux TID. Aligned snapshot pointers have bit 0 clear. Only
// a suspended-parent spawn has an indirect slot: changing its credentials
// must not disconnect its signal state or the parent's buffer cleanup.
const SPAWN_TAG: usize = 1;
const TASK_SLOTS: usize = 1 << 22;
pub(crate) static TASK_IDS: [AtomicPtr<Identity>; TASK_SLOTS] =
    [const { AtomicPtr::new(ptr::null_mut()) }; TASK_SLOTS];

pub(crate) fn inherit(area: Option<&SpawnArea>) -> u64 {
    let snapshot = ptr::from_ref(current_identity()).cast_mut();
    if let Some(area) = area {
        area.identity.store(snapshot, Ordering::Relaxed);
        (ptr::from_ref(area) as usize | SPAWN_TAG) as u64
    } else {
        snapshot as u64
    }
}

fn spawn_area(task: *mut Identity) -> *mut SpawnArea {
    if task.addr() & SPAWN_TAG == 0 {
        ptr::null_mut()
    } else {
        task.map_addr(|addr| addr & !SPAWN_TAG).cast()
    }
}

fn task_slot() -> &'static AtomicPtr<Identity> {
    // Linux arm64 TIDs fit in 22 bits, including in the clone trampoline.
    &TASK_IDS[unsafe { sys!(libc::SYS_gettid) } as usize]
}

pub(crate) fn current_spawn() -> *mut SpawnArea {
    spawn_area(task_slot().load(Ordering::Acquire))
}

pub(crate) fn current_identity() -> &'static Identity {
    let initial = &session().initial;
    if SNAPSHOTS.load(Ordering::Acquire).is_null() {
        return initial;
    }
    // Only this task reads its spawn tag while the parent is suspended.
    // The borrowed area never escapes: it holds an image-lifetime pointer.
    unsafe {
        let task = task_slot().load(Ordering::Acquire);
        let snapshot = match spawn_area(task).as_ref() {
            Some(area) => area.identity.load(Ordering::Acquire),
            None => task,
        };
        snapshot.as_ref().unwrap_or(initial)
    }
}

unsafe fn copy_groups(src: *const u32, dst: *mut u32, count: usize) {
    if count != 0 {
        // The guest buffer need only be byte-aligned. One end is always
        // a mapped, initialized (or newly allocated) count-word array.
        unsafe { ptr::copy(src.cast::<u8>(), dst.cast::<u8>(), count * size_of::<u32>()) };
    }
}

fn intern(next: &Identity, input: GroupInput) -> Result<&'static Identity, i64> {
    let initial = &session().initial;
    if initial.matches(next, input) {
        return Ok(initial);
    }
    // Credential-only changes inherit an already immutable group slice.
    let retain = input.ptr == next.groups.as_ptr() && input.count == next.groups.len();
    let copied = if retain { 0 } else { input.count };
    let bytes = size_of::<Snapshot>() + copied * size_of::<u32>();
    let mut fresh = ptr::null_mut::<Snapshot>();
    let mut inspected = ptr::null_mut();
    loop {
        let head = SNAPSHOTS.load(Ordering::Acquire);
        let mut cursor = head;
        // Acquire pairs with publication; entries are immutable and never
        // unlinked. A failed CAS only requires scanning the newly added prefix.
        while cursor != inspected {
            let snapshot = unsafe { &*cursor };
            if snapshot.value.matches(next, input) {
                if !fresh.is_null() {
                    unsafe { sys!(libc::SYS_munmap, fresh, bytes) };
                }
                return Ok(&snapshot.value);
            }
            cursor = snapshot.previous;
        }
        inspected = head;
        if fresh.is_null() {
            let address = unsafe {
                sys!(
                    libc::SYS_mmap,
                    0,
                    bytes,
                    libc::PROT_READ | libc::PROT_WRITE,
                    libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
                    -1
                )
            };
            if address < 0 {
                return Err(address);
            }
            fresh = address as *mut Snapshot;
            let groups = if retain {
                next.groups
            } else {
                // The page-aligned allocation includes the group tail. It
                // is still private to this writer, even on a CAS retry.
                unsafe {
                    let groups = fresh.add(1).cast::<u32>();
                    copy_groups(input.ptr, groups, input.count);
                    core::slice::from_raw_parts(groups, input.count)
                }
            };
            unsafe {
                fresh.write(Snapshot {
                    previous: head,
                    value: Identity { groups, ..*next },
                });
            }
        } else {
            unsafe { (*fresh).previous = head };
        }
        if SNAPSHOTS
            .compare_exchange(head, fresh, Ordering::Release, Ordering::Relaxed)
            .is_ok()
        {
            return Ok(unsafe { &(*fresh).value });
        }
    }
}

pub(crate) fn with_signals(
    who: &'static Identity,
    signals: &'static GuestAction,
) -> Result<&'static Identity, i64> {
    if ptr::eq(who.signals, signals) {
        return Ok(who);
    }
    let next = Identity { signals, ..*who };
    let input = GroupInput {
        ptr: who.groups.as_ptr(),
        count: who.groups.len(),
    };
    intern(&next, input)
}

pub(crate) fn set_identity(next: &Identity) -> i64 {
    set_groups(
        next,
        GroupInput {
            ptr: next.groups.as_ptr(),
            count: next.groups.len(),
        },
    )
}

fn set_groups(next: &Identity, input: GroupInput) -> i64 {
    let chosen = match intern(next, input) {
        Ok(id) => id,
        Err(rc) => return rc,
    };
    let task = task_slot();
    // A tagged slot can only belong to this task's still-suspended parent.
    let slot = match unsafe { spawn_area(task.load(Ordering::Acquire)).as_ref() } {
        Some(area) => &area.identity,
        None => task,
    };
    slot.store(ptr::from_ref(chosen).cast_mut(), Ordering::Release);
    0
}

fn change_id(user: bool, nr: i64, mut real: u32, mut effective: u32, mut saved: u32) -> i64 {
    let mut next = *current_identity();
    let privileged = next.privileged();
    let ids = if user {
        &mut next.user
    } else {
        &mut next.group
    };
    match nr {
        libc::SYS_setfsuid | libc::SYS_setfsgid => {
            let old = ids.fs;
            if real != UNCHANGED && (privileged || ids.selectable(real)) {
                ids.fs = real;
                set_identity(&next);
            }
            return old as i64;
        }
        libc::SYS_setuid | libc::SYS_setgid => {
            if real == UNCHANGED {
                return -i64::from(libc::EINVAL);
            }
            effective = real;
            if !privileged {
                real = UNCHANGED;
            }
            saved = real;
        }
        libc::SYS_setreuid | libc::SYS_setregid => {
            if !privileged && real != UNCHANGED && real != ids.real && real != ids.effective {
                return -i64::from(libc::EPERM);
            }
            saved = if real != UNCHANGED || (effective != UNCHANGED && effective != ids.real) {
                if effective == UNCHANGED {
                    ids.effective
                } else {
                    effective
                }
            } else {
                UNCHANGED
            };
        }
        _ => {}
    }
    if !privileged && !(ids.selectable(real) && ids.selectable(effective) && ids.selectable(saved))
    {
        return -i64::from(libc::EPERM);
    }
    if real != UNCHANGED {
        ids.real = real;
    }
    if effective != UNCHANGED {
        ids.effective = effective;
    }
    if saved != UNCHANGED {
        ids.saved = saved;
    }
    ids.fs = ids.effective;
    if user
        && ids.real != 0
        && ids.effective != 0
        && ids.saved != 0
        && unsafe { sys!(libc::SYS_prctl, libc::PR_GET_KEEPCAPS) } == 0
    {
        next.keep = 0;
    }
    set_identity(&next)
}

pub(crate) unsafe fn credential(nr: i64, a: i64, b: i64, c: i64) -> i64 {
    match nr {
        libc::SYS_getuid => current_identity().user.real as i64,
        libc::SYS_geteuid => current_identity().user.effective as i64,
        libc::SYS_getgid => current_identity().group.real as i64,
        libc::SYS_getegid => current_identity().group.effective as i64,
        libc::SYS_getresuid | libc::SYS_getresgid => {
            let who = current_identity();
            let ids = if nr == libc::SYS_getresuid {
                who.user
            } else {
                who.group
            };
            if a == 0 || b == 0 || c == 0 {
                return -i64::from(libc::EFAULT);
            }
            // The three guest outputs can overlap and need not be aligned.
            unsafe {
                (a as *mut u32).write_unaligned(ids.real);
                (b as *mut u32).write_unaligned(ids.effective);
                (c as *mut u32).write_unaligned(ids.saved);
            }
            0
        }
        libc::SYS_getgroups => {
            let who = current_identity();
            if a == 0 {
                return who.groups.len() as i64;
            }
            if (a as i32) < who.groups.len() as i32 {
                return -i64::from(libc::EINVAL);
            }
            if !who.groups.is_empty() && b == 0 {
                return -i64::from(libc::EFAULT);
            }
            unsafe { copy_groups(who.groups.as_ptr(), b as *mut u32, who.groups.len()) };
            who.groups.len() as i64
        }
        libc::SYS_setgroups => {
            let who = current_identity();
            if !who.privileged() {
                return -i64::from(libc::EPERM);
            }
            if a as usize > NGROUPS_MAX {
                return -i64::from(libc::EINVAL);
            }
            if a != 0 && b == 0 {
                return -i64::from(libc::EFAULT);
            }
            set_groups(
                who,
                GroupInput {
                    ptr: b as *const u32,
                    count: a as usize,
                },
            )
        }
        libc::SYS_setuid | libc::SYS_setresuid | libc::SYS_setreuid | libc::SYS_setfsuid => {
            change_id(true, nr, a as u32, b as u32, c as u32)
        }
        libc::SYS_setgid | libc::SYS_setresgid | libc::SYS_setregid | libc::SYS_setfsgid => {
            change_id(false, nr, a as u32, b as u32, c as u32)
        }
        _ => -i64::from(libc::ENOSYS),
    }
}
