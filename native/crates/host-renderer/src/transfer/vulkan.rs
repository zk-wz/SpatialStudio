//! Vulkan 1.1 transfer objects. The compositor is the sole submitter and
//! command-pool user; only a retired queue may be drained off-thread.
use std::os::fd::{AsRawFd, BorrowedFd, FromRawFd, IntoRawFd, OwnedFd};
use std::slice;
use std::sync::Arc;

use ash::android::external_memory_android_hardware_buffer as ahb;
use ash::{ext, khr, vk};
use buffer_bridge::transfer::CopyPlan;
use ndk::hardware_buffer::HardwareBuffer;
use smithay::backend::allocator::dmabuf::{Dmabuf, DmabufMapping, DmabufMappingMode};

use crate::linear::L1Layout;

const DMA_BUF: vk::ExternalMemoryHandleTypeFlags = vk::ExternalMemoryHandleTypeFlags::DMA_BUF_EXT;
const HARDWARE_BUFFER: vk::ExternalMemoryHandleTypeFlags =
    vk::ExternalMemoryHandleTypeFlags::ANDROID_HARDWARE_BUFFER_ANDROID;
const SYNC_FD: vk::ExternalSemaphoreHandleTypeFlags = vk::ExternalSemaphoreHandleTypeFlags::SYNC_FD;
const TRANSFER: vk::PipelineStageFlags = vk::PipelineStageFlags::TRANSFER;

struct Instance(ash::Instance);

impl Drop for Instance {
    fn drop(&mut self) {
        // SAFETY: the only child device was destroyed before this field drops.
        unsafe { self.0.destroy_instance(None) };
    }
}

pub(super) struct Device {
    instance: Instance,
    vk: ash::Device,
    queue: vk::Queue,
    family: u32,
    pool: vk::CommandPool,
    memory: vk::PhysicalDeviceMemoryProperties,
    dma: khr::external_memory_fd::Device,
    hardware: ahb::Device,
    sync: khr::external_semaphore_fd::Device,
}

impl Drop for Device {
    fn drop(&mut self) {
        // SAFETY: all slots (including in-flight leases) own their device.
        // VK_NULL_HANDLE is allowed on failure to create the pool.
        unsafe {
            self.vk.destroy_command_pool(self.pool, None);
            self.vk.destroy_device(None);
        }
    }
}

impl Device {
    pub fn new() -> Option<Self> {
        let entry = ash::Entry::linked();
        let app = vk::ApplicationInfo::default().api_version(vk::API_VERSION_1_1);
        let info = vk::InstanceCreateInfo::default().application_info(&app);
        // SAFETY: linked Android loader; all create-info slices live through
        // their calls. Physical-device handles belong to the retained instance.
        let instance = Instance(unsafe { entry.create_instance(&info, None) }.ok()?);
        let gpu = *unsafe { instance.0.enumerate_physical_devices() }
            .ok()?
            .first()?;
        let families = unsafe { instance.0.get_physical_device_queue_family_properties(gpu) };
        let family = families
            .iter()
            .position(|f| f.queue_flags.contains(vk::QueueFlags::GRAPHICS))?
            as u32;
        let memory = unsafe { instance.0.get_physical_device_memory_properties(gpu) };
        let extensions = [
            khr::external_memory_fd::NAME.as_ptr(),
            ext::external_memory_dma_buf::NAME.as_ptr(),
            ext::queue_family_foreign::NAME.as_ptr(),
            ahb::NAME.as_ptr(),
            khr::external_semaphore_fd::NAME.as_ptr(),
        ];
        let queues = [vk::DeviceQueueCreateInfo::default()
            .queue_family_index(family)
            .queue_priorities(&[1.0])];
        let info = vk::DeviceCreateInfo::default()
            .queue_create_infos(&queues)
            .enabled_extension_names(&extensions);
        // SAFETY: request queue 0 from the selected graphics family only.
        let vk = unsafe { instance.0.create_device(gpu, &info, None) }.ok()?;
        let mut device = Self {
            queue: unsafe { vk.get_device_queue(family, 0) },
            family,
            pool: vk::CommandPool::null(),
            memory,
            dma: khr::external_memory_fd::Device::new(&instance.0, &vk),
            hardware: ahb::Device::new(&instance.0, &vk),
            sync: khr::external_semaphore_fd::Device::new(&instance.0, &vk),
            instance,
            vk,
        };
        // ash's generated dispatch tables install panic stubs for missing
        // extension functions. Preserve the import fallback on those drivers.
        for name in [
            c"vkGetMemoryFdPropertiesKHR",
            c"vkGetAndroidHardwareBufferPropertiesANDROID",
            c"vkGetSemaphoreFdKHR",
        ] {
            // SAFETY: each is a device command of an enabled extension.
            unsafe {
                device
                    .instance
                    .0
                    .get_device_proc_addr(device.vk.handle(), name.as_ptr())?
            };
        }
        let info = vk::CommandPoolCreateInfo::default()
            .queue_family_index(family)
            .flags(vk::CommandPoolCreateFlags::RESET_COMMAND_BUFFER);
        // SAFETY: the pool and submitting queue have the same family.
        device.pool = unsafe { device.vk.create_command_pool(&info, None) }.ok()?;
        Some(device)
    }

