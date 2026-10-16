"""Check the standalone Chromium source supply without other pending app recipes."""
import hashlib
import json
from pathlib import Path
import sys
import unittest
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import client_documents, recipe

class ChromiumSupplyTest(unittest.TestCase):
    def test_single_minimal_entry_and_locked_source_inputs(self):
        registry, _ = client_documents(ROOT / 'AppCenterServer/apps/client-versions/chromium-codec-minimal.json')
        self.assertEqual(1, len(registry['apps']))
        browser = registry['apps'][0]
        self.assertEqual('153.0.8010.36-5', browser['version'])
        self.assertEqual('chromium-spatial-codec-r9-v1', browser['launchProfileId'])
        self.assertEqual('Chromium特供版', browser['name'])
        directory, app, lock = recipe('chromium', '153.0.8010.36-5')
        self.assertEqual('source', lock['mode'])
        self.assertEqual(2, len(lock['patches']))
        self.assertFalse(any('0005' in p['file'] for p in lock['patches']))
        for name, expected in lock['build']['inputs'].items():
            self.assertEqual(expected, hashlib.sha256((directory / name).read_bytes()).hexdigest(), name)
        launcher = (directory / 'chromium-launcher-minimal').read_text()
        self.assertNotIn('SPATIAL_VIDEO_SOFTWARE_PRESCALE', launcher)
        self.assertIn('/usr/lib/chromium/chrome', launcher)
        self.assertIn('/chromium-host-codec-r2', launcher)
        self.assertIn('Chromium', app['display'][0]['description'])
        self.assertEqual('特供版提升了解码能力，支持硬件解码', app['display'][0]['notice'])
        self.assertEqual(['.config/chromium-host-codec-r2', '.cache/chromium-host-codec-r2'], app['management']['dataPolicy']['homePaths'])

if __name__ == '__main__':
    unittest.main()
