//! L1: linear dmabuf CPU mapper + GLES texture upload (Phase 4.1).
//!
//! The host EGL on this device cannot import dmabufs (no
//! `EGL_EXT_image_dma_buf_import[_modifiers]`) and the host Vulkan driver has
//! no `VK_EXT_image_drm_format_modifier` (opaque import re-tiles: the probe's
//! opaque-import readback mismatched in both directions). The remaining GPU
//! present path is L1: guest GPU renders into a single-plane LINEAR dma-buf,
//! the host maps it after the guest's implicit fence signals, and uploads the
//! bytes into a GLES texture (`ImportMem::import_memory`, the proven L0
//! conversion path whose fourcc handling covers Mesa's BGRA-in-XRGB
//! convention).
//!
//! Sync contract (kernel dma-buf docs): poll() the exported sync_file for the
//! guest's implicit fence (bounded wait, never hang), then bracket CPU access
//! with DMA_BUF_IOCTL_SYNC START/END|READ (smithay's `sync_plane`). Any
//! failure degrades (logged, proceeds); correctness of the first frames
//! matters more than exotic fence handling on this single-driver stack.
//!
//! Format set (Phase 4.1): single plane ARGB8888/XRGB8888/ABGR8888/XBGR8888
//! + LINEAR. Padded scanlines are packed before GLES upload because
//! `ImportMem` has no stride parameter.

use std::borrow::Cow;
use std::os::fd::AsRawFd;
use std::time::Instant;

use smithay::backend::allocator::dmabuf::{
    Dmabuf, DmabufMapping, DmabufMappingMode, DmabufSyncFlags,
};
use smithay::backend::allocator::Buffer as _;
use smithay::utils::{Buffer as BufferCoord, Rectangle, Size};
use tracing::debug;

use crate::backend_impl::RenderError;
use crate::dmabuf_sync::{DmaBufExportSyncFile, DMA_BUF_IOCTL_EXPORT_SYNC_FILE};

/// Fence wait ceiling for one frame. Rendering and input share the compositor
/// thread, so a 100 ms wait produced visible UI freezes. Normal same-GPU
/// fences are already signaled; after 5 ms the caller holds the last
/// successful upload for this surface instead of blocking the desktop or
/// re-presenting this swapchain slot's older pixels.
const FENCE_WAIT_MS: i32 = 5;

/// Product bounds for the L1 mapper (1920x1080 budget headroom).
const MAX_WIDTH: u32 = 8192;
const MAX_HEIGHT: u32 = 8192;
const MAX_MAPPED_BYTES: u64 = 512 * 1024 * 1024;

/// DRM_FORMAT_ARGB8888 / XRGB8888 / ABGR8888 / XBGR8888 (LE 'AR24'/'XR24'/
/// 'AB24'/'XB24').
const FOURCC_ARGB8888: u32 = 0x3432_5241;
const FOURCC_XRGB8888: u32 = 0x3432_5258;
const FOURCC_ABGR8888: u32 = 0x3432_4241;
const FOURCC_XBGR8888: u32 = 0x3432_4258;

const FNV_OFFSET_BASIS: u64 = 0xcbf2_9ce4_8422_2325;
const FNV_PRIME: u64 = 0x0000_0100_0000_01b3;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct L1Layout {
    pub width: u32,
    pub height: u32,
    pub stride: u32,
    pub fourcc: u32,
}

