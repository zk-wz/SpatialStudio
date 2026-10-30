//! guest-window-probe: static musl Wayland test client for Phase 5 device
//! verification. Exercises multi-toplevel, xdg parent relations, xdg_popup
//! grab/dismiss and wl_subsurface z-order/damage against the host compositor.
//!
//! Usage: guest-window-probe <mode>
//! Modes: orient | loading | loading-exit | geometry | metadata | fullscreen | multi | parent | parent-late | popup | subsurface | commit-burst
//! Exit codes: 0 = xdg close received (clean shutdown), 1 = bad usage,
//!             2 = protocol/connection error.
//!
//! stdout contract (smoke needles): `probe:<mode>:<fact>` lines, one per
//! fact, flushed per line.
//!
//! Pixel format: little-endian ARGB8888 (byte order B,G,R,A in memory).
//! The host blits the whole window with a 180° flip: a pattern quadrant at
//! buffer (x,y) appears at framebuffer (W-1-x, H-1-y). All probe patterns
//! are asymmetric so orientation bugs cannot hide.

use std::cell::Cell;
use std::os::fd::{BorrowedFd, RawFd};
use wayland_client::globals::registry_queue_init;
use wayland_client::protocol::{
    wl_buffer, wl_callback, wl_compositor, wl_output, wl_pointer, wl_seat, wl_shm, wl_shm_pool,
    wl_surface,
};
use wayland_client::{Connection, Dispatch, Proxy as _, QueueHandle};
use wayland_protocols::xdg::shell::client::{
    xdg_popup, xdg_positioner, xdg_surface, xdg_toplevel, xdg_wm_base,
};
/// Regenerated minimal core protocol subset (wayland-client 0.31 has no
/// wl_subcompositor module in its `protocol` set). All generated types live
/// here; surfaces are converted via `Proxy::from_id` when crossing in.
mod core_extra {
    use ::wayland_client;
    use wayland_client::protocol::__interfaces::*;
    wayland_scanner::generate_client_code!("wl_subcompositor.xml");
}
use core_extra::{wl_subcompositor, wl_subsurface};

const WIDTH: i32 = 1920;
const HEIGHT: i32 = 1080;
const BPP: i32 = 4;
const MAIN_STRIDE: i32 = WIDTH * BPP;
const MAIN_BYTES: usize = WIDTH as usize * HEIGHT as usize * BPP as usize;

const POPUP_W: i32 = 64;
const POPUP_H: i32 = 64;
const POPUP_BYTES: usize = POPUP_W as usize * POPUP_H as usize * BPP as usize;

const SUB1_W: i32 = 200;
const SUB1_H: i32 = 200;
const SUB1_BYTES: usize = SUB1_W as usize * SUB1_H as usize * BPP as usize;

const SUB2_W: i32 = 300;
const SUB2_H: i32 = 300;
const SUB2_BYTES: usize = SUB2_W as usize * SUB2_H as usize * BPP as usize;

// pool layout (byte offsets)
const OFF_A: usize = 0;
const OFF_B: usize = OFF_A + MAIN_BYTES;
const OFF_POPUP: usize = OFF_B + MAIN_BYTES;
const OFF_SUB1: usize = OFF_POPUP + POPUP_BYTES;
const OFF_SUB2A: usize = OFF_SUB1 + SUB1_BYTES;
const OFF_SUB2B: usize = OFF_SUB2A + SUB2_BYTES;
const OFF_C: usize = OFF_SUB2B + SUB2_BYTES;
const POOL_SIZE: usize = OFF_C + MAIN_BYTES;

// colors (B,G,R,A byte order in memory)
const QUAD_TL: [u8; 4] = [0x00, 0x00, 0xFF, 0xFF]; // red
const QUAD_TR: [u8; 4] = [0x00, 0xFF, 0x00, 0xFF]; // green
const QUAD_BL: [u8; 4] = [0xFF, 0x00, 0x00, 0xFF]; // blue
const QUAD_BR: [u8; 4] = [0xFF, 0xFF, 0xFF, 0xFF]; // white
const WIN_B_COLOR: [u8; 4] = [0x80, 0x00, 0xFF, 0xFF]; // purple
const POPUP_COLOR: [u8; 4] = [0xFF, 0x00, 0x00, 0xFF]; // blue
const SUB1_COLOR: [u8; 4] = [0x00, 0xFF, 0xFF, 0xFF]; // yellow
const SUB2_COLOR: [u8; 4] = [0xFF, 0xFF, 0x00, 0xFF]; // cyan
const SUB2_BAR: [u8; 4] = [0x00, 0x00, 0x00, 0xFF]; // black scrolling bar

const BTN_LEFT: u32 = 0x110; // 272

