from pathlib import Path
import shutil
import subprocess
import unittest


class GeckoContextScriptTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which('node'), '共享Gecko模块检查需要Node.js')
    def test_privileged_window_context_contract(self):
        source = Path(__file__).with_name('test_gecko_window_context.mjs')
        result = subprocess.run([shutil.which('node'), '--test', str(source)],
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
