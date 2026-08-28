//! guest-shm-client: static musl Wayland test client for Phase 3 device
//! verification. Paints deterministic patterns into wl_shm buffers and
//! exercises damage, stride, multi-buffer and configure flows against the
//! host-side Smithay compositor.
//!
//! Usage: guest-shm-client <mode>
//! Modes: checker | solid | damage | anim | stride | multibuf | resize | fixed
//! Exit codes: 0 = xdg close received (clean shutdown), 1 = bad usage,
//!             2 = protocol/connection error.
//!
//! Pixel format: little-endian ARGB8888 (byte order B,G,R,A in memory).
//! Buffer pool: memfd_create with shm_open fallback (PRoot-safe).

use std::cell::Cell;
use std::os::fd::{BorrowedFd, RawFd};
use wayland_client::globals::registry_queue_init;
use wayland_client::protocol::{
    wl_buffer, wl_callback, wl_compositor, wl_shm, wl_shm_pool, wl_surface,
};
use wayland_client::{Connection, Dispatch, QueueHandle};
use wayland_protocols::xdg::shell::client::{xdg_surface, xdg_toplevel, xdg_wm_base};

const WIDTH: i32 = 1920;
const HEIGHT: i32 = 1080;
const BPP: i32 = 4;
const POOL_BUFFERS: i32 = 4;
const POOL_SIZE: usize = WIDTH as usize * HEIGHT as usize * BPP as usize * POOL_BUFFERS as usize;
const STRIDE_NORMAL: i32 = WIDTH * BPP;

// checker colors (B,G,R,A byte order in memory)
const CHECKER_A: [u8; 4] = [0x30, 0x20, 0x10, 0xff];
const CHECKER_B: [u8; 4] = [0xd0, 0xe0, 0xf0, 0xff];