/// CPU wall time for L1 stages, accumulated across a window's surface tree.
/// Texture submission includes driver work/waits, not measured GPU execution.
#[derive(Debug, Default)]
pub struct L1StageTimings {
    pub fence_wait_us: u64,
    pub cpu_sync_us: u64,
    pub mmap_us: u64,
    pub prepare_us: u64,
    pub texture_us: u64,
    pub munmap_us: u64,
    pub allocations: u64,
    pub refreshes: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct LayoutFingerprint {
    row_hashes: [u64; 5],
    column_hashes: [u64; 5],
    unique_rows: usize,
    unique_columns: usize,
}

fn fnv_extend(mut hash: u64, bytes: &[u8]) -> u64 {
    for &byte in bytes {
        hash ^= byte as u64;
        hash = hash.wrapping_mul(FNV_PRIME);
    }
    hash
}

fn sample_positions(length: usize) -> [usize; 5] {
    let last = length.saturating_sub(1);
    [0, last / 4, last / 2, last * 3 / 4, last]
}

fn unique_count(values: &[u64; 5]) -> usize {
    values
        .iter()
        .enumerate()
        .filter(|(index, value)| !values[..*index].contains(value))
        .count()
}

/// Privacy-safe layout evidence for diagnosing a row/column transpose or a
/// guest buffer that already contains stripes. Only one-way hashes leave the
/// process; no frame bytes are persisted.
fn layout_fingerprint(data: &[u8], layout: L1Layout) -> LayoutFingerprint {
    let stride = layout.stride as usize;
    let row_hashes = sample_positions(layout.height as usize).map(|y| {
        let start = y * stride;
        fnv_extend(FNV_OFFSET_BASIS, &data[start..start + stride])
    });
    let column_hashes = sample_positions(layout.width as usize).map(|x| {
        let mut hash = FNV_OFFSET_BASIS;
        for y in 0..layout.height as usize {
            let start = y * stride + x * 4;
            hash = fnv_extend(hash, &data[start..start + 4]);
        }
        hash
    });
    LayoutFingerprint {
        unique_rows: unique_count(&row_hashes),
        unique_columns: unique_count(&column_hashes),
        row_hashes,
        column_hashes,
    }
}

/// Structural validation of a dmabuf against the L1 set. The layout is
/// immutable for a Wayland buffer, so the render hot path can call this
/// without doing a throw-away mmap before the real upload mmap.
pub fn validate_layout(dmabuf: &Dmabuf) -> Result<L1Layout, RenderError> {
    if dmabuf.num_planes() != 1 {
        return Err(RenderError::Dmabuf(format!(
            "L1 requires 1 plane, got {}",
            dmabuf.num_planes()
        )));
    }
    let fourcc = dmabuf.format().code as u32;
    if fourcc != FOURCC_ARGB8888
        && fourcc != FOURCC_XRGB8888
        && fourcc != FOURCC_ABGR8888
        && fourcc != FOURCC_XBGR8888
    {
        return Err(RenderError::Dmabuf(format!(
            "L1 fourcc 0x{fourcc:08x} not in {{ARGB, XRGB, ABGR, XBGR}}"
        )));
    }
    let modifier = u64::from(dmabuf.format().modifier);
    if modifier != 0 {
        return Err(RenderError::Dmabuf(format!(
            "L1 modifier {modifier:#x} != DRM_FORMAT_MOD_LINEAR"
        )));
    }
    let width = dmabuf.width();
    let height = dmabuf.height();
    if width == 0 || height == 0 || width > MAX_WIDTH || height > MAX_HEIGHT {
        return Err(RenderError::Dmabuf(format!(
            "L1 size {width}x{height} out of bounds"
        )));
    }
    let stride = dmabuf.strides().next().unwrap_or(0);
    let offset = dmabuf.offsets().next().unwrap_or(0);
    if stride < width * 4 {
        return Err(RenderError::Dmabuf(format!(
            "L1 stride {stride} < width*4 ({})",
            width * 4,
        )));
    }
    // smithay's map_plane mmaps from the plane offset: page alignment required
    if offset % 4096 != 0 {
        return Err(RenderError::Dmabuf(format!(
            "L1 plane offset {offset} not page aligned"
        )));
    }
    // overflow-checked byte span
    let span = (stride as u64)
        .checked_mul(height as u64)
        .ok_or_else(|| RenderError::Dmabuf("L1 stride*height overflow".into()))?;
    if span > MAX_MAPPED_BYTES {
        return Err(RenderError::Dmabuf(format!(
            "L1 span {span} > MAX_MAPPED_BYTES"
        )));
    }
    Ok(L1Layout {
        width,
        height,
        stride,
        fourcc,
    })
}

/// GLES `ImportMem` describes width and height but not source stride. Preserve
/// a borrowed slice for tight buffers and compact padded scanlines only when a
/// resized guest swapchain requires it.
fn tight_pixels<'a>(data: &'a [u8], layout: L1Layout) -> Cow<'a, [u8]> {
    let row_bytes = layout.width as usize * 4;
    let height = layout.height as usize;
    let stride = layout.stride as usize;
    if stride == row_bytes {
        return Cow::Borrowed(&data[..row_bytes * height]);
    }
    let mut packed = Vec::with_capacity(row_bytes * height);
    for y in 0..height {
        let start = y * stride;
        packed.extend_from_slice(&data[start..start + row_bytes]);
    }
    Cow::Owned(packed)
}

