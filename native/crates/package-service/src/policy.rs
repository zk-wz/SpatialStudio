use crate::{
    protocol::{Error, Result},
    socket::{wait, TIMEOUT},
};
use rustix::event::PollFlags;
use std::{
    ffi::CString,
    fs::{File, Permissions},
    io::{self, Read, Write},
    os::unix::{
        ffi::OsStrExt,
        fs::{OpenOptionsExt, PermissionsExt},
    },
    path::Path,
    process::{Command, Stdio},
    time::Instant,
};
use tempfile::NamedTempFile;

const LIMIT: usize = 128 * 1024;
const INVALID: io::ErrorKind = io::ErrorKind::InvalidData;

#[derive(PartialEq, Eq, Debug, Default, Clone)]
pub struct Policy {
    pub packages: Vec<CString>,
    pub groups: Vec<CString>,
}
impl Policy {
    pub fn load(root: &Path) -> Result<Self> {
        let query = |key| query(root, key).map_err(|_| Error::POLICY);
        Ok(Self {
            packages: query("IgnorePkg")?,
            groups: query("IgnoreGroup")?,
        })
    }
}

// Use pacman's own Include/glob expansion. Neither shell evaluation nor reading
// pacman stdout can reproduce the effective IgnorePkg / IgnoreGroup directives.
fn query(root: &Path, key: &str) -> io::Result<Vec<CString>> {
    let mut child = Command::new("/usr/bin/pacman-conf")
        .arg("--config")
        .arg(root.join("etc/pacman.conf"))
        .arg("--rootdir")
        .arg(root)
        .arg(key)
        .stdin(Stdio::null())
        .stderr(Stdio::null())
        .stdout(Stdio::piped())
        .spawn()?;
    let mut pipe = child.stdout.take().unwrap();
    let deadline = Instant::now() + TIMEOUT;
    let mut bytes = Vec::new();
    let result = (|| -> io::Result<()> {
        let mut buf = [0; 4096];
        loop {
            if Instant::now() >= deadline {
                return Err(io::ErrorKind::TimedOut.into());
            }
            wait(&pipe, PollFlags::IN, Some(deadline))?;
            let n = match pipe.read(&mut buf) {
                Ok(0) => return Ok(()),
                Ok(n) => n,
                Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
                Err(e) => return Err(e),
            };
            if bytes.len() + n >= LIMIT {
                return Err(INVALID.into());
            }
            bytes.extend_from_slice(&buf[..n]);
        }
    })();
    drop(pipe);
    if result.is_err() {
        let _ = child.kill();
    }
    let status = child.wait()?;
    result?;
    if !status.success() {
        return Err(INVALID.into());
    }
    bytes
        .split(|b| matches!(b, b' ' | b'\t' | b'\r' | b'\n'))
        .filter(|s| !s.is_empty())
        .map(|token| {
            if token.len() > 255 {
                return Err(INVALID.into());
            }
            Ok(CString::new(token)?)
        })
        .collect()
}

fn read(path: &Path) -> io::Result<Option<(Vec<u8>, u32)>> {
    let mut file = match File::options()
        .read(true)
        .custom_flags(libc::O_NONBLOCK | libc::O_NOFOLLOW)
        .open(path)
    {
        Ok(file) => file,
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(None),
        Err(e) => return Err(e),
    };
    let m = file.metadata()?;
    if !m.is_file() || m.len() > LIMIT as u64 {
        return Err(INVALID.into());
    }
    let mut bytes = vec![0; m.len() as usize];
    file.read_exact(&mut bytes)?;
    if bytes.contains(&0) {
        return Err(INVALID.into());
    }
    Ok(Some((bytes, m.permissions().mode() & 0o777)))
}

fn write(path: &Path, body: &[u8], mode: u32) -> io::Result<()> {
    if body.len() > LIMIT {
        return Err(INVALID.into());
    }
    let mut file = NamedTempFile::new_in(path.parent().unwrap())?;
    file.as_file()
        .set_permissions(Permissions::from_mode(mode))?;
    file.write_all(body)?;
    file.as_file().sync_all()?;
    let (out, tmp) = file.into_parts();
    drop(out);
    tmp.persist(path)?;
    Ok(())
}

