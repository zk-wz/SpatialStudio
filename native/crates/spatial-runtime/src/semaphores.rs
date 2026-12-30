//! Session semaphore sets. The directory lock covers evaluation, commit and
//! waiter accounting, never the sleep. SEM_UNDO belongs to a PID, not a task.

use crate::ipc::{next_id, seconds_now, Generation, Lock, Permissions, Wait};
use crate::write_id;
use core::mem::{size_of, MaybeUninit};
use core::{ptr, slice};

const SETS: usize = 512;
const CELLS: usize = 512;
const OPS: usize = 512;
const MAX_VALUE: i32 = 32767;
const ADJUSTMENTS: usize = 32768;

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct SetInfo {
    perm: Permissions,
    otime: i64,
    ctime: i64,
    nsems: usize,
    reserved: [u64; 2],
}

#[repr(C)]
struct Operation {
    number: u16,
    delta: i16,
    flags: i16,
}

const _: () = assert!(size_of::<SetInfo>() == 88 && size_of::<Operation>() == 6);

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct Cell {
    value: i32,
    pid: i32,
    decreasing: i32,
    zero: i32,
}

#[repr(C)]
struct Set {
    info: SetInfo,
    id: i32,
    change: Generation,
    cells: [Cell; CELLS],
}

#[repr(C)]
#[derive(Clone, Copy)]
struct Adjustment {
    id: i32,
    pid: i32,
    number: i32,
    value: i32,
}

#[repr(C)]
pub(crate) struct Sets {
    next: u32,
    used: u32,
    entries: u32,
    slots: [Set; SETS],
    undo: [Adjustment; ADJUSTMENTS],
}

impl Sets {
    unsafe fn create(&mut self, key: i32, count: i32, flags: i32) -> i64 {
        if count < 0 || count as usize > CELLS {
            return -i64::from(libc::EINVAL);
        }
        let nsems = count as usize;
        if key != libc::IPC_PRIVATE {
            for set in &self.slots[..self.used as usize] {
                if set.id != 0 && set.info.perm.key == key {
                    return set
                        .info
                        .perm
                        .existing(set.id, flags, nsems > set.info.nsems);
                }
            }
            if flags & libc::IPC_CREAT == 0 {
                return -i64::from(libc::ENOENT);
            }
        }
        if nsems == 0 {
            return -i64::from(libc::EINVAL);
        }
        for _ in 0..SETS {
            let id = next_id(&mut self.next);
            let index = (id as usize - 1) % SETS;
            let set = &mut self.slots[index];
            if set.id != 0 {
                continue;
            }
            self.used = self.used.max(index as u32 + 1);
            set.info = SetInfo {
                perm: Permissions::owner(key, flags),
                ctime: seconds_now(),
                nsems,
                ..SetInfo::default()
            };
            set.cells[..nsems].fill(Cell::default());
            set.id = id;
            return id.into();
        }
        -i64::from(libc::ENOSPC)
    }
}

// A zombie has exited even when the parent hasn't waited yet. The process
// name can itself contain ')' so locate the state field from the right.
unsafe fn owner_exited(pid: i32) -> bool {
    let mut path = [0u8; 40];
    path[..6].copy_from_slice(b"/proc/");
    let end = write_id(path.as_mut_ptr().add(6), pid as u32).sub(1);
    ptr::copy_nonoverlapping(b"/stat\0".as_ptr(), end, 6);
    let fd = sys!(
        libc::SYS_openat,
        libc::AT_FDCWD,
        path.as_ptr(),
        libc::O_RDONLY | libc::O_CLOEXEC
    );
    if fd < 0 {
        return fd == -i64::from(libc::ENOENT);
    }
    let mut stat = [0u8; 128];
    let n = sys!(libc::SYS_read, fd, stat.as_mut_ptr(), stat.len());
    sys!(libc::SYS_close, fd);
    for i in (0..n - 2).rev() {
        if stat[i as usize] == b')' {
            return matches!(stat[i as usize + 2], b'Z' | b'X');
        }
    }
    false
}

struct Undo<'a> {
    entries: &'a mut u32,
    rows: &'a mut [Adjustment; ADJUSTMENTS],
}

