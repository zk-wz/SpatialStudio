#!/usr/bin/env python3
"""Host-only tests for Ubuntu and Arch WSL host bootstrap entries."""

from __future__ import annotations

import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = REPO_ROOT / "scripts"


class LinuxHostBootstrapTest(unittest.TestCase):
    def test_libmpv_uses_project_arch_build_domain(self) -> None:
        source = (REPO_ROOT / "SpatialStudio/app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn(
            'linuxScript("../scripts/run-arch-linux.sh", "scripts/build-libmpv-android-linux.sh")',
            source,
        )
        bootstrap = (SCRIPTS_DIR / "build-libmpv-android-linux.sh").read_text(encoding="utf-8")
        self.assertIn('[[ "${REPO_DIR:-}" == /work ]]', bootstrap)
        self.assertIn("pacman -Syu --needed --noconfirm base-devel git", bootstrap)

    @classmethod
    def setUpClass(cls) -> None:
        (REPO_ROOT / "tmp").mkdir(exist_ok=True)

    def test_ubuntu_bootstrap_uses_deb_talloc(self) -> None:
        text = (SCRIPTS_DIR / "bootstrap-ubuntu-linux.sh").read_text(encoding="utf-8")
        self.assertIn("apt-get download", text)
        self.assertIn("dpkg-deb", text)
        self.assertIn('host_proot_build_id="$proot_commit:2"', text)
        self.assertNotIn("host-talloc-build", text)
        self.assertNotIn("host_distribution_id", text)
        self.assertNotIn("ANDROID_CLI_REV=", text)

    def test_arch_bootstrap_uses_source_talloc(self) -> None:
        text = (SCRIPTS_DIR / "bootstrap-arch-linux.sh").read_text(encoding="utf-8")
        self.assertIn("host-talloc-build", text)
        self.assertIn("--section-start=.rodata=0x600000001000", text)
        self.assertIn('host_proot_build_id="$proot_commit:4:talloc-2.4.3"', text)
        self.assertNotIn("apt-get download", text)
        self.assertNotIn("dpkg-deb", text)
        self.assertNotIn("host_distribution_id", text)
        self.assertNotIn("ANDROID_CLI_REV=", text)

    def test_bootstrap_linux_is_ubuntu_shim(self) -> None:
        text = (SCRIPTS_DIR / "bootstrap-linux.sh").read_text(encoding="utf-8")
        self.assertIn("exec", text)
        self.assertIn("bootstrap-ubuntu-linux.sh", text)

    def test_build_arch_linux_wraps_arch_bootstrap(self) -> None:
        text = (SCRIPTS_DIR / "build-arch-linux.sh").read_text(encoding="utf-8")
        self.assertIn("bootstrap-arch-linux.sh", text)
        self.assertIn("build-linux.sh", text)

    def test_build_ubuntu_linux_is_build_shim(self) -> None:
        text = (SCRIPTS_DIR / "build-ubuntu-linux.sh").read_text(encoding="utf-8")
        self.assertIn("exec", text)
        self.assertIn("build-linux.sh", text)

    def test_linux_common_host_state(self) -> None:
        text = (SCRIPTS_DIR / "lib" / "linux-common.sh").read_text(encoding="utf-8")
        self.assertIn('ANDROID_USER_HOME="$HOST_STATE_DIR/android"', text)
        self.assertIn('TMPDIR="$REPO_ROOT/tmp"', text)
        self.assertNotIn("host_distribution_id", text)

    def test_bootstrap_common_shared_steps(self) -> None:
        text = (SCRIPTS_DIR / "lib" / "bootstrap-linux-common.sh").read_text(
            encoding="utf-8"
        )
        self.assertIn("ANDROID_CLI_REV=", text)
        self.assertIn("bootstrap_prepare_android_sdk", text)
        self.assertIn("bootstrap_prepare_arch_build_domain", text)
        self.assertIn('"$android_cli" --no-metrics', text)
        self.assertIn("rustup toolchain list", text)


if __name__ == "__main__":
    unittest.main()
