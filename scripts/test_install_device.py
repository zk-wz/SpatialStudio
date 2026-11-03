"""The install-only CLI must never start the application."""
import contextlib
import io
import unittest
from unittest.mock import Mock, patch
import install_device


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


if __name__ == '__main__':
    unittest.main()
