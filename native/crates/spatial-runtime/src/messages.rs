//! Queue metadata and generations live in the session mapping. Only live
//! queues need a data file; its used prefix is a stream of packed records.

use crate::identity::current_identity;
use crate::ipc::{next_id, seconds_now, Generation, Lock, Permissions};
use crate::write_id;
use core::{mem::size_of, ptr};

const QUEUES: usize = 32_000;
const MESSAGE_BYTES: usize = 8192;
const QUEUE_BYTES: usize = 16_384;
const MSG_COPY: i32 = 0o40000;

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct QueueInfo {
    perm: Permissions,
    stime: i64,
    rtime: i64,
    ctime: i64,
    cbytes: usize,
    qnum: usize,
    qbytes: usize,
    lspid: i32,
    lrpid: i32,
    reserved: [u64; 2],
}

const _: () = assert!(size_of::<QueueInfo>() == 120);

#[repr(C)]
struct Queue {
    info: QueueInfo,
    id: i32,
    change: Generation,
}

#[repr(C)]
pub(crate) struct Queues {
    next: u32,
    used: u32,
    slots: [Queue; QUEUES],
}

#[repr(C, packed)]
#[derive(Clone, Copy)]
struct Header {
    kind: i64,
    length: u32,
}

const HEADER: usize = size_of::<Header>();

unsafe fn name(id: i32) -> [u8; 16] {
    let mut bytes = [0; 16];
    bytes[0] = b'q';
    *write_id(bytes.as_mut_ptr().add(1), id as u32).sub(1) = 0;
    bytes
}

impl Queues {
    unsafe fn create(&mut self, dir: i64, key: i32, flags: i32) -> i64 {
        if key != libc::IPC_PRIVATE {
            for slot in &self.slots[..self.used as usize] {
                if slot.id != 0 && slot.info.perm.key == key {
                    return slot.info.perm.existing(slot.id, flags, false);
                }
            }
            if flags & libc::IPC_CREAT == 0 {
                return -i64::from(libc::ENOENT);
            }
        }
        for _ in 0..QUEUES {
            let id = next_id(&mut self.next);
            let index = (id as usize - 1) % QUEUES;
            let slot = &mut self.slots[index];
            if slot.id != 0 {
                continue;
            }
            let file = name(id);
            let fd = sys!(
                libc::SYS_openat,
                dir,
                file.as_ptr(),
                libc::O_CREAT | libc::O_EXCL | libc::O_RDWR | libc::O_CLOEXEC,
                0o600
            );
            if fd < 0 {
                return fd;
            }
            sys!(libc::SYS_close, fd);
            self.used = self.used.max(index as u32 + 1);
            slot.info = QueueInfo {
                perm: Permissions::owner(key, flags),
                qbytes: QUEUE_BYTES,
                ctime: seconds_now(),
                ..QueueInfo::default()
            };
            slot.id = id;
            return id.into();
        }
        -i64::from(libc::ENOSPC)
    }
}

impl Queue {
    unsafe fn control(&mut self, dir: i64, op: i32, arg: *mut QueueInfo) -> i64 {
        let q = &mut self.info;
        if op == libc::IPC_STAT {
            if !q.perm.permits(4) {
                return -i64::from(libc::EACCES);
            }
            if arg.is_null() {
                return -i64::from(libc::EFAULT);
            }
            arg.write_unaligned(*q);
            return 0;
        }
        if op != libc::IPC_RMID && op != libc::IPC_SET {
            return -i64::from(libc::EINVAL);
        }
        if !q.perm.can_control() {
            return -i64::from(libc::EPERM);
        }
        if op == libc::IPC_SET {
            if arg.is_null() {
                return -i64::from(libc::EFAULT);
            }
            let limit = (&raw const (*arg).qbytes).read_unaligned();
            if current_identity().user.effective != 0 && limit > QUEUE_BYTES {
                return -i64::from(libc::EPERM);
            }
            q.perm.update(&raw const (*arg).perm, 0);
            q.qbytes = limit;
            q.ctime = seconds_now();
            return 0;
        }
        let file = name(self.id);
        let rc = sys!(libc::SYS_unlinkat, dir, file.as_ptr(), 0);
        if rc == 0 {
            self.id = 0;
        }
        rc
    }
}

struct Transfer {
    send: bool,
    message: *mut u8,
    size: usize,
    selector: i64,
    flags: i32,
}

impl Transfer {
    // Negative selectors choose the oldest record of the lowest eligible
    // type. MSG_COPY instead indexes the record stream, starting at zero.
    unsafe fn select(&self, data: *const u8, used: usize) -> Option<(usize, Header)> {
        let mut best: Option<(usize, Header)> = None;
        let mut index = 0;
        let mut pos = 0;
        while pos < used {
            let record = data.add(pos).cast::<Header>().read_unaligned();
            if self.flags & MSG_COPY != 0 {
                if index == self.selector {
                    return Some((pos, record));
                }
                index += 1;
            } else if self.selector == 0
                || (self.selector > 0
                    && ((self.selector == record.kind) != (self.flags & libc::MSG_EXCEPT != 0)))
            {
                return Some((pos, record));
            } else if self.selector < 0
                && record.kind as u64 <= self.selector.unsigned_abs()
                && best.is_none_or(|(_, old)| record.kind < old.kind)
            {
                best = Some((pos, record));
            }
            pos += HEADER + record.length as usize;
        }
        best
    }

