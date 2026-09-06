#!/usr/bin/env python3
"""Host-only regression checks; no device or media downloads."""
import unittest

from media_player_gate import libmpv_budget
from open_media_player import is_new_media_state


class MediaMetricsBudgetTest(unittest.TestCase):
    def test_open_uses_new_window_identity_not_cross_boot_monotonic_order(self):
        event = dict(event="media_playback_state", windowId="new-window", timestampMono=10,
                     fields={"mediaId": "media", "state": "PLAYING"})
        self.assertTrue(is_new_media_state(event, "media", {"old-window"}))
        self.assertFalse(is_new_media_state({**event, "windowId": "old-window", "timestampMono": 999999}, "media", {"old-window"}))
        self.assertFalse(is_new_media_state(event, "another-media", set()))
    def sample(self):
        return dict(backend="LIBMPV_ANDROID", decodePath="MEDIACODEC", errors="0",
                    playingMs="60000", surfaceUpdates="3601", surfaceUpdateSpanMs="60000",
                    droppedFrames="0", avSyncDeltaMs="4.5", fallbackReason="")

    def test_valid_texture_cadence(self):
        self.assertTrue(libmpv_budget(self.sample(), 60))

    def test_fallback_missing_and_software_cannot_pass_hardware_api_gate(self):
        for field, value in [("backend", "FRAMEWORK_MEDIAPLAYER"), ("decodePath", "FFMPEG_SOFTWARE"),
                             ("droppedFrames", "-1"), ("avSyncDeltaMs", "nan"),
                             ("avSyncDeltaMs", "inf"), ("fallbackReason", "fallback"),
                             ("surfaceUpdates", "0"), ("surfaceUpdateSpanMs", "0"),
                             ("errors", "-1"), ("playingMs", "30000")]:
            with self.subTest(field=field):
                self.assertFalse(libmpv_budget({**self.sample(), field: value}, 60))
        self.assertFalse(libmpv_budget({}, 60))

    def test_excess_drops_low_cadence_and_large_avsync_fail(self):
        self.assertFalse(libmpv_budget({**self.sample(), "droppedFrames": "100"}, 60))
        self.assertFalse(libmpv_budget({**self.sample(), "surfaceUpdates": "3001"}, 60))
        self.assertFalse(libmpv_budget({**self.sample(), "avSyncDeltaMs": "150"}, 60))


if __name__ == "__main__":
    unittest.main()
