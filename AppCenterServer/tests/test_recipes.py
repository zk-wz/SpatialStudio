import copy
import importlib.util
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipe_path import version_lock_path
from recipes import APPS, client_documents, recipe, selection, supply_audit_registry, validate_entry_versions, write, build_inputs

spec = importlib.util.spec_from_file_location('imv_source_check', APPS / 'imv/check-source.py')
source_check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(source_check)


class RecipeTest(unittest.TestCase):
    def test_windows_game_download_requires_explicit_wine_capability(self):
        registry, catalog = client_documents(APPS / 'client-versions/1.0.56.json')
        row = next(r for r in registry['apps'] if r['desktopId'] == 'spatialstudio-pvz-fusion.desktop')
        self.assertEqual([dict(capability='wine', minVersion='261112-3')], row['prerequisites'])
        self.assertEqual('pvz-fusion', row['packageName'])
        self.assertEqual(['Game'], row['categories'])
        self.assertNotIn(row['desktopId'], {r['desktopId'] for r in catalog['localLaunchers']})
        self.assertNotIn(row['desktopId'], {r['desktopId'] for r in catalog['builtinApps']})
        self.assertNotIn('pvz-fusion', json.loads((APPS / 'client-versions/1.0.56.json').read_text())['initialApps'])
        _, _, lock = recipe('pvz-fusion', '4.1')
        self.assertEqual('windows', lock['mode'])
        self.assertEqual('user-provided', lock['source']['provenance'])

    def test_default_build_selection_provides_initial_apps_and_all_file_roles(self):
        defaults = json.loads((APPS / 'defaults.json').read_text())
        self.assertEqual(1, defaults['schemaVersion'])
        path = ROOT / defaults['selection']
        self.assertEqual(APPS / 'client-versions', path.parent)
        selected = json.loads(path.read_text())
        self.assertEqual({'firefox', 'imv', 'org.xfce.mousepad'}, set(selected['initialApps']))
        registry, _ = client_documents(path)
        self.assertEqual({'imv.desktop', 'spatialstudio-player.desktop', 'org.xfce.mousepad.desktop', 'spatialstudio-files.desktop', 'firefox.desktop'},
                         {r['desktopId'] for r in registry['desktopIntegration']['handlers']})

        _, catalog = client_documents(path)
        files = next(r for r in catalog['builtinApps'] if r['desktopId'] == 'spatialstudio-files.desktop')
        self.assertEqual('host-files', files['backend'])
        self.assertEqual('spatialstudio-files.desktop', catalog['recommendationOrder'][0])
        self.assertNotIn('spatialstudio-files', {r['packageName'] for r in registry['apps']})

    def test_offline_client_keeps_management_constraints_but_no_download_offers(self):
        selected, launches = client_documents(ROOT / json.loads((APPS / 'defaults.json').read_text())['selection'])
        output = Path(self.temp.name) / 'generated'
        subprocess.run([sys.executable, '-B', APPS / 'tools/generate_client.py', '--output', output], check=True)
        registry = json.loads((output / 'package-manager/candidate-apps.json').read_text())
        catalog = json.loads((output / 'app-assets/appcenter/public-catalog.json').read_text())

        self.assertEqual('offline', catalog['releaseId'])
        self.assertEqual([], catalog['apps'])
        self.assertEqual([], catalog['files'])
        self.assertEqual([{k: v for k, v in row.items() if k not in ('name', 'iconResource')}
                          for row in selected['apps']], registry['apps'])
        self.assertEqual([], registry['desktopIntegration']['environments'])

        curated = json.loads((output / 'app-catalog/curated-catalog.json').read_text())
        translations = json.loads((output / 'app-catalog/catalog-translations.json').read_text())
        host = launches['builtinApps'] + selected['entryPolicy']['visibleEntries']
        host_ids = {row['desktopId'] for row in host + launches['localLaunchers']}
        self.assertEqual(launches['builtinApps'], curated['builtinApps'])
        self.assertEqual({row['desktopId'] for row in host}, {row['desktopId'] for row in curated['presentations']})
        for key in ('apps', 'storeOpenPolicies'):
            self.assertLessEqual({row['desktopId'] for row in curated[key]}, host_ids)
        self.assertLessEqual(set(curated['recommendationOrder']), host_ids)
        for rows in translations.values():
            self.assertLessEqual(set(rows), host_ids)

    def test_standard_desktop_environments_come_from_the_same_launch_contract(self):
        registry, catalog = client_documents(APPS / 'client-versions/1.0.46.json')
        row = next(r for r in registry['desktopIntegration']['environments'] if r['desktopId'] == 'firefox.desktop')
        launcher = next(r for r in catalog['apps'] if r['desktopId'] == row['desktopId'])
        assignments = dict(value.split('=', 1) for value in launcher['execOverride'][1:] if '=' in value)
        self.assertEqual(assignments, row['environment'])
        self.assertEqual(next(r['version'] for r in registry['apps'] if r['desktopId'] == row['desktopId']), row['version'])
        self.assertEqual({'imv.desktop', 'spatialstudio-player.desktop', 'org.xfce.mousepad.desktop', 'thunar.desktop', 'firefox.desktop'},
                         {r['desktopId'] for r in registry['desktopIntegration']['handlers']})

    def test_compiled_store_metadata_matches_selected_download_identities(self):
        registry, catalog = client_documents(APPS / 'client-versions/1.0.39.json')
        expected = {r['desktopId']: r for r in registry['apps']}
        self.assertEqual(set(expected), {r['desktopId'] for r in catalog['apps']})
        for row in catalog['apps']:
            client = expected[row['desktopId']]
            for field in ('appId', 'packageName', 'homepage', 'license'):
                self.assertEqual(client[field], row[field])
        self.assertNotIn('spatialdesktop-terminal.desktop', expected)

    def test_software_version_display_does_not_change_exact_install_version_or_build_inputs(self):
        registry, catalog = client_documents(APPS / 'client-versions/1.0.29.json')
        firefox = next(r for r in registry['apps'] if r['appId'] == 'firefox')
        display = next(r for r in catalog['presentations'] if r['desktopId'] == 'firefox.desktop')
        self.assertEqual('157.0.1-2', firefox['version'])
        self.assertEqual('157.0.1-2', display['version'])
        self.assertEqual('157.0.1', display['softwareVersions']['157.0.1-2'])
        self.assertEqual('157.0', display['softwareVersions']['157.0-2'])
        app = json.loads((APPS / 'firefox/app.json').read_text())
        expected = build_inputs(app)
        app['display'][0]['softwareVersions'] = {'157.0.1-2': '157.0.1'}
        self.assertEqual(expected, build_inputs(app))

    def test_host_builtin_has_no_download_or_linux_entry_policy(self):
        before, _ = client_documents(APPS / 'client-versions/1.0.15.json')
        registry, catalog = client_documents(APPS / 'client-versions/1.0.17.json')
        self.assertEqual(before, registry)
        self.assertEqual('host-media', catalog['builtinApps'][0]['backend'])
        self.assertIn('spatialstudio-player.desktop', catalog['recommendationOrder'])
        self.assertEqual('1.0.0', next(r for r in catalog['presentations'] if r['desktopId'] == 'spatialstudio-player.desktop')['version'])
        value = json.loads((APPS / 'client-versions/1.0.17.json').read_text())
        value['clientVersion'] = '1.0.0'
        value['builtinApps'].append(copy.deepcopy(value['builtinApps'][0]))
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, 'Host入口'):
            client_documents(self.path, self.root)


    def test_chromium_special_edition_keeps_verified_profile_and_single_entry(self):
        registry, catalog = client_documents(APPS / 'client-versions/chromium-codec-minimal.json')
        browser = [r for r in registry['apps'] if r['packageName'] == 'chromium']
        self.assertEqual(1, len(browser))
        self.assertEqual('153.0.8010.36-5', browser[0]['version'])
        self.assertEqual('chromium-spatial-codec-r9-v1', browser[0]['launchProfileId'])
        self.assertNotIn('applicationDataPolicies', catalog)
        _, _, lock = recipe('chromium', '153.0.8010.36-5')
        self.assertEqual('source', lock['mode'])
        self.assertEqual(2, len(lock['patches']))
        self.assertFalse(any('0005' in row['file'] for row in lock['patches']))

    def test_removed_data_actions_are_not_generated_or_accepted(self):
        _, catalog = client_documents(APPS / 'client-versions/1.0.56.json')
        self.assertNotIn('applicationDataPolicies', catalog)
        path = self.root / 'gimp/app.json'
        app = json.loads(path.read_text())
        app['management']['dataPolicy'] = {}
        path.write_text(json.dumps(app))
        with self.assertRaisesRegex(ValueError, '应用数据清理已移除'):
            recipe('gimp', '3.2.6-2', self.root)

    def test_repository_dependency_locks_reject_unsafe_or_ambiguous_inputs(self):
        path = self.root / 'remmina/versions/1_1.4.43-3-rdp1.json'
        original = json.loads(path.read_text())
        invalid = [('name', '../freerdp'), ('filename', '../package.pkg.tar.xz'),
                   ('source', 'http://example.org/package.pkg.tar.xz'),
                   ('source', 'https://example.org/wrong.pkg.tar.xz'),
                   ('architecture', 'x86_64'), ('sha256', '0'), ('signatureSha256', '0'),
                   ('size', True), ('size', 0), ('license', []), ('license', [''])]
        for field, value in invalid:
            with self.subTest(field=field, value=value):
                changed = copy.deepcopy(original)
                changed['dependencies'][0][field] = value
                write(path, changed)
                with self.assertRaises(ValueError):
                    recipe('remmina', '1:1.4.43-3-rdp1', self.root)
        changed = copy.deepcopy(original)
        changed['dependencies'].append(changed['dependencies'][0])
        write(path, changed)
        with self.assertRaisesRegex(ValueError, '附加依赖'):
            recipe('remmina', '1:1.4.43-3-rdp1', self.root)

    def test_center_open_policy_preserves_file_launcher_and_binary_inputs(self):
        path = APPS / 'client-versions/1.0.4.json'
        registry, catalog = client_documents(path)
        self.assertEqual(['thunar.desktop', 'firefox.desktop'], catalog['recommendationOrder'][:2])
        self.assertEqual(['qq.desktop', 'com.moonlight_stream.Moonlight.desktop', 'org.remmina.Remmina.desktop'],
                         catalog['recommendationOrder'][-3:])
        self.assertEqual([], catalog['storeOpenPolicies'])
        self.assertEqual(['/usr/bin/imv'], next(a for a in catalog['apps'] if a['appId'] == 'imv')['execOverride'])
        self.assertEqual(client_documents(APPS / 'client-versions/1.0.3.json')[0]['apps'], registry['apps'])
        value = json.loads(path.read_text())
        value['clientVersion'] = '1.0.0'
        for invalid in [dict(desktopId='imv.desktop', packageName='vim', openFromCenter=False),
                        dict(desktopId='imv.desktop', packageName='imv', openFromCenter='false')]:
            value['storeOpenPolicies'] = [invalid]
            write(self.path, value)
            with self.assertRaisesRegex(ValueError, '打开策略'):
                client_documents(self.path, self.root)

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='app-recipes-test.')
        self.root = Path(self.temp.name) / 'apps'
        shutil.copytree(APPS, self.root, ignore=shutil.ignore_patterns('workspace', '__pycache__'))
        self.path = self.root / 'client-versions/1.0.0.json'

    def tearDown(self):
        self.temp.cleanup()

    def test_runtime_recipe_has_no_card_and_is_selected_as_supply(self):
        value = json.loads(self.path.read_text())
        value['runtimeRecipes'] = [dict(recipe='glycin', version='2.1.5-6', packageName='glycin', packageVersion='2.1.5-6')]
        write(self.path, value)
        _, picks = selection(self.path, self.root)
        runtime = next(row for row in picks if row[1]['id'] == 'glycin')
        self.assertEqual([], runtime[3])
        registry, catalog = client_documents(self.path, self.root)
        self.assertNotIn('glycin', {row['packageName'] for row in registry['apps']})
        self.assertNotIn('glycin', {row['packageName'] for row in catalog['apps']})

    def test_runtime_recipe_rejects_identity_duplicates_and_application_entries(self):
        original = json.loads(self.path.read_text())
        runtime = dict(recipe='glycin', version='2.1.5-6', packageName='glycin', packageVersion='2.1.5-6')
        invalid = [dict(runtime, packageName='other'), dict(runtime, packageVersion='2.1.5-2'),
                   dict(recipe='imv', version='5.0.1', packageName='imv', packageVersion='5.0.1-4')]
        for row in invalid:
            value = dict(original, runtimeRecipes=[row]); write(self.path, value)
            with self.subTest(row=row), self.assertRaises(ValueError): selection(self.path, self.root)
        write(self.path, dict(original, runtimeRecipes=[runtime,runtime]))
        with self.assertRaises(ValueError): selection(self.path, self.root)

    def test_client_version_and_recommendation_order_are_local_and_follow_selection(self):
        _, catalog = client_documents(self.path, self.root)
        self.assertEqual('1.0.0', catalog['clientVersion'])
        self.assertEqual('libreoffice-writer.desktop', catalog['recommendationOrder'][0])
        self.assertIn('spatialdesktop-terminal.desktop', catalog['recommendationOrder'])
        self.assertNotIn('vim.desktop', catalog['recommendationOrder'])
        value = json.loads(self.path.read_text())
        value['apps'] = [row for row in value['apps'] if row['appId'] == 'imv']
        value['recommendationOrder'] = ['vim.desktop', 'imv.desktop']
        write(self.path, value)
        _, catalog = client_documents(self.path, self.root)
        self.assertEqual(['imv.desktop', 'spatialdesktop-terminal.desktop'], catalog['recommendationOrder'])
        value['recommendationOrder'] = ['imv.desktop', 'imv.desktop']
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '推荐顺序'):
            client_documents(self.path, self.root)

    def test_generated_client_binds_custom_package_version_to_local_launcher(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [row for row in value['apps'] if row['appId'] == 'imv']
        write(self.path, value)
        registry, catalog = client_documents(self.path, self.root)
        app = next(a for a in registry['apps'] if a['appId'] == 'imv')
        self.assertEqual('5.0.1-3', app['version'])
        self.assertEqual(['/usr/bin/imv'], next(a for a in catalog['apps'] if a['appId'] == 'imv')['execOverride'])
        self.assertEqual(['imv'], [row['appId'] for row in registry['apps']])
        self.assertEqual(['imv'], [row['appId'] for row in catalog['apps']])
        self.assertFalse(any(a['packageName'] == 'foot' for a in registry['apps']))

    def test_selection_changes_both_client_documents_and_keeps_suite_shared(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [p for p in value['apps'] if p['recipe'] == 'libreoffice']
        write(self.path, value)
        registry, catalog = client_documents(self.path, self.root)
        self.assertEqual(3, len(registry['apps']))
        self.assertEqual({'libreoffice-fresh'}, {a['packageName'] for a in registry['apps']})
        self.assertEqual({a['appId'] for a in registry['apps']}, {a['appId'] for a in catalog['apps']})

    def test_version_review_controls_client_state_and_defaults_to_unverified(self):
        value = json.loads(self.path.read_text())
        picks = {row['appId']: copy.deepcopy(row) for row in value['apps']}
        accepted = picks['org.xfce.mousepad']
        accepted['validation'] = 'verified'
        pending = picks['thunar']
        pending.pop('validation', None)
        value['apps'] = [accepted]
        write(self.path, value)
        before_registry, _ = client_documents(self.path, self.root)

        value['apps'].append(pending)
        write(self.path, value)
        pending_registry, catalog = client_documents(self.path, self.root)
        self.assertEqual({'org.xfce.mousepad': 'verified', 'thunar': 'unverified'},
                         {row['appId']: row['validation'] for row in catalog['apps']})
        self.assertEqual({'org.xfce.mousepad', 'thunar'},
                         {row['appId'] for row in pending_registry['apps']})
        self.assertEqual(before_registry['apps'][0], pending_registry['apps'][0])

        pending['validation'] = 'verified'
        write(self.path, value)
        reviewed_registry, catalog = client_documents(self.path, self.root)
        self.assertEqual(pending_registry, reviewed_registry)
        self.assertEqual({'org.xfce.mousepad': 'verified', 'thunar': 'verified'},
                         {row['appId']: row['validation'] for row in catalog['apps']})
        pending['validation'] = 'unverified'
        write(self.path, value)
        _, catalog = client_documents(self.path, self.root)
        self.assertEqual('unverified', next(row for row in catalog['apps'] if row['appId'] == 'thunar')['validation'])
        pending['validation'] = 'anything'
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '验证状态'):
            client_documents(self.path, self.root)

    def test_version_lock_filenames_distinguish_epochs_and_literal_escape_sequences(self):
        for version, filename in (
            ('1:0.41.0-6', '1_0.41.0-6.json'),
            ('1_0.41.0-6', '1__0.41.0-6.json'),
            ('a+b', 'a_plus_b.json'),
            ('a_plus_b', 'a__plus__b.json'),
            ('a:b', 'a_colon_b.json'),
            ('a_colon_b', 'a__colon__b.json'),
            ('1:2+rc_1', '1_2_plus_rc__1.json'),
        ):
            with self.subTest(version=version):
                self.assertEqual(self.root / 'versions' / filename, version_lock_path(self.root, version))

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

    def test_runtime_plugins_are_in_apk_install_targets_and_reject_drift(self):
        path = self.root / 'imv/app.json'
        row = json.loads(path.read_text())
        row['extraPackages'] = ['libvncserver']
        row['installExtraPackages'] = ['libvncserver']
        targets = ['imv', 'libvncserver', 'spatialdesktop-app-entries']
        row['management']['installPackages'] = targets
        row['management']['installArgv'] = ['pacman', '-Syu', '--'] + targets
        write(path, row)
        registry, _ = client_documents(self.path, self.root)
        self.assertEqual(['libvncserver'], next(a for a in registry['apps'] if a['appId'] == 'imv')['extraPackages'])
        row['management']['installArgv'].remove('libvncserver')
        write(path, row)
        with self.assertRaisesRegex(ValueError, '事务契约'):
            recipe('imv', '5.0.1', self.root)
        row['installExtraPackages'] = ['libvncserver', 'libvncserver']
        write(path, row)
        with self.assertRaisesRegex(ValueError, '无重复'):
            recipe('imv', '5.0.1', self.root)

    def test_supply_audit_covers_actual_input_packages_without_pending_recipes(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [p for p in value['apps'] if p['recipe'] == 'imv']
        write(self.path, value)
        rows = supply_audit_registry(self.path, self.root, package_names={'imv', 'mousepad'})['apps']
        self.assertEqual({'imv', 'org.xfce.mousepad'}, {row['appId'] for row in rows})

    def test_subset_keeps_full_input_audit_separate_from_client_launch_permission(self):
        value = json.loads(self.path.read_text())
        value['apps'] = [p for p in value['apps'] if p['recipe'] == 'imv']
        write(self.path, value)
        registry, catalog = client_documents(self.path, self.root)
        self.assertEqual(['imv'], [a['appId'] for a in registry['apps']])
        self.assertEqual(['imv'], [a['appId'] for a in catalog['apps']])
        audit = supply_audit_registry(self.path, self.root)['apps']
        audited_ids = {row['appId'] for row in audit}
        self.assertTrue({'imv', 'org.xfce.mousepad', 'thunar'}.issubset(audited_ids))
        self.assertEqual(len(audit), len(audited_ids))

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

    def test_missing_patch_or_compile_script_is_rejected(self):
        patch = self.root / 'imv/patches/0001-wheel-sensitivity.patch'
        patch.unlink()
        with self.assertRaisesRegex(ValueError, '补丁'): recipe('imv', '5.0.1', self.root)
        shutil.copyfile(APPS / 'imv/patches/0001-wheel-sensitivity.patch', patch)
        script = self.root / 'imv/compile.sh'
        script.unlink()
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

    def test_manual_display_copy_reaches_client_and_builtin_without_changing_binary_inputs(self):
        path = self.root / 'mousepad/app.json'
        app = json.loads(path.read_text())
        before = build_inputs(app)
        app['display'][0]['summary'] = '我编写的简介'
        app['display'][0]['usageInstructions'] = '第一行\n第二行'
        app['display'][0]['description'] = '管理员编辑的详细简介'
        app['display'][0]['name'] = 'Mousepad'
        app['display'][0]['communityClient'] = True
        app['display'][0]['launchNotice'] = '启动等待时间较长'
        write(path, app)
        _, catalog = client_documents(self.path, self.root)
        row = next(d for d in catalog['presentations'] if d['desktopId'] == 'org.xfce.mousepad.desktop')
        self.assertEqual('我编写的简介', row['summary'])
        self.assertEqual('管理员编辑的详细简介', row['description'])
        self.assertEqual('Mousepad', row['name'])
        self.assertTrue(row['communityClient'])
        self.assertEqual('启动等待时间较长', row['launchNotice'])
        self.assertNotIn('descriptionSources', row)
        self.assertEqual('第一行\n第二行', row['usageInstructions'])
        self.assertEqual('0.7.0-1', row['version'])
        self.assertEqual(before, build_inputs(app))
        self.assertTrue(any(d['desktopId'] == 'spatialdesktop-terminal.desktop' for d in catalog['presentations']))
        app['management']['removePackages'] = ['different-package']
        self.assertNotEqual(before, build_inputs(app))

    def test_entry_attributes_project_enabled_values_and_discard_disabled_parameters(self):
        path = self.root / 'mousepad/app.json'
        app = json.loads(path.read_text())
        inputs = build_inputs(app)
        attributes = {
            'windowResize': {'enabled': True, 'waylandAppId': 'org.xfce.mousepad'},
            'launchNotice': {'enabled': True, 'text': '启动等待时间较长'},
            'resourceIntensive': True,
        }
        app['display'][0]['attributes'] = attributes
        write(path, app)
        _, catalog = client_documents(self.path, self.root)
        desktop_id = 'org.xfce.mousepad.desktop'
        launch = next(row for row in catalog['apps'] if row['desktopId'] == desktop_id)
        display = next(row for row in catalog['presentations'] if row['desktopId'] == desktop_id)
        self.assertEqual({'waylandAppId': 'org.xfce.mousepad', 'mode': 'aspect-locked-fixed'}, launch['windowResize'])
        self.assertEqual('启动等待时间较长', display['launchNotice'])
        self.assertTrue(display['resourceIntensive'])
        self.assertEqual(inputs, build_inputs(app))

        attributes['windowResize']['enabled'] = False
        attributes['launchNotice']['enabled'] = False
        attributes['resourceIntensive'] = False
        write(path, app)
        _, catalog = client_documents(self.path, self.root)
        launch = next(row for row in catalog['apps'] if row['desktopId'] == desktop_id)
        display = next(row for row in catalog['presentations'] if row['desktopId'] == desktop_id)
        self.assertNotIn('windowResize', launch)
        self.assertEqual('', display['launchNotice'])
        self.assertFalse(display['resourceIntensive'])

    def test_display_copy_rejects_review_state_and_community_identity_in_intro(self):
        path = self.root / 'mousepad/app.json'
        app = json.loads(path.read_text())
        app['display'][0]['description'] = '功能待用户确认。'
        write(path, app)
        with self.assertRaisesRegex(ValueError, '测试或审核状态'): recipe('mousepad', '0.7.0-1', self.root)
        app['display'][0]['description'] = '社区提供的功能介绍。'
        app['display'][0]['communityClient'] = True
        app['display'][0]['summary'] = '非官方客户端'
        write(path, app)
        with self.assertRaisesRegex(ValueError, '仅在详情提示'): recipe('mousepad', '0.7.0-1', self.root)

    def test_usage_placeholders_and_display_identity_are_required(self):
        _, catalog = client_documents(self.path, self.root)
        self.assertTrue(all(row['summary'] and isinstance(row['usageInstructions'], str) for row in catalog['presentations']))
        self.assertEqual('', next(row for row in catalog['presentations'] if row['desktopId'] == 'org.xfce.mousepad.desktop')['usageInstructions'])
        path = self.root / 'imv/app.json'
        app = json.loads(path.read_text())
        del app['display'][0]['usageInstructions']
        write(path, app)
        with self.assertRaises(KeyError): recipe('imv', '5.0.1', self.root)
        app['display'][0]['usageInstructions'] = ''
        app['display'][0]['desktopId'] = 'unrelated.desktop'
        write(path, app)
        with self.assertRaisesRegex(ValueError, '覆盖'): recipe('imv', '5.0.1', self.root)

    def test_local_visible_entry_is_rejected_and_all_versions_only_expose_builtin_extras(self):
        for path in sorted((APPS / 'client-versions').glob('*.json')):
            registry, catalog = client_documents(path)
            self.assertEqual({'spatialdesktop-terminal.desktop'},
                             {row['desktopId'] for row in registry['entryPolicy']['visibleEntries']})
            managed = {row['desktopId'] for row in registry['apps']} | {'spatialdesktop-terminal.desktop'} | {row['desktopId'] for row in catalog.get('builtinApps', [])}
            self.assertEqual(managed, {row['desktopId'] for row in catalog['presentations']})
            self.assertEqual(managed | {r['desktopId'] for r in catalog.get('localLaunchers', [])}, set(catalog['recommendationOrder']))
            self.assertNotIn('vim.desktop', managed)
        manifest = json.loads(self.path.read_text())
        manifest['entryPolicy']['visibleEntries'].append(dict(
            desktopId='custom.desktop', iconResource='store_vim', reason='本地应用',
            packageName='vim', version='9.2.1046-1'))
        write(self.path, manifest)
        with self.assertRaisesRegex(ValueError, '额外展示入口'):
            client_documents(self.path, self.root)

    def test_description_is_bounded_text_and_can_be_cleared(self):
        path = self.root / 'mousepad/app.json'
        app = json.loads(path.read_text())
        for invalid in [None, 123, '字' * 1025]:
            app['display'][0]['description'] = invalid
            write(path, app)
            with self.assertRaisesRegex(ValueError, '详细简介'):
                recipe('mousepad', '0.7.0-1', self.root)
        app['display'][0]['description'] = ''
        write(path, app)
        _, catalog = client_documents(self.path, self.root)
        row = next(d for d in catalog['presentations'] if d['desktopId'] == 'org.xfce.mousepad.desktop')
        self.assertEqual('', row['description'])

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

    def test_manual_only_hidden_entry_does_not_require_official_supply(self):
        value = json.loads(self.path.read_text())
        value['entryPolicy']['entries'].append(dict(
            desktopId='manual.desktop', name='Manual', exec='manual', reason='仅命令行使用',
            packageName='mousepad', version='0.7.0-1', manualOnly=True))
        write(self.path, value)
        rows = value['entryPolicy']['entries'] + value['entryPolicy']['visibleEntries']
        packages = [dict(name=row['packageName'], version=row['version']) for row in rows
                    if row['packageName'] not in ('foot', 'mousepad')]
        validate_entry_versions(self.path, packages, self.root)
        value['entryPolicy']['entries'][-1]['manualOnly'] = False
        write(self.path, value)
        with self.assertRaisesRegex(ValueError, '不在冻结输入中'):
            validate_entry_versions(self.path, packages, self.root)
        value['entryPolicy']['entries'][-1].update(
            desktopId='org.xfce.mousepad.desktop', manualOnly=True)
        write(self.path, value)
        audit = supply_audit_registry(self.path, self.root, package_names={'mousepad'})
        self.assertEqual([], audit['apps'])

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
