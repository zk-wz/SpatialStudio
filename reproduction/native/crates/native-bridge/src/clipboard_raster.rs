//! Android's raster codecs, called exclusively inside the sealed-FD isolated decoder.
//! The Guest socket retains its existing PNG/SVG contract; clipboard images cannot resolve an external resource.
use std::ffi::{c_int, c_void};
use std::ptr::NonNull;

// <android/imagedecoder.h>, <android/bitmap.h>, <android/data_space.h>; libjnigraphics, API 31+.
#[link(name = "jnigraphics")]
extern "C" {
    fn AImageDecoder_createFromBuffer(bytes: *const c_void, length: usize, decoder: *mut *mut c_void) -> c_int;
    fn AImageDecoder_delete(decoder: *mut c_void);
    fn AImageDecoder_getHeaderInfo(decoder: *const c_void) -> *const c_void;
    fn AImageDecoderHeaderInfo_getWidth(header: *const c_void) -> i32;
    fn AImageDecoderHeaderInfo_getHeight(header: *const c_void) -> i32;
    fn AImageDecoder_isAnimated(decoder: *const c_void) -> bool;
    fn AImageDecoder_setAndroidBitmapFormat(decoder: *mut c_void, format: i32) -> c_int;
    fn AImageDecoder_setDataSpace(decoder: *mut c_void, data_space: i32) -> c_int;
    fn AImageDecoder_decodeImage(decoder: *mut c_void, pixels: *mut c_void, stride: usize, size: usize) -> c_int;
}

struct Decoder(NonNull<c_void>);
impl Drop for Decoder {
    fn drop(&mut self) { unsafe { AImageDecoder_delete(self.0.as_ptr()) } }
}

pub(super) fn decode(bytes: &[u8]) -> Result<image_decoder::Frame, i64> {
    let mut ptr = std::ptr::null_mut();
    // SAFETY: the backing slice stays live until Decoder is dropped; output length is checked before decoding.
    unsafe {
        if AImageDecoder_createFromBuffer(bytes.as_ptr().cast(), bytes.len(), &mut ptr) != 0 { return Err(-14); }
        let _owner = Decoder(NonNull::new(ptr).ok_or(-14_i64)?);
        if AImageDecoder_isAnimated(ptr) { return Err(-15); }
        let header = AImageDecoder_getHeaderInfo(ptr);
        let width = AImageDecoderHeaderInfo_getWidth(header);
        let height = AImageDecoderHeaderInfo_getHeight(header);
        if width < 1 || height < 1 || width as u32 > image_decoder::MAX_DIMENSION || height as u32 > image_decoder::MAX_DIMENSION { return Err(-18); }
        let stride = width as usize * 4;
        let size = stride * height as usize;
        if size > image_decoder::MAX_OUTPUT { return Err(-18); }
        const ANDROID_BITMAP_FORMAT_RGBA_8888: i32 = 1;
        const ADATASPACE_SRGB: i32 = (1 << 16) | (2 << 22) | (1 << 27);
        if AImageDecoder_setAndroidBitmapFormat(ptr, ANDROID_BITMAP_FORMAT_RGBA_8888) != 0 || AImageDecoder_setDataSpace(ptr, ADATASPACE_SRGB) != 0 { return Err(-15); }
        let mut rgba = vec![0; size];
        if AImageDecoder_decodeImage(ptr, rgba.as_mut_ptr().cast(), stride, size) != 0 { return Err(-14); }
        Ok(image_decoder::Frame { width: width as u32, height: height as u32, rgba })
    }
}
