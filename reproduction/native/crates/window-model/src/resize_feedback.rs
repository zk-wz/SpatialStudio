//! Distinguish a committed resize response from an autonomous geometry change.

/// A time-based resize debounce cannot identify delayed configure responses.
/// The reply must be applied by a surface commit, not just an ack.
/// A static client can keep its buffer when applying a configure.
#[derive(Debug, Default)]
pub struct ResizeFeedback {
    latest: Option<u32>,
    awaiting_reply: bool,
}

impl ResizeFeedback {
    pub fn configured(&mut self, serial: u32) {
        self.latest = Some(serial);
        self.awaiting_reply = true;
    }

    pub fn awaiting_reply(&self) -> bool {
        self.awaiting_reply
    }

    fn is_stale_response(&self, committed: Option<u32>) -> bool {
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

    /// The first applied reply belongs to the host resize, even if the client rounds its geometry.
    /// Record that real geometry, but do not turn it into another host resize. Later commits can
    /// still request an autonomous size using the same acknowledged configure serial.
    pub fn committed_response(&mut self, committed: Option<u32>) -> bool {
        let was_pending = self.awaiting_reply;
        self.awaiting_reply = self.is_stale_response(committed);
        was_pending || self.awaiting_reply
    }
}

#[cfg(test)]
mod tests {
    use super::ResizeFeedback;

    #[test]
    fn delayed_reply_is_not_an_autonomous_resize() {
        let mut state = ResizeFeedback::default();
        assert!(!state.committed_response(Some(1)));
        state.configured(10);
        assert!(state.awaiting_reply());
        assert!(state.committed_response(Some(9)));
        assert!(state.awaiting_reply());
        assert!(state.committed_response(Some(10)));
        assert!(!state.awaiting_reply());
        // Subsequent frame-only commits must not trigger another resize draw.
        assert!(!state.committed_response(Some(10)));
    }

    #[test]
    fn resize_end_supersedes_intermediate_reply() {
        let mut state = ResizeFeedback::default();
        state.configured(10);
        state.configured(11);
        assert!(state.committed_response(Some(10)));
        assert!(state.awaiting_reply());
        assert!(state.committed_response(Some(11)));
        assert!(!state.awaiting_reply());
        assert!(!state.committed_response(Some(11)));
    }

    #[test]
    fn a_later_non_resize_configure_can_complete_the_resize() {
        let mut state = ResizeFeedback::default();
        state.configured(10);
        assert!(state.committed_response(Some(15)));
        assert!(!state.awaiting_reply());
        assert!(!state.committed_response(Some(16)));
    }

    #[test]
    fn rounded_configure_response_does_not_resize_the_host_but_later_client_changes_do() {
        let mut state = ResizeFeedback::default();
        state.configured(11);
        // A stale root commit cannot consume the outstanding configure response.
        assert!(state.committed_response(Some(10)));
        assert_eq!(
            super::super::client_geometry_resize(
                Some((1270, 781)),
                (1248, 759),
                Some((1253, 761)),
                state.committed_response(Some(11)),
            ),
            None
        );
        assert!(!state.awaiting_reply());
        assert_eq!(
            super::super::client_geometry_resize(
                Some((1248, 759)),
                (1200, 700),
                Some((1253, 761)),
                state.committed_response(Some(11)),
            ),
            Some(((1248, 759), (1200, 700)))
        );
    }

    #[test]
    fn serial_wrap_and_missing_ack_keep_response_suppression() {
        let mut state = ResizeFeedback::default();
        state.configured(1);
        assert!(state.committed_response(None));
        assert!(state.awaiting_reply());
        assert!(state.committed_response(Some(u32::MAX)));
        assert!(state.awaiting_reply());
        assert!(state.committed_response(Some(1)));
        assert!(!state.awaiting_reply());
        assert!(!state.committed_response(Some(1)));
    }
}
