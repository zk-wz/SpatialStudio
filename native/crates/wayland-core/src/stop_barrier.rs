//! Token ownership and recoverable display-source pause, independent of Android/calloop.
use std::time::{Duration, Instant};

const RETRY_INTERVAL: Duration = Duration::from_millis(250);

/// The owner moves out while the compositor thread is joined. During that
/// interval lookups are non-blocking but another start cannot claim the slot.
pub enum CompositorSlot<T> {
    Vacant,
    Starting,
    Running(T),
    Stopping,
}

impl<T> CompositorSlot<T> {
    pub fn as_ref(&self) -> Option<&T> {
        match self {
            Self::Running(owner) => Some(owner),
            _ => None,
        }
    }

    pub fn changing(&self) -> bool {
        matches!(self, Self::Starting | Self::Stopping)
    }

    pub fn reserve_start(&mut self) -> bool {
        if !matches!(self, Self::Vacant) {
            return false;
        }
        *self = Self::Starting;
        true
    }

    pub fn take_for_stop(&mut self) -> Option<T> {
        match std::mem::replace(self, Self::Stopping) {
            Self::Running(owner) => Some(owner),
            other => {
                *self = other;
                None
            }
        }
    }
}

#[derive(Default)]
pub(crate) struct StopBarrier {
    token: Option<u64>,
    retry_after: Option<Instant>,
}

impl StopBarrier {
    pub(crate) fn blocked(&self) -> bool {
        self.token.is_some()
    }

    /// Control reply: 0 acquired, 1 live roles, -1 busy or disable failed.
    pub(crate) fn begin(
        &mut self,
        token: u64,
        has_roles: bool,
        disable: impl FnOnce() -> bool,
    ) -> i32 {
        if self.blocked() || token == 0 {
            return -1;
        }
        if has_roles {
            return 1;
        }
        if !disable() {
            return -1;
        }
        self.token = Some(token);
        0
    }

    pub(crate) fn cancel(
        &mut self,
        token: u64,
        now: Instant,
        enable: impl FnOnce() -> bool,
    ) -> bool {
        if self.token != Some(token) {
            return !self.blocked();
        }
        self.retry_after = Some(now);
        self.retry_cancel(now, enable)
    }

    /// Only an explicitly cancelled/abandoned permit may retry. Never expire a live permit.
    pub(crate) fn retry_cancel(&mut self, now: Instant, enable: impl FnOnce() -> bool) -> bool {
        if !self.blocked() || !self.retry_after.is_some_and(|at| now >= at) {
            return false;
        }
        if enable() {
            self.token = None;
            self.retry_after = None;
            true
        } else {
            self.retry_after = Some(now + RETRY_INTERVAL);
            false
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn joining_owner_is_unavailable_to_downcalls_but_not_a_vacant_slot() {
        let mut slot = CompositorSlot::Vacant;
        assert!(slot.reserve_start());
        assert!(!slot.reserve_start());
        assert!(slot.changing());
        slot = CompositorSlot::Running(17);
        assert_eq!(slot.as_ref(), Some(&17));
        assert_eq!(slot.take_for_stop(), Some(17));
        assert!(slot.changing());
        assert_eq!(slot.as_ref(), None);
        assert_eq!(slot.take_for_stop(), None);
        assert!(!slot.reserve_start());
        slot = CompositorSlot::Vacant;
        assert!(slot.reserve_start());
    }

    #[test]
    fn live_roles_and_disable_failure_never_grant() {
        let mut b = StopBarrier::default();
        assert_eq!(b.begin(1, true, || panic!("must not disable")), 1);
        assert!(!b.blocked());
        assert_eq!(b.begin(2, false, || false), -1);
        assert!(!b.blocked());
        assert_eq!(b.begin(0, false, || panic!("invalid token")), -1);
    }
    #[test]
    fn active_permit_never_times_out_or_gets_replaced() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        assert_eq!(b.begin(1, false, || true), 0);
        assert_eq!(b.begin(2, false, || panic!("already paused")), -1);
        assert!(!b.retry_cancel(now + Duration::from_secs(3600), || panic!("not cancelled")));
        assert!(b.blocked());
    }
    #[test]
    fn transient_restore_failure_retains_old_owner_until_recovery() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        assert_eq!(b.begin(1, false, || true), 0);
        assert!(!b.cancel(1, now, || false));
        assert!(b.blocked());
        assert_eq!(b.begin(2, false, || panic!("old pause pending")), -1);
        assert!(b.retry_cancel(now + RETRY_INTERVAL, || true));
        assert!(!b.blocked());
        assert_eq!(b.begin(2, false, || true), 0);
    }
    #[test]
    fn repeated_failure_is_rate_limited_without_claiming_restored() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        b.begin(1, false, || true);
        assert!(!b.cancel(1, now, || false));
        for step in 1..=8 {
            let due = now + RETRY_INTERVAL * step;
            assert!(!b.retry_cancel(due - Duration::from_nanos(1), || panic!("early retry")));
            assert!(!b.retry_cancel(due, || false));
            assert!(b.blocked());
        }
        assert!(b.retry_cancel(now + RETRY_INTERVAL * 9, || true));
    }
    #[test]
    fn stale_cancellation_neither_unblocks_nor_schedules_retry() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        b.begin(1, false, || true);
        assert!(b.cancel(1, now, || true));
        b.begin(2, false, || true);
        assert!(!b.cancel(1, now, || panic!("stale enable")));
        assert!(!b.retry_cancel(now + RETRY_INTERVAL, || panic!("stale retry")));
        assert!(b.blocked());
    }
    #[test]
    fn stale_request_does_not_cancel_existing_recovery() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        b.begin(9, false, || true);
        b.cancel(9, now, || false);
        assert!(!b.cancel(8, now, || panic!("stale")));
        assert!(b.retry_cancel(now + RETRY_INTERVAL, || true));
    }
    #[test]
    fn abandoned_reply_uses_same_recovery_as_explicit_cancel() {
        let mut b = StopBarrier::default();
        let now = Instant::now();
        b.begin(1, false, || true);
        // Receiver dropped: cancellation may fail first, then the queued timeout cleanup retries.
        assert!(!b.cancel(1, now, || false));
        assert!(b.cancel(1, now, || true));
        assert!(b.cancel(1, now, || panic!("already restored")));
        assert!(!b.retry_cancel(now + RETRY_INTERVAL, || panic!("must not enable twice")));
    }
}
