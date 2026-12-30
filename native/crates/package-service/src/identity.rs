use crate::{
    protocol::{Error, Result},
    socket::proc_uid,
};
use rustix::{
    fs::{open, Mode, OFlags},
    io::Errno,
    rand::{getrandom, GetRandomFlags},
};
use std::{
    fs::{self, File},
    io,
    os::{fd::AsRawFd, unix::fs::MetadataExt},
    path::Path,
};

pub fn token() -> Result<String> {
    fill(|bytes| getrandom(bytes, GetRandomFlags::NONBLOCK))
}
fn fill(mut read: impl FnMut(&mut [u8]) -> rustix::io::Result<usize>) -> Result<String> {
    let mut bytes = [0u8; 16];
    let mut remaining = bytes.as_mut_slice();
    while !remaining.is_empty() {
        match read(remaining) {
            Ok(n) if n != 0 && n <= remaining.len() => remaining = &mut remaining[n..],
            Err(Errno::INTR) => continue,
            _ => return Err(Error::new(7007, "transaction identity unavailable")),
        }
    }
    Ok(format!("tx-{:032x}", u128::from_be_bytes(bytes)))
}

const INSPECTION: Error = Error::new(7007, "lock_inspection_unavailable");
const CHANGED: Error = Error::new(7002, "lock_changed");
const RELEASE: Error = Error::new(7007, "lock_release_failed");

fn vanished(e: &io::Error) -> bool {
    matches!(e.raw_os_error(), Some(libc::ENOENT | libc::ESRCH))
}
fn inspect(owner: u32, file: &File) -> Result<()> {
    // Compare kernel fd links. Do not stat sockets, devices or anonymous objects.
    let fd = file.as_raw_fd();
    let target = fs::read_link(format!("/proc/self/fd/{fd}")).map_err(|_| INSPECTION)?;
    for process in fs::read_dir("/proc").map_err(|_| INSPECTION)? {
        let process = process.map_err(|_| INSPECTION)?;
        let Some(pid) = process
            .file_name()
            .to_str()
            .and_then(|s| s.parse::<u32>().ok())
        else {
            continue;
        };
        if proc_uid(&process.path().join("status")) != Some(owner) {
            continue;
        }
        let entries = match fs::read_dir(process.path().join("fd")) {
            Ok(d) => d,
            Err(e) if vanished(&e) => continue,
            Err(_) => return Err(INSPECTION),
        };
        for entry in entries {
            let entry = entry.map_err(|_| INSPECTION)?;
            if pid == std::process::id()
                && entry
                    .file_name()
                    .to_str()
                    .and_then(|s| s.parse::<i32>().ok())
                    == Some(fd)
            {
                continue;
            }
            match fs::read_link(entry.path()) {
                Ok(path) if path == target => return Err(Error::new(7002, "lock_in_use")),
                Err(e) if !vanished(&e) => return Err(INSPECTION),
                _ => (),
            }
        }
    }
    Ok(())
}

pub fn release_unused_lock(path: &Path, owner: u32) -> Result<()> {
    let identity = |m: fs::Metadata| (m.dev(), m.ino());
    let current = || match fs::symlink_metadata(path) {
        Ok(m) => Ok(Some(identity(m))),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(_) => Err(RELEASE),
    };
    let Some(before) = current()? else {
        return Ok(());
    };
    // ALPM locks can be mode 0000. Keep the inode pinned until the final decision.
    let file = match open(
        path,
        OFlags::PATH | OFlags::NOFOLLOW | OFlags::CLOEXEC,
        Mode::empty(),
    ) {
        Ok(fd) => File::from(fd),
        Err(Errno::NOENT) => return Ok(()),
        Err(_) => return Err(INSPECTION),
    };
    if identity(file.metadata().map_err(|_| INSPECTION)?) != before {
        return Err(CHANGED);
    }
    inspect(owner, &file)?;
    let Some(after) = current()? else {
        return Ok(());
    };
    if before != after {
        return Err(CHANGED);
    }
    match fs::remove_file(path) {
        Ok(()) => Ok(()),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(()),
        Err(e) if e.kind() == io::ErrorKind::PermissionDenied => {
            Err(Error::new(7007, "lock_release_permission_denied"))
        }
        Err(_) => Err(RELEASE),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn short_entropy_does_not_reuse_a_previous_identity() {
        let mut n = 0u8;
        let id = fill(|bytes| {
            n += 1;
            if n == 1 {
                return Err(Errno::INTR);
            }
            bytes[0] = n - 2;
            Ok(1)
        })
        .unwrap();
        assert_eq!(id, "tx-000102030405060708090a0b0c0d0e0f");
        for status in [Ok(0), Ok(17), Err(Errno::AGAIN), Err(Errno::IO)] {
            assert!(fill(|_| status).is_err());
        }
        assert_ne!(token().unwrap(), token().unwrap());
    }
    #[test]
    fn lock_is_held_by_self_or_child_until_last_fd_closes() {
        use std::{
            os::unix::{fs::OpenOptionsExt, net::UnixStream},
            process::{Command, Stdio},
        };
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("db.lck");
        let file = File::options()
            .create_new(true)
            .write(true)
            .mode(0)
            .open(&path)
            .unwrap();
        let repair = || release_unused_lock(&path, crate::socket::real_uid());
        let held = Err(Error::new(7002, "lock_in_use"));
        assert_eq!(repair(), held);
        let mut child = Command::new("cat")
            .stdin(Stdio::piped())
            .stdout(file)
            .spawn()
            .unwrap();
        let other = repair();
        drop(child.stdin.take());
        assert!(child.wait().unwrap().success());
        assert_eq!(other, held);
        assert!(path.exists());
        let _sockets = UnixStream::pair().unwrap();
        let _dev = File::open("/dev/null").unwrap();
        repair().unwrap();
        assert!(!path.exists());
        repair().unwrap();
    }
}
