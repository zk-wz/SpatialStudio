import hashlib
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.app_download import describe, require_hashes


class DownloadHashesTest(unittest.TestCase):
    def test_final_volume_bytes_determine_both_volume_and_aggregate_hashes(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as folder:
            first, second = Path(folder) / 'app.part01', Path(folder) / 'app.part02'
            first.write_bytes(b'final-')
            second.write_bytes(b'archive')
            row = dict(filename='app.tar.gz', size=13, parts=[
                dict(index=1, offset=0, fileName=first.name, size=6, urls=['https://example.com/first']),
                dict(index=2, offset=6, fileName=second.name, size=7, urls=['https://example.com/second'])])
            result = describe(row, [first, second])
            self.assertEqual(result['sha256'], hashlib.sha256(b'final-archive').hexdigest())
            self.assertEqual(result['parts'][0]['sha256'], hashlib.sha256(b'final-').hexdigest())
            self.assertEqual(result['parts'][1]['sha256'], hashlib.sha256(b'archive').hexdigest())
            self.assertEqual(result['parts'][0]['urls'], row['parts'][0]['urls'])
            self.assertNotIn('sha256', row)

    def test_missing_expected_hash_cannot_be_published_as_verified_download_metadata(self):
        for row in ({}, dict(sha256='invalid'), dict(sha256='a' * 64, filename='app.tar.gz', size=1,
                       parts=[dict(index=1, offset=0, fileName='app.tar.gz', size=1, urls=['https://example.com/app'])])):
            with self.assertRaises(ValueError): require_hashes(row)


if __name__ == '__main__':
    unittest.main()
