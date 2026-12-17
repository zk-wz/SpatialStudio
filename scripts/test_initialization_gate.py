import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

import initialization_gate as gate
from lib.device_common import BASE_PACKAGE, PACKAGE


class InitializationGateSafetyTest(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.TemporaryDirectory(dir=gate.REPO_ROOT / 'tmp')
        self.addCleanup(self.work.cleanup)
        self.directory = Path(self.work.name)
        self.state = self.directory / 'run.json'
        self.apk = self.directory / 'candidate.apk'
        self.apk.write_bytes(b'fixture')
        self.adb = Mock()
        self.metadata = f"package: name='{gate.GATE_PACKAGE}' versionCode='1'\napplication-debuggable\n"

    def test_normal_or_release_apk_is_rejected_before_device_mutations(self):
        for metadata in [f"package: name='{pkg}'\napplication-debuggable\n" for pkg in (PACKAGE, BASE_PACKAGE)] + [self.metadata.replace('application-debuggable', '')]:
            with self.subTest(metadata=metadata), patch.object(gate, 'STATE', self.state), patch.object(gate, 'sdk_tool', return_value=Path('/unused/aapt2')), patch.object(gate.subprocess, 'check_output', return_value=metadata):
                with self.assertRaises(gate.DeviceError):
                    gate.prepare(self.adb, self.apk)
                self.adb.command.assert_not_called()
                self.assertFalse(self.state.exists())

    def test_existing_validation_install_is_preserved(self):
        self.adb.shell.return_value = 'package:/existing/base.apk'
        with patch.object(gate, 'STATE', self.state), patch.object(gate, 'sdk_tool', return_value=Path('/unused/aapt2')), patch.object(gate.subprocess, 'check_output', return_value=self.metadata):
            with self.assertRaises(gate.DeviceError):
                gate.prepare(self.adb, self.apk)
        self.adb.command.assert_not_called()
        self.assertFalse(self.state.exists())

    def test_cleanup_never_targets_normal_app_or_unowned_install(self):
        for state in [dict(package=PACKAGE, created=True), dict(package=BASE_PACKAGE, created=True),
                      dict(package=gate.GATE_PACKAGE, created=False), dict(package=gate.GATE_PACKAGE, created=True, cleaned=True)]:
            self.state.write_text(json.dumps(state))
            with patch.object(gate, 'STATE', self.state), self.assertRaises(gate.DeviceError):
                gate.cleanup(self.adb)
        self.adb.command.assert_not_called()
        self.adb.shell.assert_not_called()

    def test_cleanup_targets_only_the_owned_unique_package(self):
        self.state.write_text(json.dumps(dict(package=gate.GATE_PACKAGE, created=True)))
        with patch.object(gate, 'STATE', self.state), contextlib.redirect_stdout(io.StringIO()):
            gate.cleanup(self.adb)
        self.adb.command.assert_called_once_with(['uninstall', gate.GATE_PACKAGE], timeout=90)
        self.assertTrue(json.loads(self.state.read_text())['cleaned'])


if __name__ == '__main__':
    unittest.main()
