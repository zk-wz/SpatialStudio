use super::{directory, Cache};
use std::ffi::OsStr;
use std::fs;
use std::io::{self, ErrorKind};
use std::os::unix::ffi::OsStrExt;
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};

const OWNER: &str = "X-SpatialStudio-AppImage=true";

struct Registration {
    desktop: PathBuf,
    image: PathBuf,
}

impl Registration {
    fn new(home: &Path, id: &str) -> io::Result<Self> {
        if id.len() > 200
            || id.contains("..")
            || !id.starts_with(|c: char| c.is_ascii_alphanumeric())
            || !id
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || ".-_+".contains(c))
        {
            return Err(ErrorKind::InvalidData.into());
        }
        Ok(Self {
            desktop: directory(home, ".local/share/applications")?.join(format!("{id}.desktop")),
            image: directory(home, "Applications")?.join(format!("{id}.AppImage")),
        })
    }

    fn owned(&self) -> io::Result<bool> {
        let stat = match self.desktop.symlink_metadata() {
            Err(e) if e.kind() == ErrorKind::NotFound => return Ok(false),
            other => other?,
        };
        if stat.is_file() && stat.len() <= 65536 {
            let text = fs::read_to_string(&self.desktop)?;
            let exec = self.exec_line();
            let target = format!("TryExec={}", self.image.display());
            let mut section = text
                .lines()
                .skip_while(|s| *s != "[Desktop Entry]")
                .skip(1)
                .take_while(|s| !s.starts_with('['));
            if section.clone().any(|s| s == OWNER)
                && section.clone().find(|s| s.starts_with("Exec=")) == Some(exec.as_str())
                && section.find(|s| s.starts_with("TryExec=")) == Some(target.as_str())
            {
                return Ok(true);
            }
        }
        Err(ErrorKind::AlreadyExists.into())
    }

    fn exec_line(&self) -> String {
        format!("Exec=\"{}\" %F", self.image.display())
    }

    fn prepare_menu(&self, entry: &Path, mut menu: String) -> io::Result<PathBuf> {
        menu.push_str(&format!(
            "{}\nTryExec={}\n",
            self.exec_line(),
            self.image.display()
        ));
        if menu.len() > 65536 {
            return Err(ErrorKind::InvalidData.into());
        }
        let prepared = entry.join("menu");
        fs::write(&prepared, menu)?;
        Ok(prepared)
    }
}

// Use presentation fields only. Never copy Exec, actions or a path from the
// supplied desktop file into a command, even for a user-confirmed import.
fn desktop(app: &Path) -> io::Result<(String, String)> {
    let mut entries = fs::read_dir(app)?
        .filter_map(|f| f.ok().map(|e| e.path()))
        .filter(|p| p.extension() == Some(OsStr::new("desktop")));
    let file = entries.next().ok_or(ErrorKind::InvalidData)?;
    let meta = file.metadata()?;
    if entries.next().is_some() || !meta.is_file() || meta.len() > 65536 {
        return Err(ErrorKind::InvalidData.into());
    }
    let id = file
        .file_stem()
        .and_then(OsStr::to_str)
        .ok_or(ErrorKind::InvalidData)?;
    let text = fs::read_to_string(&file)?;
    let mut menu = format!("[Desktop Entry]\nType=Application\n{OWNER}\n");
    let mut named = false;
    for line in text
        .lines()
        .map(str::trim)
        .skip_while(|s| *s != "[Desktop Entry]")
        .skip(1)
    {
        if line.starts_with('[') {
            break;
        }
        let Some((key, value)) = line.split_once('=') else {
            continue;
        };
        if value.trim().is_empty() || value.len() > 8192 || line.chars().any(char::is_control) {
            continue;
        }
        if matches!(
            key,
            "Name"
                | "Comment"
                | "Categories"
                | "Keywords"
                | "StartupWMClass"
                | "X-AppImage-Version"
        ) || ((key.starts_with("Name[") || key.starts_with("Comment["))
            && key.ends_with(']')
            && key.len() < 64)
        {
            named |= key == "Name";
            menu.push_str(line);
            menu.push('\n');
        }
    }
    if !named {
        return Err(ErrorKind::InvalidData.into());
    }
    if let Some(icon) = [app.join(".DirIcon"), app.join(format!("{id}.png"))]
        .iter()
        .filter_map(|p| p.canonicalize().ok())
        .find(|p| {
            p.starts_with(app)
                && p.extension() == Some(OsStr::new("png"))
                && p.is_file()
                && p.to_str().is_some_and(|v| !v.chars().any(char::is_control))
        })
    {
        menu.push_str(&format!("Icon={}\n", icon.display()));
    }
    Ok((id.to_owned(), menu))
}

