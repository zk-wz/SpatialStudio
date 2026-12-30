//! A retired renderer target has no authority over a Wayland client, its
//! sibling windows, or a newer Android Surface using the same window ID.

use std::collections::HashMap;
use std::hash::Hash;
use std::time::{Duration, Instant};

/// Only the matching generation can retire an active endpoint. Host close
/// completion can take it first; its later SurfaceGone must then do nothing.
pub(crate) fn take_surface<K: Eq + Hash, H: PartialEq>(
    active: &mut HashMap<K, H>,
    id: &K,
    handle: H,
) -> bool {
    if active.get(id) != Some(&handle) {
        return false;
    }
    active.remove(id);
    true
}

#[derive(Debug)]
pub(crate) struct Retirement {
    detached: Instant,
    reported: bool,
}

impl Retirement {
    pub(crate) fn new(detached: Instant) -> Self {
        Self {
            detached,
            reported: false,
        }
    }

    /// Called by HashMap::retain. Only the renderer can certify retirement.
    /// An overdue fence stays owned and polled, without repeated warnings.
    pub(crate) fn pending(
        &mut self,
        now: Instant,
        timeout: Duration,
        drained: bool,
        report: impl FnOnce(Duration),
    ) -> bool {
        if drained {
            return false;
        }
        let elapsed = now.duration_since(self.detached);
        if !self.reported && elapsed >= timeout {
            self.reported = true;
            report(elapsed);
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_late_surface_gone_cannot_retire_a_remount_or_a_sibling() {
        let mut active = HashMap::from([("editor", 7), ("dialog", 8)]);
        assert!(!take_surface(&mut active, &"rejected", 1));
        assert!(take_surface(&mut active, &"editor", 7));
        assert!(!take_surface(&mut active, &"editor", 7));
        active.insert("editor", 9);
        assert!(!take_surface(&mut active, &"editor", 7));
        assert_eq!(active, HashMap::from([("editor", 9), ("dialog", 8)]));
    }

    #[test]
    fn only_the_real_fence_retires_work_even_after_multiple_timeouts() {
        let timeout = Duration::from_secs(5);
        let guest_closed = Instant::now();
        let detached = guest_closed + timeout * 3;
        let mut drain = Retirement::new(detached);
        let mut reports = Vec::new();
        for elapsed in [Duration::ZERO, timeout, timeout * 5] {
            assert!(drain.pending(detached + elapsed, timeout, false, |age| reports.push(age)));
        }
        assert_eq!(reports, [timeout]);
        assert!(!drain.pending(detached + timeout * 6, timeout, true, |_| panic!()));
    }

    #[test]
    fn completed_fence_wins_on_the_deadline() {
        let now = Instant::now();
        assert!(!Retirement::new(now).pending(now, Duration::ZERO, true, |_| panic!()));
    }
}
