//! Opt-in desktop library paths. Runs once in the new image before handing
//! over to the dynamic linker, never in a signal handler or a shared vfork VM.
use core::{ffi::CStr, ptr, slice};

const SCOPE: &[u8] = b"SPATIAL_APP_LIBRARY_SCOPE=";
const SEARCH: &[u8] = b"LD_LIBRARY_PATH=";
const PRELOAD: &[u8] = b"LD_PRELOAD=";

fn inside(path: &[u8], root: &[u8]) -> bool {
    path.strip_prefix(root)
        .is_some_and(|tail| tail.is_empty() || tail.starts_with(b"/"))
}

fn parent(path: &[u8]) -> Option<&[u8]> {
    path.iter().rposition(|&c| c == b'/').map(|n| &path[..n])
}

fn private_root<'a>(program: &'a [u8], paths: &[u8], home: &[u8]) -> Option<&'a [u8]> {
    let mut dir = parent(program)?;
    if dir.ends_with(b"/bin") || dir.ends_with(b"/libexec") {
        dir = parent(dir)?;
    }
    let local = !home.is_empty()
        && dir.strip_prefix(home).is_some_and(|relative| {
            relative.starts_with(b"/.local/opt/") || relative.starts_with(b"/.local/lib/")
        });
    if !(local
        || dir.starts_with(b"/opt/")
        || dir.starts_with(b"/usr/lib/")
        || dir.starts_with(b"/usr/local/lib/"))
    {
        return None;
    }
    // A shared system path or an unrelated SDK is not evidence of ownership.
    paths
        .split(|&b| b == b':' || b == b';')
        .any(|p| inside(p, dir))
        .then_some(dir)
}

fn list(entry: &[u8]) -> Option<(&[u8], u8)> {
    for (key, extra) in [
        (SEARCH, b';'),
        (PRELOAD, b' '),
        (b"GTK_PATH=", b':'),
        (b"QT_PLUGIN_PATH=", b':'),
        (b"QT_QPA_PLATFORM_PLUGIN_PATH=", b':'),
    ] {
        if entry.starts_with(key) {
            return Some((key, extra));
        }
    }
    None
}

// Retain unrelated entries in order, including intentional empty path elements.
// Removing the last entry must unset the key, not add the current directory.
fn retain(paths: &mut [u8], extra: u8, root: &[u8], inherited: &[u8]) -> Option<usize> {
    let mut start = 0;
    let mut written = None;
    for end in 0..=paths.len() {
        if end < paths.len() && paths[end] != b':' && paths[end] != extra {
            continue;
        }
        let part = &paths[start..end];
        let old_preload = !part.is_empty()
            && !inherited.is_empty()
            && inherited
                .split(|&c| c == b':' || c == b' ')
                .any(|old| old == part);
        if !old_preload && !inside(part, root) {
            let mut offset = written.unwrap_or(0);
            if written.is_some() {
                paths[offset] = paths[start - 1];
                offset += 1;
            }
            paths.copy_within(start..end, offset);
            written = Some(offset + end - start);
        }
        start = end + 1;
    }
    written
}

// The kernel copied each string into the new process. Only compact the new
// guest stack's pointer vector, leaving the parent's environment untouched.
pub(crate) unsafe fn prepare(program: *const u8, env: &mut [*const u8]) -> usize {
    let bytes = |p: *const u8| CStr::from_ptr(p.cast()).to_bytes();
    let Some(mut slot) = env.iter().position(|&p| bytes(p).starts_with(SCOPE)) else {
        return env.len();
    };
    let image = bytes(program);
    // ':' cannot occur in a single LD_LIBRARY_PATH element. Keep the
    // original preload list separate from later destination additions.
    let scope = &bytes(env[slot])[SCOPE.len()..];
    let mut parts = scope.splitn(2, |&b| b == b':');
    let root = parts.next().unwrap_or_default();
    let preloads = parts.next().unwrap_or_default();
    if root.starts_with(b"/") {
        if inside(image, root) {
            return env.len();
        }
        let mut count = 0;
        for i in 0..env.len() {
            let entry = bytes(env[i]);
            if i == slot {
                slot = count;
                env[count] = env[i];
            } else if let Some((key, extra)) = list(entry) {
                let len = entry.len() - key.len();
                let values = slice::from_raw_parts_mut(env[i].cast_mut().add(key.len()), len);
                let kept = retain(
                    values,
                    extra,
                    root,
                    if key == PRELOAD { preloads } else { &[] },
                );
                values[kept.unwrap_or(0)..].fill(0);
                if kept.is_none() {
                    continue;
                }
                env[count] = env[i];
            } else {
                env[count] = env[i];
            }
            count += 1;
        }
        // Keep the opt-in marker writable like the other environment strings.
        let length = scope.len();
        let marker = env[slot].cast_mut().add(SCOPE.len());
        marker.write(b'1');
        ptr::write_bytes(marker.add(1), 0, length);
        return begin(image, &mut env[..count], slot);
    }
    begin(image, env, slot)
}

unsafe fn begin(image: &[u8], env: &mut [*const u8], slot: usize) -> usize {
    let value = |key: &[u8]| {
        env.iter()
            .find_map(|&p| CStr::from_ptr(p.cast()).to_bytes().strip_prefix(key))
    };
    let Some(paths) = value(SEARCH) else {
        return env.len();
    };
    if let Some(owner) = private_root(image, paths, value(b"HOME=").unwrap_or_default()) {
        // One process-lifetime environment string, just like the loader's AT_EXECFN.
        let preloads = value(PRELOAD).unwrap_or_default();
        let end = SCOPE.len() + owner.len();
        let n = end + usize::from(!preloads.is_empty()) + preloads.len();
        let tag = libc::malloc(n + 1).cast::<u8>();
        if tag.is_null() {
            crate::fail(b"library scope\0".as_ptr());
        }
        ptr::copy_nonoverlapping(SCOPE.as_ptr(), tag, SCOPE.len());
        ptr::copy_nonoverlapping(owner.as_ptr(), tag.add(SCOPE.len()), owner.len());
        if !preloads.is_empty() {
            tag.add(end).write(b':');
            ptr::copy_nonoverlapping(preloads.as_ptr(), tag.add(end + 1), preloads.len());
        }
        tag.add(n).write(0);
        env[slot] = tag;
    }
    env.len()
}
