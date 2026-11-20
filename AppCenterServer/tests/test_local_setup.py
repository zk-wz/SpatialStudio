import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
(ROOT / 'tmp').mkdir(exist_ok=True)
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
from local_setup import warn_missing


class AvailabilityTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='supply-availability.')
        self.work = Path(self.temp.name)
        self.manifest = self.work / 'manifest.json'
        self.rows = [dict(packageName=name, version='1-1', filename=name + '-1-1-aarch64.tar.gz', size=1)
                     for name in ('alpha', 'beta')]
        self.manifest.write_text(json.dumps(dict(bundles=self.rows)))
        work = self.work
        class Config:
            data = dict(appcenter_files={}, appcenter={})
            def get(self, field):
                return {'appcenter.release_id': 'local', 'appcenter_files.device_base_url': 'https://localhost'}[field]
            def path_value(self, field): return work / ('packages' if field == 'appcenter_files.data_dir' else 'catalog')
        self.config = Config()

    def tearDown(self):
        self.temp.cleanup()

    def test_empty_supply_reports_each_download_target_on_its_own_line(self):
        with self.assertLogs(level='WARNING') as logs:
            warn_missing(self.config, str(self.manifest))
        self.assertEqual(len(logs.records), 2)
        for row, record in zip(self.rows, logs.records):
            self.assertIn('缺少安装包：' + row['packageName'], record.getMessage())
            self.assertIn('--package ' + row['packageName'], record.getMessage())
            self.assertNotIn('\n', record.getMessage())

    def test_partial_supply_only_reports_missing_packages(self):
        folder = self.work / 'packages/local'
        folder.mkdir(parents=True)
        (folder / self.rows[0]['filename']).write_bytes(b'x')
        with self.assertLogs(level='WARNING') as logs:
            warn_missing(self.config, str(self.manifest))
        self.assertEqual(len(logs.records), 1)
        self.assertIn('--package beta', logs.records[0].getMessage())

    def test_catalog_uses_actual_download_routes_across_releases(self):
        folder = self.work / 'packages/previous'
        folder.mkdir(parents=True)
        alpha, beta = self.rows
        (folder / alpha['filename']).write_bytes(b'x')
        (folder / beta['filename']).write_bytes(b'xx')
        catalog = self.work / 'catalog/releases/local'
        catalog.mkdir(parents=True)
        rows = [dict(alpha, parts=[dict(size=1, urls=['https://localhost/files/previous/' + alpha['filename']])]),
                dict(beta, url='https://localhost/files/previous/' + beta['filename'])]
        (catalog / 'catalog.json').write_text(json.dumps(dict(files=rows)))
        with patch('local_setup.report_selection'), self.assertLogs(level='WARNING') as logs:
            warn_missing(self.config, str(self.manifest))
        self.assertEqual(len(logs.records), 1)
        self.assertIn('--package beta', logs.records[0].getMessage())

    def test_missing_diagnostics_manifest_is_only_a_warning(self):
        with self.assertLogs(level='WARNING'):
            warn_missing(self.config, str(self.work / 'missing.json'))

    def cli(self, *args):
        missing = self.work / 'absent-config.toml'
        result = subprocess.run([sys.executable, str(ROOT / 'AppCenterServer/scripts/bootstrap-local.py'), *args],
                                env=dict(os.environ, SPATIALSTUDIO_CONFIG_PATH=str(missing)),
                                capture_output=True, text=True, timeout=10)
        self.assertFalse(missing.exists())
        return result

    def test_list_needs_neither_configuration_nor_download(self):
        result = self.cli('--list')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('imv\t', result.stdout)
        self.assertIn('--package', result.stdout)

    def test_no_target_only_lists_packages(self):
        result = self.cli()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('selection=', result.stdout)

    def test_unknown_target_fails_before_configuration_or_download(self):
        result = self.cli('--package', 'nonexistent-package')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('清单不包含指定包', result.stderr)