impl Undo<'_> {
    fn len(&self) -> usize {
        *self.entries as usize
    }

    fn find(&self, id: i32, pid: i32, number: usize) -> Option<usize> {
        self.rows[..self.len()]
            .iter()
            .position(|e| e.id == id && e.pid == pid && e.number == number as i32)
    }

    fn remove(&mut self, index: usize) {
        *self.entries -= 1;
        self.rows[index] = self.rows[self.len()];
    }

    fn clear(&mut self, id: i32, number: Option<usize>) {
        let mut i = 0;
        while i < self.len() {
            let e = &self.rows[i];
            if e.id == id && number.is_none_or(|n| n == e.number as usize) {
                self.remove(i);
            } else {
                i += 1;
            }
        }
    }

    fn store(&mut self, id: i32, pid: i32, number: usize, value: i32) {
        let existing = self.find(id, pid, number);
        if value == 0 {
            if let Some(index) = existing {
                self.remove(index);
            }
            return;
        }
        let index = existing.unwrap_or_else(|| {
            let new = self.len();
            *self.entries += 1;
            new
        });
        self.rows[index] = Adjustment {
            id,
            pid,
            number: number as i32,
            value,
        };
    }

    // Only inspect owners with an adjustment in this set. Live entries
    // require polling because process exit doesn't wake the shared futex.
    unsafe fn reap(&mut self, set: &mut Set, pid: i32) -> bool {
        let mut remaining = false;
        let mut changed = false;
        // A batch can adjust several cells for the same owner. Observe it
        // once per run, never across a sleep or another lock acquisition.
        let mut owner = pid;
        let mut exited = false;
        let mut i = 0;
        while i < self.len() {
            let e = self.rows[i];
            if e.id != set.id {
                i += 1;
                continue;
            }
            if owner != e.pid {
                owner = e.pid;
                exited = owner != pid && owner_exited(owner);
            }
            if !exited {
                remaining = true;
                i += 1;
            } else {
                let cell = &mut set.cells[e.number as usize];
                cell.value = (cell.value + e.value).clamp(0, MAX_VALUE);
                cell.pid = e.pid;
                self.remove(i);
                changed = true;
            }
        }
        if changed {
            set.info.otime = seconds_now();
            set.change.changed();
        }
        remaining
    }
}

enum Waiting {
    Decrease(usize),
    Zero(usize),
}

impl Waiting {
    fn counter<'a>(&self, set: &'a mut Set) -> &'a mut i32 {
        match *self {
            Self::Decrease(i) => &mut set.cells[i].decreasing,
            Self::Zero(i) => &mut set.cells[i].zero,
        }
    }
}

impl Set {
    unsafe fn control(
        &mut self,
        undo: &mut Undo<'_>,
        number: usize,
        cmd: i32,
        arg: u64,
        pid: i32,
    ) -> i64 {
        let count = self.info.nsems;
        let perm = &mut self.info.perm;
        if matches!(cmd, libc::IPC_RMID | libc::IPC_SET) {
            if !perm.can_control() {
                return -i64::from(libc::EPERM);
            }
        } else {
            let mode = if matches!(cmd, libc::SETVAL | libc::SETALL) {
                2
            } else {
                4
            };
            if !perm.permits(mode) {
                return -i64::from(libc::EACCES);
            }
        }
        if matches!(
            cmd,
            libc::IPC_STAT | libc::IPC_SET | libc::GETALL | libc::SETALL
        ) {
            if arg == 0 {
                return -i64::from(libc::EFAULT);
            }
        } else if cmd != libc::IPC_RMID && number >= count {
            return -i64::from(libc::EINVAL);
        }
        let info = arg as *mut SetInfo;
        let array = arg as *mut u16;
        match cmd {
            libc::IPC_STAT => {
                info.write_unaligned(self.info);
                return 0;
            }
            libc::GETPID => return self.cells[number].pid.into(),
            libc::GETVAL => return self.cells[number].value.into(),
            libc::GETNCNT => return self.cells[number].decreasing.into(),
            libc::GETZCNT => return self.cells[number].zero.into(),
            libc::GETALL => {
                for (i, cell) in self.cells[..count].iter().enumerate() {
                    array.add(i).write_unaligned(cell.value as u16);
                }
                return 0;
            }
            libc::IPC_SET => perm.update(&raw const (*info).perm, 0),
            libc::SETVAL => {
                if arg as u32 > MAX_VALUE as u32 {
                    return -i64::from(libc::ERANGE);
                }
                undo.clear(self.id, Some(number));
                self.cells[number].value = arg as i32;
                self.cells[number].pid = pid;
            }
            libc::SETALL => {
                let mut values = [0u16; CELLS];
                for (i, value) in values[..count].iter_mut().enumerate() {
                    *value = array.add(i).read_unaligned();
                    if *value > MAX_VALUE as u16 {
                        return -i64::from(libc::ERANGE);
                    }
                }
                undo.clear(self.id, None);
                for (cell, value) in self.cells[..count].iter_mut().zip(&values) {
                    cell.value = i32::from(*value);
                    cell.pid = pid;
                }
            }
            libc::IPC_RMID => {
                undo.clear(self.id, None);
                self.id = 0;
            }
            _ => return -i64::from(libc::EINVAL),
        }
        self.info.ctime = seconds_now();
        self.change.changed();
        0
    }

