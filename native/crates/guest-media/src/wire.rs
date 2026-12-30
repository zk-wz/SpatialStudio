//! Big-endian SMP1 and SST1. Only bounded display text and image bytes leave the Guest.
use std::io::{self, Read};

pub const MEDIA: u32 = 0x534d5031;
pub const TRAY: u32 = 0x53535431;
pub const MAX_ART: usize = 16 * 1024 * 1024;
const MAX_TEXT: usize = 64 * 1024;

pub const UPDATE: u8 = 1;
pub const REMOVE: u8 = 2;
pub const ARTWORK: u8 = 3;
pub const SEEKED: u8 = 4;

pub const PREVIOUS: u8 = 1;
pub const NEXT: u8 = 2;
pub const TOGGLE: u8 = 3;
pub const SEEK: u8 = 4;
pub const MODE: u8 = 5;
pub const READ_ART: u8 = 6;

pub const SHOW: u8 = 1;
pub const QUIT: u8 = 2;

pub struct Command {
    pub kind: u8,
    pub token: u32,
    pub number: u64,
    pub track: Vec<u8>,
}

impl Command {
    pub fn read(mut reader: impl Read, tray: bool) -> io::Result<Self> {
        let mut header = [0; 17];
        reader.read_exact(&mut header[..if tray { 5 } else { 17 }])?;
        let kind = header[0];
        let token = u32::from_be_bytes(header[1..5].try_into().unwrap());
        let number = u64::from_be_bytes(header[5..13].try_into().unwrap());
        let len = u32::from_be_bytes(header[13..].try_into().unwrap()) as usize;
        if !tray && (!(PREVIOUS..=READ_ART).contains(&kind) || len > MAX_TEXT) {
            return Err(io::ErrorKind::InvalidData.into());
        }
        let mut track = vec![0; len];
        reader.read_exact(&mut track)?;
        Ok(Self {
            kind,
            token,
            number,
            track,
        })
    }
}

#[derive(Default)]
pub struct Frame(Vec<u8>);

impl Frame {
    pub fn start(&mut self, kind: u8, token: u32) {
        self.0.clear();
        self.0.push(kind);
        self.u32(token);
    }

    pub fn byte(&mut self, value: u8) {
        self.0.push(value);
    }

    pub fn u32(&mut self, value: u32) {
        self.0.extend(value.to_be_bytes());
    }

    pub fn i64(&mut self, value: i64) {
        self.0.extend(value.to_be_bytes());
    }

    pub fn text(&mut self, text: &str) {
        self.joined([text]);
    }

    // Join artists directly in the output buffer, even for an oversized array.
    pub fn joined<'a>(&mut self, parts: impl IntoIterator<Item = &'a str>) {
        let start = self.0.len();
        self.u32(0);
        let mut remaining = MAX_TEXT;
        for (index, part) in parts.into_iter().enumerate() {
            if index != 0 {
                let n = remaining.min(2);
                self.0.extend_from_slice(&b", "[..n]);
                remaining -= n;
            }
            let n = part.floor_char_boundary(remaining.min(part.len()));
            self.0.extend_from_slice(&part.as_bytes()[..n]);
            remaining -= n;
            if n < part.len() || remaining == 0 {
                break;
            }
        }
        self.0[start..start + 4].copy_from_slice(&((MAX_TEXT - remaining) as u32).to_be_bytes());
    }

    pub fn bytes(&self) -> &[u8] {
        &self.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn artist_list_ends_before_a_partial_codepoint_and_preserves_next_field() {
        let mut frame = Frame::default();
        let long = "x".repeat(MAX_TEXT - 4);
        frame.joined([long.as_str(), "中"]);
        frame.text("B");
        let (length, bytes) = frame.bytes().split_at(4);
        assert_eq!(length, ((MAX_TEXT - 2) as u32).to_be_bytes());
        let (artist, tail) = bytes.split_at(MAX_TEXT - 2);
        assert_eq!(std::str::from_utf8(artist).unwrap(), format!("{long}, "));
        assert_eq!(tail, b"\0\0\0\x01B");
    }

    #[test]
    fn media_rejects_overlong_or_incomplete_tracks_before_dispatch() {
        let mut header = [0; 17];
        header[0] = SEEK;
        header[13..].copy_from_slice(&(MAX_TEXT as u32 + 1).to_be_bytes());
        assert_eq!(
            Command::read(&header[..], false).err().unwrap().kind(),
            io::ErrorKind::InvalidData
        );
        header[13..].copy_from_slice(&2u32.to_be_bytes());
        assert_eq!(
            Command::read(&header[..], false).err().unwrap().kind(),
            io::ErrorKind::UnexpectedEof
        );
    }

    #[test]
    fn tray_ignores_an_unknown_action_without_consuming_the_next_one() {
        let mut input: &[u8] = &[0, 0, 0, 0, 1, QUIT, 0x12, 0x34, 0x56, 0x78];
        let _ = Command::read(&mut input, true).unwrap();
        let quit = Command::read(&mut input, true).unwrap();
        assert_eq!((quit.kind, quit.token), (QUIT, 0x12345678));
    }
}
