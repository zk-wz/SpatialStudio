//! The compositor run loop: Wayland socket setup, client accept with peer
//! credential checks, event sources and the calloop loop itself.
//!
//! Lives in its own module so `state.rs` stays a pure state + handler unit.

//! CoreState: the single-threaded compositor state + smithay handler impls +
//! the calloop run function.

use std::collections::HashMap;
use std::os::unix::io::AsRawFd;
use std::os::unix::net::UnixStream;
use std::path::PathBuf;
use std::sync::mpsc::SyncSender as ReadySender;
use std::sync::Arc;
use std::time::{Duration, Instant};

use calloop::generic::Generic;
use calloop::timer::TimeoutAction;
use calloop::{EventLoop, Interest, Mode, PostAction};
use runtime_ipc::ErrorCode;
use smithay::input::SeatState;
use smithay::output::{Output, PhysicalProperties, Scale, Subpixel};
use smithay::reexports::wayland_server::{Display, ListeningSocket};
use smithay::utils::{Size, Transform};
use smithay::wayland::compositor::CompositorState;
use smithay::wayland::dmabuf::DmabufState;
use smithay::wayland::selection::data_device::DataDeviceState;
use smithay::wayland::shell::xdg::XdgShellState;
use smithay::wayland::shm::ShmState;

use tracing::{info, warn};

use super::state::{ClientState, CoreState, FRAME_PACING_MS};
use crate::callbacks::CompositorCallbacks;
use crate::config::CompositorConfig;
use crate::control::{ControlMsg, StartResult};
use crate::StartError;
use buffer_bridge::FormatInfo;
use host_renderer::EglBackend;

// ---------------------------------------------------------------------------
// run loop
// ---------------------------------------------------------------------------

fn peer_cred(stream: &UnixStream) -> Option<(u32, u32)> {
    // SAFETY: ucred is POD; getsockopt writes it on success
    unsafe {
        let mut cred: libc::ucred = std::mem::zeroed();
        let mut len = std::mem::size_of::<libc::ucred>() as libc::socklen_t;
        let rc = libc::getsockopt(
            stream.as_raw_fd(),
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            &mut cred as *mut _ as *mut libc::c_void,
            &mut len,
        );
        if rc == 0 && len >= std::mem::size_of::<libc::ucred>() as libc::socklen_t {
            Some((cred.pid as u32, cred.uid as u32))
        } else {
            None
        }
    }
}

/// The Wayland socket lives in the app's private dir; the kernel peer uid must
/// match the app uid (SRT does not change uids). Foreign peers are dropped.
fn peer_is_same_uid(stream: &UnixStream) -> bool {
    // SAFETY: getuid has no preconditions
    let my_uid = unsafe { libc::getuid() };
    match peer_cred(stream) {
        Some((_, uid)) => uid == my_uid,
        None => false,
    }
}