    fn memory_type(&self, bits: u32, flags: vk::MemoryPropertyFlags) -> Result<u32, ImportError> {
        (0..self.memory.memory_type_count)
            .find(|&i| {
                bits & (1 << i) != 0
                    && self.memory.memory_types[i as usize]
                        .property_flags
                        .contains(flags)
            })
            .ok_or(ImportError::Unsupported)
    }

    pub fn drain(&self) -> Result<(), vk::Result> {
        // SAFETY: the owner has permanently stopped submitting to this queue.
        unsafe { self.vk.queue_wait_idle(self.queue) }
    }
}

#[derive(Default)]
struct Storage<T> {
    handle: T,
    memory: vk::DeviceMemory,
}

/// Own partially built allocations too. A failed import frees just the
/// handles already acquired; a submission keeps the whole slot alive.
pub(super) struct Slot {
    device: Arc<Device>,
    source: Storage<vk::Buffer>,
    suffix: Storage<vk::Buffer>,
    mapping: Option<DmabufMapping>,
    image: Storage<vk::Image>,
    command: vk::CommandBuffer,
    semaphore: vk::Semaphore,
    fence: vk::Fence,
    layout: L1Layout,
    pub plan: CopyPlan,
}

impl Drop for Slot {
    fn drop(&mut self) {
        let vk = &self.device.vk;
        // SAFETY: no command is pending at last release. Vulkan accepts null
        // object handles in these destroy/free calls, including failed imports.
        unsafe {
            if self.command != vk::CommandBuffer::null() {
                vk.free_command_buffers(self.device.pool, &[self.command]);
            }
            vk.destroy_fence(self.fence, None);
            vk.destroy_semaphore(self.semaphore, None);
            vk.destroy_buffer(self.source.handle, None);
            vk.destroy_buffer(self.suffix.handle, None);
            vk.destroy_image(self.image.handle, None);
            vk.free_memory(self.source.memory, None);
            vk.free_memory(self.suffix.memory, None);
            vk.free_memory(self.image.memory, None);
        }
    }
}

pub(super) enum Submission {
    /// No queue work was accepted; the original upload path remains usable.
    Rejected(vk::Result),
    /// Submission may have modified the queue. Retire it without sampling.
    Uncertain(vk::Result),
    /// The fence always owns a lease, independent of exporting the signal.
    Submitted(Result<Option<OwnedFd>, vk::Result>),
}

pub(super) enum ImportError {
    Unsupported,
    Lost,
}

impl From<vk::Result> for ImportError {
    fn from(error: vk::Result) -> Self {
        match error {
            vk::Result::ERROR_DEVICE_LOST => Self::Lost,
            _ => Self::Unsupported,
        }
    }
}

