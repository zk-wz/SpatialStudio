"""Exercise the actual native Arch mount namespace, UID, capabilities and cleanup."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
RUNNER = ROOT / 'scripts/run-arch-native-linux.sh'


class ArchNativeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if not (ROOT / 'tools/arch-host/usr/bin/setpriv').is_file():
            raise unittest.SkipTest('project Arch toolchain is not installed')
        result = subprocess.run(['unshare', '--user', '--map-current-user', '--mount', 'true'], capture_output=True)
        if result.returncode:
            raise unittest.SkipTest('host user/mount namespaces unavailable')

    def test_real_uid_fixed_work_path_arguments_and_empty_capabilities(self):
        mountpoint = ROOT / 'tools/arch-host/work'
        original = mountpoint.stat()
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as name:
            directory = Path(name)
            script = directory / 'probe.sh'
            script.write_text('id -u\npwd\nawk \'/^CapEff:|^CapBnd:|^CapAmb:/ {print $2}\' /proc/self/status\nprintf "%s\\n" "$1"\ntest -f "$0"\n')
            result = subprocess.run([str(RUNNER), str(script.relative_to(ROOT)), 'argument with spaces'], capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual([str(os.getuid()), '/work', '0000000000000000', '0000000000000000', '0000000000000000', 'argument with spaces'], result.stdout.splitlines())
        after = mountpoint.stat()
        self.assertEqual((original.st_dev, original.st_ino, original.st_mode), (after.st_dev, after.st_ino, after.st_mode))
        self.assertFalse(os.path.ismount(mountpoint))

    def test_failed_build_exit_is_preserved_and_outside_script_is_rejected(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as name:
            script = Path(name) / 'failure.sh'
            script.write_text('exit 41\n')
            result = subprocess.run([str(RUNNER), str(script.relative_to(ROOT))], capture_output=True)
            self.assertEqual(41, result.returncode)
        result = subprocess.run([str(RUNNER), '../outside.sh'], capture_output=True)
        self.assertNotEqual(0, result.returncode)


if __name__ == '__main__':
    unittest.main()
