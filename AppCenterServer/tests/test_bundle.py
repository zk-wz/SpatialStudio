import gzip
import importlib.util
import io
import json
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
import build_bundle


class BundleIntegrityTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='bundle-integrity.')
        self.path = Path(self.temp.name) / 'imv-1-1-test-aarch64.tar.gz'
        import hashlib
        self.manifest = dict(files=[dict(filename='spatial.db', size=4, sha256=hashlib.sha256(b'data').hexdigest())])

    def tearDown(self): self.temp.cleanup()

    def archive(self, entries):
        with tarfile.open(self.path, 'w:gz', format=tarfile.USTAR_FORMAT) as archive:
            for name, data, kind in entries:
                info = tarfile.TarInfo(name); info.type = kind; info.size = len(data)
                archive.addfile(info, io.BytesIO(data))

    def test_complete_archive_and_missing_duplicate_changed_or_link_members(self):
        manifest = ('bundle.json', json.dumps(self.manifest).encode(), tarfile.REGTYPE)
        payload = ('spatial.db', b'data', tarfile.REGTYPE)
        self.archive([manifest, payload]); build_bundle.verify(self.path, self.manifest)
        for entries in [[manifest], [manifest, payload, payload], [manifest, payload, manifest],
                        [manifest, ('spatial.db', b'wrong', tarfile.REGTYPE)],
                        [manifest, ('spatial.db', b'data', tarfile.SYMTYPE)],
                        [manifest, ('../spatial.db', b'data', tarfile.REGTYPE)]]:
            self.archive(entries)
            with self.assertRaises(ValueError): build_bundle.verify(self.path, self.manifest)

    def test_gzip_crc_failure_is_not_an_installable_archive(self):
        self.archive([('bundle.json', json.dumps(self.manifest).encode(), tarfile.REGTYPE),
                      ('spatial.db', b'data', tarfile.REGTYPE)])
        data = bytearray(self.path.read_bytes()); data[-8] ^= 1; self.path.write_bytes(data)
        # Force complete compressed-stream validation, including gzip CRC.
        with self.assertRaises(gzip.BadGzipFile):
            build_bundle.verify(self.path, self.manifest)