thread_local! {
    static POOL_FD: Cell<RawFd> = const { Cell::new(-1) };
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Mode {
    Orient,
    Loading,
    LoadingExit,
    Geometry,
    Metadata,
    Fullscreen,
    Multi,
    Parent,
    ParentLate,
    Popup,
    Subsurface,
    CommitBurst,
}

/// Per-window user data for surfaces/buffers.
#[derive(Debug, Clone, Copy, PartialEq)]
enum WIndex {
    WinA,
    WinB,
    WinC,
    Popup,
    Sub1,
    Sub2,
}

/// Frame-callback tag.
#[derive(Debug, Clone, Copy, PartialEq)]
enum CbTag {
    Sub2Anim,
    CommitBurst,
    CommitRecovery,
}

struct WinState {
    surface: wl_surface::WlSurface,
    xdg_surface: xdg_surface::XdgSurface,
    toplevel: xdg_toplevel::XdgToplevel,
    buffer: wl_buffer::WlBuffer,
    buffer_offset: usize,
    painted: bool,
}

struct PopupState {
    surface: wl_surface::WlSurface,
    xdg_surface: xdg_surface::XdgSurface,
    popup: xdg_popup::XdgPopup,
    buffer: wl_buffer::WlBuffer,
    painted: bool,
    acked: bool,
    committed: bool,
}

struct SubState {
    surface: wl_surface::WlSurface,
    subsurf: wl_subsurface::WlSubsurface,
    bufs: [wl_buffer::WlBuffer; 2],
    next: usize,
    anim_frame: u32,
}

struct AppState {
    mode: Mode,
    running: bool,
    paint_after: std::time::Instant,
    qh: QueueHandle<AppState>,
    compositor: wl_compositor::WlCompositor,
    shm: wl_shm::WlShm,
    pool: wl_shm_pool::WlShmPool,
    wm_base: xdg_wm_base::XdgWmBase,
    seat: Option<wl_seat::WlSeat>,
    pointer: Option<wl_pointer::WlPointer>,
    win_a: Option<WinState>,
    win_b: Option<WinState>,
    win_c: Option<WinState>,
    parent_step: u8,
    popup: Option<PopupState>,
    popup_created: bool,
    sub1: Option<SubState>,
    sub2: Option<SubState>,
    geometry_changed: bool,
    closed_printed: bool,
    output_scale: i32,
    fullscreen_requested: bool,
    fullscreen_configured: bool,
    burst_started: bool,
    burst_callbacks: usize,
}

impl Drop for SubState {
    fn drop(&mut self) {
        // protocol-side cleanup: the proxy drop alone leaks the server object
        self.subsurf.destroy();
    }
}

// ---------------------------------------------------------------------------
// pool / paint plumbing
// ---------------------------------------------------------------------------

fn memfd_create() -> RawFd {
    // SAFETY: syscall with a static name string; kernel copies it.
    let rc = unsafe { libc::syscall(libc::SYS_memfd_create, b"guest-window-probe\0".as_ptr(), 0) };
    rc as RawFd
}

fn shm_open_fallback() -> RawFd {
    let name = format!("/guest-window-probe-{}", std::process::id());
    let cname = std::ffi::CString::new(name.as_bytes()).expect("no NUL in name");
    let fd = unsafe {
        libc::shm_open(
            cname.as_ptr(),
            libc::O_CREAT | libc::O_RDWR | libc::O_EXCL,
            0o600,
        )
    };
    if fd >= 0 {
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
        eprintln!("guest-window-probe: no pool fd available (memfd/shm_open failed)");
        std::process::exit(2);
    }
    if unsafe { libc::ftruncate(fd, POOL_SIZE as libc::off_t) } != 0 {
        eprintln!("guest-window-probe: ftruncate failed");
        std::process::exit(2);
    }
    fd
}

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
        eprintln!("guest-window-probe: mmap failed");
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

fn paint_region(offset: usize, len: usize, paint: impl FnOnce(&mut [u8])) {
    let map = map_pool();
    // SAFETY: offset+len <= POOL_SIZE by construction of every caller
    let slice = unsafe { std::slice::from_raw_parts_mut(map.0.add(offset), len) };
    paint(slice);
}

fn fill_solid(buf: &mut [u8], width: i32, height: i32, color: [u8; 4]) {
    for y in 0..height {
        for x in 0..width {
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&color);
        }
    }
}

/// Four-quadrant asymmetric pattern (TL red, TR green, BL blue, BR white).
fn fill_quadrants(buf: &mut [u8], width: i32, height: i32) {
    let hw = width / 2;
    let hh = height / 2;
    for y in 0..height {
        for x in 0..width {
            let c = match (x < hw, y < hh) {
                (true, true) => QUAD_TL,
                (false, true) => QUAD_TR,
                (true, false) => QUAD_BL,
                (false, false) => QUAD_BR,
            };
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&c);
        }
    }
}

/// sub2 animation: solid cyan + black scrolling bar (damage-driven).
/// The bar only spans the top 100 rows: the z-order overlap region
/// (150-250,150-250) between sub1 and sub2 stays deterministic cyan/yellow
/// for the smoke's overlap-pixel assertion.
fn fill_sub2_anim(buf: &mut [u8], width: i32, height: i32, frame: u32) {
    fill_solid(buf, width, height, SUB2_COLOR);
    let bar_x = (frame as i32 * 4) % width;
    let bar_w = 24;
    let bar_h = 100;
    for y in 0..bar_h.min(height) {
        for x in bar_x..(bar_x + bar_w).min(width) {
            let idx = ((y * width + x) * BPP) as usize;
            buf[idx..idx + 4].copy_from_slice(&SUB2_BAR);
        }
    }
}

