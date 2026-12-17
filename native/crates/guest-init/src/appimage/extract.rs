use backhand::{FilesystemReader, InnerNode};
use std::collections::BTreeMap;
use std::fs::{self, File, Permissions};
use std::io::{self, BufReader, ErrorKind::InvalidData};
use std::os::unix::fs::{symlink, FileExt, PermissionsExt};
use std::path::{Component, Path, PathBuf};

// The Type 2 runtime ends at the later of the section table and its last section.
fn squashfs_offset(file: &File) -> io::Result<u64> {
    let mut elf = [0; 64];
    file.read_exact_at(&mut elf, 0)?;
    let field = |i: usize| u16::from_le_bytes([elf[i], elf[i + 1]]);
    let table = u64::from_le_bytes(elf[40..48].try_into().unwrap());
    let entry_size = u64::from(field(58));
    let count = u64::from(field(60));
    if &elf[..7] != b"\x7fELF\x02\x01\x01"
        || &elf[8..11] != b"AI\x02"
        || !matches!(field(16), 2 | 3) // ET_EXEC or ET_DYN
        || field(18) != 183 // EM_AARCH64
        || field(52) != 64
        || table < 64
        || entry_size != 64
        || count == 0
    {
        return Err(InvalidData.into());
    }

    let table_end = table.checked_add(entry_size * count).ok_or(InvalidData)?;
    let mut last = [0; 64];
    file.read_exact_at(&mut last, table_end - entry_size)?;
    let start = u64::from_le_bytes(last[24..32].try_into().unwrap());
    let size = u64::from_le_bytes(last[32..40].try_into().unwrap());
    let section_end = start.checked_add(size).ok_or(InvalidData)?;
    Ok(table_end.max(section_end))
}

// Resolve links in the image namespace: a symlink before `..` can change its meaning.
fn resolve_target(
    links: &BTreeMap<&Path, &Path>,
    parent: &mut PathBuf,
    target: &Path,
    remaining: &mut u8,
) -> io::Result<()> {
    *remaining = remaining.checked_sub(1).ok_or(InvalidData)?;
    for part in target.components() {
        match part {
            Component::CurDir => (),
            Component::ParentDir if parent.pop() => (),
            Component::Normal(name) => {
                parent.push(name);
                if let Some(next) = links.get(parent.as_path()) {
                    parent.pop();
                    resolve_target(links, parent, next, remaining)?;
                }
            }
            _ => return Err(InvalidData.into()),
        }
    }
    Ok(())
}

pub(super) fn unpack(file: File, directory: &Path) -> io::Result<()> {
    let offset = squashfs_offset(&file)?;
    let image = FilesystemReader::from_reader_with_offset(BufReader::new(file), offset)?;
    let mut links = BTreeMap::new();
    // Backhand lists the root first, then parents before children. Never merge entries.
    for node in image.files().skip(1) {
        let path = node.fullpath.strip_prefix("/").map_err(|_| InvalidData)?;
        if path.as_os_str().is_empty()
            || !path.components().all(|c| matches!(c, Component::Normal(_)))
        {
            return Err(InvalidData.into());
        }
        match &node.inner {
            InnerNode::Dir(_) => fs::create_dir(directory.join(path))?,
            InnerNode::File(data) => {
                let mut input = image.file(data).reader_checked()?;
                let mut output = File::create_new(directory.join(path))?;
                if io::copy(&mut input, &mut output)? != data.file_len() as u64 {
                    return Err(InvalidData.into());
                }
                let mode = u32::from(node.header.permissions) & 0o777;
                output.set_permissions(Permissions::from_mode(mode))?;
            }
            InnerNode::Symlink(link) => {
                if links.insert(path, link.link.as_path()).is_some() {
                    return Err(InvalidData.into());
                }
            }
            _ => return Err(InvalidData.into()),
        }
    }
    // Create links last, descendants before ancestors, so no write can traverse a link.
    for (&path, &target) in links.iter().rev() {
        let mut parent = path.parent().ok_or(InvalidData)?.to_owned();
        resolve_target(&links, &mut parent, target, &mut 40)?; // Linux symlink limit
        symlink(target, directory.join(path))?;
    }
    let app_run = fs::metadata(directory.join("AppRun"))?;
    if !app_run.is_file() || app_run.permissions().mode() & 0o100 == 0 {
        return Err(InvalidData.into());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use backhand::{FilesystemWriter, NodeHeader};

    #[test]
    fn extracts_after_last_section_and_follows_internal_app_run() -> io::Result<()> {
        let mut file = tempfile::tempfile()?;
        let mut elf = [0; 192];
        elf[..7].copy_from_slice(b"\x7fELF\x02\x01\x01");
        elf[8..11].copy_from_slice(b"AI\x02");
        elf[16] = 3;
        elf[18] = 183;
        elf[20] = 1;
        elf[40] = 64;
        elf[52] = 64;
        elf[58] = 64;
        elf[60] = 2;
        elf[128 + 24] = 192;
        elf[128 + 32] = 8;
        file.write_all_at(&elf, 0)?;

        let mut image = FilesystemWriter::default();
        let header = NodeHeader::new(0o6755, 0, 0, 0);
        image.push_dir("bin", header)?;
        image.push_file(&b"content"[..], "tool", header)?;
        image.push_symlink("../tool", "bin/start", header)?;
        image.push_symlink("bin/start", "AppRun", header)?;
        image.write_with_offset(&mut file, 200)?;

        let dir = tempfile::tempdir()?;
        unpack(file, dir.path())?;
        let entry = dir.path().join("AppRun");
        assert_eq!(fs::read(&entry)?, b"content");
        assert_eq!(fs::metadata(entry)?.permissions().mode() & 0o7777, 0o755);
        Ok(())
    }

    #[test]
    fn parent_after_link_cannot_escape() {
        let links = BTreeMap::from([(Path::new("bin/up"), Path::new(".."))]);
        let mut parent = PathBuf::from("bin");
        let target = Path::new("up/../outside");
        assert!(resolve_target(&links, &mut parent, target, &mut 40).is_err());
    }
}