    // Evaluate in caller order, including repeated indices. Neither values
    // nor SEM_UNDO rows are committed until the entire batch can succeed.
    #[inline(never)]
    unsafe fn apply(
        &mut self,
        undo: &mut Undo<'_>,
        ops: &[Operation],
        pid: i32,
    ) -> Result<Option<Waiting>, i64> {
        let mut mode = 4;
        for op in ops {
            if op.number as usize >= self.info.nsems {
                return Err(-i64::from(libc::EFBIG));
            }
            if op.delta != 0 {
                mode = 2;
            }
        }
        if !self.info.perm.permits(mode) {
            return Err(-i64::from(libc::EACCES));
        }
        let mut delta = [0; CELLS];
        let mut adjustment = [0; CELLS];
        let mut adjusted = [false; CELLS];
        for op in ops {
            let j = op.number as usize;
            let amount = i32::from(op.delta);
            let value = self.cells[j].value + delta[j] + amount;
            if value > MAX_VALUE {
                return Err(-i64::from(libc::ERANGE));
            }
            if value < 0 || (amount == 0 && value != 0) {
                if i32::from(op.flags) & libc::IPC_NOWAIT != 0 {
                    return Err(-i64::from(libc::EAGAIN));
                }
                return Ok(Some(if amount == 0 {
                    Waiting::Zero(j)
                } else {
                    Waiting::Decrease(j)
                }));
            }
            delta[j] += amount;
            if i32::from(op.flags) & libc::SEM_UNDO != 0 {
                adjustment[j] -= amount;
                adjusted[j] = true;
            }
        }
        let mut needed = 0;
        for j in 0..self.info.nsems {
            if !adjusted[j] {
                continue;
            }
            if let Some(index) = undo.find(self.id, pid, j) {
                adjustment[j] += undo.rows[index].value;
            } else if adjustment[j] != 0 {
                needed += 1;
            }
            if !(-MAX_VALUE..=MAX_VALUE).contains(&adjustment[j]) {
                return Err(-i64::from(libc::ERANGE));
            }
        }
        if undo.len() + needed > ADJUSTMENTS {
            return Err(-i64::from(libc::ENOMEM));
        }
        for op in ops {
            let j = op.number as usize;
            self.cells[j].value += delta[j];
            delta[j] = 0;
            self.cells[j].pid = pid;
            if adjusted[j] {
                adjusted[j] = false;
                undo.store(self.id, pid, j, adjustment[j]);
            }
        }
        self.info.otime = seconds_now();
        self.change.changed();
        Ok(None)
    }
}

unsafe fn monotonic() -> libc::timespec {
    let mut now = libc::timespec {
        tv_sec: 0,
        tv_nsec: 0,
    };
    sys!(libc::SYS_clock_gettime, libc::CLOCK_MONOTONIC, &raw mut now);
    now
}

struct Timeout {
    start: libc::timespec,
    limit: libc::timespec,
}