/// Buffer-creation gate: validate the immutable layout and prove mmap works
/// once. Present-time imports use [`validate_layout`] and perform only the
/// mapping that is actually consumed by upload/update.
pub fn validate(dmabuf: &Dmabuf) -> Result<L1Layout, RenderError> {
    let layout = validate_layout(dmabuf)?;
    dmabuf
        .map_plane(0, DmabufMappingMode::READ)
        .map_err(|e| RenderError::Dmabuf(format!("L1 map probe failed: {e}")))?;
    Ok(layout)
}

/// Block up to `FENCE_WAIT_MS` for the dmabuf's implicit fence (sync_file
/// export + poll). `true` = signaled (or export unsupported); never hangs.
pub fn wait_fence(dmabuf: &Dmabuf) -> bool {
    let Some(fd) = dmabuf.handles().next() else {
        return true; // nothing to wait on
    };
    let mut exp = DmaBufExportSyncFile::read_write();
    // SAFETY: fd live for the call; exp is a local struct
    let rc = unsafe {
        libc::ioctl(
            fd.as_raw_fd(),
            DMA_BUF_IOCTL_EXPORT_SYNC_FILE as _,
            &mut exp as *mut DmaBufExportSyncFile,
        )
    };
    if rc != 0 || exp.fd < 0 {
        debug!(
            name: "dmabuf_l1_fence",
            result = "export_unavailable",
            errno = std::io::Error::last_os_error().raw_os_error().unwrap_or(0),
        );
        return true; // degrade: implicit kernel fencing still applies
    }
    let mut pfd = libc::pollfd {
        fd: exp.fd,
        events: libc::POLLIN,
        revents: 0,
    };
    // SAFETY: pfd is a local; timeout in ms
    let prc = unsafe { libc::poll(&mut pfd, 1, FENCE_WAIT_MS) };
    // SAFETY: exp.fd was returned by the ioctl and is owned here
    unsafe { libc::close(exp.fd) };
    let ok = prc > 0 && (pfd.revents & (libc::POLLIN | libc::POLLERR | libc::POLLHUP)) != 0;
    debug!(name: "dmabuf_l1_fence", signaled = ok);
    ok
}

/// DMA_BUF_IOCTL_SYNC START|READ (cache coherency before CPU access).
pub fn sync_start(dmabuf: &Dmabuf) {
    let _ = dmabuf.sync_plane(0, DmabufSyncFlags::READ | DmabufSyncFlags::START);
}

/// DMA_BUF_IOCTL_SYNC END|READ (cache coherency after CPU access).
pub fn sync_end(dmabuf: &Dmabuf) {
    let _ = dmabuf.sync_plane(0, DmabufSyncFlags::READ | DmabufSyncFlags::END);
}

