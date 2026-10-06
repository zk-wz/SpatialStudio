import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import artifact_snapshot_compatible, digest, snapshot_preserves_inputs


def snapshot():
    return dict(rootfsAssetSha256='base', overlayAssetSha256='overlay', runtimeId='runtime',
                architecture='aarch64', packages=[dict(name='library', version='1-1',
                architecture='aarch64', filename='library.pkg.tar.xz')], files=[
                dict(filename='library.pkg.tar.xz', size=123, sha256='a' * 64),
                dict(filename='library.pkg.tar.xz.sig', size=64, sha256='b' * 64)])


class SnapshotReuseTest(unittest.TestCase):
    def test_added_application_preserves_old_build_inputs(self):
        old = snapshot()
        new = copy.deepcopy(old)
        new['packages'].append(dict(name='firefox', version='157.0-1', architecture='aarch64', filename='firefox.pkg.tar.xz'))
        new['files'].append(dict(filename='firefox.pkg.tar.xz', size=456, sha256='c' * 64))
        self.assertTrue(snapshot_preserves_inputs(old, new))

    def test_dependency_version_architecture_bytes_or_signature_change_is_rejected(self):
        old = snapshot()
        changes = [('packages', 'version', '2-1'), ('packages', 'architecture', 'any'),
                   ('packages', 'filename', 'other.pkg.tar.xz'), ('files', 'sha256', 'c' * 64),
                   ('files', 'size', 124)]
        for collection, field, value in changes:
            with self.subTest(collection=collection, field=field):
                new = copy.deepcopy(old)
                new[collection][0][field] = value
                self.assertFalse(snapshot_preserves_inputs(old, new))
        new = copy.deepcopy(old)
        new['files'][1]['sha256'] = 'd' * 64
        self.assertFalse(snapshot_preserves_inputs(old, new))

    def test_baseline_removal_and_duplicate_members_are_rejected(self):
        old = snapshot()
        for field in ('rootfsAssetSha256', 'overlayAssetSha256', 'runtimeId', 'architecture'):
            new = copy.deepcopy(old)
            new[field] = 'changed'
            self.assertFalse(snapshot_preserves_inputs(old, new))
        for collection in ('packages', 'files'):
            new = copy.deepcopy(old)
            new[collection].clear()
            self.assertFalse(snapshot_preserves_inputs(old, new))
            new = copy.deepcopy(old)
            new[collection].append(copy.deepcopy(new[collection][0]))
            self.assertFalse(snapshot_preserves_inputs(old, new))

    def test_data_only_entry_policy_revision_does_not_force_binary_rebuild(self):
        old = snapshot()
        old['packages'].append(dict(name='spatialdesktop-app-entries', version='1-1', architecture='any', filename='entries-old.pkg.tar.xz'))
        new = snapshot()
        new['packages'].append(dict(name='spatialdesktop-app-entries', version='2-1', architecture='any', filename='entries-new.pkg.tar.xz'))
        self.assertTrue(snapshot_preserves_inputs(old, new))

    def test_historical_receipt_requires_valid_catalog_signature_and_known_hash(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='snapshot-reuse.') as temp:
            root = Path(temp)
            old = root / 'old'; old.mkdir()
            current = root / 'current'; current.mkdir()
            key, public = root / 'key.pem', root / 'public.der'
            subprocess.run(['openssl', 'genpkey', '-algorithm', 'EC', '-pkeyopt', 'ec_paramgen_curve:P-256', '-out', str(key)], check=True, capture_output=True)
            subprocess.run(['openssl', 'pkey', '-in', str(key), '-pubout', '-outform', 'DER', '-out', str(public)], check=True, capture_output=True)
            (old / 'catalog.json').write_text(json.dumps(snapshot()))
            subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(key), '-out', str(old / 'catalog.sig'), str(old / 'catalog.json')], check=True, capture_output=True)
            class Config:
                def path_value(self, name):
                    return current if name == 'appcenter_build.source_release' else public
            receipt = dict(sourceSnapshotSha256=digest(old / 'catalog.json'))
            self.assertTrue(artifact_snapshot_compatible(receipt, Config(), snapshot(), 'different-current-hash'))
            (old / 'catalog.sig').write_bytes(b'invalid')
            with self.assertRaises(subprocess.CalledProcessError):
                artifact_snapshot_compatible(receipt, Config(), snapshot(), 'different-current-hash')
            receipt['sourceSnapshotSha256'] = 'f' * 64
            self.assertFalse(artifact_snapshot_compatible(receipt, Config(), snapshot(), 'different-current-hash'))


if __name__ == '__main__':
    unittest.main()
