"""Verify one-shot execution and capture isolation without submitting GPU work."""
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
spec = importlib.util.spec_from_file_location('replay_control', HERE / 'device.py')
control = importlib.util.module_from_spec(spec)
spec.loader.exec_module(control)


class ControlTest(unittest.TestCase):
    def test_operation_budget_survives_restart(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as name:
            directory = Path(name)
            control.claim(directory, 'capture')
            with self.assertRaises(FileExistsError):
                control.claim(directory, 'capture')
            control.claim(directory, 'replay')
            with self.assertRaises(FileExistsError):
                control.claim(directory, 'replay')

    def test_only_explicit_test_content_is_selected(self):
        home = '/home/guest'
        guest = home + '/.cache/gpu-replay-20261018000000'
        config = control.configuration(guest)
        self.assertIn(home + '/' + control.MODEL, config['capture']['argv'])
        reload_config = control.configuration(guest, scenario='reload')
        self.assertNotIn(home + '/' + control.MODEL, reload_config['capture']['argv'])
        self.assertIn('--disable-autoexec', config['capture']['argv'])
        self.assertNotIn('--factory-startup', config['capture']['argv'])
        self.assertNotIn('TU_DEBUG', config['capture']['environment'])
        self.assertEqual(config['capture']['environment']['GFXRECON_CAPTURE_ENVIRONMENT'], '')
        self.assertIn('offscreen', config['replay']['argv'])
        self.assertEqual(config['replay']['argv'][config['replay']['argv'].index('--sgfs') + 1], '0')
        self.assertNotIn('VK_LAYER_LUNARG_gfxreconstruct', config['replay']['prepend']['VK_INSTANCE_LAYERS'])

    def test_guest_wrapper_preserves_process_environment_and_cannot_rerun(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as name:
            directory = Path(name)
            wrapper = directory / 'exec_guest.py'
            shutil.copyfile(HERE / 'exec_guest.py', wrapper)
            config = {'argv': [sys.executable, '-c', 'import os; print(os.getenv("REPLAY_TEST")); print(os.umask(0o077))'],
                      'prepend': {'REPLAY_TEST': 'scoped'}}
            (directory / 'info.json').write_text(json.dumps(config))
            env = dict(os.environ, REPLAY_TEST='original')
            first = subprocess.run([sys.executable, str(wrapper), 'info'], env=env, capture_output=True)
            self.assertEqual(first.returncode, 0)
            output = directory / 'info.stdout'
            self.assertEqual(output.read_text().splitlines(), ['scoped:original', '63'])
            self.assertEqual(output.stat().st_mode & 0o777, 0o600)
            second = subprocess.run([sys.executable, str(wrapper), 'info'], env=env, capture_output=True)
            self.assertNotEqual(second.returncode, 0)
            self.assertEqual(output.read_text().splitlines(), ['scoped:original', '63'])

if __name__ == '__main__':
    unittest.main()
