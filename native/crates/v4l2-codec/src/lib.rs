//! Explicit single-owner diagnostic adapter. Only the target UAPI translation
//! and the opt-in libc interposer are compiled in C (native/v4l2-codec).
#![cfg(target_os = "linux")]
#![deny(unsafe_op_in_unsafe_fn)]

mod device;
mod h264;
mod posix;
mod protocol;
mod queue;
mod storage;

use device::Device;
use libc::{c_char, c_int, c_void, EAGAIN, EINVAL, ENOMEM, EPIPE};
use protocol::Endpoint;
use queue::{Drain, Event, Owner, Packet};
use std::ffi::CStr;
use std::ptr;
use storage::Dma;

type Result<T, E = c_int> = std::result::Result<T, E>;
const PACKET_MAX: usize = 4 * 1024 * 1024;
const CAP_BASE: usize = queue::INPUT_SLOTS * PACKET_MAX;

#[repr(C)]
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
struct Dimensions {
    width: u32,
    height: u32,
}

impl Dimensions {
    const UNKNOWN: Self = Self {
        width: 0,
        height: 0,
    };

    fn visible(width: u64, height: u64) -> Result<Self> {
        if !(64..=4096).contains(&width)
            || !(64..=2160).contains(&height)
            || (width | height) & 1 != 0
        {
            return Err(EINVAL);
        }
        Ok(Self {
            width: width as u32,
            height: height as u32,
        })
    }

    fn bytes(self) -> usize {
        self.width as usize * self.height as usize * 3 / 2
    }
}

type Callback = extern "C" fn(*mut c_void);

#[derive(Clone, Copy, Default)]
struct Hooks {
    unlock: Option<Callback>,
    lock: Option<Callback>,
    context: *mut c_void,
}

impl Hooks {
    fn unlocked<T>(self, work: impl FnOnce() -> Result<T>) -> Result<T> {
        if let Some(unlock) = self.unlock {
            unlock(self.context);
        }
        let result = work();
        if let Some(lock) = self.lock {
            lock(self.context);
        }
        result
    }
}

fn errno() -> c_int {
    // SAFETY: libc returns this thread's errno cell.
    unsafe { *libc::__errno_location() }
}

fn fail<T>(error: c_int, value: T) -> T {
    // SAFETY: errno belongs to the calling thread.
    unsafe { *libc::__errno_location() = error };
    value
}

fn status(result: Result<()>) -> c_int {
    result.map_or_else(|e| fail(e, -1), |()| 0)
}

// The C ABI owns the opaque handle between create and destroy. All borrowed
// device handles are shared, never &mut Device across a callback. The interposer
// serializes entry and pins the device for every in-flight transaction.
#[no_mangle]
unsafe extern "C" fn spatial_h264_dimensions(
    data: *const u8,
    len: usize,
    width: *mut u32,
    height: *mut u32,
) -> c_int {
    if data.is_null() || width.is_null() || height.is_null() || len > PACKET_MAX {
        return fail(EINVAL, -1);
    }
    // SAFETY: caller supplies a readable packet and writable unsigned outputs.
    let packet = unsafe { std::slice::from_raw_parts(data, len) };
    match h264::dimensions(packet) {
        Ok(Some(size)) => {
            unsafe {
                width.write(size.width);
                height.write(size.height);
            }
            1
        }
        Ok(None) => 0,
        Err(e) => fail(e, -1),
    }
}

