import copy
import io
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'apps/tools'))
from gecko_window_context import ANCHOR, BOOTSTRAP, MODULE, PREFIX, SOURCE, sha, stage_integration


class GeckoWindowArchiveTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.stage = Path(self.tmp.name)
        self.path = self.stage / 'usr/lib/example/app/omni.ja'
        self.path.parent.mkdir(parents=True)
        self.bootstrap = (ANCHOR + ' * License. */\nexport function Handler() {}\n').encode()
        self.asset = b'unchanged public fixture\0\xff'
        raw = io.BytesIO()
        with zipfile.ZipFile(raw, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
            z.comment = b'keep archive comment'
            z.writestr(BOOTSTRAP, self.bootstrap)
            z.writestr('assets/fixture.dat', self.asset)
        self.original = raw.getvalue()
        output = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(self.original)) as source, zipfile.ZipFile(
                output, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as target:
            target.comment = source.comment
            for info in source.infolist():
                content = source.read(info)
                target.writestr(info, PREFIX.encode() + content if info.filename == BOOTSTRAP else content,
                                compresslevel=9)
            info = zipfile.ZipInfo(MODULE, (2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            target.writestr(info, SOURCE.read_bytes(), compresslevel=9)
        self.lock = {'package': {'name': 'example'}, 'geckoWindowContext': {
            'schemaVersion': 1, 'path': 'usr/lib/example/app/omni.ja',
            'beforeSha256': sha(self.original), 'afterSha256': sha(output.getvalue()),
            'bootstrapBeforeSha256': sha(self.bootstrap),
            'bootstrapAfterSha256': sha(PREFIX.encode() + self.bootstrap),
            'moduleSha256': sha(SOURCE.read_bytes()),
        }}
        self.path.write_bytes(self.original)

    def test_only_common_bootstrap_and_module_change(self):
        stage_integration(self.stage, self.lock)
        with zipfile.ZipFile(self.path) as z:
            self.assertEqual(z.namelist(), [BOOTSTRAP, 'assets/fixture.dat', MODULE])
            self.assertEqual(z.comment, b'keep archive comment')
            self.assertEqual(z.read(BOOTSTRAP), PREFIX.encode() + self.bootstrap)
            self.assertEqual(z.read(MODULE), SOURCE.read_bytes())
            self.assertEqual(z.read('assets/fixture.dat'), self.asset)
        self.assertEqual(sha(self.path.read_bytes()), self.lock['geckoWindowContext']['afterSha256'])

    def test_all_hash_drift_rejected_without_writing(self):
        for field in ['beforeSha256', 'afterSha256', 'bootstrapBeforeSha256',
                      'bootstrapAfterSha256', 'moduleSha256']:
            lock = copy.deepcopy(self.lock)
            lock['geckoWindowContext'][field] = '0' * 64
            with self.subTest(field=field), self.assertRaises(ValueError):
                stage_integration(self.stage, lock)
            self.assertEqual(self.path.read_bytes(), self.original)

    def test_foreign_package_and_traversal_paths_rejected(self):
        for path in ['usr/lib/other/app/omni.ja', 'usr/lib/example/../app/omni.ja']:
            lock = copy.deepcopy(self.lock)
            lock['geckoWindowContext']['path'] = path
            with self.subTest(path=path), self.assertRaises(ValueError):
                stage_integration(self.stage, lock)
        self.assertEqual(self.path.read_bytes(), self.original)

    def test_symlink_parent_rejected(self):
        original_parent = self.path.parent
        moved = original_parent.with_name('moved')
        original_parent.rename(moved)
        original_parent.symlink_to(moved, target_is_directory=True)
        with self.assertRaises(ValueError):
            stage_integration(self.stage, self.lock)
        self.assertEqual((moved / 'omni.ja').read_bytes(), self.original)

    def test_existing_module_and_missing_bootstrap_rejected(self):
        for module in [True, False]:
            raw = io.BytesIO()
            with zipfile.ZipFile(raw, 'w') as z:
                if module:
                    z.writestr(BOOTSTRAP, self.bootstrap)
                    z.writestr(MODULE, b'previous integration')
                else:
                    z.writestr('other.mjs', b'no bootstrap')
            data = raw.getvalue()
            self.path.write_bytes(data)
            lock = copy.deepcopy(self.lock)
            lock['geckoWindowContext']['beforeSha256'] = sha(data)
            with self.subTest(module=module), self.assertRaises(ValueError):
                stage_integration(self.stage, lock)
            self.assertEqual(self.path.read_bytes(), data)
