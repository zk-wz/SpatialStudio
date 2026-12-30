//! Build-machine tool: transcode the official ArchLinuxARM rootfs tarball
//! from gzip to zstd (level 19, multithreaded) and emit an install manifest.
//!
//! Usage: rootfs-transcode <in.tar.gz> <out.tar.zst> <out-manifest.json>
//!
//! Implementation: raw 512-byte tar-block passthrough (byte-exact fidelity,
//! zero re-encoding risk). GNU and PAX metadata provide streaming
//! counters plus the top-level symlink set (bin/lib/lib64/sbin -> usr/*) so
//! the on-device installer can verify structure after extraction.
//!
//! Contract: on-device `RootfsManifest` (SpatialStudio/rootfs-manager) is the
//! consumer; manifest written here is {schemaVersion,entryCount,totalBytes,
//! topLevelSymlinks,inBytes,outBytes}.

use std::env;
use std::fs::File;
use std::io::{self, BufRead, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

use flate2::bufread::GzDecoder;
use serde_json::json;

const BLOCK: usize = 512;

// Batch tar headers and small payloads before calling zstd. Its final bytes
// still belong to the file's BufWriter after the encoder has finished.
type ArchiveWriter = BufWriter<zstd::stream::write::Encoder<'static, BufWriter<File>>>;

fn archive_writer(file: File) -> io::Result<ArchiveWriter> {
    let out = BufWriter::with_capacity(1 << 20, file);
    let mut encoder = zstd::stream::write::Encoder::new(out, 19)?;
    encoder.multithread(std::thread::available_parallelism().map_or(2, |n| n.get() as u32))?;
    Ok(BufWriter::with_capacity(128 * 1024, encoder))
}

fn finish_archive(writer: ArchiveWriter) -> io::Result<File> {
    let encoder = writer.into_inner().map_err(|e| e.into_error())?;
    let mut output = encoder.finish()?;
    output.flush()?;
    output.into_inner().map_err(|e| e.into_error())
}

/// Copy padded payload bytes verbatim, retaining only extension records.
/// In particular, an all-zero data block is never a header.
fn payload(
    reader: &mut impl BufRead,
    writer: &mut impl Write,
    size: u64,
    mut record: Option<&mut Vec<u8>>,
) -> io::Result<()> {
    let mut remaining = size
        .checked_next_multiple_of(BLOCK as u64)
        .ok_or(io::ErrorKind::UnexpectedEof)?;
    while remaining != 0 {
        let input = reader.fill_buf()?;
        if input.is_empty() {
            return Err(io::ErrorKind::UnexpectedEof.into());
        }
        let n = remaining.min(input.len() as u64) as usize;
        writer.write_all(&input[..n])?;
        if let Some(bytes) = &mut record {
            let take = (size - bytes.len() as u64).min(n as u64);
            bytes.extend_from_slice(&input[..take as usize]);
        }
        reader.consume(n);
        remaining -= n as u64;
    }
    Ok(())
}

#[derive(Default)]
struct Extensions {
    name: Vec<u8>,
    link: Vec<u8>,
    pax: Vec<u8>,
}

impl Extensions {
    fn pax_value(&self, key: &[u8]) -> Option<&[u8]> {
        tar::PaxExtensions::new(&self.pax)
            .flatten()
            .find(|field| field.key_bytes() == key)
            .map(|field| field.value_bytes())
    }

    // tar::Entry prefers GNU names over local PAX over the short header.
    fn resolve<'a>(&'a self, long: &'a [u8], key: &[u8], short: &'a [u8]) -> &'a [u8] {
        if long.is_empty() {
            self.pax_value(key).unwrap_or(short)
        } else {
            long.strip_suffix(&[0]).unwrap_or(long)
        }
    }

    fn top_level_symlink(&self, header: &tar::Header) -> Option<(String, String)> {
        let path = header.path_bytes();
        let name = self.resolve(&self.name, b"path", &path);
        let name = name.strip_prefix(b"./").unwrap_or(name);
        if name.contains(&b'/') {
            return None;
        }
        let link = header.link_name_bytes().unwrap_or_default();
        let target = self.resolve(&self.link, b"linkpath", &link);
        Some((
            String::from_utf8_lossy(name).into_owned(),
            String::from_utf8_lossy(target).into_owned(),
        ))
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = env::args().collect();
    if args.get(1).map(String::as_str) == Some("--pack-xkb") {
        if args.len() != 4 {
            eprintln!("usage: rootfs-transcode --pack-xkb <xkb-data-src-dir> <out.tar.zst>");
            std::process::exit(2);
        }
        return pack_xkb(Path::new(&args[2]), Path::new(&args[3]));
    }
    if args.len() != 4 {
        eprintln!("usage: rootfs-transcode <in.tar.gz> <out.tar.zst> <out-manifest.json>");
        std::process::exit(2);
    }
    let in_path = Path::new(&args[1]);
    let out_path = Path::new(&args[2]);
    let manifest_path = Path::new(&args[3]);

    let in_file = File::open(in_path)?;
    let in_len = in_file.metadata()?.len();
    let gzip = GzDecoder::new(BufReader::with_capacity(1 << 20, in_file));
    let mut reader = BufReader::with_capacity(128 * 1024, gzip);
    let mut encoder = archive_writer(File::create(out_path)?)?;

    let mut entry_count: u64 = 0;
    let mut total_bytes: u64 = 0;
    let mut top_level_symlinks: Vec<(String, String)> = Vec::new();

    let mut extensions = Extensions::default();
    let mut zero_run = 0u32;
    let mut block = [0u8; BLOCK];

    loop {
        reader.read_exact(&mut block)?;
        encoder.write_all(&block)?;

        if block.iter().all(|&b| b == 0) {
            zero_run += 1;
            if zero_run >= 2 {
                break; // end-of-archive marker: two consecutive zero headers
            }
            continue;
        }
        zero_run = 0;

        let header = tar::Header::from_byte_slice(&block);
        let kind = header.entry_type();
        let mut size = header.entry_size()?;
        // tar::Archive hides recognized L, K and x records. A global PAX
        // record (g) is visible and counted as a skipped special, with no
        // regular-file bytes. Its payload still has to be copied.
        if header.as_gnu().is_some() || header.as_ustar().is_some() {
            let record = match kind {
                tar::EntryType::GNULongName => Some(&mut extensions.name),
                tar::EntryType::GNULongLink => Some(&mut extensions.link),
                tar::EntryType::XHeader => Some(&mut extensions.pax),
                _ => None,
            };
            if let Some(record) = record {
                record.clear();
                payload(&mut reader, &mut encoder, size, Some(record))?;
                continue;
            }
        }
        if !extensions.pax.is_empty() {
            // Match tar::Archive's first numeric override. Invalid local
            // metadata leaves the header size in force.
            size = tar::PaxExtensions::new(&extensions.pax)
                .map_while(Result::ok)
                .find(|field| field.key_bytes() == b"size")
                .and_then(|field| field.value().ok()?.parse().ok())
                .unwrap_or(size);
        }
        if kind == tar::EntryType::Regular {
            total_bytes += size;
        } else if kind.is_symlink() {
            if let Some(link) = extensions.top_level_symlink(header) {
                top_level_symlinks.push(link);
            }
        }
        extensions.name.clear();
        extensions.link.clear();
        extensions.pax.clear();
        entry_count += 1;
        payload(&mut reader, &mut encoder, size, None)?;

        if entry_count % 10000 == 0 {
            eprintln!("transcode: entries={entry_count} bytes={total_bytes}");
        }
    }

    let out_len = finish_archive(encoder)?.metadata()?.len();
    eprintln!("transcode: done entries={entry_count} totalBytes={total_bytes}");

    let manifest = json!({
        "schemaVersion": 1,
        "entryCount": entry_count,
        "totalBytes": total_bytes,
        "topLevelSymlinks": top_level_symlinks,
        "inBytes": in_len,
        "outBytes": out_len,
    });
    let mut f = File::create(manifest_path)?;
    f.write_all(serde_json::to_string_pretty(&manifest)?.as_bytes())?;
    Ok(())
}

