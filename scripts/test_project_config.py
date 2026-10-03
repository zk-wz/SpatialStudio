#!/usr/bin/env python3
"""Host-only tests for the repository-local configuration and ADB routing."""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = REPO_ROOT / "scripts"
sys.path.insert(0, str(SCRIPTS_DIR))

from lib.project_config import ConfigError, load_config  # noqa: E402


EXAMPLE_CONFIG = REPO_ROOT / "spatialstudio.local.example.toml"
CONFIG_CLI = SCRIPTS_DIR / "lib" / "project_config.py"
ADB_WRAPPER = SCRIPTS_DIR / "adb-linux.sh"


class ProjectConfigTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        (REPO_ROOT / "tmp").mkdir(exist_ok=True)

    def setUp(self) -> None:
        self.temp_dir = tempfile.TemporaryDirectory(
            prefix="project-config-test.", dir=REPO_ROOT / "tmp"
        )
        self.work_dir = Path(self.temp_dir.name)

    def tearDown(self) -> None:
        self.temp_dir.cleanup()

    def write_config(self, text: str) -> Path:
        path = self.work_dir / "spatialstudio.local.toml"
        path.write_text(text, encoding="utf-8")
        return path

    def test_appcenter_rejects_remote_http_unsafe_paths_and_invalid_port(self):
        text = EXAMPLE_CONFIG.read_text()
        for old,new in [
            ('http://127.0.0.1:14221','http://example.com:14221'),
            ('port = 14221','port = 70000'),
            ('downloads/appcenter/catalog','../../outside'),
            ('mousepad-links-20261004','../outside'),
        ]:
            with self.subTest(new=new), self.assertRaises(ConfigError):
                load_config(self.write_config(text.replace(old,new,1)))

    def test_file_host_requires_https_and_separate_storage(self):
        text = EXAMPLE_CONFIG.read_text()
        for old, new in [
            ('https://127.0.0.1:14222', 'http://127.0.0.1:14222'),
            ('port = 14222', 'port = 14221'),
            ('downloads/appcenter/packages', 'downloads/appcenter/catalog'),
            ('tmp/appcenter-files/private/server.key', '../../outside.key'),
        ]:
            self.assertIn(old, text)
            with self.subTest(new=new), self.assertRaises(ConfigError):
                load_config(self.write_config(text.replace(old, new, 1)))

    def test_catalog_deployment_does_not_require_local_file_host(self):
        text = EXAMPLE_CONFIG.read_text().split('[appcenter_files]')[0]
        config = load_config(self.write_config(text))
        self.assertNotIn('appcenter_files', config.data)

    def test_reference_config_is_valid(self) -> None:
        config = load_config(EXAMPLE_CONFIG)
        self.assertEqual(config.get("schema_version"), 1)
        self.assertEqual(config.get("adb.mode"), "windows")

    def test_invalid_adb_mode_is_rejected(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8").replace(
            'mode = "windows"', 'mode = "unsupported"', 1
        )
        with self.assertRaisesRegex(ConfigError, "local 或 windows"):
            load_config(self.write_config(text))

    def test_removed_policy_fields_are_not_in_reference_config(self) -> None:
        config = load_config(EXAMPLE_CONFIG)
        self.assertNotIn("windows_auto_start", config.data["adb"])
        self.assertNotIn("windows_restart_if_unreachable", config.data["adb"])
        self.assertNotIn("local_emulator", config.data)

    def test_removed_policy_field_is_rejected(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8").replace(
            'server_port = 5037', 'server_port = 5037\nwindows_auto_start = true', 1
        )
        with self.assertRaisesRegex(ConfigError, "windows_auto_start 已删除"):
            load_config(self.write_config(text))

    def test_windows_xserver_section_is_optional(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        start = text.index("[windows.xserver]")
        end = text.index("[timeouts]")
        config = load_config(self.write_config(text[:start] + text[end:]))
        self.assertNotIn("windows", config.data)

    def test_local_adb_does_not_require_windows_fields(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        text = text.replace('mode = "windows"', 'mode = "local"', 1)
        text = text.replace('windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"\n', "", 1)
        text = text.replace('server_host = "auto"\n', "", 1)
        config = load_config(self.write_config(text))
        self.assertEqual(config.get("adb.mode"), "local")

    def test_missing_config_explains_copy_step(self) -> None:
        missing = self.work_dir / "missing.toml"
        result = subprocess.run(
            [sys.executable, str(CONFIG_CLI), "--config", str(missing), "validate"],
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(result.returncode, 78)
        self.assertIn(
            "cp spatialstudio.local.example.toml spatialstudio.local.toml",
            result.stderr,
        )

    def test_local_adb_mode_uses_configured_linux_client_and_port(self) -> None:
        fake_adb = self.work_dir / "fake-adb"
        fake_adb.write_text(
            "#!/usr/bin/env bash\nprintf '%s\\n' \"$*\"\n", encoding="utf-8"
        )
        fake_adb.chmod(0o755)
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        text = text.replace('mode = "windows"', 'mode = "local"', 1)
        text = text.replace(
            'linux_executable = "tools/android-sdk/platform-tools/adb"',
            f'linux_executable = "{fake_adb}"',
            1,
        )
        text = text.replace('windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"\n', "", 1)
        text = text.replace('server_host = "auto"\n', "", 1)
        text = text.replace("server_port = 5037", "server_port = 5041", 1)
        config_path = self.write_config(text)
        result = subprocess.run(
            [str(ADB_WRAPPER), "devices", "-l"],
            env={**os.environ, "SPATIALSTUDIO_CONFIG_PATH": str(config_path)},
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "-P 5041 devices -l")


if __name__ == "__main__":
    unittest.main(verbosity=2)
