//! window-model: pure state machine mapping Wayland toplevels either to PICO
//! WindowContainers (Android Surfaces) or into an explicitly parented
//! toplevel's host container.
//!
//! No I/O, no locks, no Android/PICO deps: `wayland-core` owns the models and
//! translates returned [`WindowEvent`]s into upcalls/channels. All transitions
//! are idempotent; concurrent close requests from the three sides (guest
//! destroy / host container close / session stop) converge to a single
//! `Closed` terminal event.
//!
//! Review-corrected model (2026-08-15): the lifecycle is a coarse main state
//! ([`Lifecycle`]) while the map-relevant facts (`surface_ready`,
//! `configure_acked`, `has_buffer`, `presented`) are tracked independently so
//! out-of-order arrival cannot produce a wrong transition. A window maps
//! (first render) only when surface + configure-ack + buffer are ALL present;
//! the compositor holds the latest valid buffer and re-presents it after a
//! temporary surface detach.

use std::collections::HashMap;

use runtime_ipc::WindowId;

mod frame_pacing;
mod resize_feedback;
mod ui_scale;
pub use frame_pacing::{callback_due, next_pacing_tick};
pub use resize_feedback::ResizeFeedback;
pub use ui_scale::UiScale;

/// Return an autonomous client resize only when an already-mapped toplevel
/// changes its visible xdg window geometry outside a host-driven resize.
///
/// A geometry matching the current host target is the expected reply to an
/// xdg configure and must not feed back into the host container. The caller
/// handles geometry location separately because location-only changes merely
/// describe client decorations/shadows.
pub fn client_geometry_resize(
    previous: Option<(i32, i32)>,
    current: (i32, i32),
    host_target: Option<(i32, i32)>,
    host_resize_pending: bool,
) -> Option<((i32, i32), (i32, i32))> {
    let previous = previous?;
    if current.0 <= 0
        || current.1 <= 0
        || previous == current
        || host_resize_pending
        || host_target == Some(current)
    {
        return None;
    }
    Some((previous, current))
}

/// Center a transient child's visible geometry over its immediate parent and
/// clamp it into the root render target. Oversized children anchor at zero
/// on that axis and are cropped symmetrically by the host target.
pub fn centered_child_position(
    target: (i32, i32),
    parent_origin: (i32, i32),
    parent_size: (i32, i32),
    child_size: (i32, i32),
) -> (i32, i32) {
    let x = parent_origin.0 + (parent_size.0 - child_size.0) / 2;
    let y = parent_origin.1 + (parent_size.1 - child_size.1) / 2;
    (
        x.clamp(0, (target.0 - child_size.0).max(0)),
        y.clamp(0, (target.1 - child_size.1).max(0)),
    )
}

/// Smallest root target that preserves its original dimensions while fully
/// containing every explicitly parented child geometry.
pub fn embedded_root_target(
    original: (i32, i32),
    child_sizes: impl IntoIterator<Item = (i32, i32)>,
) -> (i32, i32) {
    child_sizes.into_iter().fold(original, |target, child| {
        (target.0.max(child.0), target.1.max(child.1))
    })
}

/// Spatial role derived from the parent relation.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WindowRole {
    Window,
    Dialog,
}

/// Where the surface came from. XWayland is reserved for Phase 7.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WindowOrigin {
    Wayland,
}

/// Host container lifecycle, derived from existing signals (no new IPC).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ContainerState {
    NotRequested,
    /// The guest withdrew its committed buffer. No presentation until a new buffer.
    Unmapped,
    Requested,
    Open,
    Closed,
}

/// How a toplevel is presented by the host.
///
/// Only an explicit xdg parent relation selects `ParentEmbedded`; process
/// ancestry, app id, title and creation timing never participate.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PresentationMode {
    HostContainer,
    ParentEmbedded,
}

/// Frame-budget tier driven by the host from PICO container state.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VisibilityLevel {
    Hidden,
    Visible,
    Focused,
}

/// `set_parent` validation failures. Callers log and keep the old value.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ParentError {
    SelfParent,
    UnknownParent,
    ParentClosed,
    Cycle,
}

/// One Wayland toplevel presentation model. Root toplevels own an Android
/// Surface/container; explicitly parented toplevels share their root target.
#[derive(Debug, Clone, PartialEq)]
pub struct ToplevelModel {
    pub window_id: WindowId,
    /// Launch association; filled by the host from the supervisor launch
    /// registry once the peer pid is known.
    pub launch_id: Option<String>,
    pub app_id: String,
    /// Physical raster owned by an independent client, not by its display Surface.
    pub fixed_render_pixels: Option<(i32, i32)>,
    pub parent_id: Option<WindowId>,
    /// Parent of the last successfully presented tree; may lag the protocol request.
    pub presentation_parent_id: Option<WindowId>,
    /// Monotonic parent request revision, also identifies newly opened host endpoints.
    pub presentation_revision: u32,
    pub session_id: Option<String>,
    pub pid: u32,
    pub title: String,
    pub role: WindowRole,
    pub modal: bool,
    pub presentation: PresentationMode,
    pub origin: WindowOrigin,
    pub container_state: ContainerState,
    pub surface_generation: u32,
    pub focused: bool,
    pub visibility: VisibilityLevel,
    lifecycle: Lifecycle,
    container_requested: bool,
    surface_ready: bool,
    configure_acked: bool,
    has_buffer: bool,
    presented: bool,
    /// true after a surface went away; re-ready bumps surface_generation
    surface_detached: bool,
}

impl ToplevelModel {
    pub fn new(
        window_id: WindowId,
        app_id: String,
        parent_id: Option<WindowId>,
        session_id: Option<String>,
        pid: u32,
    ) -> Self {
        let has_parent = parent_id.is_some();
        let role = if has_parent {
            WindowRole::Dialog
        } else {
            WindowRole::Window
        };
        ToplevelModel {
            window_id,
            launch_id: None,
            app_id,
            fixed_render_pixels: None,
            presentation_parent_id: parent_id.clone(),
            presentation_revision: 0,
            parent_id,
            session_id,
            pid,
            title: String::new(),
            role,
            modal: false,
            presentation: if has_parent {
                PresentationMode::ParentEmbedded
            } else {
                PresentationMode::HostContainer
            },
            origin: WindowOrigin::Wayland,
            container_state: ContainerState::NotRequested,
            surface_generation: 0,
            focused: false,
            visibility: VisibilityLevel::Visible,
            lifecycle: Lifecycle::Creating,
            container_requested: false,
            surface_ready: false,
            configure_acked: false,
            has_buffer: false,
            presented: false,
            surface_detached: false,
        }
    }
}

