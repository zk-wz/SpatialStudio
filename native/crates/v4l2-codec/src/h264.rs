//! Single-packet Annex-B SPS dimensions. The host supplies already cropped I420.
use super::{Dimensions, Result, PACKET_MAX};
use libc::{EINVAL, ENOTSUP};
use memchr::memmem;

pub fn dimensions(mut packet: &[u8]) -> Result<Option<Dimensions>> {
    if packet.len() > PACKET_MAX {
        return Err(EINVAL);
    }
    let prefix = memmem::Finder::new(b"\0\0\x01");
    while let Some(index) = prefix.find(packet) {
        let Some((&header, body)) = packet[index + 3..].split_first() else {
            break;
        };
        if header & 31 == 7 {
            if header & 128 != 0 {
                return Err(EINVAL);
            }
            return sps(&body[..prefix.find(body).unwrap_or(body.len())]).map(Some);
        }
        packet = body;
    }
    Ok(None)
}

struct Bits<'a> {
    bytes: &'a [u8],
    zeros: u8,
    byte: u8,
    left: u8,
    error: bool,
}

impl Bits<'_> {
    // Remove emulation prevention while reading; never copy the NAL or the frame.
    fn read(&mut self, count: u32) -> u32 {
        let mut value = 0;
        for _ in 0..count {
            if self.left == 0 {
                if self.zeros == 2 && self.bytes.first() == Some(&3) {
                    self.bytes = &self.bytes[1..];
                    self.zeros = 0;
                }
                let Some((&byte, rest)) = self.bytes.split_first() else {
                    self.error = true;
                    return 0;
                };
                self.bytes = rest;
                self.byte = byte;
                self.left = 8;
                self.zeros = if byte == 0 {
                    (self.zeros + 1).min(2)
                } else {
                    0
                };
            }
            self.left -= 1;
            value = (value << 1) | u32::from((self.byte >> self.left) & 1);
        }
        value
    }

    fn ue(&mut self) -> u32 {
        let mut zeros = 0;
        while !self.error && self.read(1) == 0 {
            zeros += 1;
            if zeros > 30 {
                self.error = true;
            }
        }
        if self.error {
            return 0;
        }
        (1 << zeros) - 1 + self.read(zeros)
    }

    fn se(&mut self) -> i32 {
        let n = self.ue() as i32;
        if n & 1 == 1 {
            n / 2 + 1
        } else {
            -(n / 2)
        }
    }

    fn scaling(&mut self, count: usize) {
        let mut last = 8;
        for _ in 0..count {
            let delta = self.se();
            if !(-128..=127).contains(&delta) {
                self.error = true;
                break;
            }
            last = (last + delta + 256) % 256;
            if last == 0 || self.error {
                break;
            }
        }
    }
}

fn sps(bytes: &[u8]) -> Result<Dimensions> {
    if !(4..=65536).contains(&bytes.len()) {
        return Err(EINVAL);
    }
    // Validate even escapes beyond the fields we consume (e.g. in VUI).
    for index in memmem::find_iter(bytes, b"\0\0\x03") {
        if !matches!(bytes.get(index + 3), Some(0..=3)) {
            return Err(EINVAL);
        }
    }
    let mut b = Bits {
        bytes,
        zeros: 0,
        byte: 0,
        left: 0,
        error: false,
    };
    let profile = b.read(8);
    b.read(16);
    if b.ue() > 31 {
        b.error = true;
    }
    match profile {
        100 | 110 | 122 | 244 | 44 | 83 | 86 | 118 | 128 | 138 | 139 | 134 | 135 => {
            let chroma = b.ue();
            if chroma == 3 {
                b.read(1);
            }
            let luma_depth = b.ue();
            let chroma_depth = b.ue();
            b.read(1);
            if chroma != 1 || luma_depth != 0 || chroma_depth != 0 {
                return Err(ENOTSUP);
            }
            if b.read(1) != 0 {
                for i in 0..8 {
                    if !b.error && b.read(1) != 0 {
                        b.scaling(if i < 6 { 16 } else { 64 });
                    }
                }
            }
        }
        66 | 77 | 88 => (),
        _ => return Err(ENOTSUP),
    }
    if b.ue() > 12 {
        b.error = true;
    }
    match b.ue() {
        0 => {
            if b.ue() > 12 {
                b.error = true;
            }
        }
        1 => {
            b.read(1);
            b.se();
            b.se();
            let count = b.ue();
            if count > 255 {
                b.error = true;
            } else {
                for _ in 0..count {
                    if b.error {
                        break;
                    }
                    b.se();
                }
            }
        }
        2 => (),
        _ => b.error = true,
    }
    if b.ue() > 16 {
        b.error = true;
    }
    b.read(1);
    let width = (u64::from(b.ue()) + 1) * 16;
    let height = (u64::from(b.ue()) + 1) * 16;
    if b.read(1) == 0 {
        return Err(ENOTSUP);
    }
    b.read(1);
    let (x, y) = if b.read(1) != 0 {
        let mut crop = || (u64::from(b.ue()) + u64::from(b.ue())) * 2;
        (crop(), crop())
    } else {
        (0, 0)
    };
    if b.error || width <= x || height <= y {
        return Err(EINVAL);
    }
    Dimensions::visible(width - x, height - y)
}