thread_local! {
    static POOL_FD: Cell<RawFd> = const { Cell::new(-1) };
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Mode {
    Checker,
    Solid,
    Damage,
    Anim,
    Stride,
    Multibuf,
    Resize,
    Fixed,
}

/// Buffer identity for the wl_buffer::release dispatch (usize user data):
/// 0..=2 = anim rotation buffers, 3 = single (checker/solid/damage/anim),
/// 4 = stride-mode buffer, 5 = resize small, 6 = resize full.
#[derive(Clone, Copy)]
struct BufId(usize);

struct AppState {
    mode: Mode,
    running: bool,
    pool: wl_shm_pool::WlShmPool,
    shm: wl_shm::WlShm,
    surface: wl_surface::WlSurface,
    xdg_surface: xdg_surface::XdgSurface,
    toplevel: xdg_toplevel::XdgToplevel,
    buf_single: wl_buffer::WlBuffer,
    buf_stride: wl_buffer::WlBuffer,
    buf_resize_small: wl_buffer::WlBuffer,
    buf_resize_full: wl_buffer::WlBuffer,
    bufs_anim: [wl_buffer::WlBuffer; 3],
    anim_free: [bool; 3],
    anim_index: usize,
    damage_quadrant: u8,
    anim_scroll: u32,
    resize_switched: bool,
    first_commit_done: bool,
}

impl AppState {
    #[allow(clippy::too_many_arguments)]
    fn new(
        mode: Mode,
        pool: wl_shm_pool::WlShmPool,
        shm: wl_shm::WlShm,
        surface: wl_surface::WlSurface,
        xdg_surface: xdg_surface::XdgSurface,
        toplevel: xdg_toplevel::XdgToplevel,
        buf_single: wl_buffer::WlBuffer,
        buf_stride: wl_buffer::WlBuffer,
        buf_resize_small: wl_buffer::WlBuffer,
        buf_resize_full: wl_buffer::WlBuffer,
        bufs_anim: [wl_buffer::WlBuffer; 3],
    ) -> Self {
        AppState {
            mode,
            running: true,

            pool,
            shm,
            surface,
            xdg_surface,
            toplevel,
            buf_single,
            buf_stride,
            buf_resize_small,
            buf_resize_full,
            bufs_anim,
            anim_free: [true, true, true],
            anim_index: 0,
            damage_quadrant: 3,
            anim_scroll: 0,
            resize_switched: false,
            first_commit_done: false,
        }
    }
}

// ---------------------------------------------------------------------------
// pool / buffer plumbing
// ---------------------------------------------------------------------------

/// memfd_create wrapper; returns fd or -1.
fn memfd_create() -> RawFd {
    // SAFETY: syscall with a static name string; kernel copies it.
    let rc = unsafe { libc::syscall(libc::SYS_memfd_create, b"guest-shm-client\0".as_ptr(), 0) };
    rc as RawFd
}

fn shm_open_fallback() -> RawFd {
    let name = format!("/guest-shm-client-{}", std::process::id());
    let cname = std::ffi::CString::new(name.as_bytes()).expect("no NUL in name");
    let fd = unsafe {
        libc::shm_open(
            cname.as_ptr(),
            libc::O_CREAT | libc::O_RDWR | libc::O_EXCL,
            0o600,
        )
    };
    if fd >= 0 {
        // unlink immediately: the fd stays valid for our lifetime
        unsafe { libc::shm_unlink(cname.as_ptr()) };
    }
    fd
}

fn create_pool_fd() -> RawFd {
    let mut fd = memfd_create();
    if fd < 0 {
        fd = shm_open_fallback();
    }
    if fd < 0 {
        eprintln!("guest-shm-client: no pool fd available (memfd/shm_open failed)");
        std::process::exit(2);
    }
    if unsafe { libc::ftruncate(fd, POOL_SIZE as libc::off_t) } != 0 {
        eprintln!("guest-shm-client: ftruncate failed");
        std::process::exit(2);
    }
    fd
}

/// Map the whole pool; unmap on drop. Same thread throughout the program.
struct PoolMap(*mut u8, usize);

fn map_pool() -> PoolMap {
    let fd = POOL_FD.with(|f| f.get());
    // SAFETY: pool fd sized to POOL_SIZE; MAP_SHARED mapping used on this thread only.
    let ptr = unsafe {
        libc::mmap(
            std::ptr::null_mut(),
            POOL_SIZE,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_SHARED,
            fd,
            0,
        )
    };
    if ptr == libc::MAP_FAILED {
        eprintln!("guest-shm-client: mmap failed");
        std::process::exit(2);
    }
    PoolMap(ptr as *mut u8, POOL_SIZE)
}

impl Drop for PoolMap {
    fn drop(&mut self) {
        // SAFETY: unmap what map_pool mapped
        unsafe { libc::munmap(self.0 as *mut libc::c_void, self.1) };
    }
}

/// Paint the region [offset, offset+len) inside the pool.
fn paint_region(offset: usize, len: usize, paint: impl FnOnce(&mut [u8])) {
    let map = map_pool();
    // SAFETY: offset+len <= POOL_SIZE by construction of every caller
    let slice = unsafe { std::slice::from_raw_parts_mut(map.0.add(offset), len) };
    paint(slice);
}

// ---------------------------------------------------------------------------
// buffer creation (fixed pool layout)
fn buf_single_default(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
) -> wl_buffer::WlBuffer {
    pool.create_buffer(
        0,
        WIDTH,
        HEIGHT,
        STRIDE_NORMAL,
        wl_shm::Format::Argb8888,
        qh,
        BufId(3),
    )
}

fn buf_stride_default(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
) -> wl_buffer::WlBuffer {
    // offset 32, stride = width*4 + 64: exercises non-zero offset + padded stride
    pool.create_buffer(
        32,
        WIDTH,
        HEIGHT,
        STRIDE_NORMAL + 64,
        wl_shm::Format::Argb8888,
        qh,
        BufId(4),
    )
}

fn buf_resize_small_default(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
) -> wl_buffer::WlBuffer {
    let size = (WIDTH * HEIGHT * BPP) as i32;
    pool.create_buffer(
        size,
        960,
        540,
        960 * BPP,
        wl_shm::Format::Argb8888,
        qh,
        BufId(5),
    )
}

fn buf_resize_full_default(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
) -> wl_buffer::WlBuffer {
    let size = (WIDTH * HEIGHT * BPP) as i32;
    pool.create_buffer(
        size * 2,
        WIDTH,
        HEIGHT,
        STRIDE_NORMAL,
        wl_shm::Format::Argb8888,
        qh,
        BufId(6),
    )
}

fn buf_anim_default(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
    index: usize,
) -> wl_buffer::WlBuffer {
    let size = (WIDTH * HEIGHT * BPP) as i32;
    pool.create_buffer(
        size * index as i32,
        WIDTH,
        HEIGHT,
        STRIDE_NORMAL,
        wl_shm::Format::Argb8888,
        qh,
        BufId(index),
    )
}

// ---------------------------------------------------------------------------
// painting
// ---------------------------------------------------------------------------

fn fill_checker_contig(buf: &mut [u8], width: i32, height: i32, square: i32, xoff: u32) {
    for y in 0..height {
        for x in 0..width {
            let cx = (x as u32 + xoff) / square as u32;
            let cy = y as u32 / square as u32;
            let c = if (cx + cy) % 2 == 0 {
                CHECKER_A
            } else {
                CHECKER_B
            };
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&c);
        }
    }
}