/// Main lifecycle state. The map-relevant facts live on the model itself and
/// are valid in any lifecycle state (out-of-order safe).
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Lifecycle {
    /// toplevel created; before the first successful presentation
    Creating,
    /// first frame presented; window established (surfaces may detach/reattach)
    Active,
    /// close in progress; terminal event emitted exactly once
    Closing { by: CloseInitiator },
    /// terminal
    Closed,
    /// terminal failure (container open failed, protocol violation, timeout)
    Failed(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CloseInitiator {
    /// xdg_toplevel destroyed by the client
    Guest,
    /// host closed the container (PICO close button / registry close)
    Host,
    /// session stop or compositor shutdown
    System,
}

/// Actions the compositor must perform after a model transition.
#[derive(Debug, Clone, PartialEq)]
pub enum WindowEvent {
    /// open the PICO container for this window (upcall to Kotlin)
    OpenContainerRequested,
    /// all map conditions became true for the first time: render now
    Mapped,
    /// surface re-attached after a temporary detach: re-present last buffer
    Remapped,
    /// close the PICO container (upcall to Kotlin)
    CloseContainerRequested,
    /// terminal state reached; the compositor removes the model
    Closed { by: CloseInitiator },
    /// open/validation failed; the client gets xdg close + error log
    Failed { detail: String },
}

impl ToplevelModel {
    pub fn lifecycle(&self) -> &Lifecycle {
        &self.lifecycle
    }

    pub fn surface_ready(&self) -> bool {
        self.surface_ready
    }

    pub fn configure_acked(&self) -> bool {
        self.configure_acked
    }

    pub fn has_buffer(&self) -> bool {
        self.has_buffer
    }

    /// True once the first frame has been rendered and swapped.
    pub fn presented(&self) -> bool {
        self.presented
    }

    /// True when the first-render preconditions all hold (lifecycle still
    /// Creating + surface + configure ack + buffer).
    pub fn is_mappable(&self) -> bool {
        matches!(self.lifecycle, Lifecycle::Creating)
            && self.surface_ready
            && self.configure_acked
            && self.has_buffer
    }

    pub fn set_launch_id(&mut self, id: String) {
        self.launch_id = Some(id);
    }

    /// Late `set_app_id` (clients often set it after creating the toplevel).
    pub fn set_app_id(&mut self, app_id: String) {
        self.app_id = app_id;
    }

    /// Validate a candidate parent against the whole model set: rejects
    /// self-parenting, unknown parents, parents in a terminal lifecycle, and
    /// parent chains that would form a cycle through this window.
    pub fn validate_parent(
        &self,
        candidate: Option<&WindowId>,
        all: &HashMap<WindowId, ToplevelModel>,
    ) -> Result<(), ParentError> {
        let Some(parent) = candidate else {
            return Ok(());
        };
        if parent == &self.window_id {
            return Err(ParentError::SelfParent);
        }
        // Walk the candidate's ancestor chain; re-entering `self` is a cycle.
        let mut seen: Vec<&WindowId> = vec![parent];
        let mut current = Some(parent);
        while let Some(id) = current {
            if id == &self.window_id {
                return Err(ParentError::Cycle);
            }
            let model = all.get(id).ok_or(ParentError::UnknownParent)?;
            if matches!(model.lifecycle, Lifecycle::Closed | Lifecycle::Failed(_)) {
                return Err(ParentError::ParentClosed);
            }
            current = model.parent_id.as_ref();
            if let Some(c) = current {
                if seen.contains(&c) {
                    // pre-existing cycle elsewhere in the tree
                    return Err(ParentError::Cycle);
                }
                seen.push(c);
            }
        }
        Ok(())
    }

    /// Update the parent relation; the caller validates with
    /// [`Self::validate_parent`] first. Returns true when the value or the
    /// derived role changed.
    pub fn set_parent(&mut self, parent: Option<WindowId>) -> bool {
        let changed = self.parent_id != parent;
        self.parent_id = parent;
        let role = if self.parent_id.is_some() {
            WindowRole::Dialog
        } else {
            WindowRole::Window
        };
        let role_changed = self.role != role;
        self.role = role;
        if changed {
            self.presentation_revision = self
                .presentation_revision
                .checked_add(1)
                .expect("presentation revision exhausted");
        }
        if !self.container_requested {
            self.presentation = self.desired_presentation();
            self.presentation_parent_id = self.parent_id.clone();
        }
        changed || role_changed
    }

    pub fn presentation_requested(&self) -> bool {
        self.container_requested
    }

    pub fn desired_presentation(&self) -> PresentationMode {
        if self.parent_id.is_some() {
            PresentationMode::ParentEmbedded
        } else {
            PresentationMode::HostContainer
        }
    }

    pub fn presentation_pending(&self) -> bool {
        self.presentation != self.desired_presentation()
            || self.presentation_parent_id != self.parent_id
    }

    /// Select the requested destination for a transactional draw. The compositor
    /// restores the preceding model if drawing fails, and publishes only success.
    /// This is a display migration, never a guest lifecycle/close transition.
    pub fn apply_presentation(&mut self) {
        self.presentation = self.desired_presentation();
        self.presentation_parent_id = self.parent_id.clone();
        self.surface_ready = true;
        self.container_state = ContainerState::Open;
        self.surface_detached = false;
    }

    /// Truncate to 128 chars and strip control characters. Returns true when
    /// the stored title changed.
    pub fn set_title(&mut self, title: String) -> bool {
        let cleaned: String = title
            .chars()
            .filter(|c| !c.is_control())
            .take(128)
            .collect();
        let changed = self.title != cleaned;
        self.title = cleaned;
        changed
    }

    /// Frame-budget tier from the host. Returns true on change.
    pub fn set_visibility(&mut self, level: VisibilityLevel) -> bool {
        let changed = self.visibility != level;
        self.visibility = level;
        changed
    }

    /// Wayland keyboard-focus fact. Returns true on change.
    pub fn set_focus(&mut self, focused: bool) -> bool {
        let changed = self.focused != focused;
        self.focused = focused;
        changed
    }

    /// WindowIds of models whose parent is this window.
    pub fn children(&self, all: &HashMap<WindowId, ToplevelModel>) -> Vec<WindowId> {
        all.values()
            .filter(|m| m.parent_id.as_ref() == Some(&self.window_id))
            .map(|m| m.window_id.clone())
            .collect()
    }

    /// A loading Surface may arrive after the first real commit. Only an explicit
    /// child-containment transaction may temporarily supersede the client raster.
    pub fn render_pixels(&self, host: (i32, i32), transient_overflow: bool) -> (i32, i32) {
        if transient_overflow {
            host
        } else {
            self.fixed_render_pixels.unwrap_or(host)
        }
    }

    pub fn unmapped(&self) -> bool {
        self.container_state == ContainerState::Unmapped
    }

    /// Begin another mapping cycle on the same xdg_toplevel. Android surface
    /// loss alone never resets the client's configure or buffer state.
    pub fn unmap(&mut self) {
        self.lifecycle = Lifecycle::Creating;
        self.container_state = ContainerState::Unmapped;
        self.container_requested = false;
        self.fixed_render_pixels = None;
        self.surface_ready = false;
        self.surface_detached = true;
        self.configure_acked = false;
        self.has_buffer = false;
        self.presented = false;
        self.focused = false;
        self.visibility = VisibilityLevel::Visible;
        self.modal = false;
        self.role = WindowRole::Window;
        self.parent_id = None;
        self.presentation_parent_id = None;
        self.presentation = PresentationMode::HostContainer;
        self.presentation_revision = self
            .presentation_revision
            .checked_add(1)
            .expect("presentation revision exhausted");
    }

    /// First lifecycle trigger after creation: ask the host for a container.
    /// Idempotent: never re-requests.
    pub fn request_container(&mut self) -> Option<WindowEvent> {
        if !self.container_requested && matches!(self.lifecycle, Lifecycle::Creating) {
            self.container_requested = true;
            self.container_state = ContainerState::Requested;
            Some(WindowEvent::OpenContainerRequested)
        } else {
            None
        }
    }

    /// First lifecycle trigger using the presentation selected from the
    /// exact xdg parent relation. Embedded children become surface-ready
    /// against their root's render target without asking Kotlin for another
    /// PICO container.
    pub fn request_presentation(&mut self) -> Option<WindowEvent> {
        match self.presentation {
            PresentationMode::HostContainer => self.request_container(),
            PresentationMode::ParentEmbedded => {
                if self.container_requested || !matches!(self.lifecycle, Lifecycle::Creating) {
                    return None;
                }
                self.container_requested = true;
                self.container_state = ContainerState::Open;
                self.surface_ready = true;
                if self.is_mappable() && !self.presented {
                    Some(WindowEvent::Mapped)
                } else {
                    None
                }
            }
        }
    }

    /// Android Surface arrived (Kotlin SurfaceReady downcall).
    pub fn on_surface_ready(&mut self) -> Option<WindowEvent> {
        if self.surface_ready {
            return None; // duplicate callback
        }
        self.surface_ready = true;
        self.container_state = ContainerState::Open;
        if self.surface_detached {
            self.surface_detached = false;
            self.surface_generation += 1;
        }
        if matches!(self.lifecycle, Lifecycle::Active) && self.has_buffer && self.presented {
            Some(WindowEvent::Remapped)
        } else if self.is_mappable() && !self.presented {
            Some(WindowEvent::Mapped)
        } else {
            None
        }
    }

    /// Android Surface destroyed. Clears the surface fact; completes a close
    /// that was already in flight (PICO ordering: container_closed first).
    pub fn on_surface_gone(&mut self) -> Option<WindowEvent> {
        self.surface_ready = false;
        self.surface_detached = true;
        self.container_state = ContainerState::Closed;
        if let Lifecycle::Closing { by } = self.lifecycle {
            self.lifecycle = Lifecycle::Closed;
            Some(WindowEvent::Closed { by })
        } else {
            None
        }
    }

    /// Client acknowledged the initial configure.
    pub fn on_configure_acked(&mut self) -> Option<WindowEvent> {
        self.configure_acked = true;
        if self.is_mappable() && !self.presented {
            Some(WindowEvent::Mapped)
        } else {
            None
        }
    }

    /// A buffer was committed for this window (new attach; frame-only commits
    /// keep the previous fact). Records the fact; may complete the map gate.
    pub fn on_buffer_committed(&mut self) -> Option<WindowEvent> {
        self.has_buffer = true;
        if self.is_mappable() && !self.presented {
            Some(WindowEvent::Mapped)
        } else {
            None
        }
    }

    /// Call after the first frame actually rendered and swapped.
    pub fn mark_presented(&mut self) {
        if !self.presented {
            self.presented = true;
            if matches!(self.lifecycle, Lifecycle::Creating) {
                self.lifecycle = Lifecycle::Active;
            }
        }
    }

    /// Close from any side. Idempotent: a second close never re-emits.
    pub fn close(&mut self, by: CloseInitiator) -> Option<WindowEvent> {
        match self.lifecycle {
            Lifecycle::Closing { .. } | Lifecycle::Closed | Lifecycle::Failed(_) => None,
            _ => {
                if !self.container_requested
                    || self.presentation == PresentationMode::ParentEmbedded
                {
                    // No committed host surface to wait for. The compositor
                    // retires any pending host promotion independently.
                    self.lifecycle = Lifecycle::Closed;
                    self.container_state = ContainerState::Closed;
                    Some(WindowEvent::Closed { by })
                } else {
                    self.lifecycle = Lifecycle::Closing { by };
                    Some(WindowEvent::CloseContainerRequested)
                }
            }
        }
    }

    /// The container close from the host side finished (Kotlin callback).
    /// For a Guest-initiated close this completes the cycle.
    pub fn on_container_close_completed(&mut self) -> Option<WindowEvent> {
        if let Lifecycle::Closing { by } = self.lifecycle {
            self.lifecycle = Lifecycle::Closed;
            self.container_state = ContainerState::Closed;
            Some(WindowEvent::Closed { by })
        } else {
            None
        }
    }

    /// Container open failed (1001/1002 path from Kotlin).
    pub fn fail(&mut self, detail: String) -> Option<WindowEvent> {
        match self.lifecycle {
            Lifecycle::Closed | Lifecycle::Failed(_) => None,
            _ => {
                self.lifecycle = Lifecycle::Failed(detail.clone());
                Some(WindowEvent::Failed { detail })
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn model() -> ToplevelModel {
        ToplevelModel::new(
            WindowId("win-test".into()),
            "app.test".into(),
            None,
            None,
            0,
        )
    }

    fn mapped_model() -> ToplevelModel {
        let mut m = model();
        assert_eq!(
            m.request_container(),
            Some(WindowEvent::OpenContainerRequested)
        );
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.on_configure_acked(), None);
        assert_eq!(m.on_buffer_committed(), Some(WindowEvent::Mapped));
        m.mark_presented();
        assert!(matches!(m.lifecycle(), Lifecycle::Active));
        m
    }

    #[test]
    fn remapping_requires_a_new_configure_buffer_and_surface() {
        let mut m = mapped_model();
        let revision = m.presentation_revision;
        m.unmap();
        assert!(m.unmapped());
        assert!(!m.has_buffer() && !m.configure_acked() && !m.surface_ready());
        assert!(m.presentation_revision > revision);
        assert_eq!(m.on_configure_acked(), None);
        assert_eq!(m.request_presentation(), Some(WindowEvent::OpenContainerRequested));
        assert_eq!(m.on_buffer_committed(), None);
        assert_eq!(m.on_surface_ready(), Some(WindowEvent::Mapped));
        assert!(!m.unmapped());
    }

    #[test]
    fn destroying_unmapped_role_needs_no_container_close() {
        let mut m = mapped_model();
        m.unmap();
        assert_eq!(
            m.close(CloseInitiator::Guest),
            Some(WindowEvent::Closed { by: CloseInitiator::Guest })
        );
    }

    #[test]
    fn fixed_raster_survives_loading_and_output_changes_but_not_an_unmap() {
        let mut m = mapped_model();
        let scale = UiScale::Medium;
        let geometry = (1928, 1114);
        let display = scale.initial_size(geometry, (0, 0), (0, 0), (1712, 1152), 24);
        let suggested = (scale.pixels(display.0), scale.pixels(display.1));
        assert_eq!(suggested, (2151, 1243));
        assert_eq!(m.render_pixels(suggested, false), suggested);

        m.fixed_render_pixels = Some((scale.pixels(geometry.0), scale.pixels(geometry.1)));
        for output in [(1872, 1032), suggested, (3200, 1850)] {
            let raster = m.render_pixels(output, false);
            assert_eq!(raster, (2410, 1393));
            assert_eq!((scale.logical(raster.0), scale.logical(raster.1)), geometry);
        }
        assert_eq!(m.render_pixels((2640, 1600), true), (2640, 1600));
        assert_eq!(m.render_pixels(suggested, false), (2410, 1393));
        m.unmap();
        assert_eq!(m.render_pixels(suggested, false), suggested);
    }

    #[test]
    fn first_geometry_only_creates_the_container() {
        assert_eq!(client_geometry_resize(None, (800, 637), None, false), None);
    }

    #[test]
    fn unchanged_geometry_does_not_resize_the_container() {
        assert_eq!(
            client_geometry_resize(Some((800, 637)), (800, 637), Some((800, 637)), false),
            None,
        );
    }

    #[test]
    fn autonomous_client_size_change_requests_host_resize() {
        assert_eq!(
            client_geometry_resize(Some((1684, 1566)), (1736, 1618), Some((1684, 1566)), false,),
            Some(((1684, 1566), (1736, 1618))),
        );
    }

    #[test]
    fn child_is_centered_over_parent_and_clamped_to_root() {
        assert_eq!(
            centered_child_position((1920, 1080), (100, 80), (1200, 800), (420, 260)),
            (490, 350),
        );
        assert_eq!(
            centered_child_position((800, 600), (650, 500), (300, 200), (500, 300)),
            (300, 300),
        );
        assert_eq!(
            centered_child_position((800, 600), (0, 0), (800, 600), (900, 700)),
            (0, 0),
        );
    }

    #[test]
    fn oversized_children_temporarily_expand_the_root_target() {
        assert_eq!(embedded_root_target((644, 360), [(738, 434)]), (738, 434));
        assert_eq!(
            embedded_root_target((644, 360), [(738, 300), (500, 480)]),
            (738, 480),
        );
        assert_eq!(embedded_root_target((800, 600), [(420, 260)]), (800, 600));
        assert_eq!(embedded_root_target((644, 360), []), (644, 360));
    }

    #[test]
    fn configure_reply_matching_host_target_does_not_loop_back() {
        assert_eq!(
            client_geometry_resize(Some((900, 600)), (1200, 800), Some((1200, 800)), false,),
            None,
        );
    }

    #[test]
    fn intermediate_geometry_during_host_drag_does_not_fight_the_user() {
        assert_eq!(
            client_geometry_resize(Some((900, 600)), (1050, 700), Some((1200, 800)), true,),
            None,
        );
    }

    #[test]
    fn full_happy_path() {
        let mut m = model();
        assert_eq!(
            m.request_container(),
            Some(WindowEvent::OpenContainerRequested)
        );
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.on_configure_acked(), None);
        assert_eq!(m.on_buffer_committed(), Some(WindowEvent::Mapped));
        assert!(matches!(m.lifecycle(), Lifecycle::Creating));
        m.mark_presented();
        assert!(matches!(m.lifecycle(), Lifecycle::Active));
        assert!(m.presented());
    }

    #[test]
    fn request_container_is_idempotent() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(m.request_container(), None);
        assert_eq!(m.request_container(), None);
    }

    #[test]
    fn exact_parent_selects_embedded_presentation_without_host_upcall() {
        let mut m = ToplevelModel::new(
            WindowId("win-child".into()),
            "app.dialog".into(),
            Some(WindowId("win-parent".into())),
            None,
            7,
        );
        assert_eq!(m.presentation, PresentationMode::ParentEmbedded);
        assert_eq!(m.request_presentation(), None);
        assert!(m.surface_ready());
        assert_eq!(m.container_state, ContainerState::Open);
        assert_eq!(m.request_presentation(), None);
    }

    #[test]
    fn embedded_guest_close_never_requests_a_host_container_close() {
        let mut m = ToplevelModel::new(
            WindowId("win-child".into()),
            "app.dialog".into(),
            Some(WindowId("win-parent".into())),
            None,
            7,
        );
        let _ = m.request_presentation();
        assert_eq!(
            m.close(CloseInitiator::Guest),
            Some(WindowEvent::Closed {
                by: CloseInitiator::Guest,
            })
        );
    }

    #[test]
    fn parent_requests_wait_for_successful_display_migration() {
        let mut m = model();
        assert!(m.set_parent(Some(WindowId("win-parent".into()))));
        assert_eq!(m.presentation, PresentationMode::ParentEmbedded);
        let _ = m.request_presentation();
        assert!(m.set_parent(None));
        assert_eq!(m.presentation, PresentationMode::ParentEmbedded);
        assert!(m.presentation_pending());
        let revision = m.presentation_revision;
        assert!(!m.set_parent(None));
        assert_eq!(m.presentation_revision, revision);
        m.apply_presentation();
        assert_eq!(m.presentation, PresentationMode::HostContainer);
        assert!(!m.presentation_pending());
        m.on_configure_acked();
        m.on_buffer_committed();
        m.mark_presented();
        let lifecycle = m.lifecycle().clone();
        m.set_parent(Some(WindowId("another-parent".into())));
        m.apply_presentation();
        assert!(m.presented() && m.has_buffer() && m.configure_acked());
        assert_eq!(m.lifecycle(), &lifecycle);
        m.set_parent(Some(WindowId("third-parent".into())));
        assert_eq!(
            m.presentation_parent_id,
            Some(WindowId("another-parent".into()))
        );
        m.apply_presentation();
        assert_eq!(m.presentation_parent_id, m.parent_id);
    }

    #[test]
    fn buffer_before_surface_and_ack_still_maps() {
        let mut m = model();
        assert!(m.request_container().is_some());
        // client commits before the surface exists and before ack
        assert_eq!(m.on_buffer_committed(), None);
        assert_eq!(m.on_configure_acked(), None);
        // surface arrives last: all facts now true
        assert_eq!(m.on_surface_ready(), Some(WindowEvent::Mapped));
        assert!(!m.presented());
    }

    #[test]
    fn surface_before_request_still_maps() {
        let mut m = model();
        assert_eq!(m.on_surface_ready(), None); // out-of-order: recorded
        assert_eq!(
            m.request_container(),
            Some(WindowEvent::OpenContainerRequested)
        );
        assert_eq!(m.on_configure_acked(), None);
        assert_eq!(m.on_buffer_committed(), Some(WindowEvent::Mapped));
    }

    #[test]
    fn ack_last_still_maps() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.on_buffer_committed(), None); // ack missing
        assert_eq!(m.on_configure_acked(), Some(WindowEvent::Mapped));
    }

    #[test]
    fn close_before_any_host_work_is_terminal() {
        let mut m = model();
        assert_eq!(
            m.close(CloseInitiator::Guest),
            Some(WindowEvent::Closed {
                by: CloseInitiator::Guest
            })
        );
        assert!(matches!(m.lifecycle(), Lifecycle::Closed));
    }

    #[test]
    fn double_close_converges_once() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(
            m.close(CloseInitiator::Guest),
            Some(WindowEvent::CloseContainerRequested)
        );
        assert!(matches!(
            m.lifecycle(),
            Lifecycle::Closing {
                by: CloseInitiator::Guest
            }
        ));
        assert_eq!(m.close(CloseInitiator::Host), None);
        assert_eq!(m.close(CloseInitiator::System), None);
    }

    #[test]
    fn guest_close_completes_on_surface_gone() {
        let mut m = mapped_model();
        assert!(m.close(CloseInitiator::Guest).is_some());
        assert_eq!(
            m.on_surface_gone(),
            Some(WindowEvent::Closed {
                by: CloseInitiator::Guest
            })
        );
        assert!(matches!(m.lifecycle(), Lifecycle::Closed));
        // no further events from a closed model
        assert_eq!(m.on_surface_gone(), None);
        assert_eq!(m.close(CloseInitiator::Host), None);
    }

    #[test]
    fn host_close_completes_on_container_close_completed() {
        let mut m = mapped_model();
        assert_eq!(
            m.close(CloseInitiator::Host),
            Some(WindowEvent::CloseContainerRequested)
        );
        assert_eq!(
            m.on_container_close_completed(),
            Some(WindowEvent::Closed {
                by: CloseInitiator::Host
            })
        );
        assert!(matches!(m.lifecycle(), Lifecycle::Closed));
    }

    #[test]
    fn temporary_surface_detach_remaps() {
        let mut m = mapped_model();
        assert_eq!(m.on_surface_gone(), None); // detached, not closing
        assert!(!m.surface_ready());
        assert!(m.presented());
        assert_eq!(m.on_surface_ready(), Some(WindowEvent::Remapped));
        assert!(m.surface_ready());
    }

    #[test]
    fn detach_before_first_present_remaps_as_mapped() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.on_configure_acked(), None);
        assert_eq!(m.on_buffer_committed(), Some(WindowEvent::Mapped));
        // surface detaches before the first frame could present
        assert_eq!(m.on_surface_gone(), None);
        // re-attach: still the first map, not a remap
        assert_eq!(m.on_surface_ready(), Some(WindowEvent::Mapped));
    }

    #[test]
    fn detach_while_closing_still_closes() {
        let mut m = mapped_model();
        assert!(m.close(CloseInitiator::Guest).is_some());
        assert_eq!(
            m.on_surface_gone(),
            Some(WindowEvent::Closed {
                by: CloseInitiator::Guest
            })
        );
        assert_eq!(m.on_surface_ready(), None);
    }

    #[test]
    fn failure_is_terminal_and_reported_once() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(
            m.fail("container open failed".into()),
            Some(WindowEvent::Failed {
                detail: "container open failed".into()
            })
        );
        assert!(matches!(
            m.lifecycle(),
            Lifecycle::Failed(d) if d == "container open failed"
        ));
        assert_eq!(m.fail("again".into()), None);
        assert_eq!(m.close(CloseInitiator::System), None);
    }

    #[test]
    fn repeated_surface_ready_callbacks_are_silent() {
        let mut m = model();
        assert!(m.request_container().is_some());
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.on_surface_ready(), None); // duplicate callback
        assert!(m.surface_ready());
    }

    #[test]
    fn subsequent_buffers_do_not_remap() {
        let mut m = mapped_model();
        assert_eq!(m.on_buffer_committed(), None);
        assert_eq!(m.on_configure_acked(), None);
    }

    #[test]
    fn mark_presented_is_idempotent() {
        let mut m = mapped_model();
        m.mark_presented();
        assert!(matches!(m.lifecycle(), Lifecycle::Active));
    }

    #[test]
    fn app_id_parent_and_launch_preserved() {
        let parent = WindowId("win-parent".into());
        let mut m = ToplevelModel::new(
            WindowId("win-child".into()),
            "".into(),
            Some(parent.clone()),
            Some("s-test".into()),
            1234,
        );
        assert_eq!(m.app_id, "");
        m.set_app_id("app.terminal".into());
        m.set_launch_id("launch-1".into());
        assert_eq!(m.app_id, "app.terminal");
        assert_eq!(m.parent_id, Some(parent));
        assert_eq!(m.launch_id.as_deref(), Some("launch-1"));
        assert_eq!(m.session_id.as_deref(), Some("s-test"));
        assert_eq!(m.pid, 1234);
        assert_eq!(m.role, WindowRole::Dialog);
    }

    #[test]
    fn close_after_present_requests_host_close() {
        let mut m = mapped_model();
        assert_eq!(
            m.close(CloseInitiator::Guest),
            Some(WindowEvent::CloseContainerRequested)
        );
        assert!(matches!(
            m.lifecycle(),
            Lifecycle::Closing {
                by: CloseInitiator::Guest
            }
        ));
    }

    #[test]
    fn self_parent_rejected() {
        let m = model();
        let all = HashMap::from([(m.window_id.clone(), m.clone())]);
        assert_eq!(
            m.validate_parent(Some(&m.window_id.clone()), &all),
            Err(ParentError::SelfParent)
        );
    }

    #[test]
    fn parent_cycle_rejected() {
        let wa = WindowId("win-a".into());
        let wb = WindowId("win-b".into());
        let a = ToplevelModel::new(wa.clone(), "app".into(), None, None, 0);
        let b = ToplevelModel::new(wb.clone(), "app".into(), Some(wa.clone()), None, 0);
        let all = HashMap::from([(wa.clone(), a.clone()), (wb.clone(), b.clone())]);
        // making a a child of b closes the loop b -> a -> b
        assert_eq!(a.validate_parent(Some(&wb), &all), Err(ParentError::Cycle));
    }

    #[test]
    fn unknown_parent_rejected() {
        let m = model();
        let all = HashMap::from([(m.window_id.clone(), m.clone())]);
        let ghost = WindowId("win-ghost".into());
        assert_eq!(
            m.validate_parent(Some(&ghost), &all),
            Err(ParentError::UnknownParent)
        );
    }

    #[test]
    fn closed_parent_rejected() {
        let wp = WindowId("win-p".into());
        let wc = WindowId("win-c".into());
        let mut p = ToplevelModel::new(wp.clone(), "app".into(), None, None, 0);
        // closed before ever reaching the host
        assert!(p.close(CloseInitiator::Guest).is_some());
        let c = ToplevelModel::new(wc.clone(), "app".into(), None, None, 0);
        let all = HashMap::from([(wp.clone(), p), (wc.clone(), c.clone())]);
        assert_eq!(
            c.validate_parent(Some(&wp), &all),
            Err(ParentError::ParentClosed)
        );
    }

    #[test]
    fn valid_parent_and_role_switch() {
        let wp = WindowId("win-p".into());
        let wc = WindowId("win-c".into());
        let p = ToplevelModel::new(wp.clone(), "app".into(), None, None, 0);
        let mut c = ToplevelModel::new(wc.clone(), "app".into(), None, None, 0);
        let all = HashMap::from([(wp.clone(), p), (wc.clone(), c.clone())]);
        assert!(c.validate_parent(Some(&wp), &all).is_ok());
        assert!(c.set_parent(Some(wp.clone())));
        assert_eq!(c.role, WindowRole::Dialog);
        // detach: role falls back to Window
        assert!(c.set_parent(None));
        assert_eq!(c.role, WindowRole::Window);
    }

    #[test]
    fn children_derived_from_all() {
        let wp = WindowId("win-p".into());
        let wc1 = WindowId("win-c1".into());
        let wc2 = WindowId("win-c2".into());
        let p = ToplevelModel::new(wp.clone(), "app".into(), None, None, 0);
        let c1 = ToplevelModel::new(wc1.clone(), "app".into(), Some(wp.clone()), None, 0);
        let c2 = ToplevelModel::new(wc2.clone(), "app".into(), Some(wp.clone()), None, 0);
        let all = HashMap::from([
            (wp.clone(), p.clone()),
            (wc1.clone(), c1),
            (wc2.clone(), c2),
        ]);
        let mut kids = p.children(&all);
        kids.sort_by(|a, b| a.0.cmp(&b.0));
        let mut expected = vec![wc1, wc2];
        expected.sort_by(|a, b| a.0.cmp(&b.0));
        assert_eq!(kids, expected);
    }

    #[test]
    fn title_truncates_and_strips_controls() {
        let mut m = model();
        let long: String = "a".repeat(200) + "\u{1}\u{2}" + "tail";
        assert!(m.set_title(long.clone()));
        assert_eq!(m.title.len(), 128);
        assert!(!m.title.contains('\u{1}'));
        // same effective content: no change reported
        assert!(!m.set_title(m.title.clone()));
    }

    #[test]
    fn visibility_and_focus_change_reported_once() {
        let mut m = model();
        assert_eq!(m.visibility, VisibilityLevel::Visible);
        assert!(m.set_visibility(VisibilityLevel::Focused));
        assert!(!m.set_visibility(VisibilityLevel::Focused));
        assert!(!m.focused);
        assert!(m.set_focus(true));
        assert!(!m.set_focus(true));
    }

    #[test]
    fn container_state_progression() {
        let mut m = model();
        assert_eq!(m.container_state, ContainerState::NotRequested);
        assert!(m.request_container().is_some());
        assert_eq!(m.container_state, ContainerState::Requested);
        assert_eq!(m.on_surface_ready(), None);
        assert_eq!(m.container_state, ContainerState::Open);
        assert_eq!(m.on_surface_gone(), None);
        assert_eq!(m.container_state, ContainerState::Closed);
    }

    #[test]
    fn surface_generation_bumps_on_reattach() {
        let mut m = mapped_model();
        assert_eq!(m.surface_generation, 0);
        assert_eq!(m.on_surface_gone(), None);
        assert_eq!(m.on_surface_ready(), Some(WindowEvent::Remapped));
        assert_eq!(m.surface_generation, 1);
    }
}