/// Phase 4: probe the host GPU, build the capability report, create the
/// linux-dmabuf global (only when the host EGL can import) and persist the
/// report into the runtime dir for diagnostics export. Returns the pieces
fn setup_dmabuf(
    dh: &smithay::reexports::wayland_server::DisplayHandle,
    backend: Option<&EglBackend>,
    config: &CompositorConfig,
) -> DmabufState {
    let mut report = backend.map(|b| b.capabilities()).unwrap_or_default();
    if report.main_device == 0 {
        report.main_device = host_renderer::device::kgsl_device_number();
    }
    let mut dmabuf_state = DmabufState::new();
    // advertise the union of what the host can actually consume: EGLImage
    // import (L2) + CPU-mappable linear formats (L1). Empty union = no
    // consumer = no global.
    let mut advertised: Vec<FormatInfo> = report.import_formats.clone();
    for f in report.cpu_mappable_formats.iter() {
        if !advertised.contains(f) {
            advertised.push(*f);
        }
    }
    if !advertised.is_empty() {
        let formats: Vec<smithay::backend::allocator::Format> = advertised
            .iter()
            .map(|f| {
                use smithay::backend::allocator::{Format, Fourcc, Modifier};
                Format {
                    code: Fourcc::try_from(f.fourcc).unwrap_or(Fourcc::Xrgb8888),
                    modifier: Modifier::from(f.modifier),
                }
            })
            .collect();
        // NOTE (Phase 4.1): v3 global (legacy format/modifier events only).
        // The default-feedback builder was the initial choice, but Mesa
        // 26.1.6's feedback-table path crashed the guest client (SIGBUS
        // BUS_ADRALN @0x1 right after reading the table, strace-verified).
        // The legacy v3 path is the pre-feedback protocol every compositor
        // used for years; revisit feedback_v1 when the crash is understood.
        dmabuf_state.create_global::<CoreState>(&dh, formats);
        #[cfg(target_os = "android")]
        if report.native_fence_sync {
            crate::image_allocator::advertise(dh);
        }
        report.dmabuf_global_advertised = true;
        info!(
            name: "dmabuf_global_ready",
            formats = advertised.len(),
            l2_formats = report.import_formats.len(),
            l1_formats = report.cpu_mappable_formats.len(),
            main_device = report.main_device,
            version = 3,
        );
    } else {
        warn!(
            name: "dmabuf_global_skipped",
            reason = "no host dmabuf import capability",
        );
    }
    let egl_dmabuf_import_modifiers = report
        .egl_extensions
        .iter()
        .any(|s| s == "EGL_EXT_image_dma_buf_import_modifiers");
    info!(
        name: "gpu_capability",
        kgsl_opened = report.kgsl_open,
        kgsl_chip_id = report.kgsl_chip_id,
        egl_dmabuf_import = !report.import_formats.is_empty(),
        egl_dmabuf_import_modifiers = egl_dmabuf_import_modifiers,
        import_formats_count = report.import_formats.len(),
        cpu_mappable_formats_count = report.cpu_mappable_formats.len(),
        native_fence_sync = report.native_fence_sync,
        dmabuf_global_advertised = report.dmabuf_global_advertised,
        main_device = report.main_device,
    );
    // persist for diagnostics export (runtime dir == socket dir)
    if let Ok(json) = serde_json::to_string_pretty(&report) {
        let path = config.socket_dir.join("gpu-capability.json");
        if let Err(e) = std::fs::write(&path, json) {
            warn!(name: "gpu_capability_write_failed", reason = format!("{e}"));
        }
    }
    dmabuf_state
}
pub fn run(
    config: CompositorConfig,
    vm: jni::JavaVM,
    callbacks: Arc<dyn CompositorCallbacks>,
    ready_tx: ReadySender<Result<StartResult, StartError>>,
) {
    // XKB data root: set before any keymap compilation
    if let Some(root) = &config.xkb_config_root {
        std::env::set_var("XKB_CONFIG_ROOT", root);
    }

    let socket_path: PathBuf = config.socket_dir.join("wayland-0");
    let Some(parent) = socket_path.parent() else {
        let _ = ready_tx.send(Err(StartError::BadSocketPath(format!("{socket_path:?}"))));
        return;
    };
    let _ = std::fs::create_dir_all(parent);
    // stale socket from a crashed run: unlink, then bind via the source
    let _ = std::fs::remove_file(&socket_path);

    // bind at the absolute path (ListeningSocketSource resolves names against
    // XDG_RUNTIME_DIR, which is NOT set in the app process): bind_absolute +
    // a plain Generic event source instead.
    let listener = match ListeningSocket::bind_absolute(socket_path.clone()) {
        Ok(l) => l,
        Err(e) => {
            let _ = ready_tx.send(Err(StartError::BadSocketPath(format!("{e:?}"))));
            return;
        }
    };

    let display = match Display::<CoreState>::new() {
        Ok(d) => d,
        Err(e) => {
            let _ = ready_tx.send(Err(StartError::BadSocketPath(format!("{e:?}"))));
            return;
        }
    };
    let dh = display.handle();

    // EGL backend (Phase 3 device gate: emits egl_init on success)
    let backend = match EglBackend::init(config.readback_enabled) {
        Ok(b) => Some(b),
        Err(e) => {
            callbacks.on_fatal(ErrorCode::COMPOSITOR_EGL_INIT_FAILED.0, format!("{e}"));
            let _ = ready_tx.send(Err(StartError::BadSocketPath(format!(
                "egl init failed: {e}"
            ))));
            return;
        }
    };

    // Phase 4: GPU capability probe + linux-dmabuf global (v4 + feedback_v1).
    let dmabuf_state = setup_dmabuf(&dh, backend.as_ref(), &config);

    // seat + input devices
    let mut seat_state = SeatState::new();
    let mut seat = seat_state.new_wl_seat(&dh, "spatial");
    let pointer = seat.add_pointer();
    smithay::wayland::relative_pointer::RelativePointerManagerState::new::<CoreState>(&dh);
    // Clients repeat held keys via wl_keyboard.repeat_info. Send each physical edge once.
    let keyboard = match seat.add_keyboard(
        smithay::input::keyboard::XkbConfig {
            rules: "evdev",
            model: "pc105",
            layout: "us",
            variant: "",
            options: None,
        },
        200,
        25,
    ) {
        Ok(k) => k,
        Err(e) => {
            callbacks.on_fatal(
                ErrorCode::COMPOSITOR_START_FAILED.0,
                format!("keymap compile failed: {e:?}"),
            );
            let _ = ready_tx.send(Err(StartError::BadSocketPath(format!("{e:?}"))));
            return;
        }
    };
    let _dialog_global =
        smithay::wayland::shell::xdg::dialog::XdgDialogState::new::<CoreState>(&dh);
    let _text_input_global =
        smithay::wayland::text_input::TextInputManagerState::new::<CoreState>(&dh);
    {
        use smithay::wayland::text_input::TextInputSeat;
        seat.text_input().set_compositor_input_method(true);
    }

    let output = Output::new(
        "PICO-1".to_string(),
        PhysicalProperties {
            size: Size::from((config.window_width, config.window_height)),
            subpixel: Subpixel::Unknown,
            make: "PICO".into(),
            model: "SpatialDesktop-Linux-1".into(),
            serial_number: "PICO-1".into(),
        },
    );
    let output_mode = smithay::output::Mode {
        size: Size::from((config.window_width, config.window_height)),
        refresh: 60_000,
    };
    output.set_preferred(output_mode);
    // Without a current mode, xdg-output advertises 0×0 logical size and
    // clients (mpv/SDL/Chromium) attach a 1-pixel-wide buffer that looks
    // like vertical color bars when stretched to 1920×1080.
    output.change_current_state(
        Some(output_mode),
        Some(Transform::Normal),
        Some(Scale::Integer(1)),
        Some((0, 0).into()),
    );
    output.create_global::<CoreState>(&dh);
    let viewporter_state = smithay::wayland::viewporter::ViewporterState::new::<CoreState>(&dh);
    let fractional_scale_state =
        smithay::wayland::fractional_scale::FractionalScaleManagerState::new::<CoreState>(&dh);
    let output_manager_state =
        smithay::wayland::output::OutputManagerState::new_with_xdg_output::<CoreState>(&dh);
    info!(
        name: "wayland_globals",
        viewporter = true,
        fractional_scale = true,
        xdg_output = true,
        xdg_dialog = true,
        output_w = config.window_width,
        output_h = config.window_height,
    );

    let mut event_loop: EventLoop<CoreState> = match EventLoop::try_new() {
        Ok(l) => l,
        Err(e) => {
            let _ = ready_tx.send(Err(StartError::BadSocketPath(format!("{e:?}"))));
            return;
        }
    };
    let loop_handle = event_loop.handle();
    let mut state = CoreState {
        dh: dh.clone(),
        loop_handle: loop_handle.clone(),
        acquires: Vec::new(),
        compositor_state: CompositorState::new::<CoreState>(&dh),
        shm_state: ShmState::new::<CoreState>(&dh, []),
        output,
        xdg_state: XdgShellState::new::<CoreState>(&dh),
        data_device_state: DataDeviceState::new::<CoreState>(&dh),
        primary_selection_state:
            smithay::wayland::selection::primary_selection::PrimarySelectionState::new::<CoreState>(
                &dh,
            ),
        viewporter_state,
        fractional_scale_state,
        output_manager_state,
        seat_state,
        pointer,
        keyboard,
        backend,
        dmabuf_state,
        last_buffer_path_event: HashMap::new(),
        metadata_updates: crate::metadata_updates::MetadataUpdates::default(),
        vm,
        models: HashMap::new(),
        stop_barrier: crate::stop_barrier::StopBarrier::default(),
        surface_to_window: HashMap::new(),
        toplevels: HashMap::new(),
        window_sizes: HashMap::new(),
        window_ui_scales: HashMap::new(),
        physical_surface_sizes: HashMap::new(),
        render_surface_sizes: HashMap::new(),
        ui_buffer_scale: 1,
        window_corner_radii: HashMap::new(),
        window_edge_fades: HashMap::new(),
        window_geometries: HashMap::new(),
        embedded_positions: HashMap::new(),
        embedded_order: Vec::new(),
        embedded_move: None,
        embedded_root_restore_sizes: HashMap::new(),
        embedded_root_requested_sizes: HashMap::new(),
        embedded_recenter_pending: std::collections::HashSet::new(),
        last_resize_configure: HashMap::new(),
        resize_settle_deadlines: HashMap::new(),
        resize_feedback: HashMap::new(),
        callbacks,
        config: config.clone(),
        pending_callbacks: HashMap::new(),
        hidden_buffers: HashMap::new(),
        pending_renders: HashMap::new(),
        coalesced_renders: std::collections::HashSet::new(),
        pending_effect_renders: std::collections::HashSet::new(),
        effect_flush_scheduled: false,
        host_presentation_revisions: HashMap::new(),
        active_surface_handles: HashMap::new(),
        frame_receipts: HashMap::new(),
        unsent_frames: std::collections::HashSet::new(),
        pending_attach_failures: HashMap::new(),
        pending_host_closes: std::collections::HashSet::new(),
        presentation_attempts: HashMap::new(),
        failed_presentation_revisions: HashMap::new(),
        last_callback_tick: HashMap::new(),
        current_callback_tick: None,
        serial: 0,
        focused: None,
        pending_focus: None,
        seat: seat.clone(),
        popup_manager: smithay::desktop::PopupManager::default(),
        rendered_commits: HashMap::new(),
        popup_grab: None,
        pinned_visibility: HashMap::new(),
        last_reported_visibility: HashMap::new(),
        started: Instant::now(),
        last_pointer: (0.0, 0.0),
        pointer_trace_pending: false,
        last_pointer_flush: None,
        retirements: HashMap::new(),
        force_stops: Vec::new(),
        window_to_client: HashMap::new(),
        last_ime_enabled: false,
        last_ime_window: None,
        last_ime_config: (0, 0),
        last_ime_cursor: None,
        ime_generation: 0,
        last_ime_generation: 0,
        clipboard_transfers: Arc::default(),
        clipboard_readers: Arc::default(),
        guest_selection: None,
        primary_selection: None,
        client_drag: None,
        last_input_time_ms: 0,
        pressed_pointer_buttons: std::collections::HashSet::new(),
    };

    // 1. client accept source
    let _ = loop_handle.insert_source(
        Generic::new(listener, Interest::READ, Mode::Level),
        move |_, listener_wrapper, state| {
            // SAFETY: the listener lives in the event source for the loop's
            // lifetime
            let listener = unsafe { listener_wrapper.get_mut() };
            while let Ok(Some(stream)) = listener.accept() {
                if !peer_is_same_uid(&stream) {
                    warn!(name: "client_peer_rejected", detail = "uid mismatch");
                    continue; // drop the stream
                }
                let pid = peer_cred(&stream).map(|(pid, _)| pid);
                // Same-UID credentials have been verified. Establish the initial
                // output density before dispatching this client's registry bind.
                state.prepare_client_output(pid.unwrap_or(0));
                let process =
                    crate::peer_process::PeerProcess::from_socket(&stream, pid).map(Arc::new);
                info!(name: "client_process_identity", pid, pidfd = process.is_some());
                let client_state = Arc::new(ClientState::with_pid(pid, process));
                match state.dh.insert_client(stream, client_state) {
                    Ok(_client) => {}
                    Err(e) => warn!(name: "client_insert_failed", detail = format!("{e}")),
                }
            }
            Ok(PostAction::Continue)
        },
    );

    // 2. display dispatch source (Display implements AsFd via the backend).
    // READ-only: outgoing events are flushed by the pacing timer and after
    // server-initiated sends (BOTH interest on an epoll fd busy-loops).
    let display_token = loop_handle.insert_source(
        Generic::new(display, Interest::READ, Mode::Level),
        |_, display_wrapper, state| {
            // SAFETY: the Display lives inside the event source for the loop's
            // lifetime; we never drop it before the loop ends
            if state.stop_barrier.blocked() {
                // A readiness event may already have been queued when another source paused us.
                return Ok(PostAction::Disable);
            }
            let display = unsafe { display_wrapper.get_mut() };
            if let Err(e) = display.dispatch_clients(state) {
                warn!(name: "dispatch_failed", detail = format!("{e}"));
            }
            if let Err(e) = display.flush_clients() {
                warn!(name: "flush_failed", detail = format!("{e}"));
            }
            Ok(PostAction::Continue)
        },
    );

    // 3. control channel
    let (control_tx, control_rx) = calloop::channel::channel::<ControlMsg>();
    let weak_loop = loop_handle.downgrade();
    let display_token = display_token.ok();
    let effect_loop = loop_handle.downgrade();
    let stop_signal = event_loop.get_signal();
    let _ = loop_handle.insert_source(control_rx, move |msg, _, state| {
        let calloop::channel::Event::Msg(msg) = msg else {
            return; // channel closed: source auto-removes
        };
        match msg {
            ControlMsg::SurfaceReady {
                window_id,
                surface,
                handle,
                width,
                height,
                content_corner_radius,
                presentation_revision,
                render_width,
                render_height,
            } => state.handle_surface_ready(
                window_id,
                surface,
                handle,
                width,
                height,
                content_corner_radius,
                presentation_revision,
                render_width,
                render_height,
            ),
            ControlMsg::FramePresented { window_id, handle, serial, accepted } => {
                if let Some(frame) = state.frame_receipts.get_mut(&window_id) {
                    frame.acknowledge(handle, serial, accepted);
                }
            }
            ControlMsg::FreezeFrame { window_id, handle, revision, width, height,
                full, thumbnail, thumbnail_width, thumbnail_height, reply } => {
                let certified = state.frame_receipts.get(&window_id).is_some_and(|frame| frame.certifies(handle.0, revision)) &&
                    state.active_surface_handles.get(&window_id) == Some(&handle) &&
                    state.physical_surface_sizes.get(&window_id) == Some(&(width, height));
                let unavailable = host_renderer::RenderError::FrameDeferred("snapshot backend unavailable");
                let result = if !certified {
                    Err(host_renderer::RenderError::FrameDeferred("snapshot source changed"))
                } else if let Some(backend) = state.backend.as_mut() {
                    state.vm.attach_current_thread(|env| -> jni::errors::Result<_> {
                        Ok(backend.freeze_frame(env, &window_id, width, height, full, thumbnail,
                            thumbnail_width, thumbnail_height, reply.clone()))
                    }).unwrap_or(Err(unavailable))
                } else {
                    Err(unavailable)
                };
                if let Err(error) = result {
                    tracing::warn!(name: "frozen_frame_failed", detail = %error);
                    let _ = reply.send(false);
                }
            }
            ControlMsg::ResizeWindow {
                window_id,
                width,
                height,
                render_width,
                render_height,
            } => state.handle_window_resize(window_id, width, height, render_width, render_height),
            ControlMsg::FeatherMask {
                window_id,
                handle,
                width,
                height,
                buffer,
                previous,
                blend,
            } => {
                if state.active_surface_handles.get(&window_id) == Some(&handle) {
                    if let Some(backend) = state.backend.as_mut() {
                        backend
                            .set_feather_mask(&window_id, width, height, buffer, previous, blend);
                    }
                    state.pending_effect_renders.insert(window_id);
                }
            }
            ControlMsg::FeatherContours {
                window_id,
                handle,
                width,
                height,
                samples,
                current_count,
                blend,
            } => {
                if state.active_surface_handles.get(&window_id) == Some(&handle) {
                    if let Some(backend) = state.backend.as_mut() {
                        backend.set_feather_contours(
                            &window_id,
                            width,
                            height,
                            samples,
                            current_count,
                            blend,
                        );
                    }
                    state.pending_effect_renders.insert(window_id);
                }
            }
            ControlMsg::FeatherBlend {
                window_id,
                handle,
                width,
                height,
                blend,
            } => {
                if state.active_surface_handles.get(&window_id) == Some(&handle) {
                    if let Some(backend) = state.backend.as_mut() {
                        backend.set_feather_blend(&window_id, width, height, blend);
                    }
                    state.pending_effect_renders.insert(window_id);
                }
            }
            ControlMsg::EdgeFade {
                window_id,
                left,
                right,
                top,
                bottom,
                fraction,
            } => {
                state.window_edge_fades.insert(
                    window_id.clone(),
                    host_renderer::WindowEdgeFade {
                        left,
                        right,
                        top,
                        bottom,
                        fraction: fraction.clamp(0.0, 1.0),
                    },
                );
                state.pending_effect_renders.insert(window_id);
            }
            ControlMsg::SurfaceGone { window_id, handle } => {
                state.handle_surface_gone(window_id, handle)
            }
            ControlMsg::RequestApplicationClose { window_id } => {
                state.request_application_close(window_id)
            }
            ControlMsg::BeginSessionStop {
                token,
                discard_windows,
                reply,
            } => {
                let has_roles = !state.xdg_state.toplevel_surfaces().is_empty()
                    || !state.xdg_state.popup_surfaces().is_empty();
                let status = state
                    .stop_barrier
                    .begin(token, has_roles && !discard_windows, || {
                        match (weak_loop.upgrade(), display_token.as_ref()) {
                            (Some(handle), Some(token)) => handle.disable(token).is_ok(),
                            _ => false,
                        }
                    });
                if reply.try_send(status).is_err() {
                    state
                        .stop_barrier
                        .cancel(token, std::time::Instant::now(), || {
                            match (weak_loop.upgrade(), display_token.as_ref()) {
                                (Some(handle), Some(token)) => handle.enable(token).is_ok(),
                                _ => false,
                            }
                        });
                }
            }
            ControlMsg::CancelSessionStop { token, reply } => {
                let restored =
                    state
                        .stop_barrier
                        .cancel(token, std::time::Instant::now(), || {
                            match (weak_loop.upgrade(), display_token.as_ref()) {
                                (Some(handle), Some(token)) => handle.enable(token).is_ok(),
                                _ => false,
                            }
                        });
                let _ = reply.try_send(restored);
            }
            ControlMsg::CountToplevels { reply } => {
                let _ = reply.try_send(state.xdg_state.toplevel_surfaces().len());
            }
            ControlMsg::CloseWindow { window_id } => state.handle_close_window(window_id),
            ControlMsg::ForceStopApplication { window_id } => {
                state.force_stop_application(window_id)
            }
            ControlMsg::SetLaunchId {
                window_id,
                launch_id,
            } => state.handle_set_launch_id(window_id, launch_id),
            ControlMsg::Input { window_id, time_ms, event } => {
                state.handle_input(&window_id, time_ms, event)
            }
            ControlMsg::PointerAt { window_id, time_ms, motion, axis } => {
                crate::input::pointer_at(motion, axis, |event| state.handle_input(&window_id, time_ms, event));
            }
            ControlMsg::DragEvent {
                drag_id,
                target,
                action,
                x,
                y,
                time_ms,
            } => state.handle_drag_event(drag_id, target, action, x, y, time_ms),
            ControlMsg::Focus { window_id, focused } => state.handle_focus(window_id, focused),
            ControlMsg::Visibility { window_id, level } => {
                state.handle_visibility(window_id, level)
            }
            ControlMsg::TopologyDump => state.dump_topology(),
            ControlMsg::SetMaxWindows { max } => {
                state.config.max_windows = max;
                info!(
                    name: "window_cap_changed",
                    max = max,
                );
            }
            ControlMsg::Readback { window_id } => state.handle_readback(window_id),
            ControlMsg::PinVisibility { window_id, level } => {
                state.handle_pin_visibility(window_id, level)
            }
            ControlMsg::UnpinVisibility { window_id } => state.handle_unpin_visibility(window_id),
            ControlMsg::ImePreedit {
                text,
                cursor_begin,
                cursor_end,
            } => state.handle_ime_preedit(text, cursor_begin, cursor_end),
            ControlMsg::ImeCommit { text } => state.handle_ime_commit(text),
            ControlMsg::ImeDelete { before, after } => state.handle_ime_delete(before, after),
            ControlMsg::ClipboardSet { text, copied_at } => state.handle_clipboard_set(text, copied_at),
            ControlMsg::ClipboardSetImage { png } => state.handle_clipboard_image(png),
            ControlMsg::ReadPrimarySelection { window_id, reply } => {
                state.read_primary_selection(window_id, reply)
            }
            ControlMsg::Stop => stop_signal.stop(),
        }
        if !state.pending_effect_renders.is_empty() && !state.effect_flush_scheduled {
            if let Some(handle) = effect_loop.upgrade() {
                state.effect_flush_scheduled = true;
                handle.insert_idle(|state| state.present_pending_effects());
            }
        }
    });

    let retry_loop = loop_handle.downgrade();
    let _ = loop_handle.insert_source(
        calloop::timer::Timer::immediate(),
        move |scheduled, _meta, state| {
            if state
                .stop_barrier
                .retry_cancel(std::time::Instant::now(), || {
                    match (retry_loop.upgrade(), display_token.as_ref()) {
                        (Some(handle), Some(token)) => handle.enable(token).is_ok(),
                        _ => false,
                    }
                })
            {
                info!(name: "session_stop_dispatch_restored", result = "ok");
            }
            state.drive_timer(scheduled);
            if let Some(backend) = state.backend.as_mut() {
                backend.poll_frozen_frames();
                backend.reap_retired_textures();
            }
            TimeoutAction::ToInstant(window_model::next_pacing_tick(
                scheduled,
                std::time::Instant::now(),
                Duration::from_millis(FRAME_PACING_MS),
            ))
        },
    );

    info!(
        name: "compositor_socket_bound",
        socket_path = format!("{socket_path:?}")
    );

    let signal = event_loop.get_signal();
    if ready_tx
        .send(Ok(StartResult {
            control: control_tx,
            signal,
        }))
        .is_err()
    {
        // startup abandoned (caller timed out): never run the loop; unlink
        // the socket so a later start can bind cleanly
        let _ = std::fs::remove_file(&socket_path);
        return;
    }

    if let Err(error) = event_loop.run(None, &mut state, |_| {}) {
        state.callbacks.on_fatal(ErrorCode::COMPOSITOR_START_FAILED.0, error.to_string());
    }

    // a stopped compositor must not leave a bound socket behind
    let _ = std::fs::remove_file(&socket_path);
    info!("compositor_stopped");
}
