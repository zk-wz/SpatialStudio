//! Byte ranges for copying a previously validated LINEAR four-byte format.
//! Row padding affects addressing, never the image extent.

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CopyPlan {
    pub rows: u32,
    pub source_bytes: u64,
    pub tail_offset: u64,
    pub tail_bytes: u32,
}

impl CopyPlan {
    /// The driver may round a buffer's size up beyond the end of the dma-buf.
    /// Remove just enough whole rows to fit, then query the shorter buffer's
    /// requirements again. vkCmdUpdateBuffer accepts at most 64 KiB.
    pub fn for_buffer(
        width: u32,
        height: u32,
        stride: u32,
        fd_bytes: u64,
        required_bytes: u64,
    ) -> Option<Self> {
        let stride = u64::from(stride);
        let bytes = stride * u64::from(height);
        if fd_bytes < bytes {
            return None;
        }
        let staged = required_bytes.saturating_sub(fd_bytes).div_ceil(stride);
        if staged >= u64::from(height) || staged * stride > 65_536 {
            return None;
        }
        let rows = height - staged as u32;
        let padding = stride - u64::from(width) * 4;
        let tail_offset = u64::from(rows) * stride;
        Some(Self {
            rows,
            source_bytes: tail_offset - padding,
            tail_offset,
            tail_bytes: (staged * stride).saturating_sub(padding) as u32,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::CopyPlan;

    #[test]
    fn spare_allocation_space_avoids_staging_without_copying_padding() {
        let plan = CopyPlan::for_buffer(1919, 1080, 7680, 8_298_496, 8_298_496).unwrap();
        assert_eq!(plan.source_bytes, 8_294_396);
        assert_eq!((plan.rows, plan.tail_bytes), (1080, 0));
    }

    #[test]
    fn suffix_starts_on_a_row_and_stops_at_the_last_pixel() {
        let bytes = 7680 * 1080;
        let plan = CopyPlan::for_buffer(1919, 1080, 7680, bytes, bytes + 7681).unwrap();
        assert_eq!(plan.rows, 1078);
        assert_eq!(plan.source_bytes, 1078 * 7680 - 4);
        assert_eq!(plan.tail_offset, 1078 * 7680);
        assert_eq!(plan.tail_bytes, 15356);
        assert_eq!(plan.tail_offset + u64::from(plan.tail_bytes), bytes - 4);
    }

    #[test]
    fn staging_cannot_extend_the_fd_or_replace_the_entire_gpu_copy() {
        assert!(CopyPlan::for_buffer(15, 8, 64, 511, 508).is_none());
        assert!(CopyPlan::for_buffer(15, 8, 64, 512, 961).is_none());
        let bytes = 8192 * 16;
        let plan = CopyPlan::for_buffer(2048, 16, 8192, bytes, bytes + 65536).unwrap();
        assert_eq!(plan.tail_bytes, 65536);
        assert!(CopyPlan::for_buffer(2048, 16, 8192, bytes, bytes + 65537).is_none());
    }
}