impl Slot {
    pub fn new(
        device: &Arc<Device>,
        source: &Dmabuf,
        layout: L1Layout,
        buffer: &HardwareBuffer,
        format: vk::Format,
    ) -> Result<Self, ImportError> {
        let fd = source.handles().next().ok_or(ImportError::Unsupported)?;
        let mut stat = std::mem::MaybeUninit::uninit();
        // SAFETY: fstat initializes the struct on success and borrows the fd.
        if unsafe { libc::fstat(fd.as_raw_fd(), stat.as_mut_ptr()) } != 0 {
            return Err(ImportError::Unsupported);
        }
        let bytes = u64::try_from(unsafe { stat.assume_init() }.st_size)
            .map_err(|_| ImportError::Unsupported)?;
        let plan = CopyPlan::for_buffer(layout.width, layout.height, layout.stride, bytes, 0)
            .ok_or(ImportError::Unsupported)?;
        let mut slot = Self {
            device: device.clone(),
            source: Storage::default(),
            suffix: Storage::default(),
            mapping: None,
            image: Storage::default(),
            command: vk::CommandBuffer::null(),
            semaphore: vk::Semaphore::null(),
            fence: vk::Fence::null(),
            layout,
            plan,
        };
        slot.import_source(fd, bytes)?;
        slot.import_image(buffer, format)?;
        let commands = vk::CommandBufferAllocateInfo::default()
            .command_pool(device.pool)
            .level(vk::CommandBufferLevel::PRIMARY)
            .command_buffer_count(1);
        let mut export = vk::ExportSemaphoreCreateInfo::default().handle_types(SYNC_FD);
        let semaphore = vk::SemaphoreCreateInfo::default().push_next(&mut export);
        // SAFETY: exclusive pool access on the compositor thread. A binary
        // semaphore is required for a SYNC_FD export.
        unsafe {
            slot.command = device.vk.allocate_command_buffers(&commands)?[0];
            slot.fence = device.vk.create_fence(&Default::default(), None)?;
            slot.semaphore = device.vk.create_semaphore(&semaphore, None)?;
        }
        if slot.plan.tail_bytes == 0 {
            slot.record()?;
        } else {
            // Keep the mapping with the exact slot whose layout and fd size
            // established the suffix range. Never accept unrelated mappings.
            slot.mapping = Some(
                source
                    .map_plane(0, DmabufMappingMode::READ)
                    .map_err(|_| ImportError::Unsupported)?,
            );
        }
        Ok(slot)
    }

