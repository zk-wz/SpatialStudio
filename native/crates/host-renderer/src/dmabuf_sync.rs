//! Minimal Linux dma-buf sync UAPI shared by the L2 and L1 acquire paths.

/// DMA_BUF_SYNC_RW: wait for both readers and writers when exporting the
/// implicit fence. The kernel rejects a zero flag value.
pub(crate) const DMA_BUF_SYNC_RW: u32 = 3;

/// `DMA_BUF_IOCTL_EXPORT_SYNC_FILE = _IOWR('b', 2, struct ...)`.
///
/// The UAPI struct is exactly 8 bytes (`u32` + `i32`). Encoding 24 bytes in
/// the ioctl number makes it a different command and returns ENOTTY/EINVAL.
pub(crate) const DMA_BUF_IOCTL_EXPORT_SYNC_FILE: libc::c_ulong = 0xC008_6202;

#[repr(C)]
#[derive(Debug, Clone, Copy)]
pub(crate) struct DmaBufExportSyncFile {
    pub(crate) flags: u32,
    pub(crate) fd: i32,
}

impl DmaBufExportSyncFile {
    pub(crate) fn read_write() -> Self {
        Self {
            flags: DMA_BUF_SYNC_RW,
            fd: -1,
        }
    }
}

const _: [(); 8] = [(); std::mem::size_of::<DmaBufExportSyncFile>()];
