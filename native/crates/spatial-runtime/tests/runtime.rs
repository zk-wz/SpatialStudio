#[path = "../src/disposition.rs"]
mod disposition;
#[path = "../src/segments.rs"]
mod segments;

use disposition::{Action, GuestAction};
use segments::file_pages;
use std::sync::Barrier;

const FIRST: Action = Action {
    handler: 0x1000,
    flags: 0x0800_0004,
    restorer: 0x2000,
    mask: 0x400,
};
const SECOND: Action = Action {
    handler: 0x3000,
    flags: 0x8000_0000,
    restorer: 0x4000,
    mask: 0x800,
};

#[test]
fn registration_does_not_mix_abis_or_masks() {
    let table = GuestAction::new();
    table.publish(FIRST);
    let start = Barrier::new(4);
    std::thread::scope(|threads| {
        for _ in 0..3 {
            threads.spawn(|| {
                start.wait();
                for _ in 0..32_768 {
                    let action = table.load();
                    assert!(action == FIRST || action == SECOND, "torn: {action:?}");
                }
            });
        }
        start.wait();
        for _ in 0..16_384 {
            table.publish(SECOND);
            table.publish(FIRST);
        }
    });
}

#[test]
fn clear_sighand_only_preserves_ignore() {
    for handler in [0, 1, FIRST.handler] {
        let parent = Action { handler, ..FIRST };
        assert_eq!(parent.inherited(false), parent);
        assert_eq!(
            parent.inherited(true),
            Action {
                handler: u64::from(handler == 1),
                ..Action::default()
            }
        );
    }
}

#[test]
fn map_only_whole_initialized_pages_at_the_correct_offset() {
    for page in [4096, 16384, 65536] {
        let mask = page - 1;
        for start in [0, 1, page - 17, page - 1] {
            for whole in [0, 1, 5] {
                for end in [0, 1, page - 1] {
                    let skip = (page - start) & mask;
                    let size = skip + whole * page + end;
                    let offset = 3 * page + start;
                    let address = 7 * page + start;
                    let pages = file_pages(address, offset, size, size + 7 * page, mask);
                    if whole == 0 {
                        assert_eq!(pages, None);
                    } else {
                        let pages = pages.unwrap();
                        assert_eq!(offset + pages.start, (offset + mask) & !mask);
                        assert_eq!(address + pages.end, (address + size) & !mask);
                        assert_eq!(pages.end - pages.start, whole * page);
                    }
                }
            }
        }
    }
}

#[test]
fn preserve_pread_for_partial_incongruent_or_unrepresentable_ranges() {
    let page = 4096;
    let mask = page - 1;
    assert_eq!(file_pages(1, 1, page - 2, page * 4, mask), None);
    assert_eq!(file_pages(1, 0, page * 4, page * 4, mask), None);
    assert_eq!(file_pages(0, 0, page * 2, page, mask), None);
    assert_eq!(file_pages(0, 0, 1 << 31, 1 << 31, mask), None);
    for offset in [i64::MAX as u64 - mask, u64::MAX - mask] {
        assert_eq!(file_pages(0, offset, page, page, mask), None);
    }
}

#[test]
fn a_reader_never_needs_the_interrupted_writers_lock() {
    let table = GuestAction::new();
    table.publish(FIRST);
    table.writer.store(1, std::sync::atomic::Ordering::Release);
    assert_eq!(table.load(), FIRST);
}

#[cfg(target_os = "linux")]
mod image {
    use super::segments;
    use std::fs::File;
    use std::io::Write;
    use std::os::fd::{AsRawFd, FromRawFd};

    struct Mapping(*mut u8, usize);

    impl Mapping {
        fn new(len: usize) -> Self {
            let ptr = unsafe {
                libc::mmap(
                    std::ptr::null_mut(),
                    len,
                    libc::PROT_READ | libc::PROT_WRITE,
                    libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
                    -1,
                    0,
                )
            };
            assert_ne!(ptr, libc::MAP_FAILED);
            Self(ptr.cast(), len)
        }
    }

    impl Drop for Mapping {
        fn drop(&mut self) {
            unsafe { libc::munmap(self.0.cast(), self.1) };
        }
    }

    fn image() -> File {
        let fd = unsafe { libc::memfd_create(c"segment".as_ptr(), libc::MFD_CLOEXEC) };
        assert!(fd >= 0);
        unsafe { File::from_raw_fd(fd) }
    }

    #[test]
    fn discard_faults_in_original_file_offsets_without_exposing_bss() {
        let page = unsafe { libc::sysconf(libc::_SC_PAGESIZE) } as usize;
        let bytes: Vec<_> = (0..page * 5).map(|i| (i % 251 + 1) as u8).collect();
        let mut file = image();
        file.write_all(&bytes).unwrap();
        let map = Mapping::new(bytes.len());
        let start = 17;
        let offset = page + start;
        let len = 3 * page + 23;
        unsafe {
            segments::populate(
                file.as_raw_fd(),
                map.0.add(start) as u64,
                offset as u64,
                len as u64,
                (map.1 - start) as u64,
                page as u64 - 1,
            )
            .unwrap();
        }
        drop(file);
        let data = unsafe { std::slice::from_raw_parts_mut(map.0, map.1) };
        assert!(data[..start].iter().all(|&b| b == 0));
        assert_eq!(&data[start..start + len], &bytes[offset..offset + len]);
        assert!(data[start + len..].iter().all(|&b| b == 0));
        data[page..page * 3].fill(0);
        let pages = data[page..].as_mut_ptr();
        assert_eq!(
            unsafe { libc::madvise(pages.cast(), 2 * page, libc::MADV_DONTNEED) },
            0
        );
        assert_eq!(&data[page..3 * page], &bytes[2 * page..4 * page]);
    }

    #[test]
    fn reject_truncated_tail_and_zero_padded_final_page_but_preserve_read_errno() {
        let page = unsafe { libc::sysconf(libc::_SC_PAGESIZE) } as u64;
        let file = image();
        let map = Mapping::new(2 * page as usize);
        let load = |fd, len| unsafe {
            segments::populate(fd, map.0 as u64, page, len, 2 * page, page - 1)
        };
        for len in [page - 1, page, page + 1] {
            file.set_len(page + len - 1).unwrap();
            assert!(load(file.as_raw_fd(), len).is_err());
            assert_eq!(
                std::io::Error::last_os_error().raw_os_error(),
                Some(libc::EIO)
            );
        }
        assert!(load(-1, page).is_err());
        assert_eq!(
            std::io::Error::last_os_error().raw_os_error(),
            Some(libc::EBADF)
        );
    }
}
