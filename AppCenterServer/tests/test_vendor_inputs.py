import copy
import importlib.util
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import recipe
from build_vendor import validate_lock

spec = importlib.util.spec_from_file_location('vendor_release', ROOT / 'AppCenterServer/scripts/build-release.py')
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class VendorInputsTest(unittest.TestCase):
    def setUp(self):
        self.directory, self.app, self.lock = recipe('linuxqq', '3.2.34-53644')
        self.receipt = dict(packageVersion=self.lock['packageVersion'],
                            filename=self.lock['package']['filename'], sha256='a' * 64, signatureSha256='b' * 64)
        self.artifacts = {'linuxqq': (self.receipt, self.directory / 'workspace/package')}

    def test_only_locked_packages_are_added_without_mutating_existing_rows(self):
        rows = [['extra', 'nss', '3.130-1', 'nss.pkg.tar.xz']]
        result, pins = release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])], self.artifacts)
        self.assertEqual(rows[0], result[0])
        self.assertEqual({'nss', 'linuxqq', 'gjs', 'js140', 'libdicom', 'openslide'}, {p[1] for p in result})
        self.assertEqual(1, len(rows))
        self.assertEqual(4, len(pins))

    def test_dependency_drift_and_published_byte_change_are_rejected(self):
        rows = [['extra', 'gjs', 'wrong-version', self.lock['dependencies'][1]['filename']]]
        with self.assertRaisesRegex(ValueError, '冻结输入版本'):
            release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])], self.artifacts)
        filename = self.receipt['filename']
        rows = [['vendor', 'linuxqq', self.receipt['packageVersion'], filename]]
        original = dict(files=[dict(filename=filename, sha256='c' * 64),
                               dict(filename=filename + '.sig', sha256='b' * 64)])
        with self.assertRaisesRegex(ValueError, '不可覆盖'):
            release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])], self.artifacts, original)
        with self.assertRaisesRegex(ValueError, '不可覆盖'):
            release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])],
                                     self.artifacts, dict(files=[]))

    def test_unsafe_inputs_rejected_but_legacy_signature_field_ignored(self):
        for mutation in ('source', 'path'):
            lock = copy.deepcopy(self.lock)
            if mutation == 'source': lock['source']['url'] = 'http://invalid.example/qq.deb'
            else: lock['package']['filename'] = '../escape.pkg.tar.xz'
            with self.assertRaises(ValueError): validate_lock(lock)
        lock = copy.deepcopy(self.lock)
        lock['dependencies'][0]['signatureSha256'] = 'ignored'
        validate_lock(lock)

    def test_explicit_vendor_revision_preserves_frozen_dependencies_and_old_rows(self):
        rows = [['vendor', 'linuxqq', 'old-1', 'old.pkg.tar.xz'],
                ['extra', 'nss', '3.130-1', 'nss.pkg.tar.xz']]
        original = dict(files=[])
        with self.assertRaisesRegex(ValueError, '版本漂移'):
            release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])],
                                     self.artifacts, original)
        result, _ = release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])],
                                            self.artifacts, original, ['linuxqq'])
        self.assertEqual(['vendor', 'linuxqq', self.receipt['packageVersion'], self.receipt['filename']], result[0])
        self.assertEqual(rows[1], result[1])
        self.assertEqual('old-1', rows[0][2])
        rows.append(['extra', 'gjs', 'wrong-version', self.lock['dependencies'][1]['filename']])
        with self.assertRaisesRegex(ValueError, '冻结输入版本'):
            release.binary_additions(rows, [(self.directory, self.app, self.lock, ['qq'])],
                                     self.artifacts, original, ['linuxqq'])

    def test_explicit_revision_rejects_same_version_or_filename_and_unused_updates(self):
        for version, filename in [('old-1', self.receipt['filename']),
                                  (self.receipt['packageVersion'], 'old.pkg.tar.xz')]:
            with self.subTest(version=version, filename=filename):
                with self.assertRaisesRegex(ValueError, '版本漂移'):
                    release.binary_additions([['vendor', 'linuxqq', version, filename]],
                        [(self.directory, self.app, self.lock, ['qq'])], self.artifacts, dict(files=[]), ['linuxqq'])
        with self.assertRaisesRegex(ValueError, '显式厂商升级'):
            release.binary_additions([], [(self.directory, self.app, self.lock, ['qq'])],
                                     self.artifacts, dict(files=[]), ['unknown'])


if __name__ == '__main__':
    unittest.main()
