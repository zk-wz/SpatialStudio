//! Bounded TIFF/Exif metadata for PNG RGBA output. No paths or embedded thumbnails are decoded.
use super::{byte_length, Error, Frame};

const MAX_EXIF: usize = 1024 * 1024;
const MAX_IFDS: usize = 16;
const MAX_FIELDS: usize = 4096;

struct Tiff<'a> {
    bytes: &'a [u8],
    little: bool,
}

impl Tiff<'_> {
    fn slice(&self, offset: usize, size: usize) -> Result<&[u8], Error> {
        self.bytes
            .get(offset..offset.checked_add(size).ok_or(Error::InvalidImage)?)
            .ok_or(Error::InvalidImage)
    }
    fn u16(&self, offset: usize) -> Result<u16, Error> {
        let bytes = self.slice(offset, 2)?.try_into().unwrap();
        Ok(if self.little {
            u16::from_le_bytes(bytes)
        } else {
            u16::from_be_bytes(bytes)
        })
    }
    fn u32(&self, offset: usize) -> Result<u32, Error> {
        let bytes = self.slice(offset, 4)?.try_into().unwrap();
        Ok(if self.little {
            u32::from_le_bytes(bytes)
        } else {
            u32::from_be_bytes(bytes)
        })
    }
}

pub(super) fn orientation(bytes: &[u8]) -> Result<u8, Error> {
    if bytes.len() > MAX_EXIF {
        return Err(Error::InputLimit);
    }
    let little = match bytes.get(..4) {
        Some(b"II\x2a\0") => true,
        Some(b"MM\0\x2a") => false,
        _ => return Err(Error::InvalidImage),
    };
    let tiff = Tiff { bytes, little };
    let mut pending = vec![(tiff.u32(4)? as usize, true)];
    let mut visited = Vec::new();
    let mut fields = 0usize;
    let mut orientation = None;
    while let Some((offset, primary)) = pending.pop() {
        if offset < 8 || visited.contains(&offset) {
            return Err(Error::InvalidImage);
        }
        if visited.len() >= MAX_IFDS {
            return Err(Error::InputLimit);
        }
        visited.push(offset);
        let count = tiff.u16(offset)? as usize;
        fields = fields.checked_add(count).ok_or(Error::InputLimit)?;
        if fields > MAX_FIELDS {
            return Err(Error::InputLimit);
        }
        tiff.slice(offset, 2 + count * 12 + 4)?;
        for index in 0..count {
            let entry = offset + 2 + index * 12;
            let tag = tiff.u16(entry)?;
            let kind = tiff.u16(entry + 2)?;
            let count = tiff.u32(entry + 4)? as usize;
            let unit = match kind {
                1 | 2 | 6 | 7 => 1,
                3 | 8 => 2,
                4 | 9 | 11 | 13 => 4,
                5 | 10 | 12 => 8,
                _ => return Err(Error::Unsupported),
            };
            let length = count.checked_mul(unit).ok_or(Error::InvalidImage)?;
            let value = if length <= 4 {
                entry + 8
            } else {
                tiff.u32(entry + 8)? as usize
            };
            tiff.slice(value, length)?;
            if primary && tag == 0x0112 {
                if kind != 3 || count != 1 || orientation.is_some() {
                    return Err(Error::InvalidImage);
                }
                let candidate = tiff.u16(value)?;
                if !(1..=8).contains(&candidate) {
                    return Err(Error::InvalidImage);
                }
                orientation = Some(candidate as u8);
            }
            if tag == 0xa001 {
                if kind != 3 || count != 1 {
                    return Err(Error::InvalidImage);
                }
                // RGBA v1 is sRGB; uncalibrated/Adobe RGB Exif remains unsupported.
                if tiff.u16(value)? != 1 {
                    return Err(Error::Unsupported);
                }
            }
            // Do not silently discard alternate color transforms or ICC data.
            if matches!(
                tag,
                0x012d | 0x013e | 0x013f | 0x0211 | 0x0213 | 0x0214 | 0x8773 | 0xa500
            ) {
                return Err(Error::Unsupported);
            }
            if matches!(tag, 0x8769 | 0x8825 | 0xa005 | 0x014a) {
                if !matches!(kind, 4 | 13) || count == 0 || count > MAX_IFDS {
                    return Err(Error::InvalidImage);
                }
                if pending.len() + count > MAX_IFDS {
                    return Err(Error::InputLimit);
                }
                for index in 0..count {
                    pending.push((tiff.u32(value + index * 4)? as usize, false));
                }
            }
        }
        let next = tiff.u32(offset + 2 + count * 12)? as usize;
        if next != 0 {
            if pending.len() >= MAX_IFDS {
                return Err(Error::InputLimit);
            }
            pending.push((next, false));
        }
    }
    Ok(orientation.unwrap_or(1))
}