    fn import_source(&mut self, fd: BorrowedFd<'_>, bytes: u64) -> Result<(), ImportError> {
        let device = &self.device;
        let vk = &device.vk;
        let mut external = vk::ExternalMemoryBufferCreateInfo::default().handle_types(DMA_BUF);
        let info = vk::BufferCreateInfo::default()
            .push_next(&mut external)
            .usage(vk::BufferUsageFlags::TRANSFER_SRC)
            .size(self.plan.source_bytes);
        // SAFETY: unbound, exclusively owned buffers. The first query uses
        // just the visible span, not the fd size or invented row padding.
        let mut requirements = unsafe {
            self.source.handle = vk.create_buffer(&info, None)?;
            vk.get_buffer_memory_requirements(self.source.handle)
        };
        if requirements.size > bytes {
            let l = self.layout;
            self.plan = CopyPlan::for_buffer(l.width, l.height, l.stride, bytes, requirements.size)
                .ok_or(ImportError::Unsupported)?;
            // SAFETY: no memory or commands have referenced the first buffer.
            unsafe {
                vk.destroy_buffer(std::mem::take(&mut self.source.handle), None);
                let shortened = info.size(self.plan.source_bytes);
                self.source.handle = vk.create_buffer(&shortened, None)?;
                requirements = vk.get_buffer_memory_requirements(self.source.handle);
            }
            if requirements.size > bytes {
                return Err(ImportError::Unsupported);
            }
        }
        let mut props = vk::MemoryFdPropertiesKHR::default();
        // SAFETY: querying an external memory type borrows the actual dma-buf.
        unsafe {
            device
                .dma
                .get_memory_fd_properties(DMA_BUF, fd.as_raw_fd(), &mut props)
        }?;
        let index = device.memory_type(
            requirements.memory_type_bits & props.memory_type_bits,
            vk::MemoryPropertyFlags::HOST_VISIBLE,
        )?;
        let duplicate = fd
            .try_clone_to_owned()
            .map_err(|_| ImportError::Unsupported)?;
        let mut import = vk::ImportMemoryFdInfoKHR::default()
            .handle_type(DMA_BUF)
            .fd(duplicate.as_raw_fd());
        let alloc = vk::MemoryAllocateInfo::default()
            .push_next(&mut import)
            .allocation_size(bytes)
            .memory_type_index(index);
        // SAFETY: memory requirements fit the real allocation. Only successful
        // vkAllocateMemory consumes the duplicate, never the Wayland fd.
        self.source.memory = unsafe { vk.allocate_memory(&alloc, None) }?;
        let _ = duplicate.into_raw_fd();
        unsafe { vk.bind_buffer_memory(self.source.handle, self.source.memory, 0) }?;
        if self.plan.tail_bytes != 0 {
            let info = vk::BufferCreateInfo::default()
                .size(u64::from(self.plan.tail_bytes))
                .usage(vk::BufferUsageFlags::TRANSFER_SRC | vk::BufferUsageFlags::TRANSFER_DST);
            // SAFETY: this staging buffer is local to this slot, never shared.
            unsafe {
                self.suffix.handle = vk.create_buffer(&info, None)?;
                let req = vk.get_buffer_memory_requirements(self.suffix.handle);
                let index = device
                    .memory_type(req.memory_type_bits, vk::MemoryPropertyFlags::DEVICE_LOCAL)?;
                let alloc = vk::MemoryAllocateInfo::default()
                    .allocation_size(req.size)
                    .memory_type_index(index);
                self.suffix.memory = vk.allocate_memory(&alloc, None)?;
                vk.bind_buffer_memory(self.suffix.handle, self.suffix.memory, 0)?;
            }
        }
        Ok(())
    }

    fn import_image(
        &mut self,
        buffer: &HardwareBuffer,
        format: vk::Format,
    ) -> Result<(), ImportError> {
        let device = &self.device;
        let mut fmt = vk::AndroidHardwareBufferFormatPropertiesANDROID::default();
        let mut props = vk::AndroidHardwareBufferPropertiesANDROID::default().push_next(&mut fmt);
        // SAFETY: vk::AHardwareBuffer names the same opaque NDK object.
        unsafe {
            device
                .hardware
                .get_android_hardware_buffer_properties(buffer.as_ptr().cast(), &mut props)
        }?;
        let size = props.allocation_size;
        let bits = props.memory_type_bits;
        if fmt.format != format
            || !fmt
                .format_features
                .contains(vk::FormatFeatureFlags::TRANSFER_DST)
        {
            return Err(ImportError::Unsupported);
        }
        let mut external =
            vk::ExternalMemoryImageCreateInfo::default().handle_types(HARDWARE_BUFFER);
        let info = vk::ImageCreateInfo::default()
            .push_next(&mut external)
            .image_type(vk::ImageType::TYPE_2D)
            .format(format)
            .extent(vk::Extent3D {
                width: self.layout.width,
                height: self.layout.height,
                depth: 1,
            })
            .mip_levels(1)
            .array_layers(1)
            .samples(vk::SampleCountFlags::TYPE_1)
            .tiling(vk::ImageTiling::OPTIMAL)
            .usage(
                vk::ImageUsageFlags::TRANSFER_DST
                    | vk::ImageUsageFlags::SAMPLED
                    | vk::ImageUsageFlags::COLOR_ATTACHMENT,
            );
        // SAFETY: Android storage matches the confirmed format and image extent.
        self.image.handle = unsafe { device.vk.create_image(&info, None) }?;
        let mut import =
            vk::ImportAndroidHardwareBufferInfoANDROID::default().buffer(buffer.as_ptr().cast());
        let mut dedicated = vk::MemoryDedicatedAllocateInfo::default().image(self.image.handle);
        let alloc = vk::MemoryAllocateInfo::default()
            .push_next(&mut import)
            .push_next(&mut dedicated)
            .allocation_size(size)
            .memory_type_index(device.memory_type(bits, vk::MemoryPropertyFlags::DEVICE_LOCAL)?);
        // SAFETY: dedicated allocation uses the Android memory properties,
        // not a pre-bind image query. Vulkan acquires its own AHB reference.
        unsafe {
            self.image.memory = device.vk.allocate_memory(&alloc, None)?;
            device
                .vk
                .bind_image_memory(self.image.handle, self.image.memory, 0)?;
        }
        Ok(())
    }

