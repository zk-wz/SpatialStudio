//! Queue metadata and generations live in the session mapping. Only live
//! queues need a data file; a sliding window contains its packed records.
#![deny(unsafe_op_in_unsafe_fn)]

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
}

#[repr(C)]
struct QueueStatus {
    info: QueueInfo,
    reserved: [u64; 2],
}

const _: () = assert!(size_of::<QueueStatus>() == 120);

#[repr(C)]
struct Queue {
    info: QueueInfo,
    // Never expose the internal window offset in IPC_STAT's reserved words.
    head: usize,
    reserved: usize,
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

fn name(id: i32) -> [u8; 16] {
    let mut bytes = [0; 16];
    bytes[0] = b'q';
    // One prefix byte, at most ten decimal digits and the terminator.
    unsafe { *write_id(bytes.as_mut_ptr().add(1), id as u32).sub(1) = 0 };
    bytes
}

impl Queues {
    fn create(&mut self, dir: i64, key: i32, flags: i32) -> i64 {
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
            let fd = unsafe {
                sys!(
                    libc::SYS_openat,
                    dir,
                    file.as_ptr(),
                    libc::O_CREAT | libc::O_EXCL | libc::O_RDWR | libc::O_CLOEXEC,
                    0o600
                )
            };
            if fd < 0 {
                return fd;
            }
            unsafe { sys!(libc::SYS_close, fd) };
            self.used = self.used.max(index as u32 + 1);
            slot.info = QueueInfo {
                perm: Permissions::owner(key, flags),
                qbytes: QUEUE_BYTES,
                ctime: seconds_now(),
                ..QueueInfo::default()
            };
            slot.head = 0;
            slot.id = id;
            return id.into();
        }
        -i64::from(libc::ENOSPC)
    }
}

impl Queue {
    unsafe fn control(&mut self, dir: i64, op: i32, arg: *mut QueueStatus) -> i64 {
        let q = &mut self.info;
        if op == libc::IPC_STAT {
            if !q.perm.permits(4) {
                return -i64::from(libc::EACCES);
            }
            if arg.is_null() {
                return -i64::from(libc::EFAULT);
            }
            // The kernel IPC ABI permits unaligned guest status records.
            unsafe {
                arg.write_unaligned(QueueStatus {
                    info: *q,
                    reserved: [0; 2],
                });
            }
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
            let limit = unsafe { (&raw const (*arg).info.qbytes).read_unaligned() };
            if current_identity().user.effective != 0 && limit > QUEUE_BYTES {
                return -i64::from(libc::EPERM);
            }
            unsafe { q.perm.update(&raw const (*arg).info.perm, 0) };
            q.qbytes = limit;
            q.ctime = seconds_now();
            return 0;
        }
        let file = name(self.id);
        let rc = unsafe { sys!(libc::SYS_unlinkat, dir, file.as_ptr(), 0) };
        if rc == 0 {
            self.id = 0;
        }
        rc
    }

    fn received(&mut self, len: usize) {
        self.info.cbytes -= len;
        self.info.qnum -= 1;
        self.info.lrpid = unsafe { sys!(libc::SYS_getpid) } as i32;
        self.info.rtime = seconds_now();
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
    fn select(&self, data: &[u8]) -> Option<(usize, Header)> {
        let mut best: Option<(usize, Header)> = None;
        let mut index = 0;
        let mut pos = 0;
        while pos < data.len() {
            // Each record is a packed header and exactly length payload
            // bytes. The directory lock excludes changes to the window.
            let bytes = &data[pos..pos + HEADER];
            let record = unsafe { bytes.as_ptr().cast::<Header>().read_unaligned() };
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
                if record.kind == 1 {
                    return Some((pos, record));
                }
                best = Some((pos, record));
            }
            pos += HEADER + record.length as usize;
        }
        best
    }

    unsafe fn receive(&self, slot: &mut Queue, window: &mut [u8]) -> i64 {
        let data = &window[slot.head..];
        let used = data.len();
        let Some((pos, record)) = self.select(data) else {
            return -i64::from(libc::ENOMSG);
        };
        let len = record.length as usize;
        if len > self.size && self.flags & libc::MSG_NOERROR == 0 {
            return -i64::from(libc::E2BIG);
        }
        let copied = len.min(self.size);
        // Only the output belongs to the guest. Its type word can be
        // unaligned and the payload may be truncated by MSG_NOERROR.
        let payload = &data[pos + HEADER..pos + HEADER + copied];
        unsafe {
            self.message.cast::<i64>().write_unaligned(record.kind);
            ptr::copy_nonoverlapping(payload.as_ptr(), self.message.add(size_of::<i64>()), copied);
        }
        if self.flags & MSG_COPY == 0 {
            slot.received(len);
            let bytes = HEADER + len;
            let tail = used - pos - bytes;
            let start = slot.head;
            let end = start + pos + bytes;
            // Remove from the nearer end. FIFO consumes no following bytes
            // until the hole can pay for compacting the entire live window.
            if slot.info.qnum == 0 {
                slot.head = 0;
            } else if pos <= tail {
                if slot.head + bytes >= used - bytes {
                    window.copy_within(start..start + pos, 0);
                    window.copy_within(end.., pos);
                    slot.head = 0;
                } else {
                    window.copy_within(start..start + pos, start + bytes);
                    slot.head += bytes;
                }
            } else {
                window.copy_within(end.., start + pos);
            }
        }
        copied as i64
    }

