import copy
import hashlib
import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / 'AppCenterServer/apps/tools'
sys.path.insert(0, str(TOOLS))
from user_defaults import SCRIPT, DEPENDENCIES, validate_defaults, stage_defaults

spec = importlib.util.spec_from_file_location('installed_user_defaults', SCRIPT)
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)


class UserDefaultsTest(unittest.TestCase):
    policy = {'id': 'disable-serial-v1', 'path': '.config/tabby/config.yaml',
              'appendStringLists': {'pluginBlacklist': ['serial']}}

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temp.cleanup)
        self.home = Path(self.temp.name)
        self.file = self.home / self.policy['path']

    def write(self, text):
        self.file.parent.mkdir(parents=True, exist_ok=True)
        self.file.write_text(text)

    def test_fresh_install_creates_private_user_config_and_marker(self):
        self.assertEqual('initialized', runtime.apply(self.home, self.policy))
        self.assertEqual({'pluginBlacklist': ['serial']}, runtime.yaml.safe_load(self.file.read_text()))
        self.assertEqual(0o600, self.file.stat().st_mode & 0o777)
        self.assertTrue((self.file.parent / '.spatialdesktop-defaults-disable-serial-v1').is_file())

    def test_existing_profiles_and_yaml_scalar_spelling_remain_byte_identical(self):
        body = '# user preferences\nprofiles:\n  - name: "on"\n    options: {host: test.invalid, port: 22}\nappearance: {opacity: 0.7}\n'
        self.write(body)
        runtime.apply(self.home, self.policy)
        self.assertTrue(self.file.read_text().startswith(body))

    def test_both_list_styles_merge_without_duplicate_or_losing_other_keys(self):
        for content in ['pluginBlacklist: [local, "another"] # keep\nprofiles: []\n',
                        'pluginBlacklist:\n  - local\n  - another\nprofiles: []\n',
                        'pluginBlacklist:\n- local\n- another\nprofiles: []\n',
                        'pluginBlacklist: null\nprofiles: []\n']:
            with self.subTest(content=content):
                merged = runtime.append_lists(content, self.policy['appendStringLists'])
                values = runtime.yaml.safe_load(merged)
                self.assertEqual([], values['profiles'])
                expected = ['serial'] if 'null' in content else ['local', 'another', 'serial']
                self.assertEqual(expected, values['pluginBlacklist'])
                self.assertEqual(merged, runtime.append_lists(merged, self.policy['appendStringLists']))

    def test_upgrade_respects_user_reenable_and_reset_reapplies_default(self):
        runtime.apply(self.home, self.policy)
        self.file.write_text('pluginBlacklist: []\nprofiles: []\n')
        self.assertEqual('preserved', runtime.apply(self.home, self.policy))
        self.assertEqual([], runtime.yaml.safe_load(self.file.read_text())['pluginBlacklist'])
        self.file.unlink()
        self.assertEqual('initialized', runtime.apply(self.home, self.policy))

    def test_invalid_or_ambiguous_yaml_does_not_change_file_or_write_marker(self):
        for body in ['pluginBlacklist: [\n', 'pluginBlacklist: {}\n',
                     'pluginBlacklist: []\npluginBlacklist: [local]\n',
                     'base: &names [local]\npluginBlacklist: *names\n',
                     'pluginBlacklist: &names [local]\nother: *names\n',
                     'base: &base {pluginBlacklist: [local]}\n<<: *base\n']:
            with self.subTest(body=body):
                self.write(body)
                with self.assertRaises(Exception): runtime.apply(self.home, self.policy)
                self.assertEqual(body, self.file.read_text())
                self.assertFalse((self.file.parent / '.spatialdesktop-defaults-disable-serial-v1').exists())

    def test_config_and_parent_symlinks_are_not_followed(self):
        other = self.home / 'other'
        other.write_text('do not modify\n')
        self.file.parent.mkdir(parents=True)
        self.file.symlink_to(other)
        with self.assertRaises(Exception): runtime.apply(self.home, self.policy)
        self.assertEqual('do not modify\n', other.read_text())
        self.file.unlink()
        (self.file.parent / '.spatialdesktop-defaults.lock').unlink()
        self.file.parent.rmdir()
        self.file.parent.symlink_to(self.home, target_is_directory=True)
        with self.assertRaises(Exception): runtime.apply(self.home, self.policy)

    def test_oversized_config_and_path_traversal_are_rejected(self):
        self.write('x' * (runtime.LIMIT + 1))
        with self.assertRaises(Exception): runtime.apply(self.home, self.policy)
        p = copy.deepcopy(self.policy)
        p['path'] = '.config/../outside.yaml'
        with self.assertRaises(Exception): runtime.apply(self.home, p)
        self.assertFalse((self.home / 'outside.yaml').exists())

    def test_package_contains_locked_helper_policy_and_install_upgrade_hook(self):
        locked = {'schemaVersion': 1, 'scriptSha256': hashlib.sha256(SCRIPT.read_bytes()).hexdigest(), **self.policy}
        lock = {'userDefaults': locked, 'build': {'depends': DEPENDENCIES}}
        stage = self.home / 'stage'
        stage.mkdir()
        stage_defaults(stage, {'packageName': 'tabby-terminal'}, lock)
        hook = (stage / 'usr/share/libalpm/hooks/95-tabby-terminal-user-defaults.hook').read_text()
        self.assertIn('When = PostTransaction\n', hook)
        self.assertIn('Operation = Upgrade\n', hook)
        self.assertIn('Target = tabby-terminal\n', hook)
        self.assertEqual(self.policy, json.loads((stage / 'usr/share/tabby-terminal/spatialdesktop-user-defaults.json').read_text()))
        self.assertEqual(SCRIPT.read_bytes(), (stage / 'usr/lib/tabby-terminal/spatialdesktop-user-defaults').read_bytes())
        locked['scriptSha256'] = '0' * 64
        with self.assertRaises(ValueError): validate_defaults(lock)


if __name__ == '__main__':
    unittest.main()