    pub fn record(&mut self) -> Result<(), vk::Result> {
        let vk = &self.device.vk;
        let cmd = self.command;
        let family = self.device.family;
        let flags = if self.mapping.is_some() {
            vk::CommandBufferUsageFlags::ONE_TIME_SUBMIT
        } else {
            vk::CommandBufferUsageFlags::empty()
        };
        let begin = vk::CommandBufferBeginInfo::default().flags(flags);
        let color = vk::ImageAspectFlags::COLOR;
        let dst = vk::ImageLayout::TRANSFER_DST_OPTIMAL;
        let image = vk::ImageMemoryBarrier::default()
            .old_layout(vk::ImageLayout::UNDEFINED)
            .new_layout(dst)
            .src_queue_family_index(vk::QUEUE_FAMILY_FOREIGN_EXT)
            .dst_queue_family_index(family)
            .dst_access_mask(vk::AccessFlags::TRANSFER_WRITE)
            .image(self.image.handle)
            .subresource_range(
                vk::ImageSubresourceRange::default()
                    .aspect_mask(color)
                    .level_count(1)
                    .layer_count(1),
            );
        let source = vk::BufferMemoryBarrier::default()
            .src_queue_family_index(vk::QUEUE_FAMILY_FOREIGN_EXT)
            .dst_queue_family_index(family)
            .dst_access_mask(vk::AccessFlags::TRANSFER_READ)
            .buffer(self.source.handle)
            .size(vk::WHOLE_SIZE);
        let mut region = vk::BufferImageCopy::default()
            .buffer_row_length(self.layout.stride / 4)
            .image_subresource(
                vk::ImageSubresourceLayers::default()
                    .aspect_mask(color)
                    .layer_count(1),
            )
            .image_extent(vk::Extent3D {
                width: self.layout.width,
                height: self.plan.rows,
                depth: 1,
            });
        // SAFETY: exclusive slot use proves the command is not pending. Both
        // external objects are acquired and released on the same queue family.
        unsafe {
            vk.begin_command_buffer(cmd, &begin)?;
            vk.cmd_pipeline_barrier(
                cmd,
                vk::PipelineStageFlags::TOP_OF_PIPE,
                TRANSFER,
                vk::DependencyFlags::empty(),
                &[],
                &[source],
                &[image],
            );
            vk.cmd_copy_buffer_to_image(cmd, self.source.handle, self.image.handle, dst, &[region]);
        }
        if let Some(mapping) = &self.mapping {
            let barrier = vk::BufferMemoryBarrier::default()
                .src_access_mask(vk::AccessFlags::TRANSFER_WRITE)
                .dst_access_mask(vk::AccessFlags::TRANSFER_READ)
                .src_queue_family_index(vk::QUEUE_FAMILY_IGNORED)
                .dst_queue_family_index(vk::QUEUE_FAMILY_IGNORED)
                .buffer(self.suffix.handle)
                .size(vk::WHOLE_SIZE);
            region.image_offset.y = self.plan.rows as i32;
            region.image_extent.height = self.layout.height - self.plan.rows;
            // SAFETY: the plan covers only complete pixels inside the mapped
            // dma-buf. vkCmdUpdateBuffer snapshots them during the READ sync
            // interval. Don't materialize Rust references into guest memory.
            unsafe {
                (vk.fp_v1_0().cmd_update_buffer)(
                    cmd,
                    self.suffix.handle,
                    0,
                    u64::from(self.plan.tail_bytes),
                    mapping.ptr().byte_add(self.plan.tail_offset as usize),
                );
                vk.cmd_pipeline_barrier(
                    cmd,
                    TRANSFER,
                    TRANSFER,
                    vk::DependencyFlags::empty(),
                    &[],
                    &[barrier],
                    &[],
                );
                vk.cmd_copy_buffer_to_image(
                    cmd,
                    self.suffix.handle,
                    self.image.handle,
                    dst,
                    &[region],
                );
            }
        }
        let image = image
            .old_layout(dst)
            .new_layout(vk::ImageLayout::GENERAL)
            .src_queue_family_index(family)
            .dst_queue_family_index(vk::QUEUE_FAMILY_FOREIGN_EXT)
            .src_access_mask(vk::AccessFlags::TRANSFER_WRITE)
            .dst_access_mask(vk::AccessFlags::empty());
        let source = source
            .src_queue_family_index(family)
            .dst_queue_family_index(vk::QUEUE_FAMILY_FOREIGN_EXT)
            .src_access_mask(vk::AccessFlags::TRANSFER_READ)
            .dst_access_mask(vk::AccessFlags::empty());
        // SAFETY: these release barriers cover the full copy, including the suffix.
        unsafe {
            vk.cmd_pipeline_barrier(
                cmd,
                TRANSFER,
                vk::PipelineStageFlags::BOTTOM_OF_PIPE,
                vk::DependencyFlags::empty(),
                &[],
                &[source],
                &[image],
            );
            vk.end_command_buffer(cmd)
        }
    }

