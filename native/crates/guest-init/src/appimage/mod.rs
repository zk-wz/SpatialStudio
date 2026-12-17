//! Type 2 AppImages in an ordinary guest process. No mount, resident daemon or
//! execution of package code during import. Third-party installers own their files.
mod extract;
mod install;
#[cfg(test)]
mod tests;

use std::env;
use std::ffi::{OsStr, OsString};
use std::fs::{self, File, Metadata};
use std::io::{self, ErrorKind};
use std::os::unix::ffi::OsStrExt;
use std::os::unix::fs::MetadataExt;
use std::os::unix::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::Command;

pub(crate) fn dispatch() -> Option<i32> {
    let mut args = env::args_os().skip(1);
    let mode = args.next()?;
    let action = mode.to_str()?;
    if !matches!(
        action,
        "appimage-run" | "appimage-install" | "appimage-remove"
    ) {
        return None;
    }
    let result = (|| {
        let home = env::var_os("HOME")
            .map(PathBuf::from)
            .filter(|p| p.is_absolute())
            .ok_or_else(|| io::Error::other("no guest home"))?;
        let target = args.next().ok_or(ErrorKind::InvalidInput)?;
        let cache = Cache::open(&home)?;
        match action {
            "appimage-run" => run(cache, &home, &target, args),
            "appimage-install" => install::import(&cache, &home, Path::new(&target)),
            _ => install::remove(&cache, &home, &target),
        }
    })();
    Some(match result {
        Ok(()) => 0,
        Err(error) => {
            eprintln!("{action}: {error}");
            match error.kind() {
                ErrorKind::InvalidData | ErrorKind::InvalidInput | ErrorKind::UnexpectedEof => 65,
                ErrorKind::AlreadyExists => 73,
                _ => 1,
            }
        }
    })
}

fn run(
    cache: Cache,
    home: &Path,
    path: &OsStr,
    mut args: impl Iterator<Item = OsString>,
) -> io::Result<()> {
    let image = fs::canonicalize(path)?;
    let original = args.next().unwrap_or_else(|| path.to_owned());
    let nested = cache.release_inherited_lease();
    let entry = cache.prepare(&image)?;
    let managed = entry.join("managed").is_file() || install::refresh(home, &image, &entry)?;
    // Keep this generation alive across AppRun and its descendants, even if an
    // updater replaces the source while a window is still loading resources.
    let lease = File::open(&entry)?;
    lease.lock_shared()?;
    drop(cache);
    let app = entry.join("AppDir");
    let mut command = Command::new(app.join("AppRun"));
    command
        .arg0(&original)
        .args(args)
        .env("APPDIR", app)
        .env("APPIMAGE", &image)
        .env("ARGV0", original)
        .env("OWD", env::current_dir()?)
        .env_remove("TARGET_APPIMAGE")
        .env_remove("APPIMAGE_EXTRACT_AND_RUN");
    if managed {
        command.env("DESKTOPINTEGRATION", "1");
    } else if nested {
        command.env_remove("DESKTOPINTEGRATION");
    }
    use std::os::fd::AsRawFd;
    command.env("SPATIAL_APPIMAGE_LEASE", lease.as_raw_fd().to_string());
    // SAFETY: lease is open in this single-threaded helper until exec or failure.
    if unsafe { libc::fcntl(lease.as_raw_fd(), libc::F_SETFD, 0) } < 0 {
        return Err(io::Error::last_os_error());
    }
    Err(command.exec())
}

// All components are fixed by the integration, never taken from an archive.
fn directory(home: &Path, relative: &str) -> io::Result<PathBuf> {
    let mut dir = home.to_path_buf();
    for part in relative.split('/') {
        dir.push(part);
        match fs::create_dir(&dir) {
            Err(e) if e.kind() == ErrorKind::AlreadyExists && dir.symlink_metadata()?.is_dir() => {
                ()
            }
            result => result?,
        }
    }
    Ok(dir)
}

// Installer updates use atomic renames. A rename preserves this key; a new
// inode or an in-place write invalidates it without rehashing the whole image.
fn generation(m: &Metadata) -> String {
    format!(
        "v1-{:x}-{:x}-{:x}-{:x}-{:x}",
        m.dev(),
        m.ino(),
        m.len(),
        m.mtime(),
        m.mtime_nsec()
    )
}

struct Cache {
    root: PathBuf,
    _guard: File,
}

impl Cache {
    fn open(home: &Path) -> io::Result<Self> {
        let root = directory(home, ".cache/spatialstudio/appimage")?;
        let guard = File::open(&root)?;
        guard.lock()?;
        Ok(Self {
            root,
            _guard: guard,
        })
    }

    // A launcher restart or a second AppImage must not pin every ancestor.
    // Only close our own cache directory descriptor, never a reused fd.
    fn release_inherited_lease(&self) -> bool {
        let Some(fd) = env::var("SPATIAL_APPIMAGE_LEASE")
            .ok()
            .and_then(|v| v.parse::<i32>().ok())
            .filter(|&fd| fd > 2)
        else {
            return false;
        };
        let Ok(dir) = fs::read_link(format!("/proc/self/fd/{fd}")) else {
            return false;
        };
        if dir.parent() != Some(&self.root)
            || !dir
                .file_name()
                .is_some_and(|n| n.as_bytes().starts_with(b"v1-"))
        {
            return false;
        }
        // SAFETY: verified inherited descriptor in this single-threaded helper.
        unsafe {
            libc::close(fd);
        }
        true
    }

    fn prepare(&self, image: &Path) -> io::Result<PathBuf> {
        let file = File::open(image)?;
        let initial = file.metadata()?;
        if !initial.is_file() {
            return Err(ErrorKind::InvalidData.into());
        }
        let stamp = generation(&initial);
        let entry = self.root.join(&stamp);
        if entry.join("AppDir/AppRun").is_file() {
            return Ok(entry);
        }
        self.prune()?;
        let work = self.root.join(".unpack");
        let app = work.join("AppDir");
        fs::create_dir(&work)?;
        let publish = || {
            fs::create_dir(&app)?;
            extract::unpack(file, &app)?;
            if generation(&image.metadata()?) != stamp {
                return Err(io::Error::other("image changed during extraction"));
            }
            fs::write(work.join("source"), image.as_os_str().as_bytes())?;
            fs::rename(&work, &entry)
        };
        if let Err(error) = publish() {
            let _ = fs::remove_dir_all(&work);
            return Err(error);
        }
        Ok(entry)
    }

    fn prune(&self) -> io::Result<()> {
        for item in fs::read_dir(&self.root)? {
            let item = item?;
            let path = item.path();
            let name = item.file_name();
            if !item.file_type()?.is_dir() {
                continue;
            }
            if name == ".unpack" {
                fs::remove_dir_all(path)?;
            } else if name.as_bytes().starts_with(b"v1-") {
                let origin = path.join("source");
                if !origin
                    .symlink_metadata()
                    .is_ok_and(|m| m.is_file() && m.len() <= 4096)
                {
                    continue;
                }
                let source = fs::read(origin)?;
                let current = fs::metadata(OsStr::from_bytes(&source));
                let stale = match current {
                    Ok(m) => {
                        generation(&m).as_bytes() != name.as_bytes()
                            || !path.join("AppDir/AppRun").is_file()
                    }
                    Err(e) => e.kind() == ErrorKind::NotFound,
                };
                if stale {
                    let lease = File::open(&path)?;
                    if lease.try_lock().is_ok() {
                        fs::remove_dir_all(&path)?;
                    }
                }
            }
        }
        Ok(())
    }
}
