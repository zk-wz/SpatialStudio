import copy
import importlib.util
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
spec = importlib.util.spec_from_file_location('profile_release', ROOT / 'AppCenterServer/scripts/build-release.py')
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)

class LaunchProfilesTest(unittest.TestCase):
    def setUp(self):
        self.old = dict(appId='gimp', desktopId='gimp.desktop', packageName='gimp', launchProfileId='wayland-v1')
        self.selected = [dict(self.old, launchProfileId='wayland-v2')]
        self.original = dict(apps=[self.old])
        self.locks = dict(gimp=dict(mode='repository'))

    def test_profile_change_requires_explicit_selection(self):
        with self.assertRaises(ValueError):
            release.validate_snapshot_profiles(self.selected, self.original, self.locks)
        release.validate_snapshot_profiles(self.selected, self.original, self.locks, ['gimp'])

    def test_explicit_profile_update_cannot_change_other_identity(self):
        for key, value in [('appId','other'), ('desktopId','other.desktop'), ('packageName','other')]:
            changed = [dict(self.selected[0], **{key:value})]
            with self.subTest(key=key), self.assertRaises(ValueError):
                release.validate_snapshot_profiles(changed, self.original, self.locks, [changed[0]['appId']])

    def test_unknown_duplicate_and_unused_updates_are_rejected(self):
        for updates in [['unknown'], ['gimp','gimp'], ['gimp','unused']]:
            with self.subTest(updates=updates), self.assertRaises(ValueError):
                release.validate_snapshot_profiles(self.selected, self.original, self.locks, updates)

    def test_flag_cannot_claim_unchanged_profile(self):
        with self.assertRaises(ValueError):
            release.validate_snapshot_profiles([self.old], self.original, self.locks, ['gimp'])

    def test_stable_profile_is_reusable(self):
        release.validate_snapshot_profiles([self.old], self.original, self.locks)

    def test_new_repository_identity_cannot_bypass_source_freeze(self):
        with self.assertRaises(ValueError):
            release.validate_snapshot_profiles(self.selected, dict(apps=[]), self.locks, ['gimp'])
