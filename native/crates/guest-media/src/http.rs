//! The pinned Guest ships libcurl, not a Rust TLS stack. Keep its native trust
//! store, HTTP(S)-only redirects and transfer deadlines; never persist cookies.
use std::ffi::{c_char, c_int, c_long, c_void, CString};
use std::sync::atomic::{AtomicBool, Ordering};

use guest_media::wire::MAX_ART;

#[link(name = "curl")]
extern "C" {
    fn curl_global_init(flags: c_long) -> c_int;
    fn curl_easy_init() -> *mut c_void;
    fn curl_easy_setopt(handle: *mut c_void, option: c_int, ...) -> c_int;
    fn curl_easy_perform(handle: *mut c_void) -> c_int;
    fn curl_easy_cleanup(handle: *mut c_void);
}

pub fn init() -> Result<(), u8> {
    // SAFETY: process-wide initialization once before any transfer. CURL_GLOBAL_DEFAULT = 3.
    match unsafe { curl_global_init(3) } {
        0 => Ok(()),
        _ => Err(8),
    }
}

struct Transfer<'a> {
    cancel: &'a AtomicBool,
    bytes: Vec<u8>,
}

extern "C" fn write(data: *mut c_char, size: usize, count: usize, user: *mut c_void) -> usize {
    // SAFETY: libcurl calls this synchronously with our exclusive Transfer pointer
    // and a readable chunk of size * count bytes, valid only for this call.
    let transfer = unsafe { &mut *user.cast::<Transfer<'_>>() };
    let len = size * count;
    if len == 0 || len > MAX_ART - transfer.bytes.len() || transfer.cancel.load(Ordering::Relaxed) {
        return 0;
    }
    let chunk = unsafe { std::slice::from_raw_parts(data.cast::<u8>(), len) };
    transfer.bytes.extend_from_slice(chunk);
    len
}

extern "C" fn progress(user: *mut c_void, _: i64, _: i64, _: i64, _: i64) -> c_int {
    // SAFETY: same synchronous callback lifetime as write; curl_off_t is int64_t.
    let transfer = unsafe { &*user.cast::<Transfer<'_>>() };
    transfer.cancel.load(Ordering::Relaxed).into()
}

pub fn read(url: &str, cancel: &AtomicBool) -> Option<Vec<u8>> {
    let url = CString::new(url).ok()?;
    let mut transfer = Transfer {
        cancel,
        bytes: Vec::new(),
    };
    let user = std::ptr::from_mut(&mut transfer).cast::<c_void>();
    // SAFETY: stable curl/curl.h CURLOPT ABI. Long, pointer, function and off_t
    // options have bases 0, 10000, 20000 and 30000 respectively. All callback
    // state remains live and unmoved through cleanup; no handle escapes.
    let ok = unsafe {
        let handle = curl_easy_init();
        if handle.is_null() {
            return None;
        }
        let protocols = c"http,https".as_ptr();
        let ok = curl_easy_setopt(handle, 10318, protocols) == 0 // PROTOCOLS_STR
            && curl_easy_setopt(handle, 10319, protocols) == 0 // REDIR_PROTOCOLS_STR
            && curl_easy_setopt(handle, 10002, url.as_ptr()) == 0
            && curl_easy_setopt(handle, 52, 1 as c_long) == 0 // FOLLOWLOCATION
            && curl_easy_setopt(handle, 68, 5 as c_long) == 0 // MAXREDIRS
            && curl_easy_setopt(handle, 45, 1 as c_long) == 0 // FAILONERROR
            && curl_easy_setopt(handle, 99, 1 as c_long) == 0 // NOSIGNAL
            && curl_easy_setopt(handle, 156, 4000 as c_long) == 0 // CONNECTTIMEOUT_MS
            && curl_easy_setopt(handle, 155, 15000 as c_long) == 0 // TIMEOUT_MS
            && curl_easy_setopt(handle, 30117, MAX_ART as i64) == 0 // MAXFILESIZE_LARGE
            && curl_easy_setopt(handle, 10001, user) == 0 // WRITEDATA
            && curl_easy_setopt(handle, 20011, write as extern "C" fn(_, _, _, _) -> _) == 0
            && curl_easy_setopt(handle, 43, 0 as c_long) == 0 // NOPROGRESS
            && curl_easy_setopt(handle, 10057, user) == 0 // XFERINFODATA
            && curl_easy_setopt(handle, 20219, progress as extern "C" fn(_, _, _, _, _) -> _) == 0
            && curl_easy_perform(handle) == 0;
        curl_easy_cleanup(handle);
        ok
    };
    ok.then_some(transfer.bytes)
}
