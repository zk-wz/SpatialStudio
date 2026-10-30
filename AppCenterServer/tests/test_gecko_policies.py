import copy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'apps/tools'))
from gecko_policies import stage_policies


class GeckoPoliciesTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.stage = Path(self.tmp.name)
        content = (json.dumps({'policies': {'DisableAppUpdate': True}}, indent=2) + '\n').encode()
        self.lock = {'build': {'installDirectory': 'usr/lib/example'}, 'geckoPolicies': {
            'schemaVersion': 1, 'path': 'usr/lib/example/distribution/policies.json',
            'policies': {'DisableAppUpdate': True}, 'sha256': hashlib.sha256(content).hexdigest()}}
        self.path = self.stage / self.lock['geckoPolicies']['path']

    def test_exact_policy_and_absent_policy(self):
        stage_policies(self.stage, {'build': {}})
        self.assertEqual(list(self.stage.iterdir()), [])
        stage_policies(self.stage, self.lock)
        self.assertEqual(json.loads(self.path.read_text()), {'policies': {'DisableAppUpdate': True}})
        self.assertEqual(self.path.stat().st_mode & 0o777, 0o644)

    def test_invalid_policies_and_paths_do_not_write(self):
        for key, value in [('policies', {'DisableAppUpdate': 1}),
                           ('policies', {'DisableAppUpdate': False}),
                           ('policies', {'DisableAppUpdate': True, 'DisableFirefoxAccounts': True}),
                           ('path', 'usr/lib/example/app/../distribution/policies.json'),
                           ('path', 'usr/lib/other/distribution/policies.json'),
                           ('sha256', '0' * 64)]:
            lock = copy.deepcopy(self.lock)
            lock['geckoPolicies'][key] = value
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                stage_policies(self.stage, lock)
            self.assertFalse(self.path.exists())

    def test_existing_file_is_preserved(self):
        self.path.parent.mkdir(parents=True)
        self.path.write_text('existing')
        with self.assertRaises(ValueError):
            stage_policies(self.stage, self.lock)
        self.assertEqual(self.path.read_text(), 'existing')

    def test_parent_symlink_is_rejected(self):
        app = self.stage / 'usr/lib/example'
        app.mkdir(parents=True)
        destination = self.stage / 'other'
        destination.mkdir()
        (app / 'distribution').symlink_to(destination, target_is_directory=True)
        with self.assertRaises(ValueError):
            stage_policies(self.stage, self.lock)
        self.assertEqual(list(destination.iterdir()), [])
