//! Ownership decisions independent of the EGL and Vulkan handles.
use std::sync::Arc;

/// One attachment, not the lifetime of the logical window. A later fence in
/// the same GLES stream covers earlier draws, including an unfinished blit.
#[derive(Debug, Default)]
pub(crate) struct FrameUse<F> {
    pub last_sync: Option<F>,
    unfenced: bool,
    pub copies: Arc<()>,
}

impl<F> FrameUse<F> {
    pub fn finish<E>(&mut self, result: Result<F, E>) -> Result<(), E> {
        match result {
            Ok(sync) => {
                self.unfenced = false;
                self.last_sync = Some(sync);
                Ok(())
            }
            Err(error) => {
                // The previous fence cannot account for the commands that
                // may have been issued before this finish failed.
                self.unfenced = true;
                Err(error)
            }
        }
    }

    pub fn needs_fence(&self) -> bool {
        self.unfenced
    }

    pub fn drained(&self, reached: impl FnOnce(&F) -> bool) -> bool {
        !self.unfenced
            && Arc::strong_count(&self.copies) == 1
            && self.last_sync.as_ref().is_none_or(reached)
    }
}

/// An ordered GLES read is not proof that Vulkan has released the source.
/// Only a signalled fence removes its lease. A query error leaves it owned
/// and disables sampling until the device can be retired independently.
#[cfg(any(target_os = "android", test))]
#[derive(Debug)]
pub(crate) struct Pending<T> {
    pub lease: T,
    pub order: Order,
}

#[cfg(any(target_os = "android", test))]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum Order {
    Gles,
    FenceOnly,
    Failed,
}

#[cfg(any(target_os = "android", test))]
impl Order {
    /// SYNC_FD exports an already signalled fence as -1 (None). Every
    /// actual descriptor is transferred to the wait, even if that fails.
    pub fn exported<F>(fd: Option<F>, wait: impl FnOnce(F) -> bool) -> Self {
        if fd.is_none_or(wait) {
            Self::Gles
        } else {
            Self::FenceOnly
        }
    }
}

#[cfg(any(target_os = "android", test))]
impl<T> Pending<T> {
    pub fn poll<E>(&mut self, status: Result<bool, E>) -> Result<bool, E> {
        status.inspect_err(|_| self.order = Order::Failed)
    }

    pub fn can_sample(&self) -> bool {
        self.order == Order::Gles
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deferred_draw_preserves_last_fence_and_failed_finish_requires_a_new_one() {
        let mut frame = FrameUse::default();
        frame.finish(Ok::<_, ()>(9)).unwrap();
        // A deferred import does not issue commands or remove the previous fence.
        assert!(!frame.drained(|fence| *fence <= 8));
        assert!(frame.finish(Err("finish failed")).is_err());
        assert!(!frame.drained(|fence| *fence <= 9));
        assert!(frame.needs_fence());
        frame.finish(Ok::<_, ()>(10)).unwrap();
        assert!(!frame.drained(|fence| *fence <= 9));
        assert!(frame.drained(|fence| *fence <= 10));
    }

    #[test]
    fn a_later_attachment_does_not_retire_an_earlier_copy() {
        let old = FrameUse::<bool>::default();
        let copy = old.copies.clone();
        let mut new = FrameUse::default();
        new.finish(Ok::<_, ()>(true)).unwrap();
        let mut closing = vec![old, new];
        closing.retain(|frame| !frame.drained(|done| *done));
        assert_eq!(closing.len(), 1);
        assert!(Arc::ptr_eq(&closing[0].copies, &copy));
        drop(copy);
        assert!(closing[0].drained(|done| *done));
    }

    #[test]
    fn query_failure_revokes_order_but_keeps_the_exact_source_lease() {
        let source = Arc::new(7);
        let mut jobs = vec![Pending {
            lease: source.clone(),
            order: Order::Gles,
        }];
        assert!(jobs[0].can_sample());
        for status in [Ok(false), Err("device lost")] {
            jobs.retain_mut(|job| !matches!(job.poll(status), Ok(true)));
            assert_eq!(Arc::strong_count(&source), 2);
        }
        assert!(!jobs[0].can_sample());
        assert!(Arc::ptr_eq(&source, &jobs[0].lease));
        jobs.retain_mut(|job| !matches!(job.poll(Ok::<_, ()>(true)), Ok(true)));
        assert_eq!(Arc::strong_count(&source), 1);
    }

    #[test]
    fn exported_fence_requires_a_successful_wait_unless_already_set() {
        assert_eq!(Order::exported(None::<()>, |_| unreachable!()), Order::Gles);
        assert_eq!(Order::exported(Some(18), |fd| fd == 18), Order::Gles);
        let fd = Arc::new(19);
        let order = Order::exported(Some(fd.clone()), |_| false);
        assert_eq!(order, Order::FenceOnly);
        assert_eq!(Arc::strong_count(&fd), 1);
    }

    #[test]
    fn export_or_egl_wait_failure_does_not_authorize_a_read() {
        let mut copy = Pending {
            lease: 17,
            order: Order::FenceOnly,
        };
        assert!(!copy.poll(Ok::<_, ()>(false)).unwrap());
        assert!(!copy.can_sample());
        assert!(copy.poll(Ok::<_, ()>(true)).unwrap());
    }
}
