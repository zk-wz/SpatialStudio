#!/usr/bin/env python3
"""Host-only tests for local configuration, ADB routing and GUI selection."""

from __future__ import annotations

import os
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest.mock import patch


REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = REPO_ROOT / "scripts"
sys.path.insert(0, str(SCRIPTS_DIR))

from lib.project_config import ConfigError, load_config, toolchain_values  # noqa: E402
from lib.emulator_gui import parent_wayland_socket, select_backend  # noqa: E402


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

    def test_windows_network_tools_are_optional_validated_and_independent_of_xserver(self):
        text = EXAMPLE_CONFIG.read_text()
        config = load_config(self.write_config(text))
        self.assertTrue(config.get('windows.network.ipconfig_executable').endswith('ipconfig.exe'))
        text = text.replace('[windows.network]', '[windows.unrecognized]')
        with self.assertRaises(ConfigError):
            load_config(self.write_config(text))

    def test_invalid_adb_mode_is_rejected(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8").replace(
            'mode = "windows"', 'mode = "unsupported"', 1
        )
        with self.assertRaisesRegex(ConfigError, "local 或 windows"):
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

    def test_windows_xserver_section_is_optional(self) -> None:
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        start = text.index("[windows.xserver]")
        end = text.index("[timeouts]")
        config = load_config(self.write_config(text[:start] + text[end:]))
        self.assertNotIn("windows", config.data)

    def test_gui_uses_resolved_wayland_socket_with_inherited_display(self) -> None:
        target = self.work_dir / "host-socket"
        alias = self.work_dir / "wayland-0"
        with socket.socket(socket.AF_UNIX) as server:
            server.bind(str(target))
            alias.symlink_to(target)
            environ = {"XDG_RUNTIME_DIR": str(self.work_dir), "WAYLAND_DISPLAY": alias.name}
            self.assertEqual(parent_wayland_socket(environ), target)
            self.assertEqual(select_backend(load_config(EXAMPLE_CONFIG), environ), "wayland")

    def test_gui_absolute_wayland_socket_does_not_require_runtime_dir(self) -> None:
        target = self.work_dir / "wayland-0"
        with socket.socket(socket.AF_UNIX) as server:
            server.bind(str(target))
            self.assertEqual(parent_wayland_socket({"WAYLAND_DISPLAY": str(target)}), target)

    def test_gui_explicit_windows_display_keeps_x11(self) -> None:
        target = self.work_dir / "wayland-0"
        with socket.socket(socket.AF_UNIX) as server:
            server.bind(str(target))
            environ = {"WAYLAND_DISPLAY": str(target)}
            for value in ("auto", "example.invalid:1.0"):
                text = EXAMPLE_CONFIG.read_text().replace('display = "inherit"', f'display = "{value}"')
                self.assertEqual(select_backend(load_config(self.write_config(text)), environ), "x11")

    def test_gui_missing_invalid_or_regular_file_socket_uses_x11(self) -> None:
        regular = self.work_dir / "not-a-socket"
        regular.write_text("regular file")
        for environ in (
            {},
            {"WAYLAND_DISPLAY": "wayland-0"},
            {"WAYLAND_DISPLAY": "wayland-0", "XDG_RUNTIME_DIR": "relative"},
            {"WAYLAND_DISPLAY": str(self.work_dir / "missing")},
            {"WAYLAND_DISPLAY": str(regular)},
            {"WAYLAND_DISPLAY": "invalid\nsocket"},
        ):
            with self.subTest(environ=environ):
                self.assertIsNone(parent_wayland_socket(environ))
                self.assertEqual(select_backend(load_config(EXAMPLE_CONFIG), environ), "x11")

    def test_gui_wayland_does_not_require_optional_xserver_section(self) -> None:
        text = EXAMPLE_CONFIG.read_text()
        config = load_config(self.write_config(text[:text.index("[windows.xserver]")] + text[text.index("[timeouts]"):]))
        target = self.work_dir / "wayland-0"
        with socket.socket(socket.AF_UNIX) as server:
            server.bind(str(target))
            self.assertEqual(select_backend(config, {"WAYLAND_DISPLAY": str(target)}), "wayland")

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

    def test_windows_adb_cold_start_can_take_more_than_two_seconds(self) -> None:
        ready = self.work_dir / "daemon-ready"
        fake_windows = self.work_dir / "windows-adb"
        fake_windows.write_text(
            f"#!{sys.executable}\nimport sys,time\nfrom pathlib import Path\n"
            f"if 'start-server' in sys.argv:\n time.sleep(3)\n Path({str(ready)!r}).touch()\n",
            encoding="utf-8",
        )
        fake_windows.chmod(0o755)
        fake_linux = self.work_dir / "linux-adb"
        fake_linux.write_text("#!/usr/bin/env bash\nprintf '%s\\n' \"$*\"\n", encoding="utf-8")
        fake_linux.chmod(0o755)
        stop = threading.Event()
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as server:
            server.bind(("127.0.0.1", 0))
            port = server.getsockname()[1]
            def serve() -> None:
                while not ready.exists():
                    if stop.wait(0.01):
                        return
                server.listen()
                server.settimeout(0.1)
                while not stop.is_set():
                    try:
                        client, _ = server.accept()
                        client.close()
                    except socket.timeout:
                        pass
            thread = threading.Thread(target=serve)
            thread.start()
            try:
                text = EXAMPLE_CONFIG.read_text().replace(
                    'linux_executable = "~/Android/Sdk/platform-tools/adb"', f'linux_executable = "{fake_linux}"', 1
                ).replace('windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"',
                          f'windows_executable = "{fake_windows}"', 1)
                text = text.replace('server_host = "auto"', 'server_host = "127.0.0.1"', 1)
                text = text.replace('server_port = 5037', f'server_port = {port}', 1)
                config_path = self.write_config(text)
                start = time.monotonic()
                result = subprocess.run([str(ADB_WRAPPER), "devices"],
                    env={**os.environ, "SPATIALSTUDIO_CONFIG_PATH": str(config_path)},
                    text=True, capture_output=True, timeout=15)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.strip(), f"-H 127.0.0.1 -P {port} devices")
                self.assertGreaterEqual(time.monotonic() - start, 3)
                self.assertLess(time.monotonic() - start, 15)
            finally:
                stop.set()
                thread.join(timeout=1)

    def test_local_adb_mode_uses_configured_linux_client_and_port(self) -> None:
        fake_adb = self.work_dir / "fake-adb"
        fake_adb.write_text(
            "#!/usr/bin/env bash\nprintf '%s\\n' \"$*\"\n", encoding="utf-8"
        )
        fake_adb.chmod(0o755)
        text = EXAMPLE_CONFIG.read_text(encoding="utf-8")
        text = text.replace('mode = "windows"', 'mode = "local"', 1)
        text = text.replace(
            'linux_executable = "~/Android/Sdk/platform-tools/adb"',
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
