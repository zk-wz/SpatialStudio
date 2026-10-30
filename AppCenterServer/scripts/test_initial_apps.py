import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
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
        self.baseline = self.root / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json'
        self.baseline.parent.mkdir(parents=True)
        self.baseline.write_text(json.dumps(dict(rootfsAssetSha256='root', assetSha256='overlay')))
        self.manifest = dict(channel='testing', apps=self.apps, rootfsAssetSha256='root', overlayAssetSha256='overlay',
                             repositoryKeySha256=hashlib.sha256(b'key').hexdigest(),
                             files=[dict(filename='package', size=7, sha256=hashlib.sha256(b'payload').hexdigest())])
        self.output = self.root / 'output'
        self.freeze()

    def freeze(self):
        raw = module.encode(self.manifest)
        self.body = dict(initialApps=['example'], initialAppsSnapshotSha256=hashlib.sha256(raw).hexdigest())
        self.source = self.root / 'downloads/initial-apps' / self.body['initialAppsSnapshotSha256']
        (self.source / 'repo').mkdir(parents=True, exist_ok=True)
        (self.source / 'manifest.json').write_bytes(raw)
        (self.source / 'repository.asc').write_bytes(b'key')
        (self.source / 'repo/package').write_bytes(b'payload')

    def prepare(self, release=False):
        with patch.object(module, 'ROOT', self.root), patch.object(module, 'picks', return_value=(self.body, {}, self.apps)):
            module.prepare(self.selection, self.output, release)

    def test_offline_copy_keeps_pinned_payload_and_removes_stale_members(self):
        self.prepare()
        (self.output / 'repo/stale').write_bytes(b'old')
        self.prepare()
        self.assertEqual(b'payload', (self.output / 'repo/package').read_bytes())
        self.assertFalse((self.output / 'repo/stale').exists())

    def test_tampered_manifest_member_and_key_are_rejected(self):
        for file in ['manifest.json', 'repository.asc', 'repo/package']:
            with self.subTest(file=file):
                path = self.source / file
                original = path.read_bytes()
                path.write_bytes(original + b'changed')
                with self.assertRaises(ValueError):
                    self.prepare()
                path.write_bytes(original)

    def test_changed_baseline_or_app_identity_is_rejected(self):
        self.baseline.write_text(json.dumps(dict(rootfsAssetSha256='different', assetSha256='overlay')))
        with self.assertRaises(ValueError):
            self.prepare()
        self.baseline.write_text(json.dumps(dict(rootfsAssetSha256='root', assetSha256='overlay')))
        self.apps = [dict(self.apps[0], version='2-1')]
        with self.assertRaises(ValueError):
            self.prepare()

    def test_android_release_cannot_embed_testing_snapshot(self):
        with self.assertRaises(ValueError):
            self.prepare(release=True)


if __name__ == '__main__':
    unittest.main()