/// Checker paint honoring an arbitrary row stride (stride-mode buffer).
fn fill_checker_strided(buf: &mut [u8], width: i32, height: i32, square: i32, row_stride: i32) {
    for y in 0..height {
        for x in 0..width {
            let cx = x as u32 / square as u32;
            let cy = y as u32 / square as u32;
            // stride mode uses its own color set
            let c: [u8; 4] = if (cx + cy) % 2 == 0 {
                [0x60, 0x40, 0x20, 0xff]
            } else {
                [0xff, 0xff, 0xff, 0xff]
            };
            let idx = (y * row_stride + x * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&c);
        }
    }
}

fn fill_solid_contig(buf: &mut [u8], width: i32, height: i32, color: [u8; 4]) {
    for y in 0..height {
        for x in 0..width {
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&color);
        }
    }
}

fn invert_region(buf: &mut [u8], width: i32, qx: i32, qy: i32, qw: i32, qh: i32) {
    for y in qy..qy + qh {
        for x in qx..qx + qw {
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx] = 255 - buf[idx];
            buf[idx + 1] = 255 - buf[idx + 1];
            buf[idx + 2] = 255 - buf[idx + 2];
        }
    }
}

fn quadrant_rect(q: u8) -> (i32, i32, i32, i32) {
    match q % 4 {
        0 => (0, 0, 960, 540),
        1 => (960, 0, 960, 540),
        2 => (0, 540, 960, 540),
        _ => (960, 540, 960, 540),
    }
}

// ---------------------------------------------------------------------------
// commit helpers
// ---------------------------------------------------------------------------

fn attach_commit(
    state: &mut AppState,
    qh: &QueueHandle<AppState>,
    buffer: &wl_buffer::WlBuffer,
    x: i32,
    y: i32,
    w: i32,
    h: i32,
) {
    state.surface.attach(Some(buffer), x, y);
    state.surface.damage_buffer(0, 0, w, h);
    state.surface.frame(qh, ());
    state.surface.commit();
}

