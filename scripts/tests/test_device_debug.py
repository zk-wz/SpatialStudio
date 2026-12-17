#!/usr/bin/env python3

from __future__ import annotations

import importlib.util
import struct
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory


SCRIPT = Path(__file__).resolve().parents[1] / "device_debug.py"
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


class PreflightTest(unittest.TestCase):
    def test_provider_authority_does_not_require_dump_in_permission_list(self) -> None:
        package = "ContentProvider Authorities: [com.zkwz.spatialstudio.debug.device-debug]"
        self.assertTrue(device_debug.has_debug_provider(package))

    def test_rejects_package_without_provider_authority(self) -> None:
        self.assertFalse(device_debug.has_debug_provider("DEBUGGABLE"))


class ProviderExtraValidationTest(unittest.TestCase):
    class FakeAdb:
        def __init__(self) -> None:
            self.command = ""

        def shell(self, command: str, check: bool = False) -> str:
            self.command = command
            return "Bundle[{accepted=true}]"

    def test_typed_click_extras_are_serialized_without_shell_metacharacters(self) -> None:
        adb = self.FakeAdb()
        device_debug.provider_call(
            adb,
            "click-window",
            "click-1",
            "win-00000000-0000-0000-0000-000000000001",
            (("x", "f", "647.000"), ("button", "i", "272")),
        )
        self.assertIn("--extra x:f:647.000", adb.command)
        self.assertIn("--extra button:i:272", adb.command)

    def test_rejects_unsafe_typed_extra(self) -> None:
        with self.assertRaises(device_debug.DeviceError):
            device_debug.provider_call(
                self.FakeAdb(),
                "click-window",
                "click-1",
                typed_extras=(("x", "f", "1;id"),),
            )


if __name__ == "__main__":
    unittest.main()