/// XKB data subdirectories shipped inside the xkb.tar.zst asset; entry paths
/// are relative to the data root so extraction lands directly under
/// `$XKB_CONFIG_ROOT/` (e.g. `$XKB_CONFIG_ROOT/rules/evdev`).
const XKB_DATA_DIRS: [&str; 6] = [
    "compat", "geometry", "keycodes", "rules", "symbols", "types",
];

/// Pack the xkeyboard-config data tree into a deterministic ustar + zstd
/// archive. Determinism: fixed header times/ids/modes, sorted entry order.
/// Modes are normalized (dir 0o755, file 0o644) so the asset is reproducible
/// across machines; xkbcommon only reads the files.
fn pack_xkb(src: &Path, out: &Path) -> Result<(), Box<dyn std::error::Error>> {
    let mut encoder = archive_writer(File::create(out)?)?;

    let mut entries: Vec<PathBuf> = Vec::new();
    for dir in XKB_DATA_DIRS {
        collect_entries(&src.join(dir), &mut entries)?;
    }
    entries.sort();

    let count = entries.len();
    let mut buffer = vec![0u8; 1 << 16];
    let mut bytes: u64 = 0;
    for path in &entries {
        bytes += write_tar_entry(&mut encoder, src, path, &mut buffer)?;
    }
    encoder.write_all(&[0u8; BLOCK * 2])?; // end-of-archive marker
    finish_archive(encoder)?;
    eprintln!("pack-xkb: done entries={count} totalBytes={bytes}");
    Ok(())
}

