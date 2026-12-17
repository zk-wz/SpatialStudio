#!/usr/bin/env python3
"""Exercise copy semantics on real filesystem trees and the device shell transport."""
import contextlib
import hashlib
import io
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import push_test_cases as cases


class CopyTest(unittest.TestCase):
    def test_unknown_device_package_is_rejected(self):
        for package in ("org.example.unknown", "com.zkwz.spatialstudio", "com.zkwz.spatialstudio.debug.initialization"):
            with self.subTest(package=package), self.assertRaises(ValueError):
                cases.sync("diff", ".", root=self.source, package=package, dry_run=True)

    def setUp(self):
        self.work = tempfile.TemporaryDirectory(dir=cases.REPO_ROOT / "tmp")
        self.addCleanup(self.work.cleanup)
        self.base = Path(self.work.name)
        self.source = self.base / "SpatialStudioTestCases"
        self.source.mkdir()
        self.home = self.base / "android/files/linux/home/Tester42"
        self.home.mkdir(parents=True)
        self.dest = self.home / cases.TREE_NAME
        self.dest.mkdir()
        (self.source / "中文 空格 '$().txt").write_text("local")
        (self.source / "folder").mkdir()
        (self.source / "folder/same.txt").write_text("new")
        (self.source / "empty").mkdir()
        (self.dest / "folder").mkdir()
        (self.dest / "folder/same.txt").write_text("edited")
        (self.dest / "folder/only-guest.txt").write_text("keep")
        (self.dest / "outside.txt").write_text("keep")

    def copy(self, mode, selection="."):
        with contextlib.redirect_stdout(io.StringIO()):
            return cases.sync(mode, selection, root=self.source, adb=self.transport())

    def test_diff_preserves_same_names_and_guest_only_files(self):
        self.assertEqual(self.copy("diff"), 1)
        self.assertEqual((self.dest / "folder/same.txt").read_text(), "edited")
        self.assertTrue((self.dest / "folder/only-guest.txt").is_file())
        self.assertTrue((self.dest / "outside.txt").is_file())
        self.assertTrue((self.dest / "empty").is_dir())
        self.assertEqual((self.dest / "中文 空格 '$().txt").read_text(), "local")
        self.assertEqual(self.copy("diff"), 0)

    def test_all_removes_old_tree_and_copies_hidden_files(self):
        (self.source / ".hidden").write_text("hidden")
        self.copy("all")
        self.assertFalse((self.dest / "outside.txt").exists())
        self.assertFalse((self.dest / "folder/only-guest.txt").exists())
        self.assertEqual((self.dest / "folder/same.txt").read_text(), "new")
        self.assertTrue((self.dest / ".hidden").is_file())

    def test_replace_directory_deletes_only_its_old_contents(self):
        self.copy("replace", "folder")
        self.assertFalse((self.dest / "folder/only-guest.txt").exists())
        self.assertTrue((self.dest / "outside.txt").exists())
        self.assertEqual((self.dest / "folder/same.txt").read_text(), "new")

    def test_replace_file_preserves_sibling(self):
        self.copy("replace", "folder/same.txt")
        self.assertEqual((self.dest / "folder/same.txt").read_text(), "new")
        self.assertTrue((self.dest / "folder/only-guest.txt").exists())

    def test_traversal_missing_and_source_links_are_rejected(self):
        for name in ["../SpatialStudioTestCases", "/", "missing"]:
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.copy("replace", name)
        (self.source / "link").symlink_to(self.dest, target_is_directory=True)
        with self.assertRaises(ValueError):
            self.copy("all")
        self.assertTrue((self.dest / "outside.txt").exists())

    def test_target_parent_link_cannot_write_outside_tree(self):
        shutil.rmtree(self.dest / "folder")
        outside = self.base / "outside"
        outside.mkdir()
        (outside / "same.txt").write_text("protected")
        (self.dest / "folder").symlink_to(outside, target_is_directory=True)
        with self.assertRaises(subprocess.CalledProcessError):
            self.copy("replace", "folder/same.txt")
        self.assertEqual((outside / "same.txt").read_text(), "protected")
        with self.assertRaises(subprocess.CalledProcessError):
            self.copy("diff")

    def test_replace_link_itself_does_not_follow_it(self):
        outside = self.base / "protected.txt"
        outside.write_text("protected")
        (self.dest / "folder/same.txt").unlink()
        (self.dest / "folder/same.txt").symlink_to(outside)
        self.copy("replace", "folder/same.txt")
        self.assertEqual(outside.read_text(), "protected")
        self.assertFalse((self.dest / "folder/same.txt").is_symlink())

    def transport(self, expected_package="com.zkwz.spatialstudio.debug"):
        root = self.base / "android"
        remote_tmp = root / "data/local/tmp"
        remote_tmp.mkdir(parents=True, exist_ok=True)

        class Transport:
            def guest_account(_self, package):
                self.assertEqual(package, expected_package)
                return "Tester42", "/home/Tester42", "files/linux/home/Tester42"

            def command(_self, args, **kwargs):
                if args[0] == "push":
                    shutil.copyfile(args[1], root / args[2].lstrip("/"))
                    return subprocess.CompletedProcess(args, 0, "", "")
                self.assertEqual(args[:2], ["shell", "-T"])
                words = shlex.split(args[2])
                self.assertEqual(words[:4], ["run-as", expected_package, "sh", "-c"])
                script = words[4].replace("/data/local/tmp/", str(remote_tmp) + "/")
                # The uploaded script itself also refers to Android's temporary path.
                if script.startswith("sh "):
                    file = Path(shlex.split(script)[1])
                    file.write_text(file.read_text().replace("/data/local/tmp/", str(remote_tmp) + "/"))
                return subprocess.run(["sh", "-c", script], cwd=root, capture_output=True,
                                      text=not kwargs.get("binary", False), check=True)

            def shell(_self, script, **kwargs):
                subprocess.run(["sh", "-c", script.replace("/data/local/tmp/", str(remote_tmp) + "/")], check=True)

        return Transport()

    def test_initialization_upload_uses_independent_package(self):
        package = "com.zkwz.spatialstudio.initialization"
        with contextlib.redirect_stdout(io.StringIO()):
            cases.sync("all", ".", root=self.source, package=package, adb=self.transport(package))
        self.assertEqual((self.dest / "folder/same.txt").read_text(), "new")

    def test_device_shell_transport_all_diff_and_replace(self):
        root = self.base / "android"
        home = self.home
        remote_tmp = root / "data/local/tmp"
        with patch.object(cases.Adb, "connect", return_value=self.transport()), contextlib.redirect_stdout(io.StringIO()):
            for mode, selection in [("all", "."), ("diff", "."), ("replace", "folder")]:
                cases.sync(mode, selection, root=self.source)
                if mode == "all":
                    (home / cases.TREE_NAME / "folder/same.txt").write_text("edited")
                    (home / cases.TREE_NAME / "folder/guest.txt").write_text("keep")
                if mode == "diff":
                    self.assertEqual((home / cases.TREE_NAME / "folder/same.txt").read_text(), "edited")
                    self.assertTrue((home / cases.TREE_NAME / "folder/guest.txt").exists())
            self.assertFalse((home / cases.TREE_NAME / "folder/guest.txt").exists())
            self.assertEqual((home / cases.TREE_NAME / "folder/same.txt").read_text(), "new")
        self.assertFalse(list(remote_tmp.iterdir()))
        self.assertFalse(list((root / "files").glob(".test-case-transfer-*")))

    def test_cli_prefixed_reserved_name_is_a_path(self):
        for name in ["all", "diff"]:
            with patch.object(sys, "argv", ["push", "device", "SpatialStudioTestCases/" + name]), patch.object(cases, "sync") as copy:
                cases.main()
                copy.assert_called_once_with("replace", name, dry_run=False, package=cases.PACKAGE)

    def test_cli_defaults_to_name_only_diff(self):
        with patch.object(sys, "argv", ["push", "device"]), patch.object(cases, "sync") as copy:
            cases.main()
            copy.assert_called_once_with("diff", ".", dry_run=False, package=cases.PACKAGE)

    def test_init_rebuilds_tree_and_checks_remote_download(self):
        project = self.base / "project"
        (project / "scripts/lib").mkdir(parents=True)
        shutil.copyfile(cases.REPO_ROOT / "scripts/init-test-cases.sh", project / "scripts/init-test-cases.sh")
        shutil.copyfile(cases.REPO_ROOT / "scripts/lib/test-cases-common.sh", project / "scripts/lib/test-cases-common.sh")
        source = project / "test-cases/data"
        source.mkdir(parents=True)
        (source / "small.txt").write_text("tracked")
        fixture = project / "remote.bin"
        fixture.write_bytes(b"test remote content")
        sha = hashlib.sha256(fixture.read_bytes()).hexdigest()
        manifest = source / ".remote-files"
        manifest.write_text(f"big.bin\t{fixture.stat().st_size}\t{sha}\thttps://example.invalid/big.bin\n")
        bin_dir = project / "bin"
        bin_dir.mkdir()
        curl = bin_dir / "curl"
        curl.write_text('#!/bin/sh\nwhile [ "$1" != --output ]; do shift; done\ncp "$FIXTURE" "$2"\n')
        curl.chmod(0o755)
        generated = project / "SpatialStudioTestCases"
        generated.mkdir()
        (generated / "obsolete.txt").write_text("old")
        env = dict(os.environ, PATH=f"{bin_dir}:{os.environ['PATH']}", FIXTURE=str(fixture))
        command = ["bash", str(project / "scripts/init-test-cases.sh")]
        subprocess.run(command, env=env, check=True, capture_output=True)
        self.assertFalse((generated / "obsolete.txt").exists())
        self.assertEqual((generated / "data/big.bin").read_bytes(), fixture.read_bytes())
        self.assertFalse((source / "big.bin").exists())
        manifest.write_text(manifest.read_text().replace(sha, "0" * 64))
        result = subprocess.run(command, env=env, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((generated / "data/big.bin").exists())
        self.assertFalse(list(generated.glob(".remote-download.*")))


if __name__ == "__main__":
    unittest.main()