pub(super) fn orient(mut frame: Frame, orientation: u8) -> Result<Frame, Error> {
    if orientation == 1 {
        return Ok(frame);
    }
    let (width, height) = if orientation >= 5 {
        (frame.height, frame.width)
    } else {
        (frame.width, frame.height)
    };
    let length = byte_length(width, height)?;
    if (2..=4).contains(&orientation) {
        // These reflections keep the row width, so no second frame is needed.
        let (pixels, _) = frame.rgba.as_chunks_mut::<4>();
        let w = width as usize;
        match orientation {
            2 => pixels.chunks_exact_mut(w).for_each(|row| row.reverse()),
            3 => pixels.reverse(),
            _ => {
                let (upper, lower) = pixels.split_at_mut(height as usize / 2 * w);
                for (top, bottom) in upper.chunks_exact_mut(w).zip(lower.rchunks_exact_mut(w)) {
                    top.swap_with_slice(bottom);
                }
            }
        }
        return Ok(frame);
    }
    let mut rgba = vec![0; length];
    for y in 0..frame.height {
        for x in 0..frame.width {
            let (dx, dy) = match orientation {
                5 => (y, x),
                6 => (frame.height - 1 - y, x),
                7 => (frame.height - 1 - y, frame.width - 1 - x),
                8 => (y, frame.width - 1 - x),
                _ => return Err(Error::InvalidImage),
            };
            let source = (y as usize * frame.width as usize + x as usize) * 4;
            let target = (dy as usize * width as usize + dx as usize) * 4;
            rgba[target..target + 4].copy_from_slice(&frame.rgba[source..source + 4]);
        }
    }
    Ok(Frame {
        width,
        height,
        rgba,
    })
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    pub(crate) fn exif(orientation: u16, little: bool) -> Vec<u8> {
        let mut data = if little {
            b"II\x2a\0\x08\0\0\0".to_vec()
        } else {
            b"MM\0\x2a\0\0\0\x08".to_vec()
        };
        let fields = [1u16, 0x0112, 3];
        for field in fields {
            data.extend(if little {
                field.to_le_bytes()
            } else {
                field.to_be_bytes()
            });
        }
        data.extend(if little {
            1u32.to_le_bytes()
        } else {
            1u32.to_be_bytes()
        });
        data.extend(if little {
            orientation.to_le_bytes()
        } else {
            orientation.to_be_bytes()
        });
        data.extend([0; 6]);
        data
    }

    #[test]
    fn all_eight_orientations_preserve_exact_pixels_and_alpha() {
        let expected = [
            vec![1, 2, 3, 4, 5, 6],
            vec![3, 2, 1, 6, 5, 4],
            vec![6, 5, 4, 3, 2, 1],
            vec![4, 5, 6, 1, 2, 3],
            vec![1, 4, 2, 5, 3, 6],
            vec![4, 1, 5, 2, 6, 3],
            vec![6, 3, 5, 2, 4, 1],
            vec![3, 6, 2, 5, 1, 4],
        ];
        for code in 1..=8 {
            for little in [true, false] {
                assert_eq!(orientation(&exif(code, little)), Ok(code as u8));
            }
            let frame = Frame {
                width: 3,
                height: 2,
                rgba: (1..=6).flat_map(|n| [n, n + 10, n + 20, n + 30]).collect(),
            };
            let frame = orient(frame, code as u8).unwrap();
            assert_eq!(
                (frame.width, frame.height),
                if code >= 5 { (2, 3) } else { (3, 2) }
            );
            let rgba: Vec<u8> = expected[code as usize - 1]
                .iter()
                .flat_map(|&n| [n, n + 10, n + 20, n + 30])
                .collect();
            assert_eq!(frame.rgba, rgba);
        }
    }

    #[test]
    fn exif_subdirectory_srgb_metadata_without_orientation_is_supported() {
        // Equivalent metadata shape to PNG icons: ExifIFD -> ColorSpace=sRGB.
        let mut data =
            b"II\x2a\0\x08\0\0\0\x01\0\x69\x87\x04\0\x01\0\0\0\x1a\0\0\0\0\0\0\0".to_vec();
        data.extend(b"\x01\0\x01\xa0\x03\0\x01\0\0\0\x01\0\0\0\0\0\0\0");
        assert_eq!(orientation(&data), Ok(1));
        data[36] = 2;
        assert_eq!(orientation(&data), Err(Error::Unsupported));
    }

    #[test]
    fn thumbnail_orientation_does_not_rotate_the_primary_image() {
        let mut data = exif(1, true);
        data[22..26].copy_from_slice(&26u32.to_le_bytes());
        data.extend_from_slice(&exif(8, true)[8..]);
        assert_eq!(orientation(&data), Ok(1));
    }

    #[test]
    fn bad_offsets_cycles_counts_and_orientation_fail_closed() {
        assert_eq!(orientation(&exif(0, true)), Err(Error::InvalidImage));
        assert_eq!(orientation(&exif(9, false)), Err(Error::InvalidImage));
        for size in 0..26 {
            assert!(orientation(&exif(1, true)[..size]).is_err());
        }
        let mut data = exif(1, true);
        data[22..26].copy_from_slice(&8u32.to_le_bytes());
        assert_eq!(orientation(&data), Err(Error::InvalidImage));
        data = exif(1, true);
        data[4..8].copy_from_slice(&u32::MAX.to_le_bytes());
        assert_eq!(orientation(&data), Err(Error::InvalidImage));
        data = exif(1, true);
        data[8..10].copy_from_slice(&u16::MAX.to_le_bytes());
        assert_eq!(orientation(&data), Err(Error::InputLimit));
        data = exif(1, true);
        data[14..18].copy_from_slice(&u32::MAX.to_le_bytes());
        assert!(orientation(&data).is_err());
        assert_eq!(orientation(&vec![0; MAX_EXIF + 1]), Err(Error::InputLimit));
    }

    #[test]
    fn embedded_color_transforms_are_not_ignored() {
        for tag in [0x013fu16, 0x8773, 0xa500] {
            let mut data = exif(1, true);
            data[10..12].copy_from_slice(&tag.to_le_bytes());
            assert_eq!(orientation(&data), Err(Error::Unsupported));
        }
    }
}