/// Bounded sliding-window counter for per-client presentation throttling.
/// A burst is a scheduling decision, never a Wayland protocol violation.
/// `record` is called once per `wl_surface.commit` with the current monotonic
/// timestamp; timestamps must be non-decreasing.
#[derive(Debug, Clone)]
pub struct CommitRateLimiter {
    /// max commits allowed inside the window
    max_per_window: usize,
    /// window length
    window: Duration,
    /// timestamps of recent commits (ring buffer)
    recent: std::collections::VecDeque<Instant>,
    last_report: Option<Instant>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RateVerdict {
    /// within limits
    Ok,
    /// Keep protocol state and callbacks; coalesce rendering on the pacing timer.
    /// `report` permits at most one diagnostic event per second per client.
    Throttled { report: bool },
}

impl CommitRateLimiter {
    pub const MAX_COMMITS_PER_SECOND: usize = 600;
    pub const WINDOW: Duration = Duration::from_secs(1);

    pub fn new() -> Self {
        CommitRateLimiter {
            max_per_window: Self::MAX_COMMITS_PER_SECOND,
            window: Self::WINDOW,
            recent: std::collections::VecDeque::with_capacity(Self::MAX_COMMITS_PER_SECOND + 1),
            last_report: None,
        }
    }

    pub fn record(&mut self, now: Instant) -> RateVerdict {
        // drop timestamps older than the window (they are in order)
        while self
            .recent
            .front()
            .is_some_and(|&t| now.saturating_duration_since(t) > self.window)
        {
            self.recent.pop_front();
        }
        // Retain only the newest ceiling + 1 timestamps. Keeping the newest
        // records preserves overload detection and recovery under sustained
        // bursts without allocating one entry per incoming commit.
        if self.recent.len() == self.max_per_window + 1 {
            self.recent.pop_front();
        }
        self.recent.push_back(now);
        if self.recent.len() > self.max_per_window {
            let report = self
                .last_report
                .is_none_or(|last| now.saturating_duration_since(last) >= self.window);
            if report {
                self.last_report = Some(now);
            }
            RateVerdict::Throttled { report }
        } else {
            RateVerdict::Ok
        }
    }

