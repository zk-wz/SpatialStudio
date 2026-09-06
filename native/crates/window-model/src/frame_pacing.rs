//! Frame permission is paced between compositor ticks, not from each new
//! commit. Otherwise client rendering + upload is added to every interval.
use std::time::{Duration, Instant};

pub fn callback_due(last_tick: Option<Instant>, tick: Instant, pace: Duration) -> bool {
    last_tick.is_none_or(|last| tick.saturating_duration_since(last) >= pace)
}

/// Preserve the timer phase without replaying missed ticks after a stall.
pub fn next_pacing_tick(scheduled: Instant, now: Instant, period: Duration) -> Instant {
    assert!(!period.is_zero());
    let elapsed = now.saturating_duration_since(scheduled);
    let remainder = Duration::from_nanos((elapsed.as_nanos() % period.as_nanos()) as u64);
    now + (period - remainder)
}

#[cfg(test)]
mod tests {
    use super::*;
    const PACE: Duration = Duration::from_millis(16);

    #[test]
    fn rendering_time_does_not_add_an_extra_interval() {
        let start = Instant::now();
        // Client commits at +9ms; it is eligible at +16, not +25/+32.
        assert!(callback_due(Some(start), start + PACE, PACE));
        assert!(!callback_due(
            Some(start),
            start + Duration::from_millis(9),
            PACE
        ));
        assert!(callback_due(None, start, PACE));
    }

    #[test]
    fn slower_visibility_tier_and_repeated_tick_are_throttled() {
        let start = Instant::now();
        assert!(!callback_due(Some(start), start, PACE));
        assert!(!callback_due(Some(start), start + PACE, PACE * 2));
        assert!(callback_due(Some(start), start + PACE * 2, PACE * 2));
    }

    #[test]
    fn late_commit_can_consume_unused_tick_but_not_consume_it_twice() {
        let start = Instant::now();
        let tick = start + PACE;
        // Timer saw no pending callback at +16. A commit at +17 can use
        // that same permission instead of needlessly waiting until +32.
        assert!(callback_due(Some(start), tick, PACE));
        // Timer and subsequent commits share the same consumed tick.
        assert!(!callback_due(Some(tick), tick, PACE));
        assert!(callback_due(Some(tick), tick + PACE, PACE));
    }

    #[test]
    fn late_commit_does_not_bypass_slower_visibility_pace() {
        let start = Instant::now();
        assert!(!callback_due(Some(start), start + PACE, PACE * 2));
        assert!(callback_due(Some(start), start + PACE * 2, PACE * 2));
    }

    #[test]
    fn maintenance_time_does_not_shift_timer_phase() {
        let start = Instant::now();
        assert_eq!(
            next_pacing_tick(start, start + Duration::from_millis(3), PACE),
            start + PACE
        );
    }

    #[test]
    fn stall_skips_ticks_without_a_catchup_burst() {
        let start = Instant::now();
        assert_eq!(
            next_pacing_tick(start, start + Duration::from_millis(51), PACE),
            start + PACE * 4
        );
        assert_eq!(
            next_pacing_tick(start, start + PACE, PACE),
            start + PACE * 2
        );
    }
}
