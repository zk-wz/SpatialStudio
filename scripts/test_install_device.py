"""Installing one variant must not stop, launch or uninstall its neighbor."""
import contextlib
import io
import unittest
from pathlib import Path
from subprocess import CompletedProcess
from unittest.mock import Mock, patch
import install_device
from lib.device_common import Adb, DeviceError, Transport


class InstallOnlyTest(unittest.TestCase):
    def test_no_launch_installs_without_starting_app(self):
        adb = Mock(serial='fixture')
        adb.install_apk.return_value = False
        with patch('sys.argv', ['install_device.py', '--no-launch']), patch.object(install_device.Adb, 'connect', return_value=adb), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, install_device.main())
        adb.install_apk.assert_called_once()
        adb.start_app.assert_not_called()
        adb.launch_app.assert_not_called()

    def test_default_install_still_starts_app(self):
        adb = Mock(serial='fixture')
        adb.install_apk.return_value = False
        with patch('sys.argv', ['install_device.py']), patch.object(install_device.Adb, 'connect', return_value=adb), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, install_device.main())
        adb.install_apk.assert_called_once()
        adb.start_app.assert_called_once()

    def test_installer_targets_only_the_selected_package(self):
        for config, package in (("Debug", "com.zkwz.spatialstudio.debug"), ("Release", "com.zkwz.spatialstudio")):
            adb = Adb(Path("adb"), Transport("fixture"))
            with self.subTest(config=config), patch("sys.argv", ["install_device.py", "--configuration", config]), \
                 patch.object(Adb, "connect", return_value=adb), patch.object(install_device, "require_release_keystore"), \
                 patch.object(install_device, "apk_path", return_value=Path(__file__)), \
                 patch.object(adb, "command", return_value=CompletedProcess([], 0, "Success", "")) as command, \
                 contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(0, install_device.main())
                install, stop, start = [call.args[0] for call in command.call_args_list]
                self.assertEqual(install[install.index("--pkg") + 1], package)
                self.assertEqual(stop, ["shell", f"am force-stop --user current {package}"])
                self.assertEqual(start, ["shell", f"am start -n {package}/com.zkwz.spatialstudio.platform.LaunchActivity"])

    def test_signature_conflict_cannot_remove_the_other_variant(self):
        adb = Adb(Path("adb"), Transport("fixture"))
        conflict = CompletedProcess([], 1, "", "INSTALL_FAILED_UPDATE_INCOMPATIBLE")
        ok = CompletedProcess([], 0, "Success", "")
        with patch.object(adb, "command", side_effect=[conflict, ok, ok]) as command:
            self.assertTrue(adb.install_apk(Path(__file__), allow_data_reset=True))
            self.assertEqual(command.call_args_list[1].args[0], ["uninstall", "com.zkwz.spatialstudio.debug"])
        with patch.object(adb, "command", return_value=conflict) as command:
            with self.assertRaises(DeviceError):
                adb.install_apk(Path(__file__), allow_data_reset=False)
            self.assertEqual(command.call_count, 1)


if __name__ == '__main__':
    unittest.main()
