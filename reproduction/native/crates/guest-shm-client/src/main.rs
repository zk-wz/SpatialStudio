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
//! Buffer pool: memfd_create with shm_open fallback (SRT-safe).

use std::os::fd::{AsFd, AsRawFd, FromRawFd, OwnedFd, RawFd};
use wayland_client::globals::registry_queue_init;
use wayland_client::protocol::{
    wl_buffer, wl_callback, wl_compositor, wl_shm, wl_shm_pool, wl_surface,
};
use wayland_client::{Connection, Dispatch, QueueHandle};
use wayland_protocols::xdg::shell::client::{xdg_surface, xdg_toplevel, xdg_wm_base};

const WIDTH: i32 = 1920;
const HEIGHT: i32 = 1080;
const BPP: i32 = 4;
const FRAME_BYTES: usize = (WIDTH * HEIGHT * BPP) as usize;
const POOL_SIZE: usize = FRAME_BYTES * 3;
const STRIDE_NORMAL: i32 = WIDTH * BPP;

// checker colors (B,G,R,A byte order in memory)
const CHECKER_A: [u8; 4] = [0x30, 0x20, 0x10, 0xff];
const CHECKER_B: [u8; 4] = [0xd0, 0xe0, 0xf0, 0xff];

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

/// Slots 0..=2 rotate on wl_buffer.release. Stride and small-resize buffers are static.
#[derive(Clone, Copy)]
struct BufId(usize);