/// Upload plane0 into a GLES texture via `ImportMem::import_memory` (the
/// proven L0 conversion path; its fourcc conversion also handles Mesa's
/// BGRA-in-XRGB convention). Padded rows are compacted before calling
/// `ImportMem`.
pub fn upload(
    renderer: &mut smithay::backend::renderer::gles::GlesRenderer,
    dmabuf: &Dmabuf,
    layout: L1Layout,
    timings: &mut L1StageTimings,
) -> Result<
    smithay::backend::renderer::gles::GlesTexture,
    smithay::backend::renderer::gles::GlesError,
> {
    use smithay::backend::renderer::ImportMem as _;
    let t_map = Instant::now();
    // smithay maps from the plane offset; the mapping munmaps on drop
    let mapping: DmabufMapping = dmabuf
        .map_plane(0, DmabufMappingMode::READ)
        .map_err(|_| smithay::backend::renderer::gles::GlesError::MappingError)?;
    timings.mmap_us += t_map.elapsed().as_micros() as u64;
    let t_prepare = Instant::now();
    let base = mapping.ptr() as *const u8;
    let span = layout.stride as u64 * layout.height as u64;
    // SAFETY: within the mapped span (4 bytes at base; 4 bytes at center row)
    let p_first = unsafe { std::slice::from_raw_parts(base, 4) };
    let center_off =
        (layout.stride as u64) * (layout.height as u64 / 2) + 4 * (layout.width as u64 / 2);
    // SAFETY: center_off + 4 <= span (stride*height bound holds)
    let p_center = unsafe { std::slice::from_raw_parts(base.add(center_off as usize), 4) };
    // format the pixel evidence BEFORE the mapping drops (the slices point
    // into the mapped dma-buf)
    let pf = format!("{p_first:?}");
    let pc = format!("{p_center:?}");
    // SAFETY: span bytes of live mapping; consumed by import_memory below
    let data = unsafe { std::slice::from_raw_parts(base, span as usize) };
    let fingerprint = layout_fingerprint(data, layout);
    let pixels = tight_pixels(data, layout);
    let size = Size::from((layout.width as i32, layout.height as i32));
    let fourcc = smithay::backend::allocator::Fourcc::try_from(layout.fourcc)
        .map_err(|_| smithay::backend::renderer::gles::GlesError::UnknownPixelFormat)?;
    // CPU-uploaded dma-bufs have the same row order as wl_shm. Smithay's
    // wl_shm GLES importer therefore records these textures as *not*
    // y-inverted. Marking the texture y-inverted makes the GLES element path
    // negate Y without the matching translation; CLAMP_TO_EDGE then samples
    // row 0 for the complete destination and turns real 2D content into
    // vertical colour bands.
    timings.prepare_us += t_prepare.elapsed().as_micros() as u64;
    let t_texture = Instant::now();
    let texture = renderer.import_memory(pixels.as_ref(), fourcc, size, false)?;
    timings.texture_us += t_texture.elapsed().as_micros() as u64;
    let t_unmap = Instant::now();
    drop(mapping); // explicit: release the mapping before returning
    timings.munmap_us += t_unmap.elapsed().as_micros() as u64;
    timings.allocations += 1;
    debug!(
        name: "dmabuf_l1_upload",
        width = layout.width,
        height = layout.height,
        bytes = span,
        pixel_first = pf,
        pixel_center = pc,
        row_hashes = ?fingerprint.row_hashes,
        column_hashes = ?fingerprint.column_hashes,
        unique_rows = fingerprint.unique_rows,
        unique_columns = fingerprint.unique_columns,
    );
    Ok(texture)
}

