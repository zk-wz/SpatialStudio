//! Linux credentials belong to a task, not the process. The guest owns TLS.

use core::mem::size_of;
use core::ptr;
use core::sync::atomic::{AtomicPtr, Ordering};

use crate::{signals::SpawnArea, write_id};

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
    pub(crate) count: u32,
    pub(crate) groups: *const u32,
}

impl Identity {
    fn privileged(&self) -> bool {
        self.user.effective == 0 || self.keep != 0
    }

    // Only published identities own aligned, immutable group storage. A pending
    // setgroups request can point into guest memory, even at an unaligned address.
    unsafe fn supplementary(&self) -> &[u32] {
        core::slice::from_raw_parts(self.groups, self.count as usize)
    }

    pub(crate) unsafe fn member_of(&self, primary: u32, group: u32) -> bool {
        primary == group || self.supplementary().contains(&group)
    }

    unsafe fn matches(&self, next: &Self) -> bool {
        self.user == next.user
            && self.group == next.group
            && self.keep == next.keep
            && self.no_new_privs == next.no_new_privs
            && self.count == next.count
            && (self.groups == next.groups
                || self
                    .supplementary()
                    .iter()
                    .enumerate()
                    .all(|(i, &gid)| gid == next.groups.add(i).read_unaligned()))
    }
}

// Written by the single-threaded loader only, before entering the guest.
static mut HOST_UID: u32 = 0;
static mut HOST_GID: u32 = 0;
static mut ACCOUNT_UID: u32 = 0;
static mut ACCOUNT_GID: u32 = 0;
static mut SESSION_LEADER: u32 = 0;
static mut SESSION_FILTERS: u32 = 0;
static mut INITIAL_GROUPS: [u32; NGROUPS_MAX] = [0; NGROUPS_MAX];
static mut INITIAL: Identity = Identity {
    user: Ids::on_exec(0, 0),
    group: Ids::on_exec(0, 0),
    keep: 0,
    no_new_privs: 0,
    count: 0,
    groups: (&raw const INITIAL_GROUPS).cast(),
};

pub(crate) fn host_uid() -> u32 {
    unsafe { HOST_UID }
}

pub(crate) fn host_gid() -> u32 {
    unsafe { HOST_GID }
}

pub(crate) fn account_uid() -> u32 {
    unsafe { ACCOUNT_UID }
}

pub(crate) fn account_gid() -> u32 {
    unsafe { ACCOUNT_GID }
}

pub(crate) fn session_leader() -> u32 {
    unsafe { SESSION_LEADER }
}

pub(crate) fn session_filters() -> u32 {
    unsafe { SESSION_FILTERS }
}

pub(crate) unsafe fn set_session(leader: u32, filters: u32) {
    SESSION_LEADER = leader;
    SESSION_FILTERS = filters;
}

unsafe fn parse_id(state: &mut *const u8) -> u32 {
    let mut p = *state;
    let mut id = 0u32;
    while (*p).is_ascii_digit() {
        id = id.wrapping_mul(10).wrapping_add((*p - b'0') as u32);
        p = p.add(1);
    }
    *state = if *p == b',' { p.add(1) } else { p };
    id
}

pub(crate) unsafe fn setup_identity(mut state: *const u8) -> [u64; 4] {
    HOST_UID = libc::getuid();
    HOST_GID = libc::getgid();
    let user = Ids::on_exec(parse_id(&mut state), parse_id(&mut state));
    let group = Ids::on_exec(parse_id(&mut state), parse_id(&mut state));
    let flags = parse_id(&mut state);
    ACCOUNT_UID = parse_id(&mut state);
    ACCOUNT_GID = parse_id(&mut state);
    let filters = parse_id(&mut state);
    let leader = if filters != 0 {
        parse_id(&mut state)
    } else {
        0
    };
    set_session(leader, filters);

    let groups = (&raw mut INITIAL_GROUPS).cast::<u32>();
    let mut count = 0;
    while *state != 0 {
        groups.add(count).write(parse_id(&mut state));
        count += 1;
    }
    INITIAL = Identity {
        user,
        group,
        keep: flags & 1,
        no_new_privs: (flags >> 1) & 1,
        count: count as u32,
        groups,
    };
    [
        user.real as u64,
        user.effective as u64,
        group.real as u64,
        group.effective as u64,
    ]
}

