import copy
import io
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from build_vendor import extract_vendor_tar, install_vendor_desktop, validate_lock
from recipes import recipe


class VendorTarTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.stage = self.root / 'stage'
        self.stage.mkdir()
        _, self.app, self.lock = recipe('obsidian', '1.14.4-1')

    def archive(self, members):
        path = self.root / 'payload.tar.gz'
        with tarfile.open(path, 'w:gz') as tar:
            for name, link in members:
                row = tarfile.TarInfo(name)
                if link is not None:
                    row.type, row.linkname = tarfile.SYMTYPE, link
                    tar.addfile(row)
                else:
                    row.size, row.mode = 3, 0o755
                    tar.addfile(row, io.BytesIO(b'ELF'))
        return path

    def test_maps_only_fixed_root_and_preserves_internal_link(self):
        prefix = self.lock['source']['archiveRoot']
        path = self.archive([(prefix + '/obsidian', None), (prefix + '/alias', 'obsidian')])
        extract_vendor_tar(path, self.stage, self.lock['source'], self.lock['build'])
        target = self.stage / 'usr/lib/obsidian'
        self.assertEqual(b'ELF', (target / 'alias').read_bytes())
        self.assertTrue((target / 'obsidian').stat().st_mode & 0o111)
        install_vendor_desktop(self.stage, self.app, self.lock)
        self.assertIn('Exec=/usr/bin/obsidian %U',
                      (self.stage / 'usr/share/applications/obsidian.desktop').read_text())

    def test_rejects_other_root_traversal_duplicate_and_external_link(self):
        prefix = self.lock['source']['archiveRoot']
        for members in [[('other/obsidian', None)], [(prefix + '/../escape', None)],
                        [(prefix + '/same', None), (prefix + '/same', None)],
                        [(prefix + '/alias', '/etc/passwd')], [(prefix + '/alias', '../../escape')]]:
            with self.subTest(members=members), self.assertRaises(ValueError):
                extract_vendor_tar(self.archive(members), self.stage,
                                   self.lock['source'], self.lock['build'])

    def test_xz_archive_preserves_mapping_and_rejects_external_link(self):
        prefix = self.lock['source']['archiveRoot']
        source = dict(self.lock['source'], format='tar.xz')
        lock = copy.deepcopy(self.lock)
        lock['source'] = source
        validate_lock(lock)
        for link in ('obsidian', '/etc/passwd'):
            with self.subTest(link=link):
                path = self.root / 'payload.tar.xz'
                with tarfile.open(path, 'w:xz') as tar:
                    row = tarfile.TarInfo(prefix + '/alias')
                    row.type, row.linkname = tarfile.SYMTYPE, link
                    tar.addfile(row)
                if link.startswith('/'):
                    with self.assertRaises(ValueError):
                        extract_vendor_tar(path, self.stage, source, lock['build'])
                else:
                    extract_vendor_tar(path, self.stage, source, lock['build'])
                    self.assertEqual(link, (self.stage / 'usr/lib/obsidian/alias').readlink().as_posix())

    def test_rejects_unfixed_install_root_and_desktop(self):
        for field, value in [('installDirectory', 'usr/lib/../outside'),
                             ('desktopId', '../obsidian.desktop')]:
            lock = copy.deepcopy(self.lock)
            lock['build'][field] = value
            with self.assertRaises(ValueError):
                validate_lock(lock)


if __name__ == '__main__':
    unittest.main()