unsafe fn sleep(wait: Wait, timeout: Option<&Timeout>, poll: bool) -> i64 {
    const POLL_NS: i64 = 50_000_000;
    let mut left = libc::timespec {
        tv_sec: 0,
        tv_nsec: POLL_NS,
    };
    if let Some(t) = timeout {
        let now = monotonic();
        left.tv_sec = t.limit.tv_sec.wrapping_sub(now.tv_sec - t.start.tv_sec);
        left.tv_nsec = t.limit.tv_nsec - (now.tv_nsec - t.start.tv_nsec);
        if left.tv_nsec < 0 {
            left.tv_sec = left.tv_sec.wrapping_sub(1);
            left.tv_nsec += 1_000_000_000;
        } else if left.tv_nsec >= 1_000_000_000 {
            left.tv_sec = left.tv_sec.wrapping_add(1);
            left.tv_nsec -= 1_000_000_000;
        }
        if left.tv_sec < 0 {
            return -i64::from(libc::EAGAIN);
        }
        if poll && (left.tv_sec != 0 || left.tv_nsec > POLL_NS) {
            left.tv_sec = 0;
            left.tv_nsec = POLL_NS;
        }
    }
    let rc = wait.sleep(if timeout.is_some() || poll {
        &raw const left
    } else {
        ptr::null()
    });
    if rc == -i64::from(libc::EAGAIN) || rc == -i64::from(libc::ETIMEDOUT) {
        0
    } else {
        rc
    }
}

#[inline(never)]
pub(crate) unsafe fn call(nr: i64, args: &[u64; 31]) -> i64 {
    let id = args[0] as i32;
    let pid = sys!(libc::SYS_getpid) as i32;
    let mut snapshot = MaybeUninit::<[Operation; OPS]>::uninit();
    let mut ops: &[Operation] = &[];
    let mut timeout = None;
    if nr == libc::SYS_semop || nr == libc::SYS_semtimedop {
        let n = args[2] as u32 as usize;
        if n == 0 {
            return -i64::from(libc::EINVAL);
        }
        if n > OPS {
            return -i64::from(libc::E2BIG);
        }
        if args[1] == 0 {
            return -i64::from(libc::EFAULT);
        }
        // The same operations must be replayed on every wakeup. Copy only
        // the supplied prefix; the guest buffer needn't be aligned.
        let out = snapshot.as_mut_ptr().cast::<Operation>();
        ptr::copy_nonoverlapping(args[1] as *const u8, out.cast(), n * size_of::<Operation>());
        ops = slice::from_raw_parts(out, n);
        if nr == libc::SYS_semtimedop && args[3] != 0 {
            let limit = (args[3] as *const libc::timespec).read_unaligned();
            if limit.tv_sec < 0 || limit.tv_nsec as u64 >= 1_000_000_000 {
                return -i64::from(libc::EINVAL);
            }
            timeout = Some(Timeout {
                start: monotonic(),
                limit,
            });
        }
    }
    let index = (id as u32).wrapping_sub(1) as usize % SETS;
    let mut waiting: Option<Waiting> = None;
    let mut wake = 0;
    loop {
        let mut lock = match Lock::acquire() {
            Ok(lock) => lock,
            Err(rc) => return rc,
        };
        let table = &mut lock.tables().sets;
        if nr == libc::SYS_semget {
            return table.create(id, args[1] as i32, args[2] as i32);
        }
        let set = &mut table.slots[index];
        if id <= 0 || set.id != id {
            return -i64::from(if waiting.is_some() {
                libc::EIDRM
            } else {
                libc::EINVAL
            });
        }
        if let Some(previous) = waiting.take() {
            *previous.counter(set) -= 1;
        }
        if wake != 0 {
            return wake;
        }
        let mut undo = Undo {
            entries: &mut table.entries,
            rows: &mut table.undo,
        };
        let poll = undo.reap(set, pid);
        if nr == libc::SYS_semctl {
            return set.control(
                &mut undo,
                args[1] as u32 as usize,
                args[2] as i32,
                args[3],
                pid,
            );
        }
        match set.apply(&mut undo, ops, pid) {
            Err(rc) => return rc,
            Ok(None) => return 0,
            Ok(Some(reason)) => {
                *reason.counter(set) += 1;
                waiting = Some(reason);
            }
        }
        let wait = set.change.observe();
        drop(lock);
        // Reacquire even on EINTR or expiry: remove our waiter count only
        // if this is still the same set, never from a reused slot.
        wake = sleep(wait, timeout.as_ref(), poll);
    }
}
