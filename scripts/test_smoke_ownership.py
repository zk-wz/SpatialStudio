#!/usr/bin/env python3
"""Prevent coexistence tests from closing user windows or historical probe IDs."""
import unittest
from smoke_device import owned_window_probe_ids


class ProbeOwnershipTest(unittest.TestCase):
    def test_live_user_and_historical_probe_are_excluded(self):
        rows = [
            {"windowId": "user-new", "appId": "org.example.browser"},
            {"windowId": "old-probe", "appId": "com.zkwz.spatialstudio.testprobe"},
            {"windowId": "own-a", "appId": "com.zkwz.spatialstudio.testprobe"},
            {"windowId": "own-b", "appId": "com.zkwz.spatialstudio.testprobe"},
        ]
        events = [{"event": "toplevel_created", "window_id": "historical-closed"}]
        self.assertEqual(["own-a", "own-b"], owned_window_probe_ids({"old-probe"}, rows, events))

    def test_embedded_child_must_belong_to_owned_root(self):
        rows = [{"windowId": "own", "appId": "com.zkwz.spatialstudio.testprobe"}]
        events = [
            {"event": "embedded_toplevel_positioned", "window_id": "user-dialog", "root_id": "user"},
            {"event": "embedded_toplevel_positioned", "window_id": "child", "root_id": "own"},
            {"event": "embedded_toplevel_positioned", "window_id": "child", "root_id": "own"},
        ]
        self.assertEqual(["own", "child"], owned_window_probe_ids(set(), rows, events))

    def test_missing_owner_cannot_authorize_a_child(self):
        self.assertEqual([], owned_window_probe_ids(set(), [], [
            {"event": "embedded_toplevel_positioned", "window_id": "child", "root_id": "old"}]))


if __name__ == "__main__":
    unittest.main()