/// Refresh an existing L1 texture from a reused Wayland swapchain buffer.
///
/// A `wl_buffer` is an allocation, not immutable frame content. Vulkan/EGL
/// WSI commonly cycles through the same 3–4 objects and renders new pixels
/// into each one. Returning the texture cached on first import freezes after
/// the first swapchain cycle and also skips the acquire fence. Empty damage
/// means full upload (matching Smithay's shm importer); otherwise only clipped
/// buffer-coordinate damage regions are refreshed.
pub fn update(
    renderer: &mut smithay::backend::renderer::gles::GlesRenderer,
    texture: &smithay::backend::renderer::gles::GlesTexture,
    dmabuf: &Dmabuf,
    layout: L1Layout,
    damage: &[Rectangle<i32, BufferCoord>],
    timings: &mut L1StageTimings,
) -> Result<u64, smithay::backend::renderer::gles::GlesError> {
    let t_map = Instant::now();
    let mapping: DmabufMapping = dmabuf
        .map_plane(0, DmabufMappingMode::READ)
        .map_err(|_| smithay::backend::renderer::gles::GlesError::MappingError)?;
    timings.mmap_us += t_map.elapsed().as_micros() as u64;
    let t_prepare = Instant::now();
    let span = layout.stride as u64 * layout.height as u64;
    // SAFETY: validate() proved stride*height is within the mapped plane;
    // `mapping` remains alive until after update_memory has consumed the slice.
    let data = unsafe { std::slice::from_raw_parts(mapping.ptr() as *const u8, span as usize) };
    let full = Rectangle::<i32, BufferCoord>::from_size(Size::from((
        layout.width as i32,
        layout.height as i32,
    )));
    // GLES 3 can read padded rows directly; non-pixel byte strides still pack.
    let pixels = if layout.stride % 4 == 0 {
        Cow::Borrowed(data)
    } else {
        tight_pixels(data, layout)
    };
    let row_length = if layout.stride % 4 == 0 {
        layout.stride / 4
    } else {
        layout.width
    } as i32;
    let mut uploaded_bytes = 0u64;
    timings.prepare_us += t_prepare.elapsed().as_micros() as u64;
    let t_texture = Instant::now();
    if damage.is_empty() {
        renderer.update_memory_with_stride(texture, pixels.as_ref(), full, row_length)?;
        uploaded_bytes = layout.width as u64 * layout.height as u64 * 4;
    } else {
        for region in damage
            .iter()
            .filter_map(|region| (*region).intersection(full))
        {
            renderer.update_memory_with_stride(texture, pixels.as_ref(), region, row_length)?;
            uploaded_bytes = uploaded_bytes
                .saturating_add(region.size.w.max(0) as u64 * region.size.h.max(0) as u64 * 4);
        }
    }
    timings.texture_us += t_texture.elapsed().as_micros() as u64;
    let t_unmap = Instant::now();
    drop(mapping);
    timings.munmap_us += t_unmap.elapsed().as_micros() as u64;
    timings.refreshes += 1;
    Ok(uploaded_bytes)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fingerprint_distinguishes_vertical_stripes_from_two_dimensional_content() {
        let layout = L1Layout {
            width: 8,
            height: 8,
            stride: 32,
            fourcc: FOURCC_XRGB8888,
        };
        let mut stripes = vec![0u8; 8 * 8 * 4];
        for y in 0..8 {
            for x in 0..8 {
                stripes[(y * 8 + x) * 4] = x as u8;
            }
        }
        let striped = layout_fingerprint(&stripes, layout);
        assert_eq!(striped.unique_rows, 1);
        assert!(striped.unique_columns > 1);

        for y in 0..8 {
            for x in 0..8 {
                stripes[(y * 8 + x) * 4 + 1] = y as u8;
            }
        }
        let two_dimensional = layout_fingerprint(&stripes, layout);
        assert!(two_dimensional.unique_rows > 1);
        assert!(two_dimensional.unique_columns > 1);
    }

    #[test]
    fn padded_scanlines_are_compacted_without_padding_bytes() {
        let layout = L1Layout {
            width: 2,
            height: 2,
            stride: 12,
            fourcc: FOURCC_XRGB8888,
        };
        let data = [
            1, 2, 3, 4, 5, 6, 7, 8, 90, 91, 92, 93, 9, 10, 11, 12, 13, 14, 15, 16, 94, 95, 96, 97,
        ];
        assert_eq!(
            tight_pixels(&data, layout).as_ref(),
            &[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16],
        );
    }
}
