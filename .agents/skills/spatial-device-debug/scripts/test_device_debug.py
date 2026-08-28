#!/usr/bin/env python3

from __future__ import annotations

import importlib.util
import struct
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory


SCRIPT = Path(__file__).with_name("device_debug.py")
SPEC = importlib.util.spec_from_file_location("device_debug", SCRIPT)
assert SPEC and SPEC.loader
device_debug = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(device_debug)


class TargetSelectionTest(unittest.TestCase):
    def setUp(self) -> None:
        self.first = {
            "windowId": "win-00000000-0000-0000-0000-000000000001",
            "title": "first",
            "surfaceValid": True,
        }
        self.second = {
            "windowId": "win-00000000-0000-0000-0000-000000000002",
            "title": "second",
            "surfaceValid": True,
        }

    def test_selects_only_valid_target(self) -> None:
        invalid = {**self.second, "surfaceValid": False}
        self.assertEqual(device_debug.select_target([self.first, invalid]), self.first)

    def test_requires_explicit_target_when_multiple(self) -> None:
        with self.assertRaises(device_debug.DeviceError):
            device_debug.select_target([self.first, self.second])

    def test_selects_requested_exact_id(self) -> None:
        selected = device_debug.select_target([self.first, self.second], self.second["windowId"])
        self.assertEqual(selected, self.second)


class PngInspectionTest(unittest.TestCase):
    def test_reads_png_ihdr_and_hash(self) -> None:
        payload = device_debug.PNG_SIGNATURE + struct.pack(">I4sII", 13, b"IHDR", 738, 434)
        with TemporaryDirectory() as directory:
            path = Path(directory) / "frame.png"
            path.write_bytes(payload)
            width, height, digest = device_debug.inspect_png(path)
        self.assertEqual((width, height), (738, 434))
        self.assertEqual(len(digest), 64)

    def test_rejects_non_png(self) -> None:
        with TemporaryDirectory() as directory:
            path = Path(directory) / "frame.png"
            path.write_bytes(b"not a png")
            with self.assertRaises(device_debug.DeviceError):
                device_debug.inspect_png(path)


if __name__ == "__main__":
    unittest.main()
