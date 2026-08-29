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

    def test_relative_paths_resolve_from_repository_root(self) -> None:
        config = load_config(EXAMPLE_CONFIG)
        self.assertEqual(
            config.path_value("local_emulator.apk"),
            REPO_ROOT / "SpatialStudio/app/build/outputs/apk/debug/app-debug.apk",
        )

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