fn create_buf(
    pool: &wl_shm_pool::WlShmPool,
    qh: &QueueHandle<AppState>,
    offset: usize,
    width: i32,
    height: i32,
    stride: i32,
    idx: WIndex,
) -> wl_buffer::WlBuffer {
    pool.create_buffer(
        offset as i32,
        width,
        height,
        stride,
        wl_shm::Format::Argb8888,
        qh,
        idx,
    )
}

impl AppState {
    fn paint_win(&mut self, idx: WIndex) {
        let win = match idx {
            WIndex::WinA => self.win_a.as_mut(),
            WIndex::WinB => self.win_b.as_mut(),
            WIndex::WinC => self.win_c.as_mut(),
            _ => None,
        };
        let Some(win) = win else { return };
        if win.painted {
            return;
        }
        let offset = win.buffer_offset;
        let purple = matches!(self.mode, Mode::Multi | Mode::ParentLate) && idx == WIndex::WinB;
        let child = self.mode == Mode::ParentLate && idx == WIndex::WinC;
        paint_region(offset, MAIN_BYTES, |s| {
            if child {
                fill_solid(s, WIDTH, HEIGHT, [255, 200, 0, 255]);
            } else if purple {
                fill_solid(s, WIDTH, HEIGHT, WIN_B_COLOR);
            } else {
                fill_quadrants(s, WIDTH, HEIGHT);
            }
        });
        win.surface.attach(Some(&win.buffer), 0, 0);
        win.surface.damage_buffer(0, 0, WIDTH, HEIGHT);
        win.surface.commit();
        win.painted = true;
    }

    /// Called after a toplevel configure + paint; emits the mode-specific
    /// "mapped" facts once each (window-level dedup via WinState.painted
    /// transition, tracked by the caller with the `just_painted` flag).
    fn on_win_painted(&mut self, idx: WIndex, just_painted: bool) {
        if !just_painted {
            return;
        }
        let a = self.win_a.as_ref().is_some_and(|w| w.painted);
        let b = self.win_b.as_ref().is_some_and(|w| w.painted);
        match (self.mode, idx) {
            (Mode::Orient, WIndex::WinA) => println!("probe:orient:mapped"),
            (Mode::CommitBurst, WIndex::WinA) => println!("probe:commit-burst:ready"),
            (Mode::Geometry, WIndex::WinA) => {
                println!("probe:geometry:mapped:1600x900");
                if !self.geometry_changed {
                    self.geometry_changed = true;
                    if let Some(win) = &self.win_a {
                        win.xdg_surface.set_window_geometry(0, 0, WIDTH, HEIGHT);
                        win.surface.commit();
                        println!("probe:geometry:requested:1920x1080");
                    }
                }
            }
            (Mode::Metadata, WIndex::WinA) => {
                if let Some(win) = &self.win_a {
                    win.toplevel
                        .set_app_id("org.spatialstudio.name-test".to_string());
                    win.toplevel.set_title("Metadata first".to_string());
                    win.toplevel.set_title("Metadata intermediate".to_string());
                    win.toplevel.set_title("Metadata final".to_string());
                    println!("probe:metadata:updated");
                }
            }
            (Mode::Multi, WIndex::WinA) => println!("probe:multi:winA"),
            (Mode::Multi, WIndex::WinB) => println!("probe:multi:winB"),
            (Mode::Parent, WIndex::WinA) if b => println!("probe:parent:mapped"),
            (Mode::Parent, WIndex::WinB) if a => println!("probe:parent:mapped"),
            (Mode::ParentLate, _) if a && b && self.win_c.as_ref().is_some_and(|w| w.painted) => {
                println!("probe:parent-late:mapped")
            }
            (Mode::Popup, WIndex::WinA) => println!("probe:popup:toplevel"),
            (Mode::Subsurface, WIndex::WinA) => println!("probe:subsurface:mapped"),
            _ => {}
        }
    }

    fn on_toplevel_configure(&mut self, idx: WIndex) {
        if matches!(self.mode, Mode::Loading | Mode::LoadingExit)
            && std::time::Instant::now() < self.paint_after
        {
            return;
        }
        let was_painted = match idx {
            WIndex::WinA => self.win_a.as_ref().map(|w| w.painted).unwrap_or(true),
            WIndex::WinB => self.win_b.as_ref().map(|w| w.painted).unwrap_or(true),
            WIndex::WinC => self.win_c.as_ref().map(|w| w.painted).unwrap_or(true),
            _ => true,
        };
        self.paint_win(idx);
        let now_painted = match idx {
            WIndex::WinA => self.win_a.as_ref().map(|w| w.painted).unwrap_or(false),
            WIndex::WinB => self.win_b.as_ref().map(|w| w.painted).unwrap_or(false),
            WIndex::WinC => self.win_c.as_ref().map(|w| w.painted).unwrap_or(false),
            _ => false,
        };
        self.on_win_painted(idx, !was_painted && now_painted);
    }

