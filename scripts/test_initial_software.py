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
from environment_version import version_key, compare_versions


class InitialSoftwareTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        prepare.write(self.root / 'versions/environment-patches.json', dict(
            schemaVersion=1, baselineVersion='260815', targetVersion='261102-1', knownVersions=['260815', '261102-1'],
            selectedPatches=['261102-1']))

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
        recipe = self.root / 'environment-patches/261102-1'
        recipe.mkdir(parents=True)
        prepare.write(self.root / 'versions/manifest.json', dict(upstream=dict(rootfs=dict(sha256='1'*64))))
        prepare.write(recipe / 'inputs.json', dict(rootfsSourceSha256='1'*64, archives=[row]))
        prepare.write(recipe / 'install-plan.json', dict(id='261102-1', version='261102-1'))
        prepare.write(recipe / 'recovery.json', dict(schemaVersion=1))
        prepare.write(recipe / 'recipe-sources.json', {})
        (recipe / 'progress.json').write_bytes((ROOT / 'environment-patches/261102-1' / 'progress.json').read_bytes())
        prepare.write(recipe / 'patch.json', dict(id='261102-1', version='261102-1', supportedSourceVersions=['260815'], supersedesVersions=[], artifactSha256='0'*64))
        with patch.object(prepare, 'download', return_value=source):
            with self.assertRaisesRegex(ValueError, 'patch hash mismatch'):
                prepare.build(self.root, self.root / 'cache', self.root / 'output')
        self.assertFalse((self.root / 'output/manifest.json').exists())
        files = {'payload/file': self.root / 'input', 'install-plan.json': recipe / 'install-plan.json'}
        for name in ['progress.json', 'recovery.json', 'recipe-sources.json']:
            files[name] = recipe / name
        pack(files, self.root / 'expected.tar')
        prepare.write(recipe / 'patch.json', dict(id='261102-1', version='261102-1', supportedSourceVersions=['260815'], supersedesVersions=[], artifactSha256=sha(self.root / 'expected.tar')))
        with patch.object(prepare, 'download', return_value=source):
            prepare.build(self.root, self.root / 'cache', self.root / 'output')
            prepare.build(self.root, self.root / 'cache', self.root / 'second-output')
        self.assertEqual(sha(self.root / 'output/patch.tar'), sha(self.root / 'second-output/patch.tar'))

    def test_patch_identity_uses_real_calendar_date_and_optional_positive_sequence(self):
        for identity in ['261102', '261102-1', '261102-10', '240229']:
            self.assertEqual(identity, prepare.recipe_for(self.root, identity).name)
        for identity in ['261132', '260229', '261102-0', '261102-01', 'invalid-version', '../261102']:
            with self.assertRaises(ValueError):
                prepare.recipe_for(self.root, identity)

    def test_environment_versions_compare_by_calendar_and_numeric_suffix(self):
        values = ['261102-10', '261103', '261102-2', '261102', '261102-1']
        self.assertEqual(['261102', '261102-1', '261102-2', '261102-10', '261103'], sorted(values, key=version_key))
        self.assertLess(compare_versions('261102-2', '261102-10'), 0)
        self.assertLess(compare_versions('261231-99', '270101'), 0)
        for invalid in [0, 3, '3', '261102-0', '261102-01', '260229', '261102\n']:
            with self.assertRaises(ValueError):
                version_key(invalid)

    def test_selection_requires_date_version_strings(self):
        valid = prepare.read(self.root / 'versions/environment-patches.json')
        prepare.validate_selection(valid)
        for name in ['baselineVersion', 'targetVersion']:
            invalid = dict(valid, **{name: 1})
            with self.assertRaises(ValueError):
                prepare.validate_selection(invalid)

    def test_apk_configuration_is_required(self):
        (self.root / 'versions/environment-patches.json').unlink()
        with self.assertRaises(FileNotFoundError):
            prepare.recipe_for(self.root)

    def test_owned_asset_replacement_removes_stale_files(self):
        source, target = self.root / 'source', self.root / 'assets'
        source.mkdir()
        target.mkdir()
        (source / 'component').write_bytes(b'new')
        (target / 'obsolete').write_bytes(b'old')
        prepare.copy_tree(source, target)
        self.assertEqual(['component'], sorted(p.name for p in target.iterdir()))

    def test_progress_only_uses_selected_recipes_and_rejects_duplicate_segments(self):
        recipe = self.root / 'environment-patches/261102'
        prepare.write(recipe / 'progress.json', dict(schemaVersion=1, steps=[dict(id='install', zh='安装', en='Install')]))
        # An unselected, abandoned recipe has no valid progress plan and is ignored.
        prepare.write(self.root / 'environment-patches/261102-1/progress.json', dict(schemaVersion=99))
        selection = dict(selectedPatches=['261102'])
        plan = prepare.progress_plan(self.root, selection)
        self.assertEqual(['261102'], [p['id'] for p in plan['patches']])
        steps = plan['patches'][0]['steps']
        prepare.write(recipe / 'progress.json', dict(schemaVersion=1, steps=steps + steps))
        with self.assertRaisesRegex(ValueError, 'duplicate'):
            prepare.progress_plan(self.root, selection)

    def test_rootfs_pairing_uses_this_build_transcode(self):
        payload = self.root / 'payload'
        payload.mkdir()
        (payload / 'guest-base.tar.zst').write_bytes(b'published binary')
        prepare.write(payload / 'guest-base-manifest.json', dict(rootfsAssetSha256='old publisher transcode', assetSha256='fixed software'))
        prepare.write(self.root / 'environment-patches/261102-1' / 'inputs.json', dict(rootfsSourceSha256='same official source'))
        prepare.write(self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json', dict(sourceSha256='same official source', assetSha256='another developer transcode'))
        prepare.install_group(self.root, payload, 'base', self.root)
        manifest = prepare.read(self.root / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json')
        self.assertEqual('another developer transcode', manifest['rootfsAssetSha256'])
        self.assertEqual('fixed software', manifest['assetSha256'])


if __name__ == '__main__':
    unittest.main()