/// First paint+commit for the selected mode. Runs once, after the initial
/// configure has been observed (or the wait budget elapsed).
fn initial_commit(state: &mut AppState, qh: &QueueHandle<AppState>) {
    match state.mode {
        Mode::Checker | Mode::Fixed => {
            paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                fill_checker_contig(s, WIDTH, HEIGHT, 32, 0)
            });
            attach_commit(state, qh, &state.buf_single.clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Solid => {
            paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                fill_solid_contig(s, WIDTH, HEIGHT, [0x55, 0x44, 0x33, 0xff])
            });
            attach_commit(state, qh, &state.buf_single.clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Damage => {
            paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                fill_checker_contig(s, WIDTH, HEIGHT, 32, 0)
            });
            attach_commit(state, qh, &state.buf_single.clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Anim => {
            paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                fill_checker_contig(s, WIDTH, HEIGHT, 32, 0)
            });
            attach_commit(state, qh, &state.buf_single.clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Stride => {
            // data span of the strided buffer: (h-1)*row_stride + w*4
            let row_stride = STRIDE_NORMAL + 64;
            let span = ((HEIGHT - 1) * row_stride + WIDTH * BPP) as usize;
            paint_region(32, span, |s| {
                fill_checker_strided(s, WIDTH, HEIGHT, 8, row_stride)
            });
            attach_commit(state, qh, &state.buf_stride.clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Multibuf => {
            paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                fill_solid_contig(s, WIDTH, HEIGHT, [0xff, 0x00, 0x00, 0xff])
            });
            state.anim_free[0] = false;
            attach_commit(state, qh, &state.bufs_anim[0].clone(), 0, 0, WIDTH, HEIGHT);
        }
        Mode::Resize => {
            if state.resize_switched {
                paint_region(
                    (WIDTH * HEIGHT * BPP * 2) as usize,
                    (WIDTH * HEIGHT * BPP) as usize,
                    |s| fill_checker_contig(s, WIDTH, HEIGHT, 32, 0),
                );
                attach_commit(
                    state,
                    qh,
                    &state.buf_resize_full.clone(),
                    0,
                    0,
                    WIDTH,
                    HEIGHT,
                );
            } else {
                paint_region(
                    (WIDTH * HEIGHT * BPP) as usize,
                    (960 * 540 * BPP) as usize,
                    |s| fill_checker_contig(s, 960, 540, 32, 0),
                );
                attach_commit(state, qh, &state.buf_resize_small.clone(), 0, 0, 960, 540);
            }
        }
    }
    state.first_commit_done = true;
}
// ---------------------------------------------------------------------------
// dispatch implementations
// ---------------------------------------------------------------------------

impl
    Dispatch<
        wayland_client::protocol::wl_registry::WlRegistry,
        wayland_client::globals::GlobalListContents,
    > for AppState
{
    fn event(
        _: &mut Self,
        _: &wayland_client::protocol::wl_registry::WlRegistry,
        _: wayland_client::protocol::wl_registry::Event,
        _: &wayland_client::globals::GlobalListContents,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_shm_pool::WlShmPool, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_shm_pool::WlShmPool,
        _: wl_shm_pool::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

// ---------------------------------------------------------------------------
// protocol interface dispatch (no-op events)

impl Dispatch<wl_compositor::WlCompositor, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_compositor::WlCompositor,
        _: wl_compositor::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_shm::WlShm, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_shm::WlShm,
        _: wl_shm::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_surface::WlSurface, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_surface::WlSurface,
        _: wl_surface::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_buffer::WlBuffer, BufId> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_buffer::WlBuffer,
        event: wl_buffer::Event,
        id: &BufId,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let wl_buffer::Event::Release = event {
            if id.0 < 3 {
                state.anim_free[id.0] = true;
            }
        }
    }
}

impl Dispatch<xdg_wm_base::XdgWmBase, ()> for AppState {
    fn event(
        _: &mut Self,
        wm_base: &xdg_wm_base::XdgWmBase,
        event: xdg_wm_base::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let xdg_wm_base::Event::Ping { serial } = event {
            wm_base.pong(serial);
        }
    }
}

impl Dispatch<xdg_surface::XdgSurface, ()> for AppState {
    fn event(
        _: &mut Self,
        xdg_surface: &xdg_surface::XdgSurface,
        event: xdg_surface::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let xdg_surface::Event::Configure { serial } = event {
            xdg_surface.ack_configure(serial);
        }
    }
}