    // Appends and sole-record FIFO receives have known offsets and sizes.
    // Use one vector I/O without a mapping. An explicit append offset
    // overwrites any stale suffix; publish metadata only on a full write.
    unsafe fn stream(&self, fd: i64, offset: usize, kind: i64, size: usize) -> i64 {
        let mut header = Header {
            kind,
            length: self.size as u32,
        };
        let parts = [
            libc::iovec {
                iov_base: (&raw mut header).cast(),
                iov_len: HEADER,
            },
            libc::iovec {
                iov_base: self.message.wrapping_add(size_of::<i64>()).cast(),
                iov_len: size,
            },
        ];
        let op = if self.send {
            libc::SYS_pwritev
        } else {
            libc::SYS_preadv
        };
        // Linux arm64 passes the full file offset in the first word. Both
        // iovecs remain live through the syscall, including empty messages.
        let rc = unsafe { sys!(op, fd, parts.as_ptr(), parts.len(), offset, 0) };
        if rc < 0 {
            return rc;
        }
        if rc as usize != HEADER + size {
            return -i64::from(libc::EIO);
        }
        if !self.send {
            unsafe { self.message.cast::<i64>().write_unaligned(header.kind) };
        }
        0
    }

    unsafe fn transfer(&self, dir: i64, slot: &mut Queue) -> i64 {
        let q = &mut slot.info;
        if !q.perm.permits(if self.send { 2 } else { 4 }) {
            return -i64::from(libc::EACCES);
        }
        if self.message.is_null() {
            return -i64::from(libc::EFAULT);
        }
        let kind = if self.send {
            if self.size > MESSAGE_BYTES {
                return -i64::from(libc::EINVAL);
            }
            let kind = unsafe { self.message.cast::<i64>().read_unaligned() };
            if kind <= 0 {
                return -i64::from(libc::EINVAL);
            }
            if q.qnum >= q.qbytes || q.cbytes + self.size > q.qbytes {
                return -i64::from(libc::EAGAIN);
            }
            kind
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
            0
        };
        let file = name(slot.id);
        let fd = unsafe {
            sys!(
                libc::SYS_openat,
                dir,
                file.as_ptr(),
                libc::O_RDWR | libc::O_CLOEXEC
            )
        };
        if fd < 0 {
            return fd;
        }
        let used = q.cbytes + q.qnum * HEADER;
        let length = slot.head + used;
        if self.send {
            let rc = unsafe { self.stream(fd, length, kind, self.size) };
            unsafe { sys!(libc::SYS_close, fd) };
            if rc == 0 {
                q.cbytes += self.size;
                q.qnum += 1;
                q.lspid = unsafe { sys!(libc::SYS_getpid) } as i32;
                q.stime = seconds_now();
            }
            return rc;
        }
        if q.qnum == 1 && self.selector == 0 {
            let len = q.cbytes;
            let copied = len.min(self.size);
            let rc = if copied != len && self.flags & libc::MSG_NOERROR == 0 {
                -i64::from(libc::E2BIG)
            } else {
                unsafe { self.stream(fd, slot.head, 0, copied) }
            };
            unsafe { sys!(libc::SYS_close, fd) };
            if rc < 0 {
                return rc;
            }
            if self.flags & MSG_COPY == 0 {
                slot.received(len);
                slot.head = 0;
            }
            return copied as i64;
        }
        let addr = unsafe {
            sys!(
                libc::SYS_mmap,
                0,
                length,
                libc::PROT_READ | libc::PROT_WRITE,
                libc::MAP_SHARED,
                fd
            )
        };
        unsafe { sys!(libc::SYS_close, fd) };
        if addr < 0 {
            return addr;
        }
        // The live window is fully initialized by stream. No reference
        // escapes the exclusive transaction or survives the unmap.
        let rc = unsafe {
            let window = core::slice::from_raw_parts_mut(addr as *mut u8, length);
            self.receive(slot, window)
        };
        unsafe { sys!(libc::SYS_munmap, addr, length) };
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
            let rc = unsafe { slot.control(dir, args[1] as i32, args[2] as *mut QueueStatus) };
            if rc >= 0 && args[1] != libc::IPC_STAT as u64 {
                slot.change.changed();
            }
            return rc;
        }
        let rc = unsafe { transfer.transfer(dir, slot) };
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
        let rc = unsafe { wait.sleep(ptr::null()) };
        if rc != 0 && rc != -i64::from(libc::EAGAIN) {
            return rc;
        }
    }
}