    /// wl_pointer press in popup mode: create + grab the popup with the press
    /// serial (the compositor INPUT_INJECT drives this deterministically).
    fn on_pointer_press(&mut self, serial: u32) {
        if self.mode == Mode::CommitBurst {
            let Some(win) = &self.win_a else { return };
            if self.burst_started {
                win.surface.frame(&self.qh, CbTag::CommitRecovery);
                win.surface.commit();
                println!("probe:commit-burst:recovery-requested");
                return;
            }
            self.burst_started = true;
            // Valid frame-only commits: the old compositor disconnected this
            // client before the marker buffer could ever become visible.
            for _ in 0..1200 {
                win.surface.frame(&self.qh, CbTag::CommitBurst);
                win.surface.commit();
            }
            // A different pool region avoids modifying a buffer still in use.
            paint_region(OFF_B, MAIN_BYTES, |s| {
                fill_solid(s, WIDTH, HEIGHT, SUB2_COLOR);
            });
            let marker = self.pool.create_buffer(
                OFF_B as i32,
                WIDTH,
                HEIGHT,
                MAIN_STRIDE,
                wl_shm::Format::Argb8888,
                &self.qh,
                WIndex::WinB,
            );
            win.surface.attach(Some(&marker), 0, 0);
            win.surface.damage_buffer(0, 0, WIDTH, HEIGHT);
            win.surface.frame(&self.qh, CbTag::CommitBurst);
            win.surface.commit();
            self.win_a.as_mut().expect("window still present").buffer = marker;
            println!("probe:commit-burst:sent:1201");
            return;
        }
        if self.mode == Mode::ParentLate {
            self.parent_step += 1;
            if self.parent_step == 5 {
                if let Some(child) = self.win_c.take() {
                    child.toplevel.destroy();
                    child.xdg_surface.destroy();
                    child.surface.destroy();
                }
            } else if let Some(child) = &self.win_c {
                let parent = match self.parent_step {
                    1 | 4 => self.win_a.as_ref(),
                    2 => self.win_b.as_ref(),
                    _ => None,
                };
                child.toplevel.set_parent(parent.map(|w| &w.toplevel));
                // Duplicate validated requests must neither reopen nor retire again.
                child.toplevel.set_parent(parent.map(|w| &w.toplevel));
            }
            println!("probe:parent-late:step:{}", self.parent_step);
            return;
        }
        if self.mode == Mode::Fullscreen {
            self.fullscreen_requested = !self.fullscreen_requested;
            if let Some(win) = &self.win_a {
                // Duplicate requests must still produce the requested state.
                for _ in 0..2 {
                    if self.fullscreen_requested {
                        win.toplevel.set_fullscreen(None);
                    } else {
                        win.toplevel.unset_fullscreen();
                    }
                }
                println!("probe:fullscreen:requested:{}", self.fullscreen_requested);
            }
            return;
        }
        if self.mode != Mode::Popup || self.popup.is_some() || self.popup_created {
            return;
        }
        self.popup_created = true;
        let (Some(parent), Some(seat)) = (&self.win_a, &self.seat) else {
            return;
        };
        let surface = self.compositor.create_surface(&self.qh, WIndex::Popup);
        let xdg_surface = self
            .wm_base
            .get_xdg_surface(&surface, &self.qh, WIndex::Popup);
        let positioner = self.wm_base.create_positioner(&self.qh, ());
        positioner.set_size(POPUP_W, POPUP_H);
        positioner.set_anchor_rect(100, 100, 1, 1);
        positioner.set_anchor(xdg_positioner::Anchor::TopLeft);
        positioner.set_gravity(xdg_positioner::Gravity::BottomRight);
        let popup = xdg_surface.get_popup(Some(&parent.xdg_surface), &positioner, &self.qh, ());
        popup.grab(seat, serial);
        // Paint before the configure round: xdg_popup.configure may never
        // arrive (smithay can emit only xdg_surface.configure). The buffer
        // is still only attached after ack (popup_commit_after_ack).
        paint_region(OFF_POPUP, POPUP_BYTES, |s| {
            fill_solid(s, POPUP_W, POPUP_H, POPUP_COLOR)
        });
        self.popup = Some(PopupState {
            surface: surface.clone(),
            xdg_surface,
            popup,
            buffer: create_buf(
                &self.pool,
                &self.qh,
                OFF_POPUP,
                POPUP_W,
                POPUP_H,
                POPUP_W * BPP,
                WIndex::Popup,
            ),
            painted: true,
            acked: false,
            committed: false,
        });
        // Initial commit after state exists so configure handlers can see it.
        surface.commit();
    }

