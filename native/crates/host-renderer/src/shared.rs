//! The compositor owns the image; Wayland exports only its linear pixel plane.
//! No vendor handle fields or descriptor positions form part of the ABI.
use std::collections::HashMap;
use std::io::IoSliceMut;
use std::mem::MaybeUninit;
use std::os::fd::AsFd;
use std::os::unix::net::UnixStream;

use ndk::hardware_buffer::{HardwareBuffer, HardwareBufferDesc, HardwareBufferUsage as Usage};
use rustix::net::{recvmsg, RecvAncillaryBuffer, RecvAncillaryMessage, RecvFlags, ReturnFlags};
use smithay::backend::allocator::dmabuf::{
    Dmabuf, DmabufFlags, DmabufMappingMode, DmabufSyncFlags,
};
use smithay::backend::allocator::{Fourcc, Modifier};
use smithay::backend::egl::fence::EGLFence;
use smithay::backend::renderer::gles::{GlesRenderer, GlesTexture};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::utils::Buffer;
use smithay::backend::renderer::Texture;
use smithay::reexports::wayland_server::backend::ObjectId;

use crate::hardware::HardwareImport;
use crate::linear::{L1Layout, MAX_MAPPED_BYTES};
use crate::tree::L1TextureCache;
use crate::AndroidEgl;

/// A single HAL allocation can export both pixels and private metadata. Prove
/// that two distant pixels from the public plane alias the offered dma-buf at
/// precisely the WSI offsets. Only touch the new, as yet unpublished storage.
fn stamp(buffer: &HardwareBuffer, layout: L1Layout, words: [u32; 2]) -> Option<()> {
    let mut planes = buffer
        .lock_planes(Usage::CPU_WRITE_RARELY, None, None)
        .ok()?;
    let plane = planes.next().filter(|p| {
        p.bytes_per_pixel == 4 && p.bytes_per_stride == layout.stride && planes.next().is_none()
    });
    if let Some(p) = plane {
        // SAFETY: width/height are nonzero, the locked plane has exactly this
        // row pitch, and both offsets name complete pixels inside the plane.
        unsafe {
            let pixels = p.virtual_address.cast::<u8>();
            pixels.cast::<u32>().write_unaligned(words[0]);
            pixels
                .add(last_pixel(layout))
                .cast::<u32>()
                .write_unaligned(words[1]);
        }
    }
    buffer.unlock().ok()?;
    plane.map(|_| ())
}

fn last_pixel(layout: L1Layout) -> usize {
    ((layout.height - 1) * layout.stride + (layout.width - 1) * 4) as usize
}

fn aliases(dmabuf: &Dmabuf, layout: L1Layout, words: [u32; 2]) -> bool {
    let Ok(map) = dmabuf.map_plane(0, DmabufMappingMode::READ) else {
        return false;
    };
    let last = last_pixel(layout);
    if map.length() < last + 4 || map.length() as u64 > MAX_MAPPED_BYTES {
        return false;
    }
    let sync = |phase| dmabuf.sync_plane(0, DmabufSyncFlags::READ | phase);
    if sync(DmabufSyncFlags::START).is_err() {
        return false;
    }
    // SAFETY: both words fit the read mapping. The AHB lock was released and
    // there is no other producer until the wl_buffer has been advertised.
    let matches = unsafe {
        let pixels = map.ptr().cast::<u8>();
        pixels.cast::<u32>().read_unaligned() == words[0]
            && pixels.add(last).cast::<u32>().read_unaligned() == words[1]
    };
    sync(DmabufSyncFlags::END).is_ok() && matches
}

fn pixels(buffer: &HardwareBuffer, layout: L1Layout, code: Fourcc) -> Option<Dmabuf> {
    let (tx, rx) = UnixStream::pair().ok()?;
    buffer.send_handle_to_unix_socket(tx.as_fd()).ok()?;
    let mut storage = [MaybeUninit::uninit(); rustix::cmsg_space!(ScmRights(16))];
    let mut control = RecvAncillaryBuffer::new(&mut storage);
    let mut payload = [0; 1];
    let msg = recvmsg(
        &rx,
        &mut [IoSliceMut::new(&mut payload)],
        &mut control,
        RecvFlags::CMSG_CLOEXEC | RecvFlags::DONTWAIT,
    )
    .ok()?;
    if msg.flags.contains(ReturnFlags::CTRUNC) {
        return None;
    }
    let token = buffer.id().ok()? as u32 | 0x8000_0000;
    let words = [
        token,
        if last_pixel(layout) == 0 {
            token
        } else {
            !token
        },
    ];
    stamp(buffer, layout, words)?;
    let mut found = None;
    for message in control.drain() {
        let RecvAncillaryMessage::ScmRights(fds) = message else {
            continue;
        };
        for fd in fds {
            let size = (layout.width as i32, layout.height as i32);
            let mut builder = Dmabuf::builder(size, code, Modifier::Linear, DmabufFlags::empty());
            builder.add_plane(fd, 0, layout.stride);
            let plane = builder.build()?;
            if aliases(&plane, layout, words) && found.replace(plane).is_some() {
                return None;
            }
        }
    }
    let pixels = found?;
    stamp(buffer, layout, [0; 2])?;
    Some(pixels)
}