    pub fn reset(&mut self) {
        self.recent.clear();
        self.last_report = None;
    }
}

impl Default for CommitRateLimiter {
    fn default() -> Self {
        Self::new()
    }
}
use std::time::{Duration, Instant};

/// Escalation ladder position of one close ticket (Phase 4.2 close machine).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EscalationStage {
    None,
    ClientDisconnected,
    TermSent,
    /// Terminal: only reached after TERM; guest-init's own TERM->KILL ladder
    /// runs inside the guest. The ticket is forgotten afterwards.
    KillSent,
}

/// One action the compositor must take after a ticket tick.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TicketAction {
    None,
    /// Disconnect the whole Wayland client (same fault domain for all of its
    /// toplevels; the protocol cannot kill a single surface).
    KillClient,
    /// Ask the host to TERM/KILL the associated launch via the supervisor.
    TermLaunch,
}

/// Whether an asynchronous host/container close arrived after the window was
/// already terminal. A new close ticket here would turn a harmless late
/// acknowledgement into a client-wide disconnect, killing sibling windows
/// that share the same Wayland connection.
pub fn is_late_terminal_host_close(model_exists: bool, ticket_exists: bool) -> bool {
    !model_exists && !ticket_exists
}

/// Pure deadline ladder: host-unit-testable without a Wayland backend
/// (ClientId cannot be minted off-backend, so the timing contract lives here
/// instead of in the compositor ticket).
#[derive(Debug, Clone, PartialEq)]
pub struct EscalationTimer {
    pub stage: EscalationStage,
    /// None = guest-initiated: no escalation.
    pub client_deadline: Option<Instant>,
    pub process_deadline: Option<Instant>,
}