    /// sub2 animation step: repaint into the free buffer, commit with damage.
    fn sub2_anim_step(&mut self) {
        if !self.running {
            return;
        }
        let Some(sub) = self.sub2.as_mut() else {
            return;
        };
        let idx = sub.next;
        sub.next = 1 - sub.next;
        sub.anim_frame = sub.anim_frame.wrapping_add(1);
        let off = if idx == 0 { OFF_SUB2A } else { OFF_SUB2B };
        let frame = sub.anim_frame;
        paint_region(off, SUB2_BYTES, |s| {
            fill_sub2_anim(s, SUB2_W, SUB2_H, frame)
        });
        let buf = sub.bufs[idx].clone();
        sub.surface.attach(Some(&buf), 0, 0);
        sub.surface.damage_buffer(0, 0, SUB2_W, SUB2_H);
        sub.surface.frame(&self.qh, CbTag::Sub2Anim);
        sub.surface.commit();
    }

    /// Attach + commit the popup buffer once both configure events are in.
    /// Event order is not guaranteed: smithay usually sends xdg_popup.configure
    /// before xdg_surface.configure, but the client queue can deliver them
    /// the other way. Either handler calls this; commit happens only when
    /// painted && acked && !committed.
    fn popup_commit_after_ack(&mut self) {
        if let Some(popup) = self.popup.as_mut() {
            if popup.painted && popup.acked && !popup.committed {
                popup.surface.attach(Some(&popup.buffer), 0, 0);
                popup.surface.damage_buffer(0, 0, POPUP_W, POPUP_H);
                popup.surface.commit();
                popup.committed = true;
                println!("probe:popup:mapped");
            }
        }
    }

    fn print_closed(&mut self) {
        if self.closed_printed {
            return;
        }
        self.closed_printed = true;
        match self.mode {
            Mode::Orient => println!("probe:orient:closed"),
            Mode::Loading | Mode::LoadingExit => println!("probe:loading:closed"),
            Mode::Geometry => println!("probe:geometry:closed"),
            Mode::Metadata => println!("probe:metadata:closed"),
            Mode::Fullscreen => println!("probe:fullscreen:closed"),
            Mode::Multi => println!("probe:multi:closed"),
            Mode::Parent => println!("probe:parent:closed"),
            Mode::ParentLate => println!("probe:parent-late:closed"),
            Mode::Popup => println!("probe:popup:closed"),
            Mode::Subsurface => println!("probe:subsurface:closed"),
            Mode::CommitBurst => println!("probe:commit-burst:closed"),
        }
    }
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

impl Dispatch<wl_surface::WlSurface, WIndex> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_surface::WlSurface,
        event: wl_surface::Event,
        index: &WIndex,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match event {
            wl_surface::Event::Enter { .. } => println!("probe:output:enter:{index:?}"),
            wl_surface::Event::Leave { .. } => println!("probe:output:leave:{index:?}"),
            _ => {}
        }
    }
}

impl Dispatch<wl_output::WlOutput, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_output::WlOutput,
        event: wl_output::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let wl_output::Event::Scale { factor } = event {
            state.output_scale = factor;
        }
    }
}

impl Dispatch<wl_buffer::WlBuffer, WIndex> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_buffer::WlBuffer,
        _: wl_buffer::Event,
        _: &WIndex,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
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

