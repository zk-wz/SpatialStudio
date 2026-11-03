"""Reject incomplete, overlapping or substituted multipart artifacts before installation."""
import copy
import hashlib
from pathlib import Path
import tempfile
import unittest
from lib.artifact import split, validate
ROOT=Path(__file__).resolve().parents[1]
class ArtifactTests(unittest.TestCase):
    def setUp(self):
        (ROOT/'tmp').mkdir(exist_ok=True)
        self.directory=tempfile.TemporaryDirectory(dir=ROOT/'tmp')
        base=Path(self.directory.name)
        source=base/'payload.tar';source.write_bytes(b'abcdefghijk')
        self.row=split(source,base/'volumes',4)
        for part in self.row['parts']: part['urls']=['https://example.org/'+part['fileName']]
    def tearDown(self): self.directory.cleanup()
    def test_identity_survives_exact_byte_splitting(self):
        validate(self.row)
        contents=b''.join((Path(self.directory.name)/'volumes'/part['fileName']).read_bytes() for part in self.row['parts'])
        self.assertEqual(hashlib.sha256(contents).hexdigest(),self.row['sha256'])
    def test_missing_or_overlapping_volumes_rejected(self):
        for change in ['missing','overlap','order','size','http','path']:
            row=copy.deepcopy(self.row)
            if change=='missing': row['parts'].pop()
            if change=='overlap': row['parts'][1]['offset']=0
            if change=='order': row['parts'].reverse()
            if change=='size': row['parts'][0]['size']=-1
            if change=='http': row['parts'][0]['urls']=['http://example.org/archive']
            if change=='path': row['parts'][0]['fileName']='../escape'
            with self.subTest(change=change),self.assertRaises(ValueError): validate(row)
if __name__=='__main__': unittest.main()
