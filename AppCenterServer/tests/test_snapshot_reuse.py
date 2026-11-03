import copy
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
from recipes import artifact_snapshot_compatible, digest, snapshot_preserves_inputs
spec = importlib.util.spec_from_file_location('snapshot_release', ROOT / 'AppCenterServer/scripts/build-release.py')
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


def snapshot():
    return dict(rootfsVersion='base', environmentVersion='overlay', runtimeId='runtime',
                architecture='aarch64', packages=[dict(name='library', version='1-1',
                architecture='aarch64', filename='library.pkg.tar.xz')], files=[
                dict(filename='library.pkg.tar.xz', size=123, sha256='a' * 64),
                dict(filename='library.pkg.tar.xz.sig', size=64, sha256='b' * 64)])


class SnapshotReuseTest(unittest.TestCase):
    def test_new_standalone_source_is_added_without_replacing_signed_inputs(self):
        rows = [['core', 'library', '1-1', 'library.pkg.tar.xz']]
        lock = {'mode': 'source', 'build': {'newPackage': {}}, 'dependencies': []}
        lock['build']['newPackage'] = {'description': 'Source application'}
        app = {'packageName': 'new-app'}
        receipt = {'packageVersion': '1-1', 'filename': 'new-app.pkg.tar.xz',
                   'sha256': 'c' * 64, 'signatureSha256': 'd' * 64}
        result, pinned = release.binary_additions(rows, [(ROOT, app, lock, None)],
                                                  {'new-app': (receipt, ROOT)}, snapshot())
        self.assertEqual(rows[0], result[0])
        self.assertEqual(['vendor', 'new-app', '1-1', 'new-app.pkg.tar.xz'], result[1])
        self.assertEqual({}, pinned)
        original = snapshot()
        original['files'].extend([{'filename': receipt['filename'], 'sha256': 'e' * 64},
                                  {'filename': receipt['filename'] + '.sig', 'sha256': 'd' * 64}])
        with self.assertRaises(ValueError):
            release.binary_additions(result, [(ROOT, app, lock, None)], {'new-app': (receipt, ROOT)}, original)
        profile = {'appId': 'new-app', 'desktopId': 'new-app.desktop',
                   'packageName': 'new-app', 'launchProfileId': 'new-app-wayland'}
        release.validate_snapshot_profiles([profile], {'apps': []}, {'new-app': lock})
        previous = dict(profile, desktopId='another.desktop')
        with self.assertRaises(ValueError):
            release.validate_snapshot_profiles([profile], {'apps': [previous]}, {'new-app': lock})

    def test_exact_signed_source_package_can_be_republished(self):
        package = dict(name='qq', version='1-2', architecture='aarch64', filename='qq.pkg.tar.xz')
        receipt = dict(packageName='qq', packageVersion='1-2', architecture='aarch64',
                       filename='qq.pkg.tar.xz', size=123, sha256='a' * 64,
                       signatureSha256='b' * 64)
        catalog = dict(packages=[package], files=[
            dict(filename='qq.pkg.tar.xz', size=123, sha256='a' * 64),
            dict(filename='qq.pkg.tar.xz.sig', size=64, sha256='b' * 64)])
        self.assertTrue(release.artifact_in_signed_snapshot(receipt, catalog))
        for key, value in [('packageVersion', '1-3'), ('architecture', 'other')]:
            with self.subTest(key=key):
                self.assertFalse(release.artifact_in_signed_snapshot(dict(receipt, **{key: value}), catalog))

    def test_selected_package_uses_built_revision(self):
        rows = [['vendor', 'chromium', '153.0-5', 'chromium-153.0-5.pkg.tar.xz']]
        profile = dict(packageName='chromium', version='153.0-5')
        lock = dict(mode='binary', packageVersion='153.0-5', package=dict(version='153.0-1'))
        self.assertTrue(release.selected_package_available(rows, profile, lock))
        self.assertFalse(release.selected_package_available(rows, profile, dict(lock, packageVersion='153.0-6')))

    def test_source_build_uses_pinned_upstream_revision(self):
        rows = [['extra', 'firefox', '157.0-1', 'firefox-157.0-1.pkg.tar.xz']]
        profile = dict(packageName='firefox', version='157.0.1-2')
        lock = dict(mode='source', packageVersion='157.0.1-2', package=dict(version='157.0-1'))
        self.assertTrue(release.selected_package_available(rows, profile, lock))
        self.assertFalse(release.selected_package_available(rows, profile, dict(lock, mode='binary')))
        self.assertFalse(release.selected_package_available(rows, dict(profile, version='157.0-2'), lock))

    def test_policy_repack_accepts_only_its_pinned_previous_revision(self):
        rows = [['extra', 'firefox', '157.0.1-2', 'firefox.pkg.tar.xz']]
        profile = dict(packageName='firefox', version='157.0.1-3')
        lock = dict(mode='source', packageVersion='157.0.1-3', package=dict(version='157.0-1'),
                    repackFrom=dict(version='157.0.1-2'))
        self.assertTrue(release.selected_package_available(rows, profile, lock))
        self.assertFalse(release.selected_package_available(rows, profile, dict(lock, repackFrom=dict(version='157.0.1-1'))))
        self.assertFalse(release.selected_package_available(rows, profile, dict(lock, mode='binary')))

    def test_added_application_preserves_old_build_inputs(self):
        old = snapshot()
        new = copy.deepcopy(old)
        new['packages'].append(dict(name='firefox', version='157.0-1', architecture='aarch64', filename='firefox.pkg.tar.xz'))
        new['files'].append(dict(filename='firefox.pkg.tar.xz', size=456, sha256='c' * 64))
        self.assertTrue(snapshot_preserves_inputs(old, new))

    def test_dependency_version_architecture_bytes_or_signature_change_is_rejected(self):
        old = snapshot()
        changes = [('packages', 'version', '2-1'), ('packages', 'architecture', 'any'),
                   ('packages', 'filename', 'other.pkg.tar.xz')]
        for collection, field, value in changes:
            with self.subTest(collection=collection, field=field):
                new = copy.deepcopy(old)
                new[collection][0][field] = value
                self.assertFalse(snapshot_preserves_inputs(old, new))
        new = copy.deepcopy(old)
        new['files'][1]['sha256'] = 'd' * 64
        self.assertTrue(snapshot_preserves_inputs(old, new))

    def test_baseline_removal_and_duplicate_members_are_rejected(self):
        old = snapshot()
        for field in ('rootfsVersion', 'environmentVersion', 'runtimeId', 'architecture'):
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

    def test_receipt_compatibility_uses_environment_and_package_versions(self):
        current = snapshot()
        identity = {field: current[field] for field in ('rootfsVersion', 'environmentVersion', 'runtimeId', 'architecture')}
        packages = [{field: row[field] for field in ('name', 'version', 'architecture')} for row in current['packages']]
        receipt = dict(mode='binary', environment=identity, sourcePackages=packages)
        self.assertTrue(artifact_snapshot_compatible(receipt, current))
        self.assertTrue(release.prebuilt_baseline_compatible(receipt, current))
        current['files'][0]['sha256'] = 'different-local-build'
        self.assertTrue(artifact_snapshot_compatible(receipt, current))
        current['packages'][0]['version'] = '2-1'
        self.assertFalse(artifact_snapshot_compatible(receipt, current))
        self.assertFalse(release.prebuilt_baseline_compatible(dict(receipt, mode='source'), current))
        self.assertFalse(release.prebuilt_baseline_compatible(receipt, dict(current, architecture='other')))


if __name__ == '__main__':
    unittest.main()