pub(super) fn import(cache: &Cache, home: &Path, incoming: &Path) -> io::Result<()> {
    if incoming.parent() != Some(home)
        || !incoming
            .file_name()
            .and_then(OsStr::to_str)
            .is_some_and(|name| name.starts_with(".appimage-") && name.ends_with(".part"))
        || !incoming.symlink_metadata()?.is_file()
    {
        return Err(ErrorKind::InvalidInput.into());
    }
    let entry = cache.prepare(incoming)?;
    let result = publish(home, incoming, &entry);
    if result.is_err() {
        let _ = fs::remove_dir_all(entry);
    } else {
        let _ = cache.prune();
    }
    result
}

// A built-in updater can replace the image without entering the importer.
// Regenerate only our own menu, once per generation, without moving the image.
pub(super) fn refresh(home: &Path, image: &Path, entry: &Path) -> io::Result<bool> {
    if image.parent() != Some(home.join("Applications").as_path())
        || image.extension() != Some(OsStr::new("AppImage"))
    {
        return Ok(false);
    }
    let Some(id) = image.file_stem().and_then(OsStr::to_str) else {
        return Ok(false);
    };
    if !home
        .join(".local/share/applications")
        .join(format!("{id}.desktop"))
        .is_file()
    {
        return Ok(false);
    }
    let reg = Registration::new(home, id)?;
    match reg.owned() {
        Ok(true) => (),
        Ok(false) => return Ok(false),
        Err(e) if e.kind() == ErrorKind::AlreadyExists => return Ok(false),
        Err(e) => return Err(e),
    }
    let (new_id, menu) = desktop(&entry.join("AppDir"))?;
    if new_id != id {
        return Ok(false);
    }
    fs::rename(reg.prepare_menu(entry, menu)?, reg.desktop)?;
    fs::write(entry.join("managed"), [])?;
    Ok(true)
}

fn publish(home: &Path, incoming: &Path, entry: &Path) -> io::Result<()> {
    let (id, menu) = desktop(&entry.join("AppDir"))?;
    let reg = Registration::new(home, &id)?;
    let update = reg.owned()?;
    match reg.image.symlink_metadata() {
        Ok(meta) if !update || !meta.is_file() => return Err(ErrorKind::AlreadyExists.into()),
        Err(error) if error.kind() != ErrorKind::NotFound => return Err(error),
        _ => (),
    }
    if !update
        && ["/usr/share/applications", "/usr/local/share/applications"]
            .iter()
            .any(|dir| Path::new(dir).join(format!("{id}.desktop")).exists())
    {
        return Err(ErrorKind::AlreadyExists.into());
    }
    let prepared = reg.prepare_menu(entry, menu)?;
    fs::set_permissions(incoming, fs::Permissions::from_mode(0o700))?;
    fs::write(entry.join("source"), reg.image.as_os_str().as_bytes())?;
    fs::write(entry.join("managed"), [])?;
    // Publish the executable atomically; an update never takes a working
    // executable out of service. The previous menu uses exactly the same Exec.
    fs::rename(incoming, &reg.image)?;
    if let Err(e) = fs::rename(prepared, &reg.desktop) {
        if !update {
            fs::rename(&reg.image, incoming)?;
        }
        return Err(e);
    }
    Ok(())
}

pub(super) fn remove(cache: &Cache, home: &Path, id: &OsStr) -> io::Result<()> {
    let reg = Registration::new(home, id.to_str().ok_or(ErrorKind::InvalidInput)?)?;
    if !reg.owned()? || !reg.image.symlink_metadata()?.is_file() {
        return Err(ErrorKind::InvalidInput.into());
    }
    fs::remove_file(reg.image)?;
    fs::remove_file(reg.desktop)?;
    cache.prune()
}