impl EscalationTimer {
    pub fn new(now: Instant, client_grace_ms: Option<u64>) -> Self {
        // grace 0 => deadline is "now": the first tick disconnects (forced
        // close semantics; the caller skips the xdg close request itself)
        let client_deadline = client_grace_ms.map(|ms| now + Duration::from_millis(ms));
        EscalationTimer {
            stage: EscalationStage::None,
            client_deadline,
            process_deadline: None,
        }
    }

    /// Advance the ladder; returns the action to take, if any.
    /// Host-initiated: grace expiry -> KillClient (once); after the client
    /// disconnected + process grace -> TermLaunch (once); TermSent + process
    /// grace again -> stage=KillSent (log-only terminal), no action.
    /// Guest-initiated (no client deadline) or converged: never escalates.
    pub fn tick(&mut self, now: Instant, process_grace_ms: u64, converged: bool) -> TicketAction {
        let Some(deadline) = self.client_deadline else {
            return TicketAction::None;
        };
        if converged {
            return TicketAction::None;
        }
        match self.stage {
            EscalationStage::None => {
                if now >= deadline {
                    self.stage = EscalationStage::ClientDisconnected;
                    self.process_deadline = Some(now + Duration::from_millis(process_grace_ms));
                    TicketAction::KillClient
                } else {
                    TicketAction::None
                }
            }
            EscalationStage::ClientDisconnected => {
                if now
                    >= self
                        .process_deadline
                        .expect("process deadline set at disconnect")
                {
                    self.stage = EscalationStage::TermSent;
                    self.process_deadline = Some(now + Duration::from_millis(process_grace_ms));
                    TicketAction::TermLaunch
                } else {
                    TicketAction::None
                }
            }
            EscalationStage::TermSent => {
                if now >= self.process_deadline.expect("process deadline set at term") {
                    self.stage = EscalationStage::KillSent;
                }
                TicketAction::None
            }
            EscalationStage::KillSent => TicketAction::None,
        }
    }
}