#[no_mangle]
unsafe extern "C" fn sv4l2_new(
    name: *const c_char,
    uid: u32,
    fps: u32,
    allocate: extern "C" fn(c_int, usize) -> c_int,
    sync: extern "C" fn(c_int, bool) -> c_int,
) -> *mut Device {
    if name.is_null() {
        return fail(EINVAL, ptr::null_mut());
    }
    // SAFETY: sv4l2_create takes a NUL-terminated endpoint, copied into Endpoint.
    let name = unsafe { CStr::from_ptr(name) }.to_bytes();
    let endpoint = match Endpoint::new(name, uid, fps) {
        Ok(endpoint) => endpoint,
        Err(e) => return fail(e, ptr::null_mut()),
    };
    // SAFETY: use the global allocator with the exact Box layout, preserving
    // the C ABI's fallible allocation. Destroy reclaims it once with Box::from_raw.
    let device = unsafe { std::alloc::alloc(std::alloc::Layout::new::<Device>()).cast::<Device>() };
    if device.is_null() {
        return fail(ENOMEM, device);
    }
    unsafe { device.write(Device::new(endpoint, Dma { allocate, sync })) };
    device
}

#[no_mangle]
unsafe extern "C" fn sv4l2_destroy(device: *mut Device) {
    if !device.is_null() {
        // SAFETY: the owner has joined the worker and released the final alias.
        drop(unsafe { Box::from_raw(device) });
    }
}

#[no_mangle]
extern "C" fn sv4l2_child_detach(d: Option<&Device>) {
    if let Some(d) = d {
        d.child_detach();
    }
}

#[no_mangle]
extern "C" fn sv4l2_io_yield(
    d: &Device,
    unlock: Option<Callback>,
    lock: Option<Callback>,
    context: *mut c_void,
) {
    d.hooks.set(Hooks {
        unlock,
        lock,
        context,
    });
}

#[no_mangle]
extern "C" fn sv4l2_codec_name(d: Option<&Device>) -> *const c_char {
    d.and_then(|d| {
        d.link
            .borrow()
            .as_ref()
            .map(|link| link.name.as_ptr().cast())
    })
    .unwrap_or(c"".as_ptr())
}

#[no_mangle]
extern "C" fn sv4l2_memory_fd(d: Option<&Device>) -> c_int {
    d.and_then(|d| d.input.borrow().as_ref().map(storage::Storage::memory_fd))
        .unwrap_or_else(|| fail(EINVAL, -1))
}

#[no_mangle]
extern "C" fn sv4l2_mmap(
    d: Option<&Device>,
    len: usize,
    prot: c_int,
    flags: c_int,
    offset: libc::off_t,
) -> *mut c_void {
    let result = d.ok_or(EINVAL).and_then(|d| {
        if offset < 0
            || len == 0
            || flags != libc::MAP_SHARED
            || prot & !(libc::PROT_READ | libc::PROT_WRITE) != 0
        {
            return Err(EINVAL);
        }
        let capture = offset as usize >= CAP_BASE;
        let relative = offset as usize - if capture { CAP_BASE } else { 0 };
        let count = d.state.borrow().queue(capture).count;
        d.memory(capture)?.mmap(count, relative, len, prot)
    });
    result.unwrap_or_else(|e| fail(e, libc::MAP_FAILED))
}

#[no_mangle]
extern "C" fn sv4l2_ready(d: Option<&Device>) -> c_int {
    d.map_or_else(|| fail(EINVAL, -1), |d| d.state.borrow().ready())
}

#[no_mangle]
extern "C" fn sv4l2_active(d: Option<&Device>) -> c_int {
    d.is_some_and(Device::active).into()
}

#[no_mangle]
extern "C" fn sv4l2_poll(d: Option<&Device>, timeout_ms: c_int) -> c_int {
    d.ok_or(EINVAL)
        .and_then(|d| d.poll(timeout_ms))
        .unwrap_or_else(|e| fail(e, -1))
}

// Private calls from the target-header ioctl translator. All output pointers
// refer to initialized, non-overlapping local values in that translation unit.
#[no_mangle]
extern "C" fn sv4l2_error(d: &Device) -> c_int {
    d.state.borrow().error.unwrap_or_default()
}

#[no_mangle]
extern "C" fn sv4l2_format(
    d: &Device,
    capture: bool,
    get: bool,
    save: bool,
    size: &mut Dimensions,
) -> c_int {
    let result = if get {
        d.state.borrow().queue(capture).size.ok_or(EINVAL)
    } else {
        d.state
            .borrow_mut()
            .configure(capture, *size, save, d.link.borrow().is_some())
    };
    status(result.map(|new| *size = new))
}