fn collect_entries(dir: &Path, out: &mut Vec<PathBuf>) -> Result<(), Box<dyn std::error::Error>> {
    let mut stack = vec![dir.to_path_buf()];
    while let Some(current) = stack.pop() {
        for child in std::fs::read_dir(&current)? {
            let child = child?;
            let p = child.path();
            let ft = child.file_type()?;
            if ft.is_dir() {
                out.push(p.clone());
                stack.push(p);
            } else if ft.is_file() {
                out.push(p);
            } // symlinks/devices are absent from the xkeyboard-config data tree
        }
    }
    Ok(())
}

/// Write one ustar header + payload for `path` (a file or directory) with
/// its archive name relative to `src`.
fn write_tar_entry(
    w: &mut impl Write,
    src: &Path,
    path: &Path,
    buf: &mut [u8],
) -> Result<u64, Box<dyn std::error::Error>> {
    let rel = path.strip_prefix(src)?;
    let name = rel.to_string_lossy().replace('\\', "/");
    if name.len() >= 100 {
        return Err(format!("xkb entry name too long: {name}").into());
    }
    let metadata = path.metadata()?;
    let is_dir = metadata.is_dir();
    let size = if is_dir { 0 } else { metadata.len() };

    let mut header = [0u8; BLOCK];
    header[..name.len()].copy_from_slice(name.as_bytes());
    let mode = if is_dir { 0o755 } else { 0o644 };
    let mode_str = format!("{:07o}\0", mode);
    header[100..108].copy_from_slice(mode_str.as_bytes());
    header[108..116].copy_from_slice(b"0000000\0"); // uid
    header[116..124].copy_from_slice(b"0000000\0"); // gid
                                                    // size: octal, 11 digits + NUL, right-aligned with spaces
    let size_str = format!("{:011o}\0", size);
    header[124..136].copy_from_slice(size_str.as_bytes());
    header[136..148].copy_from_slice(b"00000000000\0"); // mtime = 0
    header[148..156].copy_from_slice(b"        "); // checksum placeholder
    header[156] = if is_dir { b'5' } else { b'0' };
    header[257..263].copy_from_slice(b"ustar\0");
    header[263..265].copy_from_slice(b"00");
    let checksum: u64 = header.iter().map(|&b| b as u64).sum();
    let checksum_str = format!("{:06o}\0 ", checksum);
    header[148..156].copy_from_slice(checksum_str.as_bytes());
    w.write_all(&header)?;

    if !is_dir {
        let mut f = File::open(path)?;
        let mut remaining = size;
        while remaining > 0 {
            let take = std::cmp::min(remaining, buf.len() as u64) as usize;
            f.read_exact(&mut buf[..take])?;
            w.write_all(&buf[..take])?;
            remaining -= take as u64;
        }
        let pad = (BLOCK as u64 - (size % BLOCK as u64)) % BLOCK as u64;
        if pad > 0 {
            w.write_all(&[0u8; BLOCK][..pad as usize])?;
        }
    }
    Ok(size)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn final_buffer_write_failure_is_not_success() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("output");
        File::create(&path).unwrap();
        let read_only = File::open(path).unwrap();
        let mut writer = archive_writer(read_only).unwrap();
        writer.write_all(&[0; BLOCK * 2]).unwrap();
        assert!(finish_archive(writer).is_err());
    }
}