#[cfg(test)]
mod escalation_tests {
    use super::*;

    fn timer(grace_ms: u64) -> EscalationTimer {
        EscalationTimer::new(Instant::now(), Some(grace_ms))
    }

    #[test]
    fn late_container_close_cannot_reopen_a_terminal_ticket() {
        assert!(is_late_terminal_host_close(false, false));
        assert!(!is_late_terminal_host_close(true, false));
        assert!(!is_late_terminal_host_close(false, true));
    }

    #[test]
    fn grace_expiry_returns_kill_client_exactly_once() {
        let mut t = timer(4000);
        let now = t.client_deadline.unwrap() - Duration::from_millis(100);
        assert_eq!(t.tick(now, 1500, false), TicketAction::None);
        assert_eq!(t.stage, EscalationStage::None);
        assert_eq!(
            t.tick(t.client_deadline.unwrap(), 1500, false),
            TicketAction::KillClient
        );
        assert_eq!(t.stage, EscalationStage::ClientDisconnected);
        // once only
        assert_eq!(
            t.tick(
                t.client_deadline.unwrap() + Duration::from_millis(10),
                1500,
                false
            ),
            TicketAction::None
        );
    }

    #[test]
    fn disconnected_plus_process_grace_returns_term_launch() {
        let mut t = timer(0);
        let now = t.client_deadline.unwrap();
        assert_eq!(t.tick(now, 1500, false), TicketAction::KillClient);
        assert_eq!(
            t.tick(now + Duration::from_millis(1499), 1500, false),
            TicketAction::None
        );
        assert_eq!(
            t.tick(now + Duration::from_millis(1501), 1500, false),
            TicketAction::TermLaunch
        );
        assert_eq!(t.stage, EscalationStage::TermSent);
    }

