import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('publish_links',ROOT/'AppCenterServer/scripts/publish-links.py')
publish=importlib.util.module_from_spec(spec);spec.loader.exec_module(publish)

class PublishTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(dir=ROOT/'tmp',prefix='publish-test.')
        self.work=Path(self.temp.name);self.repo=self.work/'build-repo';self.repo.mkdir()
        self.key=self.work/'private.pem'
        subprocess.run(['openssl','genpkey','-algorithm','RSA','-pkeyopt','rsa_keygen_bits:2048','-out',str(self.key)],check=True,capture_output=True)
        self.release=self.work/'catalog/releases/test-links';self.archive=self.work/'packages/test-links.zip'
        self.files=[]
        for name in ['spatial.db','spatial.db.sig']:
            data=b'signed-test-data';(self.repo/name).write_bytes(data)
            self.files.append(dict(filename=name,size=len(data),sha256=hashlib.sha256(data).hexdigest()))
        self.catalog=dict(schemaVersion=1,channel='testing',releaseId='old',sequence=1,files=self.files)
    def tearDown(self):self.temp.cleanup()
    def test_bundle_and_metadata_are_separate_and_immutable(self):
        result=publish.publish(self.catalog,self.repo,self.key,self.release,self.archive,'https://gitcode.example/releases/test.zip')
        self.assertEqual(set(p.name for p in self.release.iterdir()),{'catalog.json','catalog.sig'})
        self.assertEqual(result['schemaVersion'],2)
        self.assertEqual(result['artifact']['sha256'],publish.digest(self.archive))
        self.assertEqual(result['artifact']['size'],self.archive.stat().st_size)
        with zipfile.ZipFile(self.archive) as z:
            self.assertEqual(set(z.namelist()),{f['filename'] for f in self.files})
            self.assertEqual(z.read('spatial.db'),b'signed-test-data')
        with self.assertRaises(ValueError):publish.publish(self.catalog,self.repo,self.key,self.release,self.archive,'https://host/x')
    def test_changed_signed_source_does_not_publish(self):
        (self.repo/'spatial.db').write_bytes(b'changed')
        with self.assertRaises(ValueError):publish.publish(self.catalog,self.repo,self.key,self.release,self.archive,'https://host/x')
        self.assertFalse(self.release.exists());self.assertFalse(self.archive.exists())
    def test_source_symlink_and_insecure_link_rejected(self):
        for url in ['http://host/x','file:///x','https://user:pass@host/x']:
            with self.assertRaises(ValueError):publish.publish(self.catalog,self.repo,self.key,self.release,self.archive,url)
        (self.repo/'spatial.db').unlink();(self.repo/'spatial.db').symlink_to(self.key)
        with self.assertRaises(ValueError):publish.publish(self.catalog,self.repo,self.key,self.release,self.archive,'https://host/x')

if __name__=='__main__':unittest.main()
