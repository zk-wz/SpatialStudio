//! Android may deny termios2 but permit the legacy tty ABI. Its encoded
//! speed fields can express standard rates, never BOTHER's arbitrary rate.
use core::{mem, ptr};

pub(crate) const REQUESTS: [u32; 4] = [0x802c542a, 0x402c542b, 0x402c542c, 0x402c542d];
const LEGACY: [u32; 4] = [0x5401, 0x5402, 0x5403, 0x5404];

#[repr(C)]
struct Termios2 {
    input: u32,
    output: u32,
    control: u32,
    local: u32,
    line: u8,
    cc: [u8; 19],
    ispeed: u32,
    ospeed: u32,
}

fn baud(bits: u32) -> u32 {
    const RATES: [u32; 32] = [
        0, 50, 75, 110, 134, 150, 200, 300, 600, 1200, 1800, 2400, 4800, 9600, 19200, 38400, 0,
        57600, 115200, 230400, 460800, 500000, 576000, 921600, 1000000, 1152000, 1500000, 2000000,
        2500000, 3000000, 3500000, 4000000,
    ];
    RATES[((bits & 15) | ((bits & 0x1000) >> 8)) as usize]
}

pub(crate) unsafe fn ioctl(fd: i64, request: u32, address: i64) -> i64 {
    let rc = sys!(libc::SYS_ioctl, fd, request, address);
    if rc != -i64::from(libc::EACCES) || address == 0 {
        return rc;
    }
    let term = address as *mut Termios2;
    let mut value: Termios2 = if request == REQUESTS[0] {
        let mut legacy: Termios2 = mem::zeroed();
        let result = sys!(libc::SYS_ioctl, fd, LEGACY[0], &raw mut legacy);
        if result != 0 {
            return result;
        }
        legacy
    } else {
        ptr::read_unaligned(term)
    };
    let output = value.control & 0x100f;
    let input = (value.control >> 16) & 0x100f;
    if input == 0x1000 || output == 0x1000 {
        return rc;
    }
    if request != REQUESTS[0] {
        let index = (request - REQUESTS[1]) as usize + 1;
        return sys!(libc::SYS_ioctl, fd, LEGACY[index], &raw const value);
    }
    value.ospeed = baud(output);
    value.ispeed = baud(if input == 0 { output } else { input });
    ptr::write_unaligned(term, value);
    0
}
