//! Sealed FD transport; parsing is restricted to Android isolated UID.
use crate::with_caller_env;
use jni::objects::{JByteArray, JIntArray, JLongArray, JObject};
use jni::sys::{jint, jintArray, jlongArray};
use jni::{jni_sig, jni_str, Env, EnvUnowned};
use std::io::Write;
use std::os::fd::{AsRawFd, FromRawFd, IntoRawFd, OwnedFd};
use std::os::unix::fs::FileExt;
use std::sync::LazyLock;

#[cfg(target_os = "android")]
#[path = "clipboard_raster.rs"]
mod clipboard_raster;

const SEALS: i32 = libc::F_SEAL_SEAL | libc::F_SEAL_SHRINK | libc::F_SEAL_GROW | libc::F_SEAL_WRITE;

fn sealed_file(fd: i32, maximum: usize) -> Option<(std::fs::File, usize)> {
    let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
    if copy < 0 {
        return None;
    }
    // F_DUPFD_CLOEXEC transferred a fresh descriptor. Check immutability before
    // observing the size so the same snapshot can be used for the entire read.
    let file = unsafe { std::fs::File::from_raw_fd(copy) };
    let seals = unsafe { libc::fcntl(copy, libc::F_GET_SEALS) };
    let size = file.metadata().ok()?.len();
    if size == 0 || size > maximum as u64 || seals < 0 || seals & SEALS != SEALS {
        return None;
    }
    Some((file, size as usize))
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
    env: EnvUnowned,
    _this: JObject,
    input: JByteArray,
) -> jint {
    with_caller_env(env, |env| {
        let length = input.len(env)?;
        if length == 0 || length > image_decoder::MAX_INPUT {
            return Ok(None);
        }
        Ok(make_sealed(&env.convert_byte_array(&input)?))
    })
    .map_or(-1, IntoRawFd::into_raw_fd)
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageValidate(
    _env: EnvUnowned,
    _this: JObject,
    fd: jint,
    width: jint,
    height: jint,
    stride: jint,
) -> jint {
    if width == 0 && height == 0 && stride == 0 {
        return sealed_file(fd, image_decoder::MAX_INPUT).map_or(-1, |(_, size)| size as i32);
    }
    if width <= 0 || height <= 0 || width > 8192 || height > 8192 || stride != width * 4 {
        return -1;
    }
    let length = stride as u64 * height as u64;
    if length > image_decoder::MAX_OUTPUT as u64 {
        return -1;
    }
    sealed_file(fd, image_decoder::MAX_OUTPUT)
        .filter(|(_, size)| *size as u64 == length)
        .map_or(-1, |_| length as i32)
}

// The caller owns both the validated sealed output and a fresh software bitmap.
// Read into its final storage. Do not retain the address across unlock or publish partial pixels.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageReadPixels(
    env: EnvUnowned,
    _this: JObject,
    fd: jint,
    target: JObject,
) -> jni::sys::jboolean {
    // ndk 0.9 declares the same borrowed JNIEnv* via jni-sys 0.3.
    let bitmap = unsafe { ndk::bitmap::Bitmap::from_jni(env.as_raw().cast(), target.as_raw()) };
    let Ok(info) = bitmap.info() else {
        return false;
    };
    let Ok(pixels) = bitmap.lock_pixels() else {
        return false;
    };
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
    bitmap.unlock_pixels().is_ok() && offset == len
}

// The worker has already scaled and returned straight RGBA. Swizzle into the
// final Java array in small batches, without an intermediate Android bitmap.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeImageReadArtwork(
    env: EnvUnowned,
    _this: JObject,
    fd: jint,
) -> jintArray {
    with_caller_env(env, |env| {
        let Some((file, length)) = sealed_file(fd, image_decoder::MAX_OUTPUT) else {
            return Ok(std::ptr::null_mut());
        };
        let pixels = length / 4;
        let array = JIntArray::new(env, pixels)?;
        let mut rgba = [0; 4096];
        let mut argb = [0; 1024];
        for start in (0..pixels).step_by(argb.len()) {
            let count = (pixels - start).min(argb.len());
            let part = &mut rgba[..count * 4];
            if file.read_exact_at(part, (start * 4) as u64).is_err() {
                return Ok(std::ptr::null_mut());
            }
            for (dst, &[r, g, b, a]) in argb.iter_mut().zip(part.as_chunks::<4>().0) {
                *dst = i32::from_be_bytes([a, r, g, b]);
            }
            array.set_region(env, start as jint, &argb[..count])?;
        }
        Ok(array.into_raw())
    })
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
    env: EnvUnowned,
    _this: JObject,
    fd: jint,
    kind: jint,
    width: jint,
    height: jint,
) -> jlongArray {
    with_caller_env(env, |env| decode_image(env, fd, kind, width, height))
}

fn decode_image(
    env: &mut Env,
    fd: jint,
    kind: jint,
    width: jint,
    height: jint,
) -> jni::errors::Result<jlongArray> {
    let mut result = [-10_i64, -1, 0, 0, 0];
    let mut output_fd = None;
    let isolated = env
        .call_static_method(
            jni_str!("android/os/Process"),
            jni_str!("isIsolated"),
            jni_sig!("()Z"),
            &[],
        )
        .ok()
        .and_then(|v| v.z().ok())
        .unwrap_or(false);
    // The hard process budget never increases or resets between requests.
    static BUDGET: LazyLock<bool> = LazyLock::new(resource_budget);
    if isolated && !*BUDGET {
        result[0] = -11;
    } else if isolated {
        let output = (|| {
            let (file, length) = sealed_file(fd, image_decoder::MAX_INPUT).ok_or(-12_i64)?;
            let mut bytes = vec![0; length];
            file.read_exact_at(&mut bytes, 0).map_err(|_| -12_i64)?;
            drop(file);
            let scale = if width == 0 && height == 0 {
                None
            } else if width > 0 && height > 0 {
                Some((width as u32, height as u32))
            } else {
                return Err(-18_i64);
            };
            // Only the Host requests artwork. Keep Guest format IDs and exact
            // dimension semantics separate from these two natural-ratio targets.
            let frame = match (kind, scale) {
                #[cfg(target_os = "android")]
                (3 | 5, None) => clipboard_raster::decode(&bytes, kind == 5)?,
                _ => match (kind, scale) {
                    (4, None) => image_decoder::decode_png_artwork(&bytes),
                    _ => image_decoder::decode(&bytes, kind as u32, scale, &[]),
                }
                .map_err(|error| match error {
                    image_decoder::Error::InputLimit => -13_i64,
                    image_decoder::Error::InvalidImage => -14,
                    image_decoder::Error::Unsupported => -15,
                    image_decoder::Error::ExternalResource => -16,
                    image_decoder::Error::MissingFont => -17,
                    image_decoder::Error::OutputLimit => -18,
                })?,
            };
            drop(bytes);
            let output = make_sealed(&frame.rgba).ok_or(-19_i64)?;
            Ok((output, frame.width, frame.height))
        })();
        match output {
            Ok((output, width, height)) => {
                result = [
                    0,
                    output.as_raw_fd() as i64,
                    width as i64,
                    height as i64,
                    width as i64 * 4,
                ];
                output_fd = Some(output);
            }
            Err(code) => result[0] = code,
        }
    }
    let array = JLongArray::new(env, result.len())?;
    array.set_region(env, 0, &result)?;
    // Transfer the FD only once the Java result has been populated successfully.
    if let Some(output) = output_fd {
        let _ = output.into_raw_fd();
    }
    Ok(array.into_raw())
}
