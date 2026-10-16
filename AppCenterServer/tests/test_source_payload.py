"""完整源码构建资源的路径与替换边界。"""
from pathlib import Path
import io
import json
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from build_app import pack, replace_tree


class SourcePayloadTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.stage = self.root / 'stage'
        self.work = self.root / 'work'
        self.payload = self.work / 'product'
        self.payload.mkdir(parents=True)
        (self.stage / 'usr/lib/browser').mkdir(parents=True)
        (self.stage / 'usr/lib/browser/stale').write_text('old')
        (self.stage / 'usr/share').mkdir()
        (self.stage / 'usr/share/desktop').write_text('keep')

    def test_full_tree_keeps_unrelated_package_resources(self):
        (self.payload / 'library').write_bytes(b'new')
        (self.payload / 'library').chmod(0o755)
        (self.payload / 'resource').write_bytes(b'complete matching resource')
        (self.payload / 'link').symlink_to('library')
        replace_tree(self.stage, self.work, 'usr/lib/browser', 'product')
        dest = self.stage / 'usr/lib/browser'
        self.assertFalse((dest / 'stale').exists())
        self.assertEqual((dest / 'resource').read_bytes(), b'complete matching resource')
        self.assertEqual((dest / 'library').stat().st_mode & 0o777, 0o755)
        self.assertTrue((dest / 'link').is_symlink())
        self.assertEqual((self.stage / 'usr/share/desktop').read_text(), 'keep')

    def test_reject_paths_before_touching_installed_tree(self):
        for dest, source in [('../bad', 'product'), ('/usr/lib', 'product'),
                             ('usr/lib/browser', '../work/product'),
                             ('usr/lib/browser', 'missing')]:
            with self.subTest(dest=dest, source=source), self.assertRaises(ValueError):
                replace_tree(self.stage, self.work, dest, source)
        self.assertEqual((self.stage / 'usr/lib/browser/stale').read_text(), 'old')

    def test_reject_escaping_or_absolute_links(self):
        for target in ['../../stage', str(self.payload / 'file'), 'missing']:
            link = self.payload / 'link'
            link.symlink_to(target)
            with self.subTest(target=target), self.assertRaises(ValueError):
                replace_tree(self.stage, self.work, 'usr/lib/browser', 'product')
            link.unlink()
        self.assertTrue((self.stage / 'usr/lib/browser/stale').is_file())

    def test_reject_special_file_and_destination_parent_link(self):
        import os
        os.mkfifo(self.payload / 'fifo')
        with self.assertRaises(ValueError):
            replace_tree(self.stage, self.work, 'usr/lib/browser', 'product')
        (self.payload / 'fifo').unlink()
        (self.stage / 'outside').symlink_to(self.work, target_is_directory=True)
        with self.assertRaises(ValueError):
            replace_tree(self.stage, self.work, 'outside/browser', 'product')

    def test_reject_host_binary(self):
        header = bytearray(20)
        header[:6] = b'\x7fELF\x02\x01'
        header[18:20] = (62).to_bytes(2, 'little')
        (self.payload / 'host-tool').write_bytes(header)
        with self.assertRaises(ValueError):
            replace_tree(self.stage, self.work, 'usr/lib/browser', 'product')
        self.assertTrue((self.stage / 'usr/lib/browser/stale').is_file())

    def test_package_archive_owner_and_helper_mode_without_changing_host_owner(self):
        helper = self.payload / 'sandbox'
        header = bytearray(20)
        header[:6] = b'\x7fELF\x02\x01'
        header[18:20] = (183).to_bytes(2, 'little')
        helper.write_bytes(header)
        helper.chmod(0o4755)
        owner = helper.stat().st_uid
        (self.work / 'toolchain.json').write_text(json.dumps({'compiler': 'fixture'}))
        basis = self.root / 'basis.tar'
        info = b'pkgname = browser\npkgver = 1-1\narch = aarch64\n'
        with tarfile.open(basis, 'w') as archive:
            member = tarfile.TarInfo('.PKGINFO')
            member.size = len(info)
            archive.addfile(member, io.BytesIO(info))
        lock = dict(version='1-2', packageVersion='1-2', source={}, patches=[],
                    build=dict(replace={}, replaceTree={'usr/lib/browser': 'product'}))
        with patch('build_app.recipe', return_value=(self.root / 'browser', {'client': []}, lock)):
            result = pack(self.root / 'browser', lock, self.work, basis)
        with tarfile.open(result) as archive:
            self.assertTrue(all((m.uid, m.gid, m.uname, m.gname) == (0, 0, 'root', 'root')
                                for m in archive.getmembers()))
            member = archive.getmember('usr/lib/browser/sandbox')
            self.assertEqual(member.mode, 0o4755)
            self.assertEqual(archive.extractfile(member).read(), header)
        self.assertEqual(helper.stat().st_uid, owner)
        self.assertEqual(helper.stat().st_mode & 0o7777, 0o4755)


if __name__ == '__main__':
    unittest.main()
