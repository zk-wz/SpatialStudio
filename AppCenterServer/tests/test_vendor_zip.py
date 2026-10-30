import copy
import hashlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
import warnings
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from build_vendor import apply_payload_patches, patch_zip_text


def sha(data):
    return hashlib.sha256(data).hexdigest()


class VendorZipPatchTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.stage = self.root / 'stage'
        self.path = self.stage / 'usr/lib/fixture/app/omni.ja'
        self.path.parent.mkdir(parents=True)
        self.original = self.make_zip([('chrome/open.js', b'open("chrome,titlebar")\n'),
                                       ('untouched.bin', b'\x7fELF\x00unchanged')])
        self.path.write_bytes(self.original)
        self.entry = dict(path='usr/lib/fixture/app/omni.ja',
                          beforeSha256=sha(self.original), afterSha256='0' * 64,
                          members=[dict(path='chrome/open.js', beforeSha256=sha(b'open("chrome,titlebar")\n'),
                                        afterSha256=sha(b'open("chrome,titlebar,dependent")\n'),
                                        replacements=[dict(old='chrome,titlebar', new='chrome,titlebar,dependent')])])
        self.entry['afterSha256'] = sha(patch_zip_text(self.original, self.entry))
        self.lock = dict(build=dict(primaryBinary='usr/lib/fixture/main'), patches=[])

    def make_zip(self, entries):
        out = io.BytesIO()
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with zipfile.ZipFile(out, 'w') as z:
                z.comment = b'archive-comment'
                for name, data in entries:
                    info = zipfile.ZipInfo(name, (2026, 1, 2, 3, 4, 6))
                    info.compress_type = zipfile.ZIP_DEFLATED
                    info.external_attr = 0o100644 << 16
                    z.writestr(info, data)
        return out.getvalue()

    def save_patch(self, entry=None, files=None):
        document = dict(schemaVersion=2, files=files or [], archives=[entry or self.entry])
        p = self.root / 'patch.json'
        p.write_text(json.dumps(document))
        self.lock['patches'] = [dict(file=p.name, sha256=sha(p.read_bytes()))]

    def test_only_locked_text_changes_and_metadata_is_preserved(self):
        self.save_patch()
        apply_payload_patches(self.stage, self.lock, self.root)
        with zipfile.ZipFile(self.path) as result, zipfile.ZipFile(io.BytesIO(self.original)) as source:
            self.assertEqual(source.namelist(), result.namelist())
            self.assertEqual(b'open("chrome,titlebar,dependent")\n', result.read('chrome/open.js'))
            self.assertEqual(source.read('untouched.bin'), result.read('untouched.bin'))
            self.assertEqual(source.comment, result.comment)
            for old, new in zip(source.infolist(), result.infolist()):
                self.assertEqual((old.date_time, old.external_attr, old.compress_type),
                                 (new.date_time, new.external_attr, new.compress_type))
        with self.assertRaisesRegex(ValueError, '漂移'):
            apply_payload_patches(self.stage, self.lock, self.root)

    def test_bad_archive_or_member_hash_rejects_without_writing_other_files(self):
        other = self.stage / 'usr/lib/fixture/start.js'
        other.write_bytes(b'before')
        files = [dict(path='usr/lib/fixture/start.js', beforeSha256=sha(b'before'),
                      afterSha256=sha(b'after'), replacements=[dict(old='before', new='after')])]
        for target in ('archive-before', 'archive-after', 'member-before', 'member-after'):
            with self.subTest(target=target):
                row = copy.deepcopy(self.entry)
                where = row['members'][0] if target.startswith('member') else row
                where['beforeSha256' if target.endswith('before') else 'afterSha256'] = '0' * 64
                self.save_patch(row, files)
                with self.assertRaises(ValueError):
                    apply_payload_patches(self.stage, self.lock, self.root)
                self.assertEqual(self.original, self.path.read_bytes())
                self.assertEqual(b'before', other.read_bytes())

    def test_escaping_or_duplicate_member_paths_are_rejected(self):
        for member in ('../outside.js', '/absolute.js', 'chrome/../open.js'):
            row = copy.deepcopy(self.entry)
            row['members'][0]['path'] = member
            with self.subTest(member=member), self.assertRaises(ValueError):
                patch_zip_text(self.original, row)
        row = copy.deepcopy(self.entry)
        row['members'].append(copy.deepcopy(row['members'][0]))
        with self.assertRaises(ValueError):
            patch_zip_text(self.original, row)
        for entries in [[('chrome/open.js', b'a'), ('chrome/open.js', b'b')],
                        [('chrome/open.js', b'a'), ('../outside', b'b')]]:
            with self.assertRaises(ValueError):
                patch_zip_text(self.make_zip(entries), self.entry)

    def test_missing_nonunique_or_binary_text_cannot_be_patched(self):
        for content in (b'no marker', b'chrome,titlebar chrome,titlebar', b'chrome,titlebar\0'):
            row = copy.deepcopy(self.entry)
            row['members'][0]['beforeSha256'] = sha(content)
            data = self.make_zip([('chrome/open.js', content)])
            with self.subTest(content=content), self.assertRaises(ValueError):
                patch_zip_text(data, row)
        row = copy.deepcopy(self.entry)
        row['members'][0]['path'] = 'missing.js'
        with self.assertRaises(ValueError):
            patch_zip_text(self.original, row)

    def test_outer_path_symlink_or_primary_binary_is_rejected(self):
        for path in ('usr/lib/../outside.ja', self.lock['build']['primaryBinary']):
            row = copy.deepcopy(self.entry)
            row['path'] = path
            self.save_patch(row)
            with self.assertRaises(ValueError):
                apply_payload_patches(self.stage, self.lock, self.root)
        self.path.unlink()
        outside = self.root / 'outside.ja'
        outside.write_bytes(self.original)
        self.path.symlink_to(outside)
        self.save_patch()
        with self.assertRaises(ValueError):
            apply_payload_patches(self.stage, self.lock, self.root)
        self.assertEqual(self.original, outside.read_bytes())


if __name__ == '__main__':
    unittest.main()