fn include(path: &Path, rule: &[u8], optional: bool) -> io::Result<()> {
    let Some((mut body, mode)) = read(path)? else {
        return if optional {
            Ok(())
        } else {
            Err(io::ErrorKind::NotFound.into())
        };
    };
    let mut options = false;
    let mut insert = None;
    let mut offset = 0;
    for raw in body.split_inclusive(|b| *b == b'\n') {
        offset += raw.len();
        let line = raw.split(|b| *b == b'#').next().unwrap().trim_ascii();
        if line.starts_with(b"[") {
            options = line == b"[options]";
            if options {
                insert.get_or_insert(offset);
            }
        } else if options
            && line
                .strip_prefix(b"Include")
                .and_then(|s| s.trim_ascii_start().strip_prefix(b"="))
                .map(<[u8]>::trim_ascii_start)
                == Some(rule)
        {
            return Ok(());
        }
    }
    let position = insert.ok_or(INVALID)?;
    let mut add = Vec::new();
    if !body[..position].ends_with(b"\n") {
        add.push(b'\n');
    }
    add.extend_from_slice(b"Include = ");
    add.extend_from_slice(rule);
    add.push(b'\n');
    body.splice(position..position, add);
    write(path, &body, mode)
}

pub fn record(root: &Path, missing: &[&str]) -> io::Result<()> {
    let target = root.join("etc/pacman.d/spatialstudio-ignore.conf");
    let original = read(&target)?;
    let create = original.is_none();
    let (mut body, mode) = original.unwrap_or_else(|| {
        (
            b"# SpatialStudio application-centre upgrade exclusions\n".to_vec(),
            0o644,
        )
    });
    if !missing.is_empty() {
        if !body.is_empty() && !body.ends_with(b"\n") {
            body.push(b'\n');
        }
        body.extend_from_slice(b"IgnorePkg =");
        for name in missing {
            body.push(b' ');
            body.extend_from_slice(name.as_bytes());
        }
        body.push(b'\n');
    }
    if create || !missing.is_empty() {
        write(&target, &body, mode)?;
    }
    let rule = target.as_os_str().as_bytes();
    include(&root.join("etc/pacman.conf"), rule, false)?;
    include(
        &root.join("etc/spatialdesktop/appcenter-pacman.conf"),
        rule,
        true,
    )
}

pub fn source(path: &Path) -> Result<Option<CString>> {
    const PREFIX: &str = "file:///usr/local/share/spatialdesktop/appcenter/repos/";
    const BAD: Error = Error::new(7001, "invalid appcenter source");
    let Ok(file) = File::open(path) else {
        return Ok(None);
    };
    let mut text = String::new();
    file.take(256).read_to_string(&mut text).map_err(|_| BAD)?;
    let url = text.trim_end_matches(['\r', '\n']);
    let id = url
        .strip_prefix(PREFIX)
        .and_then(|s| s.strip_suffix("/repo"))
        .ok_or(BAD)?;
    if text.len() >= 256
        || !matches!(&text[url.len()..], "" | "\r" | "\r\n" | "\n")
        || !(1..=80).contains(&id.len())
        || id.contains("..")
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"-_.".contains(&b))
    {
        return Err(BAD);
    }
    CString::new(url).map(Some).map_err(|_| BAD)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    #[test]
    fn user_rules_and_comments_survive_repeated_recording() {
        let tmp = tempfile::tempdir().unwrap();
        let root = tmp.path();
        fs::create_dir_all(root.join("etc/pacman.d")).unwrap();
        fs::create_dir_all(root.join("etc/spatialdesktop")).unwrap();
        let path = root.join("etc/pacman.conf");
        fs::write(
            &path,
            "# keep\n[options]\n# existing\nIgnorePkg = a-*\nIgnoreGroup = local\n",
        )
        .unwrap();
        fs::write(
            root.join("etc/spatialdesktop/appcenter-pacman.conf"),
            "[options]",
        )
        .unwrap();
        record(root, &["sample"]).unwrap();
        let before = fs::read(&path).unwrap();
        let policy = Policy::load(root).unwrap();
        assert_eq!(policy.groups[0].as_bytes(), b"local");
        for name in ["a-*", "sample"] {
            assert!(policy.packages.contains(&CString::new(name).unwrap()));
        }
        record(root, &[]).unwrap();
        assert_eq!(before, fs::read(&path).unwrap());
        assert!(before.starts_with(b"# keep\n[options]\n"));
        assert!(before
            .windows(b"# existing\nIgnorePkg = a-*".len())
            .any(|s| s == b"# existing\nIgnorePkg = a-*"));
        let extra =
            fs::read_to_string(root.join("etc/spatialdesktop/appcenter-pacman.conf")).unwrap();
        assert!(extra.starts_with("[options]\nInclude = "));
    }
}
