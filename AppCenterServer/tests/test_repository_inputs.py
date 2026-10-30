import copy
import importlib.util
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
from recipes import recipe

spec = importlib.util.spec_from_file_location('repository_release', ROOT / 'AppCenterServer/scripts/build-release.py')
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class RepositoryInputsTest(unittest.TestCase):
    def test_legacy_vendor_dependency_metadata_remains_compatible(self):
        _, _, lock = recipe('vscode', '1.140.0-4')
        dependency = lock['dependencies'][0]
        release.validate_dependency_metadata(dependency, dict(arch=['aarch64']), 1024)

    def test_repository_dependency_metadata_changes_are_rejected(self):
        d = self.dependency
        identity = dict(arch=[d['architecture']], license=d['license'])
        release.validate_dependency_metadata(d, identity, d['size'])
        for field, value in [('architecture', 'any'), ('size', d['size'] + 1), ('license', ['wrong'])]:
            with self.subTest(field=field):
                changed = dict(d, **{field: value})
                with self.assertRaisesRegex(ValueError, '架构、大小或许可'):
                    release.validate_dependency_metadata(changed, identity, d['size'])

    def setUp(self):
        self.directory, self.app, self.lock = recipe('remmina', '1:1.4.43-3-rdp1')
        self.pick = (self.directory, self.app, self.lock, ['remmina'])
        self.dependency = self.lock['dependencies'][0]

    def test_extension_preserves_existing_inputs_and_only_adds_locked_packages(self):
        rows = [['extra', 'unrelated', '1-1', 'unrelated.pkg.tar.xz']]
        result, pins = release.repository_additions(rows, [self.pick])
        self.assertEqual(rows, [result[0]])
        self.assertEqual({'unrelated', *[d['name'] for d in self.lock['dependencies']]}, {r[1] for r in result})
        self.assertEqual({d['name'] for d in self.lock['dependencies']}, set(pins))
        self.assertTrue(all(path.is_relative_to(self.directory / 'workspace') for _, path in pins.values()))

    def test_existing_dependency_version_drift_is_rejected(self):
        d = self.dependency
        with self.assertRaisesRegex(ValueError, '冻结输入版本'):
            release.repository_additions([['extra', d['name'], 'wrong', d['filename']]], [self.pick])

    def test_package_and_signature_byte_changes_are_rejected(self):
        d = self.dependency
        rows = [['extra', d['name'], d['version'], d['filename']]]
        files = [dict(filename=d['filename'] + suffix, sha256=d[field])
                 for suffix, field in [('', 'sha256'), ('.sig', 'signatureSha256')]]
        release.repository_additions(rows, [self.pick], dict(files=files))
        for index in (0, 1):
            with self.subTest(index=index):
                changed = copy.deepcopy(files)
                changed[index]['sha256'] = '0' * 64
                with self.assertRaisesRegex(ValueError, '已签字节'):
                    release.repository_additions(rows, [self.pick], dict(files=changed))
        with self.assertRaisesRegex(ValueError, '已签字节'):
            release.repository_additions(rows, [self.pick], dict(files=[]))

    def test_conflicting_recipe_pins_are_rejected(self):
        changed = copy.deepcopy(self.lock)
        changed['dependencies'][0]['sha256'] = '0' * 64
        other = (self.directory, self.app, changed, ['remmina'])
        with self.assertRaisesRegex(ValueError, '冲突依赖'):
            release.repository_additions([], [self.pick, other])

    def test_two_new_applications_share_added_dependencies_with_original_signatures(self):
        app = dict(self.app, packageName='another-app')
        lock = copy.deepcopy(self.lock)
        lock['package'] = dict(lock['package'], name='another-app', filename='another-app.pkg.tar.xz')
        other = (self.directory, app, lock, ['another-app'])
        result, pins = release.repository_additions([], [self.pick, other], dict(files=[]))
        self.assertEqual(len(result), len({row[1] for row in result}))
        self.assertEqual(self.dependency, pins[self.dependency['name']][0])

    def test_existing_recipes_remain_compatible_without_dependency_locks(self):
        lock = copy.deepcopy(self.lock)
        lock.pop('dependencies')
        rows = [['extra', 'unrelated', '1-1', 'unrelated.pkg.tar.xz']]
        result, pins = release.repository_additions(rows, [(self.directory, self.app, lock, ['remmina'])])
        self.assertEqual(rows, result)
        self.assertEqual({}, pins)

    def test_new_repository_application_adds_locked_primary_and_preserves_inputs(self):
        rows = [['core', 'unrelated', '1-1', 'unrelated.pkg.tar.xz']]
        result, pins = release.repository_additions(rows, [self.pick], dict(files=[]))
        primary = self.lock['package']
        self.assertEqual(rows[0], result[0])
        self.assertEqual(primary, pins[self.app['packageName']][0])
        self.assertEqual(1, len([r for r in result if r[1] == self.app['packageName']]))
        profile = dict(appId='new', desktopId='new.desktop', packageName=self.app['packageName'], launchProfileId='wayland-v1')
        release.validate_snapshot_profiles([profile], dict(apps=[]), {self.app['packageName']: self.lock})
        with self.assertRaises(ValueError):
            release.validate_snapshot_profiles([profile], dict(apps=[dict(profile, desktopId='old.desktop')]),
                                               {self.app['packageName']: self.lock})