    #[test]
    fn term_sent_then_grace_reaches_kill_sent_without_action() {
        let mut t = timer(0);
        let now = t.client_deadline.unwrap();
        let _ = t.tick(now, 1500, false); // KillClient
        let _ = t.tick(now + Duration::from_millis(1501), 1500, false); // TermLaunch
        let after_term = now + Duration::from_millis(1501);
        assert_eq!(
            t.tick(after_term + Duration::from_millis(1500), 1500, false),
            TicketAction::None
        );
        assert_eq!(t.stage, EscalationStage::KillSent);
        assert_eq!(
            t.tick(after_term + Duration::from_millis(10000), 1500, false),
            TicketAction::None
        );
    }

    #[test]
    fn converged_timer_never_escalates() {
        let mut t = timer(0);
        let now = t.client_deadline.unwrap() + Duration::from_secs(60);
        assert_eq!(t.tick(now, 1500, true), TicketAction::None);
        assert_eq!(t.stage, EscalationStage::None);
    }

    #[test]
    fn guest_initiated_timer_never_escalates() {
        let mut t = EscalationTimer::new(Instant::now(), None);
        let now = Instant::now() + Duration::from_secs(600);
        assert_eq!(t.tick(now, 1500, false), TicketAction::None);
        assert_eq!(t.stage, EscalationStage::None);
    }

