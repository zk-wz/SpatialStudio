import importlib.util
import json
from pathlib import Path
import tarfile
import tempfile
import unittest
import io
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import client_documents
spec = importlib.util.spec_from_file_location('desktop_policy', ROOT / 'AppCenterServer/scripts/desktop_policy.py')
policy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(policy)


class DesktopPolicyTest(unittest.TestCase):
    def test_policy_revision_checks_published_release_outside_input(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            root = Path(folder)
            current = policy.build_policy(self.registry, root, [{'package': 'new'}])
            release = root / 'releases' / 'later-published-release'
            (release / 'repo').mkdir(parents=True)
            (release / 'catalog.json').write_text('{}')
            previous = policy.build_policy(self.registry, release / 'repo', [{'package': 'old'}])
            with self.assertRaisesRegex(ValueError, 'entryPolicy.version'):
                policy.require_published_policy_revision(current, root / 'releases')
            previous.write_bytes(current.read_bytes())
            policy.require_published_policy_revision(current, root / 'releases')
            self.registry['entryPolicy']['version'] = '2.0-1'
            current = policy.build_policy(self.registry, root, [{'package': 'next'}])
            policy.require_published_policy_revision(current, root / 'releases')

    def test_same_version_policy_rejects_changed_bytes(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            current = policy.build_policy(self.registry, Path(folder) / 'current')
            previous = policy.build_policy(self.registry, Path(folder) / 'previous')
            policy.require_immutable_policy(current, previous)
            current = policy.build_policy(self.registry, current.parent, [{'package': 'changed'}])
            with self.assertRaisesRegex(ValueError, 'entryPolicy.version'):
                policy.require_immutable_policy(current, previous)

    def test_full_supply_audit_follows_aliases_and_keeps_unlisted_apps_as_local(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            package = Path(folder) / 'dependency.pkg.tar.xz'
            def make(desktop_id):
                with tarfile.open(package, 'w:xz') as archive:
                    data = b'[Desktop Entry]\nType=Application\nName=Suite\nExec=libreoffice\nIcon=libreoffice-base\n'
                    item = tarfile.TarInfo('usr/lib/suite/base.desktop'); item.size = len(data)
                    archive.addfile(item, io.BytesIO(data))
                    link = tarfile.TarInfo('usr/share/applications/' + desktop_id)
                    link.type, link.linkname = tarfile.SYMTYPE, '/usr/lib/suite/base.desktop'
                    archive.addfile(link)
            make('libreoffice-base.desktop')
            rows = policy.audit_desktops(self.registry, [package], ROOT/'SpatialStudio/app/src/main/res')
            self.assertEqual('component', rows[0]['role'])
            self.assertEqual('usr/lib/suite/base.desktop', rows[0]['target'])
            make('new-dependency-tool.desktop')
            rows = policy.audit_desktops(self.registry, [package])
            self.assertEqual('local-application', rows[0]['role'])
            self.assertFalse(any(e['desktopId'] == rows[0]['desktopId'] for e in self.registry['entryPolicy']['visibleEntries']))

    def test_visible_app_requires_a_real_apk_icon(self):
        with tempfile.TemporaryDirectory(dir=ROOT/'tmp') as folder:
            with self.assertRaisesRegex(ValueError, '缺少 APK 图标'):
                policy.audit_desktops(self.registry, [], Path(folder))

    def setUp(self):
        self.registry = client_documents()[0]

    def test_package_is_reproducible_and_contains_only_managed_metadata(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            package = policy.build_policy(self.registry, Path(folder))
            first = package.read_bytes()
            policy.build_policy(self.registry, Path(folder))
            self.assertEqual(first, package.read_bytes())
            with tarfile.open(package) as archive:
                members = archive.getnames()
                self.assertNotIn('.INSTALL', members)
                self.assertFalse(any('/bin/' in name for name in members))
                entries = {name for name in members if name.endswith('.desktop')}
                self.assertEqual(entries, {'usr/local/share/applications/' + e['desktopId'] for e in self.registry['entryPolicy']['entries']})
                for name in entries:
                    self.assertIn(b'\nNoDisplay=true\n', archive.extractfile(name).read())
                self.assertIn(b'arch = any\n', archive.extractfile('.PKGINFO').read())

    def test_primary_app_duplicate_and_field_injection_are_rejected(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            entry = self.registry['entryPolicy']['entries'][0]
            original = entry.copy()
            for changes in ({'desktopId': self.registry['apps'][0]['desktopId']},
                            {'desktopId': '../escape.desktop'}, {'exec': 'foot\nNoDisplay=false'}):
                entry.update(changes)
                with self.assertRaises(ValueError):
                    policy.build_policy(self.registry, Path(folder))
                entry.clear(); entry.update(original)
            self.registry['entryPolicy']['entries'].append(entry.copy())
            with self.assertRaises(ValueError):
                policy.build_policy(self.registry, Path(folder))