    pub fn submit(&mut self) -> Submission {
        let device = &self.device;
        let submit = vk::SubmitInfo::default()
            .command_buffers(slice::from_ref(&self.command))
            .signal_semaphores(slice::from_ref(&self.semaphore));
        // SAFETY: exclusive slot access; the previous fence completed and
        // the previous binary signal was transferred before reuse.
        if let Err(error) = unsafe { device.vk.reset_fences(&[self.fence]) } {
            return Submission::Rejected(error);
        }
        if let Err(error) = unsafe { device.vk.queue_submit(device.queue, &[submit], self.fence) } {
            // vkQueueSubmit guarantees no effect on the submitted resources
            // for OOM. Device loss is NOT a guarantee of non-submission.
            return match error {
                vk::Result::ERROR_OUT_OF_HOST_MEMORY | vk::Result::ERROR_OUT_OF_DEVICE_MEMORY => {
                    Submission::Rejected(error)
                }
                _ => Submission::Uncertain(error),
            };
        }
        let info = vk::SemaphoreGetFdInfoKHR::default()
            .semaphore(self.semaphore)
            .handle_type(SYNC_FD);
        // SAFETY: the pending binary signal is exportable. A successful
        // SYNC_FD export gives us a fresh fd, or -1 for an already-set fence.
        let exported = unsafe { device.sync.get_semaphore_fd(&info) }
            .map(|fd| (fd != -1).then(|| unsafe { OwnedFd::from_raw_fd(fd) }));
        Submission::Submitted(exported)
    }

    pub fn complete(&self) -> Result<bool, vk::Result> {
        // SAFETY: the pending lease prevents reset and destruction.
        unsafe { self.device.vk.get_fence_status(self.fence) }
    }

    pub fn released(&self) -> bool {
        // SAFETY: retirement owns the fence and will never reset or reuse it.
        // The zero timeout only polls; device loss ends resource use but
        // does not mean this copy produced usable pixels.
        matches!(
            unsafe { self.device.vk.wait_for_fences(&[self.fence], true, 0) },
            Ok(()) | Err(vk::Result::ERROR_DEVICE_LOST)
        )
    }

    pub fn drain_queue(&self) -> Result<(), vk::Result> {
        self.device.drain()
    }
}