    #[test]
    fn zero_grace_timer_kills_on_first_tick() {
        let mut t = timer(0);
        let now = t.client_deadline.unwrap();
        assert_eq!(t.tick(now, 1500, false), TicketAction::KillClient);
    }

    #[test]
    fn timers_default_to_no_deadline_for_guest_initiated() {
        let t = EscalationTimer::new(Instant::now(), None);
        assert!(t.client_deadline.is_none());
        assert_eq!(t.stage, EscalationStage::None);
    }
}

#[cfg(test)]
mod rate_tests {
    use super::*;

    #[test]
    fn under_limit_is_ok() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        for i in 0..CommitRateLimiter::MAX_COMMITS_PER_SECOND {
            assert_eq!(
                l.record(base + Duration::from_micros(i as u64)),
                RateVerdict::Ok
            );
        }
    }

    #[test]
    fn over_limit_throttles_without_a_protocol_error() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        for i in 0..=CommitRateLimiter::MAX_COMMITS_PER_SECOND {
            let v = l.record(base + Duration::from_micros(i as u64));
            if i < CommitRateLimiter::MAX_COMMITS_PER_SECOND {
                assert_eq!(v, RateVerdict::Ok);
            } else {
                assert_eq!(v, RateVerdict::Throttled { report: true });
            }
        }
    }

    #[test]
    fn window_slides_forward() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        // 599 commits inside the first second
        for i in 0..599 {
            l.record(base + Duration::from_millis(i as u64));
        }
        // one more commit 1.5s later must NOT violate (window slid past the burst)
        assert_eq!(
            l.record(base + Duration::from_millis(1500)),
            RateVerdict::Ok
        );
    }

    #[test]
    fn steady_rate_stays_ok() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        // 60 Hz for 10 seconds = 600 commits, spread over 10 windows
        for i in 0..600 {
            assert_eq!(
                l.record(base + Duration::from_millis(i as u64 * 16)),
                RateVerdict::Ok
            );
        }
    }

    #[test]
    fn reset_clears_history() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        for i in 0..601 {
            l.record(base + Duration::from_micros(i as u64));
        }
        l.reset();
        assert_eq!(l.record(base), RateVerdict::Ok);
    }

    #[test]
    fn sustained_burst_has_bounded_memory_and_recovers_after_quiet() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        let mut reports = 0;
        for i in 0..100_000 {
            if let RateVerdict::Throttled { report } = l.record(base + Duration::from_micros(i)) {
                reports += usize::from(report);
            }
            assert!(l.recent.len() <= CommitRateLimiter::MAX_COMMITS_PER_SECOND + 1);
        }
        assert_eq!(reports, 1);
        assert_eq!(l.record(base + Duration::from_secs(2)), RateVerdict::Ok);
    }

    #[test]
    fn overload_reports_are_paced_while_throttling_continues() {
        let mut l = CommitRateLimiter::new();
        let base = Instant::now();
        let mut reports = 0;
        for i in 0..3000 {
            let verdict = l.record(base + Duration::from_millis(i));
            if i >= 600 {
                assert!(matches!(verdict, RateVerdict::Throttled { .. }));
            }
            if verdict == (RateVerdict::Throttled { report: true }) {
                reports += 1;
            }
        }
        assert_eq!(reports, 3);
    }
}