#[no_mangle]
extern "C" fn sv4l2_selection(d: &Device, size: &mut Dimensions) -> c_int {
    status(
        d.state
            .borrow()
            .capture
            .size
            .ok_or(EAGAIN)
            .map(|new| *size = new),
    )
}

#[no_mangle]
extern "C" fn sv4l2_request(d: &Device, capture: bool, count: u32) -> c_int {
    d.request(capture, count as usize)
        .map_or_else(|e| fail(e, -1), |n| n as c_int)
}

#[no_mangle]
extern "C" fn sv4l2_export(d: &Device, index: u32, flags: c_int) -> c_int {
    if index as usize >= d.state.borrow().capture.count
        || flags & !(libc::O_CLOEXEC | libc::O_ACCMODE) != 0
    {
        return fail(EINVAL, -1);
    }
    d.memory(true)
        .and_then(|m| m.export(index as usize, flags))
        .unwrap_or_else(|e| fail(e, -1))
}

#[no_mangle]
extern "C" fn sv4l2_enqueue(d: &Device, capture: bool, index: u32, packet: Packet) -> c_int {
    status(d.memory(capture).and_then(|_| {
        let mut s = d.state.borrow_mut();
        let draining = s.drain != Drain::Open;
        s.queue_mut(capture)
            .enqueue(index as usize, capture, draining, packet)
    }))
}

#[repr(C)]
struct Buffer {
    pts: i64,
    index: u32,
    offset: u32,
    length: u32,
    bytes: u32,
    sequence: u32,
    queued: bool,
    done: bool,
    last: bool,
}

#[no_mangle]
extern "C" fn sv4l2_buffer(d: &Device, capture: bool, dequeue: bool, out: &mut Buffer) -> c_int {
    status(d.memory(capture).and_then(|memory| {
        let mut s = d.state.borrow_mut();
        let empty = if capture && s.last_dequeued {
            EPIPE
        } else {
            EAGAIN
        };
        let queue = s.queue_mut(capture);
        let index = if dequeue {
            queue.oldest(Owner::Done).ok_or(empty)?
        } else {
            out.index as usize
        };
        let slot = queue.slot(index)?;
        let base = if capture { CAP_BASE } else { 0 };
        *out = Buffer {
            pts: slot.pts,
            index: index as u32,
            offset: (base + index * memory.stride) as u32,
            length: memory.stride as u32,
            bytes: slot.bytes as u32,
            sequence: slot.sequence,
            queued: slot.owner == Owner::Queued,
            done: slot.owner == Owner::Done,
            last: slot.last,
        };
        if dequeue {
            slot.owner = Owner::Client;
            s.last_dequeued |= out.last;
        }
        Ok(())
    }))
}

#[no_mangle]
extern "C" fn sv4l2_subscribe(d: &Device, source: bool, subscribe: bool, initial: bool) {
    let mut s = d.state.borrow_mut();
    let event = if !subscribe {
        Event::Off
    } else if source && initial && s.known {
        Event::Pending
    } else {
        Event::Armed
    };
    if source {
        s.source_event = event;
    } else {
        s.eos_event = event;
    }
}

#[no_mangle]
extern "C" fn sv4l2_next_event(d: &Device, pending: &mut bool) -> c_int {
    let mut s = d.state.borrow_mut();
    s.next_event().map_or_else(
        |e| fail(e, -1),
        |source| {
            *pending = s.eos_event == Event::Pending;
            source.into()
        },
    )
}

#[no_mangle]
extern "C" fn sv4l2_stream(d: &Device, capture: bool, on: bool) -> c_int {
    status(d.stream(capture, on))
}

#[no_mangle]
extern "C" fn sv4l2_decoder(d: &Device, stop: bool) -> c_int {
    status(d.decoder(stop))
}
