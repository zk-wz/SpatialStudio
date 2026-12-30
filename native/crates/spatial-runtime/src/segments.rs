//! Byte offsets within a writable PT_LOAD. Only complete, congruent file
//! pages can be replaced without changing the contents of a boundary page.
#![deny(unsafe_op_in_unsafe_fn)]
use core::ops::Range;

pub(crate) fn file_pages(
    address: u64,
    offset: u64,
    file_size: u64,
    memory_size: u64,
    mask: u64,
) -> Option<Range<u64>> {
    // Keep the existing single pread (including its kernel short-read and
    // offset errors) for ranges that cannot be represented by this mapping.
    if (address ^ offset) & mask != 0
        || file_size > memory_size
        || file_size > (i32::MAX as u64 & !mask)
        || offset.checked_add(file_size)? > i64::MAX as u64
    {
        return None;
    }
    let head = address.wrapping_neg() & mask;
    let whole = file_size.checked_sub(head)? & !mask;
    (whole != 0).then_some(head..head + whole)
}

// Startup only, before handing TLS to the guest. Keep the underlying errno
// on read failure, but give a short read a deterministic error of its own.
#[cfg(target_os = "linux")]
pub(crate) unsafe fn read_at(
    fd: i32,
    dst: *mut u8,
    bytes: u64,
    offset: u64,
) -> Result<(), &'static [u8]> {
    let n = unsafe { libc::pread(fd, dst.cast(), bytes as usize, offset as i64) };
    if n < 0 || n as u64 != bytes {
        if n >= 0 {
            unsafe { *libc::__errno_location() = libc::EIO };
        }
        return Err(b"init\0");
    }
    Ok(())
}

/// The loader exclusively owns the writable, zero-filled mapping covering
/// the segment. No reference may span a MAP_FIXED replacement below.
#[cfg(target_os = "linux")]
pub(crate) unsafe fn populate(
    fd: i32,
    address: u64,
    offset: u64,
    file_size: u64,
    memory_size: u64,
    mask: u64,
) -> Result<(), &'static [u8]> {
    let Some(pages) = file_pages(address, offset, file_size, memory_size, mask) else {
        return unsafe { read_at(fd, address as _, file_size, offset) };
    };
    if pages.start != 0 {
        unsafe { read_at(fd, address as _, pages.start, offset) }?;
    }
    if pages.end != file_size {
        unsafe {
            read_at(
                fd,
                (address + pages.end) as _,
                file_size - pages.end,
                offset + pages.end,
            )
        }?;
    } else {
        // mmap can succeed past EOF and silently zero-pad a truncated final
        // page. Without a tail read, check the last required byte explicitly.
        let mut last = 0u8;
        unsafe { read_at(fd, &raw mut last, 1, offset + pages.end - 1) }?;
    }
    let bytes = (pages.end - pages.start) as usize;
    let data = unsafe {
        libc::mmap(
            (address + pages.start) as _,
            bytes,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_PRIVATE | libc::MAP_FIXED,
            fd,
            (offset + pages.start) as i64,
        )
    };
    if data == libc::MAP_FAILED {
        return Err(b"data\0");
    }
    // Linux 5.14+: preserve I/O failure reporting without dirtying a second
    // copy. MAP_POPULATE alone silently ignores failed faults.
    if unsafe { libc::madvise(data, bytes, libc::MADV_POPULATE_READ) } != 0 {
        return Err(b"init\0");
    }
    Ok(())
}
