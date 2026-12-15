#!/usr/bin/env python3
"""Host-only tests for local configuration and ADB routing."""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = REPO_ROOT / "scripts"
sys.path.insert(0, str(SCRIPTS_DIR))

from lib.project_config import ConfigError, load_config, toolchain_values  # noqa: E402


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
        self.java_home = self.work_dir / "jdk"
        (self.java_home / "bin").mkdir(parents=True)
        for tool in ("java", "javac"):
            (self.java_home / "bin" / tool).touch()

    def tearDown(self) -> None:
        self.temp_dir.cleanup()

    def write_config(self, text: str) -> Path:
        path = self.work_dir / "spatialstudio.local.toml"
        path.write_text(text, encoding="utf-8")
        return path

    def test_persistent_credentials_cannot_be_placed_in_temporary_storage(self):
        text = EXAMPLE_CONFIG.read_text()
        for path in ['.secrets/gitcode/token', '.secrets/appcenter/catalog-private.pem',
                     '.secrets/appcenter/gnupg', '.secrets/appcenter-files/server.key']:
            with self.subTest(path=path), self.assertRaisesRegex(ConfigError, '.secrets'):
                load_config(self.write_config(text.replace(path, 'tmp/lost-secret')))

    def test_toolchain_selects_newest_complete_ndk_numerically(self) -> None:
        sdk = self.work_dir / "sdk"
        for version in ("9.0.1", "30.0.2", "30.0.10", "999.0.0"):
            ndk = sdk / "ndk" / version
            ndk.mkdir(parents=True)
            if version != "999.0.0":
                (ndk / "source.properties").write_text(f"Pkg.Revision={version}\n")
        with patch.dict(os.environ, {"ANDROID_HOME": str(sdk), "JAVA_HOME": str(self.java_home)}, clear=True):
            values = toolchain_values(None)
        self.assertEqual(values[1], sdk / "ndk/30.0.10")

    def test_toolchain_config_overrides_inherited_sdk_and_ndk(self) -> None:
        sdk = self.work_dir / "sdk"
        sdk.mkdir()
        ndk = self.work_dir / "separate-ndk"
        ndk.mkdir()
        (ndk / "source.properties").write_text("Pkg.Revision=30.0.1\n")
        text = EXAMPLE_CONFIG.read_text() + (
            f'\n[toolchain]\nandroid_sdk = "{sdk}"\nandroid_ndk = "{ndk}"\n'
        )
        with patch.dict(os.environ, {"ANDROID_HOME": "/missing", "ANDROID_NDK_HOME": "/missing", "JAVA_HOME": str(self.java_home)}, clear=True):
            values = toolchain_values(load_config(self.write_config(text)))
        self.assertEqual(values[:2], (sdk, ndk))

    def test_toolchain_rejects_explicit_incomplete_ndk_without_falling_back(self) -> None:
        sdk = self.work_dir / "sdk"
        sdk.mkdir()
        with patch.dict(os.environ, {"ANDROID_HOME": str(sdk), "ANDROID_NDK_HOME": str(sdk)}, clear=True):
            with self.assertRaisesRegex(ConfigError, "source.properties"):
                toolchain_values(None)

    def test_toolchain_rejects_unknown_configuration_keys(self) -> None:
        text = EXAMPLE_CONFIG.read_text() + '\n[toolchain]\nandroid_skd = "/missing"\n'
        with self.assertRaisesRegex(ConfigError, "toolchain 仅支持"):
            load_config(self.write_config(text))

    def test_appcenter_rejects_remote_http_unsafe_paths_and_invalid_port(self):
        text = EXAMPLE_CONFIG.read_text()
        for old,new in [
            ('http://127.0.0.1:14221','http://example.com:14221'),
            ('port = 14221','port = 70000'),
            ('downloads/appcenter/catalog','../../outside'),
            (load_config(EXAMPLE_CONFIG).get('appcenter.release_id'),'../outside'),
        ]:
            self.assertIn(old, text)
            with self.subTest(new=new), self.assertRaises(ConfigError):
                load_config(self.write_config(text.replace(old,new,1)))

    def test_file_host_requires_https_and_separate_storage(self):
        text = EXAMPLE_CONFIG.read_text()
        for old, new in [
            ('https://127.0.0.1:14222', 'http://127.0.0.1:14222'),
            ('port = 14222', 'port = 14221'),
            ('downloads/appcenter/packages', 'downloads/appcenter/catalog'),
            ('.secrets/appcenter-files/server.key', '../../outside.key'),
        ]:
            self.assertIn(old, text)
            with self.subTest(new=new), self.assertRaises(ConfigError):
                load_config(self.write_config(text.replace(old, new, 1)))

    def test_catalog_deployment_does_not_require_local_file_host(self):
        text = EXAMPLE_CONFIG.read_text().split('[appcenter_files]')[0]
        config = load_config(self.write_config(text))
        self.assertNotIn('appcenter_files', config.data)

    def test_build_inputs_and_keys_must_stay_inside_project(self):
        text = EXAMPLE_CONFIG.read_text()
        for old in [load_config(EXAMPLE_CONFIG).get('appcenter_build.source_release'),
                    '.secrets/appcenter/catalog-private.pem', '.secrets/appcenter/gnupg']:
            with self.subTest(old=old), self.assertRaises(ConfigError):
                load_config(self.write_config(text.replace(old, '../../outside', 1)))

    def test_windows_network_tools_are_optional_and_validated(self):
        text = EXAMPLE_CONFIG.read_text()
        config = load_config(self.write_config(text))
        self.assertTrue(config.get('windows.network.ipconfig_executable').endswith('ipconfig.exe'))
        text = text.replace('[windows.network]', '[windows.unrecognized]')
        with self.assertRaises(ConfigError):
            load_config(self.write_config(text))

    def test_loopback_relay_stays_in_project_and_requires_control_port(self):
        original = EXAMPLE_CONFIG.read_text()
        extra = '\nloopback_relay_executable = "tools/appcenter-windows-relay/loopback.exe"\nloopback_relay_control_port = 14223\n'
        text = original.replace('[windows.network]', '[windows.network]'+extra)
        load_config(self.write_config(text))
        for bad in [text.replace('tools/appcenter-windows-relay/loopback.exe','../../outside.exe'),
                    text.replace('loopback_relay_control_port = 14223','loopback_relay_control_port = -1')]:
            with self.assertRaises(ConfigError): load_config(self.write_config(bad))

    def test_removed_policy_field_is_rejected(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8").replace(
            'server_port = 5037', 'server_port = 5037\nwindows_auto_start = true', 1
        )
        with self.assertRaisesRegex(ConfigError, "windows_auto_start 已删除"):
            load_config(self.write_config(text))

    def test_windows_network_section_is_optional(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        start = text.index("[windows.network]")
        end = text.index("[timeouts]")
        config = load_config(self.write_config(text[:start] + text[end:]))
        self.assertNotIn("windows", config.data)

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

    def test_host_adb_preserves_target_and_uses_configured_port(self) -> None:
        fake_adb = self.work_dir / "fake-adb"
        fake_adb.write_text(
            "#!/usr/bin/env bash\nprintf '%s\\n' \"$*\"\n", encoding="utf-8"
        )
        fake_adb.chmod(0o755)
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        text = text.replace("server_port = 5037", "server_port = 5041", 1)
        config_path = self.write_config(text)
        result = subprocess.run(
            [str(ADB_WRAPPER), "-s", "test-device", "shell", "ls", "/sdcard/"],
            env={**os.environ, "SPATIALSTUDIO_CONFIG_PATH": str(config_path), "ADB_PATH": str(fake_adb)},
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "-P 5041 -s test-device shell ls /sdcard/")


if __name__ == "__main__":
    unittest.main(verbosity=2)