impl Dispatch<xdg_surface::XdgSurface, WIndex> for AppState {
    fn event(
        state: &mut Self,
        xdg_surface: &xdg_surface::XdgSurface,
        event: xdg_surface::Event,
        idx: &WIndex,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let xdg_surface::Event::Configure { serial } = event {
            xdg_surface.ack_configure(serial);
            if state.mode == Mode::Fullscreen && *idx == WIndex::WinA {
                if let Some(win) = &state.win_a {
                    // Publish only after the client received and acknowledged
                    // the actual wire state, then redraw the configured frame.
                    win.surface.attach(Some(&win.buffer), 0, 0);
                    win.surface.damage_buffer(0, 0, WIDTH, HEIGHT);
                    win.surface.commit();
                    println!("probe:fullscreen:acked:{}", state.fullscreen_configured);
                }
            }
            if *idx == WIndex::Popup {
                if let Some(popup) = state.popup.as_mut() {
                    popup.acked = true;
                }
                state.popup_commit_after_ack();
            }
        }
    }
}
impl Dispatch<xdg_positioner::XdgPositioner, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &xdg_positioner::XdgPositioner,
        _: xdg_positioner::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_subcompositor::WlSubcompositor, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_subcompositor::WlSubcompositor,
        _: wl_subcompositor::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<wl_subsurface::WlSubsurface, ()> for AppState {
    fn event(
        _: &mut Self,
        _: &wl_subsurface::WlSubsurface,
        _: wl_subsurface::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}

impl Dispatch<xdg_toplevel::XdgToplevel, WIndex> for AppState {
    fn event(
        state: &mut Self,
        _: &xdg_toplevel::XdgToplevel,
        event: xdg_toplevel::Event,
        idx: &WIndex,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match event {
            xdg_toplevel::Event::Configure { states, .. } => {
                if state.mode == Mode::Multi {
                    let activated = states.chunks_exact(4).any(|bytes| {
                        u32::from_ne_bytes(bytes.try_into().unwrap())
                            == xdg_toplevel::State::Activated as u32
                    });
                    println!("probe:activation:{idx:?}:{activated}");
                }
                if state.mode == Mode::Fullscreen {
                    state.fullscreen_configured = states.chunks_exact(4).any(|bytes| {
                        u32::from_ne_bytes(bytes.try_into().unwrap())
                            == xdg_toplevel::State::Fullscreen as u32
                    });
                }
                state.on_toplevel_configure(*idx);
            }
            xdg_toplevel::Event::Close => {
                state.running = false;
                state.print_closed();
            }
            _ => {}
        }
    }
}

impl Dispatch<xdg_popup::XdgPopup, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &xdg_popup::XdgPopup,
        event: xdg_popup::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match event {
            xdg_popup::Event::Configure { .. } => {
                if let Some(popup) = state.popup.as_mut() {
                    if !popup.painted {
                        paint_region(OFF_POPUP, POPUP_BYTES, |s| {
                            fill_solid(s, POPUP_W, POPUP_H, POPUP_COLOR)
                        });
                        popup.painted = true;
                    }
                }
                state.popup_commit_after_ack();
            }
            xdg_popup::Event::PopupDone => {
                println!("probe:popup:done");
                if let Some(popup) = state.popup.take() {
                    popup.popup.destroy();
                    popup.xdg_surface.destroy();
                    popup.surface.destroy();
                }
            }
            _ => {}
        }
    }
}
impl Dispatch<wl_seat::WlSeat, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_seat::WlSeat,
        event: wl_seat::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let wl_seat::Event::Capabilities { capabilities } = event {
            let caps = capabilities
                .into_result()
                .unwrap_or_else(|_| wl_seat::Capability::empty());
            if caps.contains(wl_seat::Capability::Pointer) && state.pointer.is_none() {
                if let Some(seat) = &state.seat {
                    let pointer = seat.get_pointer(&state.qh, ());
                    state.pointer = Some(pointer);
                }
            }
        }
    }
}

impl Dispatch<wl_pointer::WlPointer, ()> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_pointer::WlPointer,
        event: wl_pointer::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        if let wl_pointer::Event::Button {
            serial,
            button,
            state: button_state,
            ..
        } = event
        {
            let pressed = button_state.into_result().ok() == Some(wl_pointer::ButtonState::Pressed);
            if button == BTN_LEFT && pressed {
                state.on_pointer_press(serial);
            }
        }
    }
}

impl Dispatch<wl_callback::WlCallback, CbTag> for AppState {
    fn event(
        state: &mut Self,
        _: &wl_callback::WlCallback,
        _: wl_callback::Event,
        tag: &CbTag,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match tag {
            CbTag::Sub2Anim => state.sub2_anim_step(),
            CbTag::CommitBurst => {
                state.burst_callbacks += 1;
                if state.burst_callbacks == 1201 {
                    println!("probe:commit-burst:callbacks:1201");
                }
            }
            CbTag::CommitRecovery => println!("probe:commit-burst:recovered"),
        }
    }
}

// ---------------------------------------------------------------------------
// window setup
// ---------------------------------------------------------------------------

impl AppState {
    fn new_win(
        compositor: &wl_compositor::WlCompositor,
        wm_base: &xdg_wm_base::XdgWmBase,
        pool: &wl_shm_pool::WlShmPool,
        qh: &QueueHandle<Self>,
        idx: WIndex,
        offset: usize,
        title: &str,
    ) -> WinState {
        let surface = compositor.create_surface(qh, idx);
        let xdg_surface = wm_base.get_xdg_surface(&surface, qh, idx);
        let toplevel = xdg_surface.get_toplevel(qh, idx);
        toplevel.set_title(title.to_string());
        toplevel.set_app_id("com.zkwz.spatialstudio.testprobe".to_string());
        let buffer = create_buf(pool, qh, offset, WIDTH, HEIGHT, MAIN_STRIDE, idx);
        WinState {
            surface,
            xdg_surface,
            toplevel,
            buffer,
            buffer_offset: offset,
            painted: false,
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
            "usage: guest-window-probe <orient|geometry|metadata|fullscreen|multi|parent|parent-late|popup|subsurface|commit-burst>"
        );
        std::process::exit(1);
    }
    let mode = match args[1].as_str() {
        "orient" => Mode::Orient,
        "loading" => Mode::Loading,
        "loading-exit" => Mode::LoadingExit,
        "geometry" => Mode::Geometry,
        "metadata" => Mode::Metadata,
        "fullscreen" => Mode::Fullscreen,
        "multi" => Mode::Multi,
        "parent" => Mode::Parent,
        "parent-late" => Mode::ParentLate,
        "popup" => Mode::Popup,
        "subsurface" => Mode::Subsurface,
        "commit-burst" => Mode::CommitBurst,
        other => {
            eprintln!("guest-window-probe: unknown mode {other}");
            std::process::exit(1);
        }
    };

