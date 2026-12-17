//! Let Smithay order commits while the guest GPU writes an L1 buffer. A
//! readiness event is a scheduling hint, not permission to read the pixels:
//! the renderer still validates the exported fence and brackets CPU access.

use std::time::{Duration, Instant};

use calloop::{Interest, RegistrationToken};
use host_renderer::RenderBackend;
use smithay::backend::allocator::{dmabuf::DmabufSource, Buffer};
use smithay::reexports::wayland_server::{
    protocol::wl_surface::WlSurface, Client, DisplayHandle, Resource,
};
use smithay::wayland::compositor::{
    add_blocker, with_states, Barrier, BufferAssignment, CompositorHandler, SurfaceAttributes,
};
use smithay::wayland::dmabuf::get_dmabuf;

use crate::state::{CoreState, FRAME_PACING_MS};

pub(crate) struct Acquire {
    surface: WlSurface,
    client: Client,
    barrier: Barrier,
    token: RegistrationToken,
    deadline: Instant,
}

impl CoreState {
    pub(crate) fn await_buffer(&mut self, _: &DisplayHandle, surface: &WlSurface) {
        let Some(buffer) = with_states(surface, |states| {
            let mut attrs = states.cached_state.get::<SurfaceAttributes>();
            let BufferAssignment::NewBuffer(buffer) = attrs.pending().buffer.as_ref()? else {
                return None;
            };
            get_dmabuf(buffer).ok().cloned()
        }) else {
            return;
        };
        let Some(backend) = &self.backend else { return };
        // No host wait on direct imports, hidden clients, or a surface that
        // already has an ordered transaction. Never queue frames of our own.
        let format = buffer.format();
        if backend
            .import_formats()
            .contains(&buffer_bridge::FormatInfo::new(
                format.code as u32,
                u64::from(format.modifier),
            ))
            || self
                .surface_to_window
                .get(&surface.id())
                .is_some_and(|id| self.callback_pace(id).is_none())
            || self.acquires.iter().any(|a| a.surface == *surface)
        {
            return;
        }
        // Match L1's RW export. Already-ready buffers take the usual fast path.
        let Ok(source) = DmabufSource::new(buffer, Interest::WRITE) else {
            return;
        };
        let Some(client) = surface.client() else {
            return;
        };
        let id = surface.id();
        let Ok(token) = self.loop_handle.insert_source(source, move |_, _, state| {
            if let Some(i) = state.acquires.iter().position(|a| a.surface.id() == id) {
                state.resume_acquire(i);
            }
            Ok(())
        }) else {
            return;
        };
        let barrier = Barrier::new(false);
        add_blocker(surface, barrier.clone());
        self.acquires.push(Acquire {
            surface: surface.clone(),
            client,
            barrier,
            token,
            deadline: Instant::now() + Duration::from_millis(FRAME_PACING_MS * 2),
        });
    }

    fn resume_acquire(&mut self, i: usize) {
        let wait = self.acquires.swap_remove(i);
        wait.barrier.signal();
        let dh = self.dh.clone();
        self.client_compositor_state(&wait.client)
            .blocker_cleared(self, &dh);
        let _ = self.dh.flush_clients();
    }

    // The one-shot source removes itself on success. If the producer dies or
    // a fence stalls, unregister and fall back to the bounded renderer retry.
    pub(crate) fn expire_acquires(&mut self, now: Instant) {
        while let Some(i) = self
            .acquires
            .iter()
            .position(|a| now >= a.deadline || !a.surface.is_alive())
        {
            self.loop_handle.remove(self.acquires[i].token);
            self.resume_acquire(i);
        }
    }
}
