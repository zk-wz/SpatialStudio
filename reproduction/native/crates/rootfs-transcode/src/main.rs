//! Build-machine tool: transcode the official ArchLinuxARM rootfs tarball
//! from gzip to zstd (level 19, multithreaded) and emit an install manifest.
//!
//! Usage: rootfs-transcode <in.tar.gz> <out.tar.zst> <out-manifest.json>
//!
//! Implementation: raw 512-byte tar-block passthrough (byte-exact fidelity,
//! zero re-encoding risk). A minimal GNU tar header parse collects streaming
//! counters plus the top-level symlink set (bin/lib/lib64/sbin -> usr/*) so
//! the on-device installer can verify structure after extraction.
//!
//! Contract: on-device `RootfsManifest` (SpatialStudio/rootfs-manager) is the
//! consumer; manifest written here is {schemaVersion,entryCount,totalBytes,
//! topLevelSymlinks,inBytes,outBytes}.

use std::env;
use std::fs::File;
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

use flate2::read::GzDecoder;
use serde_json::json;

const BLOCK: usize = 512;

fn octal_or_base256(field: &[u8]) -> u64 {
    if field[0] & 0x80 != 0 {
        // GNU base-256: big-endian, high bit of first byte is the marker.
        let mut v: u64 = (field[0] & 0x7f) as u64;
        for &b in &field[1..] {
            v = v
                .checked_mul(256)
                .and_then(|v| v.checked_add(b as u64))
                .unwrap_or(u64::MAX);
        }
        v
    } else {
        u64::from_str_radix(
            std::str::from_utf8(field)
                .unwrap_or("")
                .trim_end_matches([' ', '\0']),
            8,
        )
        .unwrap_or(0)
    }
}

struct Header {
    name: String,
    typeflag: u8,
    size: u64,
    linkname: String,
}

fn parse_header(block: &[u8]) -> Option<Header> {
    if block.iter().all(|&b| b == 0) {
        return None;
    }
    let name = std::str::from_utf8(&block[0..100])
        .unwrap_or("")
        .trim_end_matches('\0')
        .to_string();
    let typeflag = block[156];
    let size = octal_or_base256(&block[124..136]);
    let linkname = std::str::from_utf8(&block[157..257])
        .unwrap_or("")
        .trim_end_matches('\0')
        .to_string();
    Some(Header {
        name,
        typeflag,
        size,
        linkname,
    })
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
    let mut reader = GzDecoder::new(BufReader::with_capacity(1 << 20, in_file));

    let out_file = File::create(out_path)?;
    let mut encoder =
        zstd::stream::write::Encoder::new(BufWriter::with_capacity(1 << 20, out_file), 19)?;
    encoder.multithread(
        std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(2) as u32,
    )?;

    let mut entry_count: u64 = 0;
    let mut total_bytes: u64 = 0;
    let mut top_level_symlinks: Vec<(String, String)> = Vec::new();

    let mut data_blocks: u64 = 0; // data blocks left for the current entry
    let mut pending_name: String = String::new(); // GNU longname ('L') carry-over
    let mut zero_run = 0u32;
    let mut block = [0u8; BLOCK];

    loop {
        reader.read_exact(&mut block)?;
        encoder.write_all(&block)?;

        // Data blocks are consumed verbatim BEFORE zero-block detection:
        // all-zero payload blocks inside a file must not look like EOF.
        if data_blocks > 0 {
            data_blocks -= 1;
            continue;
        }

        if block.iter().all(|&b| b == 0) {
            zero_run += 1;
            if zero_run >= 2 {
                break; // end-of-archive marker: two consecutive zero headers
            }
            continue;
        }
        zero_run = 0;

        let Some(hdr) = parse_header(&block) else {
            continue;
        };

        if hdr.typeflag == b'L' {
            // GNU long name: the following data blocks carry the real name.
            let mut name_bytes = Vec::with_capacity(hdr.size as usize);
            let nblocks = hdr.size.div_ceil(BLOCK as u64);
            for _ in 0..nblocks {
                reader.read_exact(&mut block)?;
                encoder.write_all(&block)?;
                let take = std::cmp::min(hdr.size - name_bytes.len() as u64, BLOCK as u64) as usize;
                name_bytes.extend_from_slice(&block[..take]);
            }
            pending_name = String::from_utf8_lossy(&name_bytes)
                .trim_end_matches('\0')
                .to_string();
            continue;
        }

        // PAX extended headers (x/g) are metadata consumed transparently by
        // the extractor: exclude them from entryCount/totalBytes.
        if hdr.typeflag == b'x' || hdr.typeflag == b'g' {
            data_blocks = hdr.size.div_ceil(BLOCK as u64);
            continue;
        }

        let mut name = hdr.name.clone();
        if name.is_empty() && !pending_name.is_empty() {
            name = std::mem::take(&mut pending_name);
        }
        // GNU tar archives entries as "./<name>"; strip for top-level checks
        let norm = name.strip_prefix("./").unwrap_or(&name);
        if !norm.contains('/') && hdr.typeflag == b'2' {
            top_level_symlinks.push((norm.to_string(), hdr.linkname.clone()));
        }
        entry_count += 1;
        total_bytes += hdr.size;
        data_blocks = hdr.size.div_ceil(BLOCK as u64);

        if entry_count % 10000 == 0 {
            eprintln!("transcode: entries={entry_count} bytes={total_bytes}");
        }
    }

    let w = encoder.finish()?;
    let out_len = w.get_ref().metadata()?.len();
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
    let out_file = File::create(out)?;
    let mut encoder =
        zstd::stream::write::Encoder::new(BufWriter::with_capacity(1 << 20, out_file), 19)?;
    encoder.multithread(
        std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(2) as u32,
    )?;

    let mut entries: Vec<PathBuf> = Vec::new();
    for dir in XKB_DATA_DIRS {
        collect_entries(&src.join(dir), &mut entries)?;
    }
    entries.sort();

    let mut count: u64 = 0;
    let mut bytes: u64 = 0;
    for path in &entries {
        write_tar_entry(&mut encoder, src, path)?;
        count += 1;
        bytes += std::fs::metadata(path)?.len();
    }
    encoder.write_all(&[0u8; BLOCK * 2])?; // end-of-archive marker
    encoder.finish()?;
    eprintln!("pack-xkb: done entries={count} totalBytes={bytes}");
    Ok(())
}

fn collect_entries(dir: &Path, out: &mut Vec<PathBuf>) -> Result<(), Box<dyn std::error::Error>> {
    let mut stack = vec![dir.to_path_buf()];
    while let Some(current) = stack.pop() {
        let mut children: Vec<_> = std::fs::read_dir(&current)?.collect::<Result<_, _>>()?;
        children.sort_by_key(|e| e.file_name());
        for child in children {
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
) -> Result<(), Box<dyn std::error::Error>> {
    let rel = path.strip_prefix(src)?;
    let name = rel.to_string_lossy().replace('\\', "/");
    if name.len() >= 100 {
        return Err(format!("xkb entry name too long: {name}").into());
    }
    let is_dir = path.is_dir();
    let size = if is_dir {
        0
    } else {
        std::fs::metadata(path)?.len()
    };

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
        let mut buf = [0u8; 1 << 16];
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
    Ok(())
}
