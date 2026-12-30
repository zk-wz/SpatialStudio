//! Optional Wayland allocation. The server creates the wl_buffer itself, so
//! no client-supplied fd, object name or layout can impersonate a shared image.
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::reexports::wayland_server::{
    self, protocol::*, Client, DataInit, Dispatch, DisplayHandle, GlobalDispatch, New,
};
use tracing::debug;

use crate::state::CoreState;

mod __interfaces {
    use super::wayland_server::{backend as wayland_backend, protocol::__interfaces::*};
    wayland_scanner::generate_interfaces!("spatial-image-allocator-v1.xml");
}
use __interfaces::*;
wayland_scanner::generate_server_code!("spatial-image-allocator-v1.xml");
use spatial_image_allocator_v1::{Request, SpatialImageAllocatorV1};

pub(crate) fn advertise(dh: &DisplayHandle) {
    dh.create_global::<CoreState, SpatialImageAllocatorV1, _>(1, ());
}

impl GlobalDispatch<SpatialImageAllocatorV1, ()> for CoreState {
    fn bind(
        _: &mut Self,
        _: &DisplayHandle,
        _: &Client,
        allocator: New<SpatialImageAllocatorV1>,
        _: &(),
        data: &mut DataInit<'_, Self>,
    ) {
        data.init(allocator, ());
    }
}

impl Dispatch<SpatialImageAllocatorV1, ()> for CoreState {
    fn request(
        state: &mut Self,
        client: &Client,
        allocator: &SpatialImageAllocatorV1,
        request: Request,
        _: &(),
        dh: &DisplayHandle,
        _: &mut DataInit<'_, Self>,
    ) {
        let Request::Allocate {
            width,
            height,
            format,
        } = request
        else {
            return;
        };
        let Some(backend) = state.backend.as_mut() else {
            allocator.unavailable();
            return;
        };
        let Some((pixels, texture)) = backend.allocate_image(width, height, format) else {
            debug!(name: "shared_image_unavailable", width, height, format);
            allocator.unavailable();
            return;
        };
        // Same data and destruction handler as linux-dmabuf. No second buffer
        // namespace or lifetime: the client's wl_buffer.destroy retires it.
        let Ok(buffer) =
            client.create_resource::<wl_buffer::WlBuffer, Dmabuf, Self>(dh, 1, pixels.clone())
        else {
            return; // client disconnected during allocation
        };
        let stride = pixels.strides().next().expect("single pixel plane");
        backend.register_image(&buffer, texture, stride);
        allocator.ready(
            &buffer,
            pixels.handles().next().expect("single pixel plane"),
            stride,
        );
    }
}