#[derive(Default)]
pub(crate) struct Images {
    textures: HashMap<ObjectId, (GlesTexture, u64)>,
    reads: Vec<(Buffer, Option<SyncPoint>)>,
}

impl Images {
    pub fn allocate(
        &self,
        renderer: &GlesRenderer,
        mut layout: L1Layout,
    ) -> Option<(Dmabuf, GlesTexture)> {
        // Unlike the upload LRU, a live wl_buffer's storage cannot be evicted.
        // When the existing texture pool is full the producer keeps its own WSI.
        let used = self.textures.values().map(|(_, bytes)| *bytes).sum::<u64>();
        let available = MAX_MAPPED_BYTES - used;
        // Turnip rounds the linear level to four rows. The HAL may otherwise
        // export a shorter dma-buf. Keep WSI and the Wayland plane logical.
        let storage_height = layout.height.next_multiple_of(4);
        if self.textures.len() >= L1TextureCache::CAPACITY
            || u64::from(layout.stride) * u64::from(storage_height) > available
        {
            return None;
        }
        let code = Fourcc::try_from(layout.fourcc).ok()?;
        let (format, _, gl, opaque) = crate::hardware::pixel_format(code);
        let buffer = HardwareBuffer::allocate(HardwareBufferDesc {
            width: layout.width,
            height: storage_height,
            layers: 1,
            format,
            usage: Usage::GPU_SAMPLED_IMAGE
                | Usage::GPU_COLOR_OUTPUT
                | Usage::CPU_READ_RARELY
                | Usage::CPU_WRITE_RARELY,
            stride: 0,
        })
        .ok()?;
        // HAL can pad a 480-pixel row to 768 pixels even though Turnip
        // would choose 512. Publish the locked image's pitch, not either guess.
        layout.stride = buffer.describe().stride.checked_mul(4)?;
        if layout.stride < layout.width * 4
            || u64::from(layout.stride) * u64::from(storage_height) > available
        {
            return None;
        }
        let dmabuf = pixels(&buffer, layout, code)?;
        let size = (layout.width as i32, storage_height as i32).into();
        let (texture, _image) = HardwareImport::load()
            .ok()?
            .texture(renderer, &buffer, gl, opaque, size)
            .ok()?;
        let texture = if layout.height == storage_height {
            texture
        } else {
            texture.with_visible_rows(layout.height as i32)
        };
        Some((dmabuf, texture))
    }

    pub fn insert(&mut self, key: ObjectId, texture: GlesTexture, stride: u32) {
        let bytes = u64::from(stride) * texture.size().h as u64;
        self.textures.insert(key, (texture, bytes));
    }

    pub fn remove(&mut self, key: &ObjectId) -> bool {
        self.textures.remove(key).is_some()
    }

    pub fn texture(&self, key: &ObjectId) -> Option<&GlesTexture> {
        self.textures.get(key).map(|(texture, _)| texture)
    }

    pub fn sampled(&mut self, buffer: &Buffer, fence: Option<&SyncPoint>) {
        // The Smithay lease, not WlBuffer or GlesTexture, postpones release.
        self.reads.push((buffer.clone(), fence.cloned()));
    }

    pub fn reap(&mut self, egl: &AndroidEgl) {
        // If finish failed, earlier commands may still reference the source.
        // Recover with a new fence on the same stream, never an older one.
        if self.reads.iter().any(|(_, fence)| fence.is_none()) && egl.ensure_current().is_ok() {
            if let Ok(fence) = EGLFence::create(&egl.display) {
                crate::hardware::flush();
                let recovery: SyncPoint = fence.into();
                for (_, read) in &mut self.reads {
                    read.get_or_insert_with(|| recovery.clone());
                }
            }
        }
        self.reads
            .retain(|(_, fence)| !fence.as_ref().is_some_and(SyncPoint::is_reached));
    }
}