impl Dispatch<xdg_toplevel::XdgToplevel, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &xdg_toplevel::XdgToplevel,
        event: xdg_toplevel::Event,
        _: &(),
        _: &Connection,
        qh: &QueueHandle<Self>,
    ) {
        match event {
            xdg_toplevel::Event::Configure { width, height, .. } => {
                if width >= WIDTH
                    && height >= HEIGHT
                    && matches!(state.mode, Mode::Resize)
                    && !state.resize_switched
                {
                    state.resize_switched = true;
                    // switch to the full buffer immediately (initial_commit
                    // will observe resize_switched and commit the full one)
                    paint_region(
                        (WIDTH * HEIGHT * BPP * 2) as usize,
                        (WIDTH * HEIGHT * BPP) as usize,
                        |s| fill_checker_contig(s, WIDTH, HEIGHT, 32, 0),
                    );
                    attach_commit(
                        state,
                        qh,
                        &state.buf_resize_full.clone(),
                        0,
                        0,
                        WIDTH,
                        HEIGHT,
                    );
                }
            }
            xdg_toplevel::Event::Close => {
                state.running = false;
            }
            _ => {}
        }
    }
}

impl Dispatch<wl_callback::WlCallback, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_callback::WlCallback,
        _: wl_callback::Event,
        _: &(),
        _: &Connection,
        qh: &QueueHandle<Self>,
    ) {
        match state.mode {
            Mode::Damage => {
                let q = (state.damage_quadrant + 1) % 4;
                state.damage_quadrant = q;
                let (qx, qy, qw, qhgt) = quadrant_rect(q);
                paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                    invert_region(s, WIDTH, qx, qy, qw, qhgt)
                });
                state.surface.damage_buffer(qx, qy, qw, qhgt);
                state.surface.frame(qh, ());
                state.surface.commit();
            }
            Mode::Anim => {
                state.anim_scroll = (state.anim_scroll + 8) % (32 * 4);
                paint_region(0, (WIDTH * HEIGHT * BPP) as usize, |s| {
                    fill_checker_contig(s, WIDTH, HEIGHT, 32, state.anim_scroll)
                });
                state.surface.damage_buffer(0, 0, WIDTH, HEIGHT);
                state.surface.frame(qh, ());
                state.surface.commit();
            }
            Mode::Multibuf => {
                let idx = state.anim_index;
                if state.anim_free[idx] {
                    state.anim_free[idx] = false;
                    let color = match idx {
                        0 => [0xff, 0x00, 0x00, 0xff],
                        1 => [0x00, 0xff, 0x00, 0xff],
                        _ => [0x00, 0x00, 0xff, 0xff],
                    };
                    let offset = (WIDTH * HEIGHT * BPP) as usize * idx;
                    paint_region(offset, (WIDTH * HEIGHT * BPP) as usize, |s| {
                        fill_solid_contig(s, WIDTH, HEIGHT, color)
                    });
                    let buf = state.bufs_anim[idx].clone();
                    state.surface.attach(Some(&buf), 0, 0);
                    state.surface.damage_buffer(0, 0, WIDTH, HEIGHT);
                    state.surface.frame(qh, ());
                    state.surface.commit();
                    state.anim_index = (idx + 1) % 3;
                } else {
                    // buffer in flight: keep the loop alive without a new attach
                    state.surface.frame(qh, ());
                    state.surface.commit();
                }
            }
            _ => {}
        }
    }
}

