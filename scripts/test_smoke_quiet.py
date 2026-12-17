#!/usr/bin/env python3
"""回归所有入口只允许读取设备状态，旧参数不能恢复开窗行为。"""
import contextlib
import hashlib
import io
import json
from pathlib import Path
from types import SimpleNamespace
import shlex
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import smoke_device as smoke


class ReadOnlyAdb:
    def __init__(self, digest, ready=True, gpu_suffix=""):
        self.digest = digest
        self.ready = ready
        self.gpu_suffix = gpu_suffix
        self.calls = []

    def shell(self, command, **kwargs):
        args = shlex.split(command)
        self.calls.append(args)
        if args[:2] == ["pm", "path"] and args[2] in (smoke.PACKAGE, "com.zkwz.spatialstudio"):
            return "package:/data/app/product/base.apk"
        if args == ["sha256sum", "/data/app/product/base.apk"]:
            return self.digest + "  base.apk"
        prefix = ["run-as", smoke.PACKAGE, "cat"]
        if args[:3] == prefix:
            if args[3] == "files/linux/rootfs-state.json":
                return json.dumps(dict(state="READY" if self.ready else "ABSENT", rootfsVersion="20261001"))
            if args[3].endswith("/gpu-provision-v1"):
                version, revision = smoke.selected_gpu()
                return revision + "\nmesa-" + version + self.gpu_suffix
        raise AssertionError("回归调用了未授权的设备命令：" + repr(args))

    def command(self, args, **kwargs):
        self.calls.append(args)
        if args[:4] != ["shell", "run-as", smoke.PACKAGE, "test"]:
            raise AssertionError("回归调用了非只读命令：" + repr(args))
        return SimpleNamespace(returncode=0)

    def package_dump(self, package):
        self.calls.append(["dumpsys", "package", package])
        flags = " RuntimeProbeReceiver DevProbeReceiver DEBUGGABLE" if package == smoke.PACKAGE else ""
        return "targetSdk=36 primaryCpuAbi=arm64-v8a" + flags


class SmokeQuietTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=smoke.REPO_ROOT / "tmp")
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name) / "app-debug.apk"
        with zipfile.ZipFile(self.apk, "w") as archive:
            archive.writestr("assets/environment-patches/downloads.json", "{}")
        self.digest = hashlib.sha256(self.apk.read_bytes()).hexdigest()

    def run_smoke(self, args=(), *, ready=True, mismatch=False, gpu_suffix=""):
        adb = ReadOnlyAdb("0" * 64 if mismatch else self.digest, ready, gpu_suffix)
        with patch.object(smoke.Adb, "connect", return_value=adb), patch.object(smoke, "apk_path", return_value=self.apk), patch.object(smoke.Report, "write"), contextlib.redirect_stdout(io.StringIO()):
            result = smoke.main(list(args))
        return result, adb.calls

    def test_default_only_reads_existing_state(self):
        result, calls = self.run_smoke()
        self.assertEqual(0, result)
        self.assertTrue(any("files/linux/rootfs-state.json" in call for call in calls))

    def test_release_uses_the_published_package_without_reading_debug_data(self):
        result, calls = self.run_smoke(["--configuration", "Release"])
        self.assertEqual(0, result)
        self.assertIn(["pm", "path", "com.zkwz.spatialstudio"], calls)
        self.assertFalse(any("run-as" in call or smoke.PACKAGE in call for call in calls))

    def test_full_with_legacy_read_only_arguments_cannot_create_windows(self):
        result, calls = self.run_smoke(["--full", "--quick", "--skip-install"])
        self.assertEqual(0, result)
        baseline, baseline_calls = self.run_smoke(["--full"])
        self.assertEqual(0, baseline)
        self.assertEqual(baseline_calls, calls)
        self.assertFalse(any("am" in call or "install" in call or "push" in call or "content" in call for call in calls))

    def test_full_rejects_gpu_marker_with_only_a_matching_version_prefix(self):
        result, _ = self.run_smoke(["--full"], gpu_suffix="0")
        self.assertEqual(1, result)

    def test_absent_environment_reports_failure_without_preparing(self):
        result, calls = self.run_smoke(ready=False)
        self.assertEqual(1, result)
        self.assertEqual(4, len(calls))

    def test_version_mismatch_preserves_current_install(self):
        result, calls = self.run_smoke(mismatch=True)
        self.assertEqual(1, result)
        self.assertEqual(2, len(calls))

    def test_mutating_actions_are_rejected_before_device_access(self):
        for args in (["--allow-data-reset"], ["--loop-count", "50"]):
            with self.subTest(args=args), patch.object(smoke.Adb, "connect") as connect, contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as error:
                    smoke.main(args)
                self.assertNotEqual(error.exception.code, 0)
                connect.assert_not_called()


if __name__ == "__main__":
    unittest.main()