    unsafe fn receive(&self, q: &mut QueueInfo, data: *mut u8, used: usize) -> i64 {
        let Some((pos, record)) = self.select(data, used) else {
            return -i64::from(libc::ENOMSG);
        };
        let len = record.length as usize;
        if len > self.size && self.flags & libc::MSG_NOERROR == 0 {
            return -i64::from(libc::E2BIG);
        }
        let copied = len.min(self.size);
        self.message.cast::<i64>().write_unaligned(record.kind);
        ptr::copy(
            data.add(pos + HEADER),
            self.message.add(size_of::<i64>()),
            copied,
        );
        if self.flags & MSG_COPY == 0 {
            q.cbytes -= len;
            q.qnum -= 1;
            q.lrpid = sys!(libc::SYS_getpid) as i32;
            q.rtime = seconds_now();
            let next = pos + HEADER + len;
            ptr::copy(data.add(next), data.add(pos), used - next);
        }
        copied as i64
    }

    unsafe fn transfer(&self, dir: i64, slot: &mut Queue) -> i64 {
        let q = &mut slot.info;
        if !q.perm.permits(if self.send { 2 } else { 4 }) {
            return -i64::from(libc::EACCES);
        }
        if self.message.is_null() {
            return -i64::from(libc::EFAULT);
        }
        if self.send {
            if self.size > MESSAGE_BYTES || self.message.cast::<i64>().read_unaligned() <= 0 {
                return -i64::from(libc::EINVAL);
            }
            if q.qnum >= q.qbytes || q.cbytes + self.size > q.qbytes {
                return -i64::from(libc::EAGAIN);
            }
        } else {
            if (self.size as i64) < 0
                || (self.flags & MSG_COPY != 0
                    && (self.flags & libc::IPC_NOWAIT == 0 || self.flags & libc::MSG_EXCEPT != 0))
            {
                return -i64::from(libc::EINVAL);
            }
            if q.qnum == 0 {
                return -i64::from(libc::ENOMSG);
            }
        }
        let file = name(slot.id);
        let fd = sys!(
            libc::SYS_openat,
            dir,
            file.as_ptr(),
            libc::O_RDWR | libc::O_CLOEXEC
        );
        if fd < 0 {
            return fd;
        }
        let used = q.cbytes + q.qnum * HEADER;
        let length = used + if self.send { HEADER + self.size } else { 0 };
        if self.send {
            let rc = sys!(libc::SYS_ftruncate, fd, length);
            if rc != 0 {
                sys!(libc::SYS_close, fd);
                return rc;
            }
        }
        let addr = sys!(
            libc::SYS_mmap,
            0,
            length,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_SHARED,
            fd
        );
        sys!(libc::SYS_close, fd);
        if addr < 0 {
            return addr;
        }
        let data = addr as *mut u8;
        let rc = if self.send {
            let header = Header {
                kind: self.message.cast::<i64>().read_unaligned(),
                length: self.size as u32,
            };
            data.add(used).cast::<Header>().write_unaligned(header);
            ptr::copy(
                self.message.add(size_of::<i64>()),
                data.add(used + HEADER),
                self.size,
            );
            q.cbytes += self.size;
            q.qnum += 1;
            q.lspid = sys!(libc::SYS_getpid) as i32;
            q.stime = seconds_now();
            0
        } else {
            self.receive(q, data, used)
        };
        sys!(libc::SYS_munmap, addr, length);
        rc
    }
}

#[inline(never)]
pub(crate) unsafe fn call(nr: i64, args: &[u64; 31]) -> i64 {
    let id = args[0] as i32;
    let send = nr == libc::SYS_msgsnd;
    let transfer = Transfer {
        send,
        message: args[1] as *mut u8,
        size: args[2] as usize,
        selector: args[3] as i64,
        flags: args[if send { 3 } else { 4 }] as i32,
    };
    let mut waited = false;
    loop {
        let mut lock = match Lock::acquire() {
            Ok(lock) => lock,
            Err(rc) => return rc,
        };
        let dir = lock.dir();
        let queues = &mut lock.tables().queues;
        if nr == libc::SYS_msgget {
            return queues.create(dir, id, args[1] as i32);
        }
        let slot = &mut queues.slots[(id as u32).wrapping_sub(1) as usize % QUEUES];
        if id <= 0 || slot.id != id {
            return -i64::from(if waited { libc::EIDRM } else { libc::EINVAL });
        }
        if nr == libc::SYS_msgctl {
            let rc = slot.control(dir, args[1] as i32, args[2] as *mut QueueInfo);
            if rc >= 0 && args[1] != libc::IPC_STAT as u64 {
                slot.change.changed();
            }
            return rc;
        }
        let rc = transfer.transfer(dir, slot);
        if rc >= 0 {
            if send || transfer.flags & MSG_COPY == 0 {
                slot.change.changed();
            }
            return rc;
        }
        let blocked = if send { libc::EAGAIN } else { libc::ENOMSG };
        if transfer.flags & libc::IPC_NOWAIT != 0 || rc != -i64::from(blocked) {
            return rc;
        }
        let wait = slot.change.observe();
        drop(lock);
        waited = true;
        let rc = wait.sleep(ptr::null());
        if rc != 0 && rc != -i64::from(libc::EAGAIN) {
            return rc;
        }
    }
}
