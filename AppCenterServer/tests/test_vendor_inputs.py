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

    def test_unsafe_source_and_signature_hash_are_rejected(self):
        for mutation in ('source', 'path', 'signature'):
            lock = copy.deepcopy(self.lock)
            if mutation == 'source': lock['source']['url'] = 'http://invalid.example/qq.deb'
            elif mutation == 'path': lock['package']['filename'] = '../escape.pkg.tar.xz'
            else: lock['dependencies'][0]['signatureSha256'] = 'invalid'
            with self.assertRaises(ValueError): validate_lock(lock)


if __name__ == '__main__':
    unittest.main()