struct AppState {
    mode: Mode,
    running: bool,
    pixels: PoolMap,
    surface: wl_surface::WlSurface,
    buf_stride: wl_buffer::WlBuffer,
    buf_resize_small: wl_buffer::WlBuffer,
    buffers: [wl_buffer::WlBuffer; 3],
    free: [bool; 3],
    frame: usize,
    resize_switched: bool,
    needs_paint: bool,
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

fn create_pool_fd() -> OwnedFd {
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
    // SAFETY: memfd_create/shm_open returned a newly owned descriptor.
    unsafe { OwnedFd::from_raw_fd(fd) }
}

/// Map once for the probe's lifetime, not on every frame callback.
struct PoolMap(*mut u8);

fn map_pool(fd: &OwnedFd) -> PoolMap {
    // SAFETY: pool fd sized to POOL_SIZE; MAP_SHARED mapping used on this thread only.
    let ptr = unsafe {
        libc::mmap(
            std::ptr::null_mut(),
            POOL_SIZE,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_SHARED,
            fd.as_raw_fd(),
            0,
        )
    };
    if ptr == libc::MAP_FAILED {
        eprintln!("guest-shm-client: mmap failed");
        std::process::exit(2);
    }
    PoolMap(ptr.cast())
}

impl PoolMap {
    fn region(&mut self, offset: usize, len: usize) -> &mut [u8] {
        assert!(offset <= POOL_SIZE && len <= POOL_SIZE - offset);
        // SAFETY: bounded by the live mapping; this thread is the sole writer.
        unsafe { std::slice::from_raw_parts_mut(self.0.add(offset), len) }
    }
}

impl Drop for PoolMap {
    fn drop(&mut self) {
        // SAFETY: unmap what map_pool mapped.
        unsafe { libc::munmap(self.0.cast(), POOL_SIZE) };
    }
}

// ---------------------------------------------------------------------------
// buffer creation (fixed pool layout)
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

fn full_buffer(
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

/// Never rewrite a buffer that the compositor may still be reading.
/// Frame callbacks are pacing permissions, not wl_buffer.release events.
fn animate(state: &mut AppState, qh: &QueueHandle<AppState>) {
    if !state.running {
        return;
    }
    let frame = state.frame;
    let slots = state.buffers.len();
    let idx = frame % slots;
    if state.free[idx] {
        let pixels = state.pixels.region(FRAME_BYTES * idx, FRAME_BYTES);
        let mut damage = (0, 0, WIDTH, HEIGHT);
        match state.mode {
            Mode::Damage => {
                if frame < slots {
                    fill_checker_contig(pixels, WIDTH, HEIGHT, 32, 0);
                }
                // Bring this slot up to date, but report only what changed since
                // the previous *displayed* frame, not since this slot's last use.
                for step in frame.saturating_sub(slots)..frame {
                    let (x, y, w, h) = quadrant_rect((step % 4) as u8);
                    invert_region(pixels, WIDTH, x, y, w, h);
                    damage = (x, y, w, h);
                }
            }
            Mode::Anim => {
                fill_checker_contig(pixels, WIDTH, HEIGHT, 32, (frame % 8) as u32 * 8);
            }
            Mode::Multibuf => {
                let mut color = [0, 0, 0, 0xff];
                color[idx] = 0xff;
                fill_solid_contig(pixels, WIDTH, HEIGHT, color);
            }
            _ => unreachable!("static modes do not request frame callbacks"),
        }
        state.surface.attach(Some(&state.buffers[idx]), 0, 0);
        state
            .surface
            .damage_buffer(damage.0, damage.1, damage.2, damage.3);
        state.free[idx] = false;
        state.frame += 1;
    }
    state.surface.frame(qh, ());
    state.surface.commit();
}

/// Paint only after acking the xdg_surface serial for the pending size.
fn paint_configured(state: &mut AppState, qh: &QueueHandle<AppState>) {
    let (buffer, width, height) = match state.mode {
        Mode::Damage | Mode::Anim | Mode::Multibuf => return animate(state, qh),
        Mode::Checker | Mode::Fixed => {
            fill_checker_contig(state.pixels.region(0, FRAME_BYTES), WIDTH, HEIGHT, 32, 0);
            (&state.buffers[0], WIDTH, HEIGHT)
        }
        Mode::Solid => {
            fill_solid_contig(
                state.pixels.region(0, FRAME_BYTES),
                WIDTH,
                HEIGHT,
                [0x55, 0x44, 0x33, 0xff],
            );
            (&state.buffers[0], WIDTH, HEIGHT)
        }
        Mode::Stride => {
            let row_stride = STRIDE_NORMAL + 64;
            let span = ((HEIGHT - 1) * row_stride + WIDTH * BPP) as usize;
            fill_checker_strided(state.pixels.region(32, span), WIDTH, HEIGHT, 8, row_stride);
            (&state.buf_stride, WIDTH, HEIGHT)
        }
        Mode::Resize if state.resize_switched => {
            fill_checker_contig(
                state.pixels.region(2 * FRAME_BYTES, FRAME_BYTES),
                WIDTH,
                HEIGHT,
                32,
                0,
            );
            (&state.buffers[2], WIDTH, HEIGHT)
        }
        Mode::Resize => {
            fill_checker_contig(
                state.pixels.region(FRAME_BYTES, (960 * 540 * BPP) as usize),
                960,
                540,
                32,
                0,
            );
            (&state.buf_resize_small, 960, 540)
        }
    };
    state.surface.attach(Some(buffer), 0, 0);
    state.surface.damage_buffer(0, 0, width, height);
    state.surface.commit();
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
            if let Some(free) = state.free.get_mut(id.0) {
                *free = true;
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
        state: &mut Self,
        xdg_surface: &xdg_surface::XdgSurface,
        event: xdg_surface::Event,
        _: &(),
        _: &Connection,
        qh: &QueueHandle<Self>,
    ) {
        if let xdg_surface::Event::Configure { serial } = event {
            xdg_surface.ack_configure(serial);
            if !state.running {
                return;
            }
            if std::mem::take(&mut state.needs_paint) {
                paint_configured(state, qh);
            } else {
                // Apply the ack even when a static client keeps its original pixels.
                state.surface.commit();
            }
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
        _: &QueueHandle<Self>,
    ) {
        match event {
            xdg_toplevel::Event::Configure { width, height, .. } => {
                if width >= WIDTH
                    && height >= HEIGHT
                    && matches!(state.mode, Mode::Resize)
                    && !state.resize_switched
                {
                    state.resize_switched = true;
                    state.needs_paint = true;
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
        animate(state, qh);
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
    let pool = shm.create_pool(pool_fd.as_fd(), POOL_SIZE as i32, &qh, ());

    let surface = compositor.create_surface(&qh, ());
    let xdg_surface = wm_base.get_xdg_surface(&surface, &qh, ());
    let toplevel = xdg_surface.get_toplevel(&qh, ());
    toplevel.set_title("guest-shm-client".to_string());
    toplevel.set_app_id("com.zkwz.spatialstudio.testclient".to_string());
    if mode == Mode::Fixed {
        toplevel.set_min_size(WIDTH, HEIGHT);
        toplevel.set_max_size(WIDTH, HEIGHT);
    }

    let mut state = AppState {
        mode,
        running: true,
        surface,
        pixels: map_pool(&pool_fd),
        buf_stride: buf_stride_default(&pool, &qh),
        buf_resize_small: buf_resize_small_default(&pool, &qh),
        buffers: [0, 1, 2].map(|i| full_buffer(&pool, &qh, i)),
        free: [true; 3],
        frame: 0,
        resize_switched: false,
        needs_paint: true,
    };
    pool.destroy();
    drop(pool_fd);

    // commit once to trigger the initial configure round
    state.surface.commit();

    while state.running {
        if let Err(e) = event_queue.blocking_dispatch(&mut state) {
            eprintln!("guest-shm-client: dispatch failed: {e}");
            std::process::exit(2);
        }
    }

    toplevel.destroy();
    xdg_surface.destroy();
    state.surface.destroy();
    if let Err(e) = event_queue.roundtrip(&mut state) {
        eprintln!("guest-shm-client: final roundtrip failed: {e}");
        std::process::exit(2);
    }
    println!("guest-shm-client: clean exit");
}
