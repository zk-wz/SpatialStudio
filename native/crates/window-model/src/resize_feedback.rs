//! Distinguish a committed resize response from an autonomous geometry change.

/// A time-based resize debounce cannot identify delayed configure responses.
/// Track the last resize serial until a buffer commit actually applies it.
#[derive(Debug, Default)]
pub struct ResizeFeedback {
    latest: Option<u32>,
}

impl ResizeFeedback {
    pub fn configured(&mut self, serial: u32) {
        self.latest = Some(serial);
    }

    /// Old committed configurations cannot change a newer host resize target.
    /// A current response may choose another valid size; the ordinary geometry
    /// policy still accepts that, preserving autonomous client resize.
    pub fn is_stale_response(&self, committed: Option<u32>) -> bool {
        let Some(latest) = self.latest else {
            return false;
        };
        let Some(committed) = committed else {
            return true;
        };
        // Wayland serials wrap; comparisons assume less than half a serial
        // space of outstanding events, as does Smithay's Serial ordering.
        committed.wrapping_sub(latest) >= (1 << 31)
    }
}

#[cfg(test)]
mod tests {
    use super::ResizeFeedback;

    #[test]
    fn delayed_reply_is_not_an_autonomous_resize() {
        let mut state = ResizeFeedback::default();
        assert!(!state.is_stale_response(Some(1)));
        state.configured(10);
        // No wall-clock deadline: an old reply remains a reply after a delay.
        assert!(state.is_stale_response(Some(9)));
        assert!(state.is_stale_response(Some(9)));
        assert!(!state.is_stale_response(Some(10)));
        assert!(!state.is_stale_response(Some(10)));
    }

    #[test]
    fn resize_end_supersedes_intermediate_reply() {
        let mut state = ResizeFeedback::default();
        state.configured(10);
        assert!(!state.is_stale_response(Some(10)));
        state.configured(11);
        assert!(state.is_stale_response(Some(10)));
        assert!(state.is_stale_response(Some(10)));
        assert!(!state.is_stale_response(Some(11)));
        assert!(!state.is_stale_response(Some(11)));
    }

    #[test]
    fn a_later_non_resize_configure_can_complete_the_resize() {
        let mut state = ResizeFeedback::default();
        state.configured(10);
        assert!(!state.is_stale_response(Some(15)));
        assert!(!state.is_stale_response(Some(15)));
        assert!(!state.is_stale_response(Some(16)));
    }

    #[test]
    fn acknowledged_resize_still_allows_a_genuine_client_geometry_change() {
        let mut state = ResizeFeedback::default();
        state.configured(20);
        assert_eq!(
            super::super::client_geometry_resize(
                Some((671, 709)),
                (512, 912),
                Some((671, 709)),
                state.is_stale_response(Some(19)),
            ),
            None
        );
        assert_eq!(
            super::super::client_geometry_resize(
                Some((512, 912)),
                (671, 709),
                Some((671, 709)),
                state.is_stale_response(Some(20)),
            ),
            None
        );
        assert_eq!(
            super::super::client_geometry_resize(
                Some((671, 709)),
                (800, 600),
                Some((671, 709)),
                state.is_stale_response(Some(20)),
            ),
            Some(((671, 709), (800, 600)))
        );
    }

    #[test]
    fn serial_wrap_and_missing_ack_keep_response_suppression() {
        let mut state = ResizeFeedback::default();
        state.configured(1);
        assert!(state.is_stale_response(None));
        assert!(state.is_stale_response(Some(u32::MAX)));
        assert!(!state.is_stale_response(Some(1)));
        assert!(!state.is_stale_response(Some(1)));
    }
}