pub(crate) unsafe fn export_identity(mut p: *mut u8, who: &Identity) {
    p = write_id(p, who.user.real);
    p = write_id(p, who.user.effective);
    p = write_id(p, who.group.real);
    p = write_id(p, who.group.effective);
    p = write_id(p, who.keep | (who.no_new_privs << 1));
    p = write_id(p, account_uid());
    p = write_id(p, account_gid());
    p = write_id(p, session_filters());
    if session_filters() != 0 {
        p = write_id(p, session_leader());
    }
    for &gid in who.supplementary() {
        p = write_id(p, gid);
    }
    p.sub(1).write(0);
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

pub(crate) unsafe fn inherit(area: Option<&SpawnArea>) -> u64 {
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

unsafe fn task_slot() -> &'static AtomicPtr<Identity> {
    // Linux arm64 TIDs fit in 22 bits, including in the clone trampoline.
    TASK_IDS.get_unchecked(sys!(libc::SYS_gettid) as usize)
}

pub(crate) unsafe fn current_spawn() -> *mut SpawnArea {
    spawn_area(task_slot().load(Ordering::Acquire))
}

pub(crate) unsafe fn current_identity() -> &'static Identity {
    let initial = &*(&raw const INITIAL);
    if SNAPSHOTS.load(Ordering::Acquire).is_null() {
        return initial;
    }
    let task = task_slot().load(Ordering::Acquire);
    let snapshot = match spawn_area(task).as_ref() {
        Some(area) => area.identity.load(Ordering::Acquire),
        None => task,
    };
    snapshot.as_ref().unwrap_or(initial)
}

unsafe fn copy_groups(src: *const u32, dst: *mut u32, count: u32) {
    if count != 0 {
        ptr::copy(
            src.cast::<u8>(),
            dst.cast::<u8>(),
            count as usize * size_of::<u32>(),
        );
    }
}

unsafe fn intern(next: &Identity) -> Result<&'static Identity, i64> {
    let initial = &*(&raw const INITIAL);
    if initial.matches(next) {
        return Ok(initial);
    }
    let bytes = size_of::<Snapshot>() + next.count as usize * size_of::<u32>();
    let mut fresh = ptr::null_mut::<Snapshot>();
    loop {
        let head = SNAPSHOTS.load(Ordering::Acquire);
        let mut cursor = head;
        while let Some(snapshot) = cursor.as_ref() {
            if snapshot.value.matches(next) {
                if !fresh.is_null() {
                    sys!(libc::SYS_munmap, fresh, bytes);
                }
                return Ok(&snapshot.value);
            }
            cursor = snapshot.previous;
        }
        if fresh.is_null() {
            let address = sys!(
                libc::SYS_mmap,
                0,
                bytes,
                libc::PROT_READ | libc::PROT_WRITE,
                libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
                -1
            );
            if address < 0 {
                return Err(address);
            }
            fresh = address as *mut Snapshot;
            let groups = fresh.add(1).cast::<u32>();
            copy_groups(next.groups, groups, next.count);
            fresh.write(Snapshot {
                previous: head,
                value: Identity { groups, ..*next },
            });
        } else {
            (*fresh).previous = head;
        }
        if SNAPSHOTS
            .compare_exchange(head, fresh, Ordering::Release, Ordering::Relaxed)
            .is_ok()
        {
            return Ok(&(*fresh).value);
        }
    }
}

pub(crate) unsafe fn set_identity(next: &Identity) -> i64 {
    let chosen = match intern(next) {
        Ok(id) => id,
        Err(rc) => return rc,
    };
    let task = task_slot();
    let slot = match spawn_area(task.load(Ordering::Acquire)).as_ref() {
        Some(area) => &area.identity,
        None => task,
    };
    slot.store(ptr::from_ref(chosen).cast_mut(), Ordering::Release);
    0
}

unsafe fn change_id(user: bool, nr: i64, mut real: u32, mut effective: u32, mut saved: u32) -> i64 {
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
        && sys!(libc::SYS_prctl, libc::PR_GET_KEEPCAPS) == 0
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
            (a as *mut u32).write_unaligned(ids.real);
            (b as *mut u32).write_unaligned(ids.effective);
            (c as *mut u32).write_unaligned(ids.saved);
            0
        }
        libc::SYS_getgroups => {
            let who = current_identity();
            if a == 0 {
                return who.count as i64;
            }
            if (a as i32) < who.count as i32 {
                return -i64::from(libc::EINVAL);
            }
            if who.count != 0 && b == 0 {
                return -i64::from(libc::EFAULT);
            }
            copy_groups(who.groups, b as *mut u32, who.count);
            who.count as i64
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
            set_identity(&Identity {
                groups: b as *const u32,
                count: a as u32,
                ..*who
            })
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