// ---------------------------------------------------------------------------
// main
// ---------------------------------------------------------------------------

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() != 2 {
        eprintln!(
            "usage: guest-shm-client <checker|solid|damage|anim|stride|multibuf|resize|fixed>"
        );
        std::process::exit(1);
    }
    let mode = match args[1].as_str() {
        "checker" => Mode::Checker,
        "solid" => Mode::Solid,
        "damage" => Mode::Damage,
        "anim" => Mode::Anim,
        "stride" => Mode::Stride,
        "multibuf" => Mode::Multibuf,
        "resize" => Mode::Resize,
        "fixed" => Mode::Fixed,
        other => {
            eprintln!("guest-shm-client: unknown mode {other}");
            std::process::exit(1);
        }
    };

    let conn = match Connection::connect_to_env() {
        Ok(c) => c,
        Err(e) => {
            eprintln!("guest-shm-client: connect failed: {e}");
            std::process::exit(2);
        }
    };
    let (globals, mut event_queue) = match registry_queue_init(&conn) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-shm-client: registry init failed: {e}");
            std::process::exit(2);
        }
    };
    let qh = event_queue.handle();

    let compositor = match globals.bind::<wl_compositor::WlCompositor, _, _>(&qh, 4..=6, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-shm-client: no wl_compositor: {e}");
            std::process::exit(2);
        }
    };
    let shm = match globals.bind::<wl_shm::WlShm, _, _>(&qh, 1..=2, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-shm-client: no wl_shm: {e}");
            std::process::exit(2);
        }
    };
    let wm_base = match globals.bind::<xdg_wm_base::XdgWmBase, _, _>(&qh, 1..=6, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-shm-client: no xdg_wm_base: {e}");
            std::process::exit(2);
        }
    };

    let pool_fd = create_pool_fd();
    POOL_FD.with(|f| f.set(pool_fd));
    // SAFETY: pool fd sized to POOL_SIZE, ownership stays with us (closed at exit)
    let pool = shm.create_pool(
        unsafe { BorrowedFd::borrow_raw(pool_fd) },
        POOL_SIZE as i32,
        &qh,
        (),
    );

    let surface = compositor.create_surface(&qh, ());
    let xdg_surface = wm_base.get_xdg_surface(&surface, &qh, ());
    let toplevel = xdg_surface.get_toplevel(&qh, ());
    toplevel.set_title("guest-shm-client".to_string());
    toplevel.set_app_id("com.zkwz.spatialstudio.testclient".to_string());
    if mode == Mode::Fixed {
        toplevel.set_min_size(WIDTH, HEIGHT);
        toplevel.set_max_size(WIDTH, HEIGHT);
    }

    let buf_single = buf_single_default(&pool, &qh);
    let buf_stride = buf_stride_default(&pool, &qh);
    let buf_resize_small = buf_resize_small_default(&pool, &qh);
    let buf_resize_full = buf_resize_full_default(&pool, &qh);
    let bufs_anim = [
        buf_anim_default(&pool, &qh, 0),
        buf_anim_default(&pool, &qh, 1),
        buf_anim_default(&pool, &qh, 2),
    ];

    let mut state = AppState::new(
        mode,
        pool,
        shm,
        surface,
        xdg_surface,
        toplevel,
        buf_single,
        buf_stride,
        buf_resize_small,
        buf_resize_full,
        bufs_anim,
    );

    // commit once to trigger the initial configure round
    state.surface.commit();

    // wait for the initial configure (bounded: the compositor sends it
    // immediately after the first commit)
    let mut rounds = 0;
    while state.running && !state.first_commit_done && rounds < 4 {
        if let Err(e) = event_queue.blocking_dispatch(&mut state) {
            eprintln!("guest-shm-client: dispatch failed: {e}");
            std::process::exit(2);
        }
        rounds += 1;
        // first_commit_done is set by initial_commit; trigger it after the
        // first dispatch round (configure arrived or budget exhausted)
        if !state.first_commit_done {
            initial_commit(&mut state, &qh);
        }
    }

    while state.running {
        if let Err(e) = event_queue.blocking_dispatch(&mut state) {
            eprintln!("guest-shm-client: dispatch failed: {e}");
            std::process::exit(2);
        }
    }

    // final roundtrip: flush the destroy messages so the compositor releases
    // resources; state must stay intact until the queue is dropped
    if let Err(e) = event_queue.roundtrip(&mut state) {
        eprintln!("guest-shm-client: final roundtrip failed: {e}");
        std::process::exit(2);
    }
    drop(state.toplevel);
    drop(state.xdg_surface);
    drop(state.surface);
    drop(state.buf_single);
    drop(state.buf_stride);
    drop(state.buf_resize_small);
    drop(state.buf_resize_full);
    drop(state.bufs_anim);
    drop(state.shm);
    drop(state.pool);
    println!("guest-shm-client: clean exit");
}
