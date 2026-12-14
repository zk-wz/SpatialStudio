//! Sealed FD transport; parsing is restricted to Android isolated UID.
use jni::objects::{JByteArray, JObject};
use jni::sys::{jint, jlongArray};
use jni::JNIEnv;
use std::io::Write;
use std::os::fd::{FromRawFd, IntoRawFd, OwnedFd};
use std::os::unix::fs::FileExt;
use std::sync::OnceLock;

#[cfg(target_os = "android")]
#[path = "clipboard_raster.rs"]
mod clipboard_raster;

const SEALS: i32 = libc::F_SEAL_SEAL | libc::F_SEAL_SHRINK | libc::F_SEAL_GROW | libc::F_SEAL_WRITE;

fn sealed_file(fd: i32, maximum: usize) -> Option<std::fs::File> {
    let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
    if copy < 0 {
        return None;
    }
    let file = unsafe { std::fs::File::from_raw_fd(copy) };
    let size = file.metadata().ok()?.len();
    let seals = unsafe { libc::fcntl(copy, libc::F_GET_SEALS) };
    if size == 0 || size > maximum as u64 || seals < 0 || seals & SEALS != SEALS {
        return None;
    }
    Some(file)
}

fn make_sealed(bytes: &[u8]) -> Option<OwnedFd> {
    let fd = unsafe {
        libc::memfd_create(
            c"image-transfer".as_ptr(),
            libc::MFD_CLOEXEC | libc::MFD_ALLOW_SEALING,
        )
    };
    if fd < 0 {
        return None;
    }
    let mut file = unsafe { std::fs::File::from_raw_fd(fd) };
    file.write_all(bytes).ok()?;
    if unsafe { libc::fcntl(fd, libc::F_ADD_SEALS, SEALS) } != 0 {
        return None;
    }
    Some(file.into())
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageCreateInput(
    env: JNIEnv,
    _this: JObject,
    input: JByteArray,
) -> jint {
    let Ok(length) = env.get_array_length(&input) else {
        return -1;
    };
    if length <= 0 || length as usize > image_decoder::MAX_INPUT {
        return -1;
    }
    let Ok(bytes) = env.convert_byte_array(&input) else {
        return -1;
    };
    make_sealed(&bytes).map_or(-1, IntoRawFd::into_raw_fd)
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageValidate(
    _env: JNIEnv,
    _this: JObject,
    fd: jint,
    width: jint,
    height: jint,
    stride: jint,
) -> jint {
    if width == 0 && height == 0 && stride == 0 {
        return sealed_file(fd, image_decoder::MAX_INPUT)
            .map_or(-1, |file| file.metadata().map_or(-1, |m| m.len() as i32));
    }
    if width <= 0 || height <= 0 || width > 8192 || height > 8192 || stride != width * 4 {
        return -1;
    }
    let length = stride as u64 * height as u64;
    if length > image_decoder::MAX_OUTPUT as u64 {
        return -1;
    }
    sealed_file(fd, image_decoder::MAX_OUTPUT)
        .filter(|file| file.metadata().is_ok_and(|meta| meta.len() == length))
        .map_or(-1, |_| length as i32)
}

// The caller owns both the validated sealed output and a fresh software bitmap.
// Read into its final storage. Do not retain the address across unlock or publish partial pixels.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageReadPixels(
    env: JNIEnv,
    _this: JObject,
    fd: jint,
    target: JObject,
) -> jni::sys::jboolean {
    let bitmap = unsafe { ndk::bitmap::Bitmap::from_jni(env.get_raw(), target.as_raw()) };
    let Ok(info) = bitmap.info() else { return 0 };
    let Ok(pixels) = bitmap.lock_pixels() else { return 0 };
    let len = info.stride() as usize * info.height() as usize;
    let mut offset = 0;
    while offset < len {
        // The NDK owns exactly stride * height writable bytes until unlock.
        let n = unsafe {
            libc::pread(
                fd,
                pixels.cast::<u8>().add(offset).cast(),
                len - offset,
                offset as libc::off_t,
            )
        };
        if n > 0 {
            offset += n as usize;
        } else if n == 0
            || std::io::Error::last_os_error().kind() != std::io::ErrorKind::Interrupted
        {
            break;
        }
    }
    u8::from(bitmap.unlock_pixels().is_ok() && offset == len)
}

fn resource_budget() -> bool {
    // ART reserves large virtual regions; bound additional space after startup.
    let Ok(statm) = std::fs::read_to_string("/proc/self/statm") else {
        return false;
    };
    let Some(pages) = statm
        .split_whitespace()
        .next()
        .and_then(|s| s.parse::<u64>().ok())
    else {
        return false;
    };
    let page_size = unsafe { libc::sysconf(libc::_SC_PAGESIZE) };
    if page_size <= 0 {
        return false;
    }
    let Some(limit) = pages
        .checked_mul(page_size as u64)
        .and_then(|v| v.checked_add(256 * 1024 * 1024))
    else {
        return false;
    };
    let memory = libc::rlimit {
        rlim_cur: limit,
        rlim_max: limit,
    };
    let cpu = libc::rlimit {
        rlim_cur: 3,
        rlim_max: 4,
    };
    unsafe {
        libc::setrlimit(libc::RLIMIT_AS, &memory) == 0
            && libc::setrlimit(libc::RLIMIT_CPU, &cpu) == 0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageDecode(
    mut env: JNIEnv,
    _this: JObject,
    fd: jint,
    kind: jint,
    width: jint,
    height: jint,
) -> jlongArray {
    let mut result = [-10_i64, -1, 0, 0, 0];
    let isolated = env
        .call_static_method("android/os/Process", "isIsolated", "()Z", &[])
        .ok()
        .and_then(|v| v.z().ok())
        .unwrap_or(false);
    // The hard process budget never increases or resets between requests.
    static BUDGET: OnceLock<bool> = OnceLock::new();
    if isolated && !*BUDGET.get_or_init(resource_budget) {
        result[0] = -11;
    } else if isolated {
        let output = (|| {
            let file = sealed_file(fd, image_decoder::MAX_INPUT).ok_or(-12_i64)?;
            let mut bytes = vec![0; file.metadata().map_err(|_| -12_i64)?.len() as usize];
            file.read_exact_at(&mut bytes, 0).map_err(|_| -12_i64)?;
            let scale = if width == 0 && height == 0 {
                None
            } else if width > 0 && height > 0 {
                Some((width as u32, height as u32))
            } else {
                return Err(-18_i64);
            };
            let decode_standard = || image_decoder::decode(&bytes, kind as u32, scale, &[]).map_err(
                |error| match error {
                    image_decoder::Error::InputLimit => -13_i64,
                    image_decoder::Error::InvalidImage => -14,
                    image_decoder::Error::Unsupported => -15,
                    image_decoder::Error::ExternalResource => -16,
                    image_decoder::Error::MissingFont => -17,
                    image_decoder::Error::OutputLimit => -18,
                },
            );
            #[cfg(target_os = "android")]
            let frame = if kind == 3 && scale.is_none() { clipboard_raster::decode(&bytes) } else { decode_standard() }?;
            #[cfg(not(target_os = "android"))]
            let frame = decode_standard()?;
            let output = make_sealed(&frame.rgba).ok_or(-19_i64)?;
            Ok((output, frame.width, frame.height))
        })();
        match output {
            Ok((output, width, height)) => {
                result = [
                    0,
                    output.into_raw_fd() as i64,
                    width as i64,
                    height as i64,
                    width as i64 * 4,
                ]
            }
            Err(code) => result[0] = code,
        }
    }
    let Ok(array) = env.new_long_array(5) else {
        if result[1] >= 0 {
            unsafe {
                libc::close(result[1] as i32);
            }
        }
        return std::ptr::null_mut();
    };
    if env.set_long_array_region(&array, 0, &result).is_err() {
        if result[1] >= 0 {
            unsafe {
                libc::close(result[1] as i32);
            }
        }
        return std::ptr::null_mut();
    }
    array.into_raw()
}
