import hashlib
import importlib.util
import io
import json
from pathlib import Path
import shutil
import tempfile
import tarfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('initial_apps', Path(__file__).with_name('initial-apps.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class InitialAppsAssetsTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.selection = self.root / 'selection.json'
        self.selection.write_text(json.dumps({'initialApps': ['example']}))
        self.apps = [dict(appId='example', desktopId='example.desktop', packageName='example', version='1-1')]
        self.registry = dict(entryPolicy=dict(packageName='entries'))
        trust = self.root / 'trust.asc'
        trust.write_bytes(b'public key')
        self.row = dict(packageName='example', version='1-1', filename='example.tar.gz', url='https://example.invalid/app.tar.gz', sha256='old-developer-hash')
        self.public = dict(sourceReleaseUrl='https://example.invalid/releases/apps-current', repositoryPublicKey=str(trust.relative_to(self.root)), repositoryFingerprint='A' * 40,
                           catalog=dict(channel='testing'), bundles=[self.row])
        path = self.root / 'AppCenterServer/bootstrap/gitcode-app.json'
        path.parent.mkdir(parents=True)
        path.write_text(json.dumps(self.public))
        self.archive = self.root / 'downloads/appcenter/packages/apps-current/example.tar.gz'
        self.archive.parent.mkdir(parents=True)
        self.payload = {'spatial.db': b'database', 'spatial.db.sig': b'signature',
                        'example.pkg.tar.xz': b'installed app', 'example.pkg.tar.xz.sig': b'app signature',
                        'entries.pkg.tar.xz': b'entries', 'entries.pkg.tar.xz.sig': b'entries signature'}
        self.bundle(self.archive, self.payload)
        self.output = self.root / 'output'
        self.addCleanup(patch.stopall)
        patch.object(module, 'ROOT', self.root).start()
        patch.object(module, 'picks', return_value=({}, self.registry, self.apps)).start()
        patch.object(module, 'inside', side_effect=lambda value: self.root / value).start()

    def bundle(self, path, payload):
        manifest = dict(files=[dict(filename=name, size=len(body), sha256=hashlib.sha256(body).hexdigest()) for name, body in payload.items()],
                        packages=[dict(name=name, version='1-1', filename=name + '.pkg.tar.xz') for name in ('example', 'entries')])
        with tarfile.open(path, 'w:gz') as archive:
            for name, body in {'bundle.json': module.encode(manifest), **payload}.items():
                member = tarfile.TarInfo(name)
                member.size = len(body)
                archive.addfile(member, io.BytesIO(body))
        self.row.update(size=path.stat().st_size, sha256=hashlib.sha256(path.read_bytes()).hexdigest())
        (self.root / 'AppCenterServer/bootstrap/gitcode-app.json').write_text(json.dumps(self.public))

    def test_clone_without_snapshots_prepares_local_packages(self):
        module.prepare(self.selection, self.output)
        manifest = json.loads((self.output / 'manifest.json').read_text())
        self.assertEqual(['entries', 'example'], manifest['targets'])
        for row in manifest['files']:
            actual = (self.output / 'repo' / row['filename']).read_bytes()
            self.assertEqual(hashlib.sha256(actual).hexdigest(), row['sha256'])
            self.assertEqual(len(actual), row['size'])
        self.assertFalse((self.root / 'downloads/guest-base/frozen').exists())
        self.assertFalse((self.root / 'downloads/initial-apps').exists())

    def test_changed_published_packages_do_not_require_rootfs_snapshot(self):
        self.payload['example.pkg.tar.xz'] = b'new locally prepared package bytes'
        self.bundle(self.archive, self.payload)
        module.prepare(self.selection, self.output)
        self.assertEqual(self.payload['example.pkg.tar.xz'], (self.output / 'repo/example.pkg.tar.xz').read_bytes())
        (self.output / 'repo/obsolete').write_bytes(b'old')
        module.prepare(self.selection, self.output)
        self.assertFalse((self.output / 'repo/obsolete').exists())

    def test_missing_bundle_downloads_without_frozen_snapshot(self):
        original = self.archive.read_bytes()
        self.archive.unlink()
        def download(command, check):
            Path(command[command.index('--output') + 1]).write_bytes(original)
        with patch.object(module.subprocess, 'run', side_effect=download) as call:
            module.prepare(self.selection, self.output)
        self.assertEqual(1, call.call_count)
        self.assertTrue((self.output / 'repo/example.pkg.tar.xz').is_file())

    def test_missing_package_and_unsafe_members_fail(self):
        for missing in ('example.pkg.tar.xz.sig', 'spatial.db'):
            with self.subTest(missing=missing):
                self.bundle(self.archive, {name: body for name, body in self.payload.items() if name != missing})
                with self.assertRaisesRegex(ValueError, '缺少'):
                    module.prepare(self.selection, self.output)
        self.bundle(self.archive, dict(self.payload, **{'../outside': b'bad'}))
        with self.assertRaisesRegex(ValueError, '路径非法'):
            module.prepare(self.selection, self.output)
        self.assertFalse((self.root / 'outside').exists())

    def test_published_application_integrity_is_preserved(self):
        manifest = dict(files=[dict(filename=name, size=len(body), sha256=hashlib.sha256(body).hexdigest()) for name, body in self.payload.items()],
                        packages=[dict(name=name, version='1-1', filename=name + '.pkg.tar.xz') for name in ('example', 'entries')])
        with tarfile.open(self.archive, 'w:gz') as archive:
            for name, body in {'bundle.json': module.encode(manifest), **dict(self.payload, **{'example.pkg.tar.xz': b'tampered'})}.items():
                member = tarfile.TarInfo(name)
                member.size = len(body)
                archive.addfile(member, io.BytesIO(body))
        repo = self.root / 'verify-repo'
        repo.mkdir()
        with self.assertRaisesRegex(ValueError, '完整性'):
            module.collect(self.archive, repo, {})

    def test_android_release_cannot_embed_testing_supply(self):
        with self.assertRaisesRegex(ValueError, 'Release'):
            module.prepare(self.selection, self.output, release=True)


if __name__ == '__main__':
    unittest.main()
