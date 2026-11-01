"""Check public input identity, safe extraction and reproducible first-patch assembly."""
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
import prepare
from canonical_archive import pack, sha


class InitialSoftwareTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def archive(self, name='file', body=b'compiled'):
        source = self.root / 'input'
        source.write_bytes(body)
        raw = self.root / 'input.tar'
        pack({name: source}, raw)
        target = self.root / 'input.tar.zst'
        subprocess.run(['zstd', '-q', '-f', str(raw), '-o', str(target)], check=True)
        return target, dict(filename=target.name, url='https://gitcode.com/owner/repo/releases/download/a1/input.tar.zst', bytes=target.stat().st_size, sha256=sha(target), files=[dict(path=name, bytes=len(body), sha256=sha(source))])

    def test_canonical_archive_ignores_local_time_and_mode(self):
        source = self.root / 'input'
        source.write_bytes(b'compiled')
        a, b = self.root / 'a.tar', self.root / 'b.tar'
        pack({'payload/file': source}, a)
        source.chmod(0o755)
        import os
        os.utime(source, (400, 400))
        pack({'payload/file': source}, b)
        self.assertEqual(sha(a), sha(b))

    def test_safe_input_is_unpacked_and_checked(self):
        path, row = self.archive('payload/file')
        prepare.unpack_input(path, row, self.root / 'out')
        self.assertEqual(b'compiled', (self.root / 'out/payload/file').read_bytes())

    def test_corrupt_member_is_rejected(self):
        path, row = self.archive()
        row['files'][0]['sha256'] = '0' * 64
        with self.assertRaisesRegex(ValueError, 'hash mismatch'):
            prepare.unpack_input(path, row, self.root / 'out')

    def test_traversal_is_rejected_before_writing(self):
        path, row = self.archive('../escape')
        with self.assertRaisesRegex(ValueError, 'Unsafe'):
            prepare.unpack_input(path, row, self.root / 'out')
        self.assertFalse((self.root / 'escape').exists())

    def test_missing_member_is_rejected(self):
        path, row = self.archive()
        row['files'].append(dict(path='missing', bytes=1, sha256='0' * 64))
        with self.assertRaisesRegex(ValueError, 'Incomplete'):
            prepare.unpack_input(path, row, self.root / 'out')

    def test_floating_or_external_source_is_rejected(self):
        for url in ['https://gitcode.com/a/b/releases/download/latest/input', 'https://example.com/input', 'http://gitcode.com/a/b/releases/download/a1/input']:
            with self.subTest(url=url), self.assertRaisesRegex(ValueError, 'fixed GitCode'):
                prepare.download(dict(url=url, filename='input'), self.root)

    def test_corrupted_cache_is_not_trusted(self):
        source, row = self.archive()
        cache = self.root / 'cache'
        cache.mkdir()
        (cache / row['filename']).write_bytes(b'bad')
        def fetch(command, **kwargs):
            Path(command[command.index('--output') + 1]).write_bytes(b'also bad')
        with patch.object(prepare.subprocess, 'run', side_effect=fetch):
            with self.assertRaisesRegex(ValueError, 'published identity'):
                prepare.download(row, cache)
        self.assertEqual(b'bad', (cache / row['filename']).read_bytes())

    def test_fixed_patch_gate_and_independent_output(self):
        source, row = self.archive()
        recipe = self.root / prepare.RECIPE
        recipe.mkdir(parents=True)
        (self.root / 'versions').mkdir()
        prepare.write(self.root / 'versions/environment-patches.json', dict(selectedPatches=['000001-initial-software'], targetRevision=1))
        prepare.write(self.root / 'versions/manifest.json', dict(upstream=dict(rootfs=dict(sha256='1'*64))))
        prepare.write(recipe / 'inputs.json', dict(rootfsSourceSha256='1'*64, archives=[row]))
        (recipe / 'install-plan.json').write_text('{}\n')
        prepare.write(recipe / 'patch.json', dict(id='000001-initial-software', artifactSha256='0'*64))
        with patch.object(prepare, 'download', return_value=source):
            with self.assertRaisesRegex(ValueError, 'patch hash mismatch'):
                prepare.build(self.root, self.root / 'cache', self.root / 'output')
        self.assertFalse((self.root / 'output/manifest.json').exists())
        files = {'payload/file': self.root / 'input', 'install-plan.json': recipe / 'install-plan.json'}
        pack(files, self.root / 'expected.tar')
        prepare.write(recipe / 'patch.json', dict(id='000001-initial-software', artifactSha256=sha(self.root / 'expected.tar')))
        with patch.object(prepare, 'download', return_value=source):
            prepare.build(self.root, self.root / 'cache', self.root / 'output')
            prepare.build(self.root, self.root / 'cache', self.root / 'second-output')
        self.assertEqual(sha(self.root / 'output/patch.tar'), sha(self.root / 'second-output/patch.tar'))

    def test_owned_asset_replacement_removes_stale_files(self):
        source, target = self.root / 'source', self.root / 'assets'
        source.mkdir()
        target.mkdir()
        (source / 'component').write_bytes(b'new')
        (target / 'obsolete').write_bytes(b'old')
        prepare.copy_tree(source, target)
        self.assertEqual(['component'], sorted(p.name for p in target.iterdir()))

    def test_rootfs_pairing_uses_this_build_transcode(self):
        payload = self.root / 'payload'
        payload.mkdir()
        (payload / 'guest-base.tar.zst').write_bytes(b'published binary')
        prepare.write(payload / 'guest-base-manifest.json', dict(rootfsAssetSha256='old publisher transcode', assetSha256='fixed software'))
        prepare.write(self.root / prepare.RECIPE / 'inputs.json', dict(rootfsSourceSha256='same official source'))
        prepare.write(self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json', dict(sourceSha256='same official source', assetSha256='another developer transcode'))
        prepare.install_group(self.root, payload, 'base', self.root)
        manifest = prepare.read(self.root / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json')
        self.assertEqual('another developer transcode', manifest['rootfsAssetSha256'])
        self.assertEqual('fixed software', manifest['assetSha256'])


if __name__ == '__main__':
    unittest.main()