    let conn = match Connection::connect_to_env() {
        Ok(c) => c,
        Err(e) => {
            eprintln!("guest-window-probe: connect failed: {e}");
            std::process::exit(2);
        }
    };
    let (globals, mut event_queue) = match registry_queue_init(&conn) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-window-probe: registry init failed: {e}");
            std::process::exit(2);
        }
    };
    let qh = event_queue.handle();

    let compositor = match globals.bind::<wl_compositor::WlCompositor, _, _>(&qh, 4..=6, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-window-probe: no wl_compositor: {e}");
            std::process::exit(2);
        }
    };
    let shm = match globals.bind::<wl_shm::WlShm, _, _>(&qh, 1..=2, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-window-probe: no wl_shm: {e}");
            std::process::exit(2);
        }
    };
    let wm_base = match globals.bind::<xdg_wm_base::XdgWmBase, _, _>(&qh, 1..=6, ()) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("guest-window-probe: no xdg_wm_base: {e}");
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

    let mut state = AppState {
        mode,
        running: true,
        paint_after: std::time::Instant::now() + std::time::Duration::from_secs(10),
        qh: qh.clone(),
        compositor: compositor.clone(),
        shm,
        pool,
        wm_base: wm_base.clone(),
        seat: None,
        pointer: None,
        win_a: None,
        win_b: None,
        win_c: None,
        parent_step: 0,
        popup: None,
        popup_created: false,
        sub1: None,
        sub2: None,
        geometry_changed: false,
        closed_printed: false,
        output_scale: 1,
        fullscreen_requested: false,
        fullscreen_configured: false,
        burst_started: false,
        burst_callbacks: 0,
    };

    let _output: wl_output::WlOutput = globals.bind(&qh, 2..=4, ()).unwrap();
    event_queue.roundtrip(&mut state).unwrap();
    println!("probe:output:initial_scale:{}", state.output_scale);
    // This assertion precedes get_toplevel, catching a density change that
    // otherwise arrives too late for EGL/toolkit Surface initialization.
    if let Ok(expected) = std::env::var("PROBE_EXPECT_OUTPUT_SCALE") {
        assert_eq!(expected.parse::<i32>().unwrap(), state.output_scale);
    }

    // window setup per mode
    let win_a = AppState::new_win(
        &compositor,
        &wm_base,
        &state.pool,
        &qh,
        WIndex::WinA,
        OFF_A,
        "probe-win-a",
    );
    state.win_a = Some(win_a);
    if mode == Mode::Geometry {
        // The first real buffer maps a 1600x900 visible geometry inside the
        // fixed 1920x1080 wl_shm allocation. After map, on_win_painted grows
        // that geometry to the full buffer without any host resize input.
        state
            .win_a
            .as_ref()
            .unwrap()
            .xdg_surface
            .set_window_geometry(160, 90, 1600, 900);
    }
    if matches!(mode, Mode::Multi | Mode::Parent | Mode::ParentLate) {
        let win_b = AppState::new_win(
            &compositor,
            &wm_base,
            &state.pool,
            &qh,
            WIndex::WinB,
            OFF_B,
            "probe-win-b",
        );
        if mode == Mode::Parent {
            win_b.toplevel.set_title("Dialog".to_string());
            if let Some(a) = &state.win_a {
                win_b.toplevel.set_parent(Some(&a.toplevel));
            }
        }
        state.win_b = Some(win_b);
    }
    if mode == Mode::ParentLate {
        let child = AppState::new_win(
            &compositor,
            &wm_base,
            &state.pool,
            &qh,
            WIndex::WinC,
            OFF_C,
            "probe-win-c",
        );
        child.xdg_surface.set_window_geometry(0, 0, 300, 200);
        state.win_c = Some(child);
    }
    if matches!(
        mode,
        Mode::Popup | Mode::Fullscreen | Mode::ParentLate | Mode::CommitBurst
    ) {
        let seat = match globals.bind::<wl_seat::WlSeat, _, _>(&qh, 1..=9, ()) {
            Ok(v) => v,
            Err(e) => {
                eprintln!("guest-window-probe: no wl_seat: {e}");
                std::process::exit(2);
            }
        };
        state.seat = Some(seat);
    }
    if mode == Mode::Subsurface {
        let subcompositor =
            match globals.bind::<wl_subcompositor::WlSubcompositor, _, _>(&qh, 1..=1, ()) {
                Ok(v) => v,
                Err(e) => {
                    eprintln!("guest-window-probe: no wl_subcompositor: {e}");
                    std::process::exit(2);
                }
            };
        // sub2 created FIRST (below), sub1 SECOND (above)
        let make_subsurf = |surface: &wl_surface::WlSurface, x: i32, y: i32| {
            let parent_extra = core_extra::wl_surface::WlSurface::from_id(
                &conn,
                state.win_a.as_ref().unwrap().surface.id(),
            )
            .unwrap();
            let child_extra =
                core_extra::wl_surface::WlSurface::from_id(&conn, surface.id()).unwrap();
            let subsurf = subcompositor.get_subsurface(&child_extra, &parent_extra, &qh, ());
            subsurf.set_position(x, y);
            subsurf
        };
        let (sub2_surface, sub2_subsurf, sub2_bufs) = {
            let surface = compositor.create_surface(&qh, WIndex::Sub2);
            let subsurf = make_subsurf(&surface, 150, 150);
            // desync: the sub2 animation commits independently of the
            // toplevel (sync subsurfaces only apply with their parent)
            subsurf.set_desync();
            let bufs = [
                create_buf(
                    &state.pool,
                    &qh,
                    OFF_SUB2A,
                    SUB2_W,
                    SUB2_H,
                    SUB2_W * BPP,
                    WIndex::Sub2,
                ),
                create_buf(
                    &state.pool,
                    &qh,
                    OFF_SUB2B,
                    SUB2_W,
                    SUB2_H,
                    SUB2_W * BPP,
                    WIndex::Sub2,
                ),
            ];
            (surface, subsurf, bufs)
        };
        let (sub1_surface, sub1_subsurf) = {
            let surface = compositor.create_surface(&qh, WIndex::Sub1);
            let subsurf = make_subsurf(&surface, 50, 50);
            (surface, subsurf)
        };
        // paint sub1 (static yellow)
        paint_region(OFF_SUB1, SUB1_BYTES, |s| {
            fill_solid(s, SUB1_W, SUB1_H, SUB1_COLOR)
        });
        let sub1_buf = create_buf(
            &state.pool,
            &qh,
            OFF_SUB1,
            SUB1_W,
            SUB1_H,
            SUB1_W * BPP,
            WIndex::Sub1,
        );
        sub1_surface.attach(Some(&sub1_buf), 0, 0);
        sub1_surface.damage_buffer(0, 0, SUB1_W, SUB1_H);
        sub1_surface.commit();
        state.sub1 = Some(SubState {
            surface: sub1_surface,
            subsurf: sub1_subsurf,
            bufs: [sub1_buf.clone(), sub1_buf],
            next: 0,
            anim_frame: 0,
        });
        state.sub2 = Some(SubState {
            surface: sub2_surface,
            subsurf: sub2_subsurf,
            bufs: sub2_bufs,
            next: 0,
            anim_frame: 0,
        });
        // first sub2 frame (kicks the anim loop via its own frame callback)
        state.sub2_anim_step();
    }

    // empty commits trigger the initial configure round
    if let Some(a) = &state.win_a {
        a.surface.commit();
    }
    if let Some(b) = &state.win_b {
        b.surface.commit();
    }

    while state.running {
        if matches!(mode, Mode::Loading | Mode::LoadingExit) {
            event_queue
                .dispatch_pending(&mut state)
                .expect("dispatch pending");
            if std::time::Instant::now() >= state.paint_after {
                if mode == Mode::LoadingExit {
                    if let Some(window) = state.win_a.take() {
                        window.toplevel.destroy();
                        window.xdg_surface.destroy();
                        window.surface.destroy();
                    }
                    state.running = false;
                    continue;
                }
                state.on_toplevel_configure(WIndex::WinA);
            }
            conn.flush().expect("flush");
            if let Some(guard) = event_queue.prepare_read() {
                use std::os::fd::AsRawFd;
                let mut poll = libc::pollfd {
                    fd: guard.connection_fd().as_raw_fd(),
                    events: libc::POLLIN,
                    revents: 0,
                };
                // Bounded test-client delay, never a product window-opening timer.
                if unsafe { libc::poll(&mut poll, 1, 20) } > 0 {
                    guard.read().expect("read events");
                }
            }
        } else if let Err(e) = event_queue.blocking_dispatch(&mut state) {
            eprintln!("guest-window-probe: dispatch failed: {e}");
            std::process::exit(2);
        }
        // Configure may have been delivered without going through the
        // popup-specific handler pairing; try commit after every round.
        state.popup_commit_after_ack();
    }

    // final roundtrip: flush destroy messages; state stays intact until drop
    if let Err(e) = event_queue.roundtrip(&mut state) {
        eprintln!("guest-window-probe: final roundtrip failed: {e}");
        std::process::exit(2);
    }
    drop(state.win_a);
    drop(state.win_b);
    drop(state.win_c);
    drop(state.popup);
    drop(state.sub1);
    drop(state.sub2);
    drop(state.shm);
    drop(state.pool);
    println!(
        "probe:{}:exit",
        match mode {
            Mode::Orient => "orient",
            Mode::Loading => "loading",
            Mode::LoadingExit => "loading-exit",
            Mode::Geometry => "geometry",
            Mode::Metadata => "metadata",
            Mode::Fullscreen => "fullscreen",
            Mode::Multi => "multi",
            Mode::Parent => "parent",
            Mode::ParentLate => "parent-late",
            Mode::Popup => "popup",
            Mode::Subsurface => "subsurface",
            Mode::CommitBurst => "commit-burst",
        }
    );
}
