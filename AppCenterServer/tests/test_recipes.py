import copy
import importlib.util
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import APPS, client_documents, recipe, selection, supply_audit_registry, validate_entry_versions, write

spec = importlib.util.spec_from_file_location('imv_source_check', APPS / 'imv/check-source.py')
source_check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(source_check)


class RecipeTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='app-recipes-test.')
        self.root = Path(self.temp.name) / 'apps'
        shutil.copytree(APPS, self.root, ignore=shutil.ignore_patterns('workspace', '__pycache__'))
        self.path = self.root / 'client-versions/1.0.0.json'

    def tearDown(self):
        self.temp.cleanup()

    def test_generated_client_binds_custom_package_version_to_local_launcher(self):
        registry, catalog = client_documents(self.path, self.root)
        app = next(a for a in registry['apps'] if a['appId'] == 'imv')
        self.assertEqual('5.0.1-3', app['version'])
        self.assertEqual(['/usr/bin/imv'], next(a for a in catalog['apps'] if a['appId'] == 'imv')['execOverride'])
        self.assertEqual(9, len(registry['apps']))
        self.assertEqual(9, len(catalog['apps']))
        self.assertFalse(any(a['packageName'] == 'foot' for a in registry['apps']))

    def test_selection_changes_both_client_documents_and_keeps_suite_shared(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [p for p in value['apps'] if p['recipe'] == 'libreoffice']
        write(self.path, value)
        registry, catalog = client_documents(self.path, self.root)
        self.assertEqual(3, len(registry['apps']))
        self.assertEqual({'libreoffice-fresh'}, {a['packageName'] for a in registry['apps']})
        self.assertEqual({a['appId'] for a in registry['apps']}, {a['appId'] for a in catalog['apps']})

    def test_unknown_version_does_not_fall_back_to_latest(self):
        with self.assertRaises(FileNotFoundError):
            recipe('imv', '99.0', self.root)

    def test_management_cannot_claim_commands_the_client_does_not_execute(self):
        path = self.root / 'imv/app.json'
        row = json.loads(path.read_text())
        row['management']['installPackages'].append('unrelated-package')
        write(path, row)
        with self.assertRaisesRegex(ValueError, '事务契约'):
            recipe('imv', '5.0.1', self.root)

    def test_subset_keeps_full_input_audit_separate_from_client_launch_permission(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [p for p in value['apps'] if p['recipe'] == 'imv']
        write(self.path, value)
        registry, catalog = client_documents(self.path, self.root)
        self.assertEqual(['imv'], [a['appId'] for a in registry['apps']])
        self.assertEqual(['imv'], [a['appId'] for a in catalog['apps']])
        self.assertEqual(9, len(supply_audit_registry(self.path, self.root)['apps']))

    def test_path_traversal_and_duplicate_selection_are_rejected(self):
        for name in ['../imv', '/imv', 'imv/other']:
            with self.assertRaises(ValueError): recipe(name, '5.0.1', self.root)
        value = json.loads(self.path.read_text())
        value['apps'].append(copy.deepcopy(value['apps'][0]))
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '重复'): selection(self.path, self.root)

    def test_unknown_entry_is_rejected(self):
        value = json.loads(self.path.read_text())
        value['apps'][0]['appId'] = 'not-reviewed'
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '未知'): selection(self.path, self.root)

    def test_modified_patch_or_compile_script_requires_new_version_lock(self):
        patch = self.root / 'imv/patches/0001-wheel-sensitivity.patch'
        patch.write_text(patch.read_text() + '\nchanged\n')
        with self.assertRaisesRegex(ValueError, '补丁'): recipe('imv', '5.0.1', self.root)
        shutil.copyfile(APPS / 'imv/patches/0001-wheel-sensitivity.patch', patch)
        script = self.root / 'imv/compile.sh'
        script.write_text(script.read_text() + '\nchanged\n')
        with self.assertRaisesRegex(ValueError, '编译脚本'): recipe('imv', '5.0.1', self.root)

    def test_each_supported_application_has_its_exact_package_version(self):
        value = json.loads(self.path.read_text())
        imv = next(row for row in value['apps'] if row['appId'] == 'imv')
        self.assertEqual('5.0.1-3', imv['version'])
        self.assertEqual('5.0.1', imv['recipeVersion'])
        imv['version'] = '5.0.1-99'
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '安装包版本'):
            client_documents(self.path, self.root)
        del imv['version']
        write(self.path, value)
        with self.assertRaises(KeyError): client_documents(self.path, self.root)

    def test_client_version_files_are_independent_and_match_filename(self):
        original = client_documents(self.path, self.root)
        second = self.root / 'client-versions/1.1.0.json'
        value = json.loads(self.path.read_text())
        value['clientVersion'] = '1.1.0'
        value['apps'] = [row for row in value['apps'] if row['appId'] == 'imv']
        value['entryPolicy']['version'] = '2.0.2-1'
        write(second, value)
        registry, launches = client_documents(second, self.root)
        self.assertEqual(['imv'], [row['appId'] for row in registry['apps']])
        self.assertEqual(['imv'], [row['appId'] for row in launches['apps']])
        self.assertEqual('2.0.2-1', registry['entryPolicy']['version'])
        self.assertEqual(original, client_documents(self.path, self.root))
        value['clientVersion'] = 'wrong'
        write(second, value)
        with self.assertRaisesRegex(ValueError, '文件名'): client_documents(second, self.root)

    def test_display_entry_versions_are_required_and_match_frozen_packages(self):
        value = json.loads(self.path.read_text())
        rows = value['entryPolicy']['entries'] + value['entryPolicy']['visibleEntries']
        packages = [{'name':row['packageName'], 'version':row['version']} for row in rows if row['packageName'] != 'foot']
        validate_entry_versions(self.path, packages, self.root)
        rows[0]['version'] = '1.0-1'
        write(self.path, value)
        with self.assertRaises((ValueError, FileNotFoundError)): validate_entry_versions(self.path, packages, self.root)
        del rows[0]['version']
        write(self.path, value)
        with self.assertRaises(KeyError): client_documents(self.path, self.root)

    def source(self):
        root = Path(self.temp.name) / 'source'
        (root / 'src').mkdir(parents=True)
        (root / 'doc').mkdir()
        (root / 'src/imv.c').write_text('''case IMV_EVENT_MOUSE_SCROLL:
        imv_viewport_zoom(imv->view, imv->current_image, IMV_ZOOM_MOUSE,
            x, y, -e->data.mouse_scroll.dy);
case IMV_EVENT_GESTURE_PINCH:
''')
        (root / 'src/viewport.c').write_text('pow(1.04, amount)')
        (root / 'src/viewport.h').write_text('double scale_factor')
        (root / 'doc/imv.5.txt').write_text('options')
        return root

    def test_upstream_scroll_configuration_requires_patch_reevaluation(self):
        source = self.source()
        self.assertEqual('applicable', source_check.check(source))
        (source / 'doc/imv.5.txt').write_text('wheel_sensitivity = factor')
        with self.assertRaisesRegex(ValueError, '配置'): source_check.check(source)

    def test_upstream_mouse_branch_or_zoom_api_drift_is_rejected(self):
        source = self.source()
        file = source / 'src/imv.c'
        file.write_text(file.read_text().replace('-e->data.mouse_scroll.dy', '-e->data.mouse_scroll.dy / 10'))
        with self.assertRaisesRegex(ValueError, '分支'): source_check.check(source)
