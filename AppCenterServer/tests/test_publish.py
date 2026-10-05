import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('publish_links',ROOT/'AppCenterServer/scripts/publish-links.py')
publish=importlib.util.module_from_spec(spec);spec.loader.exec_module(publish)

class PublishTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(dir=ROOT/'tmp',prefix='publish-test.')
        self.work=Path(self.temp.name);self.repo=self.work/'build-repo';self.repo.mkdir()
        self.key=self.work/'private.pem'
        subprocess.run(['openssl','genpkey','-algorithm','RSA','-pkeyopt','rsa_keygen_bits:2048','-out',str(self.key)],check=True,capture_output=True)
        self.release=self.work/'catalog/releases/test-links';self.storage=self.work/'packages/test-links'
        self.files=[]
        for name in ['spatial.db','spatial.db.sig','imv-1-1-aarch64.pkg.tar.xz','imv-1-1-aarch64.pkg.tar.xz.sig']:
            data=b'signed-test-data';(self.repo/name).write_bytes(data)
            self.files.append(dict(filename=name,size=len(data),sha256=hashlib.sha256(data).hexdigest()))
        self.catalog=dict(schemaVersion=1,channel='testing',releaseId='input',sequence=1,files=self.files,
            apps=[dict(appId='imv',version='1-1',packageName='imv')],
            packages=[dict(name='imv',version='1-1',filename='imv-1-1-aarch64.pkg.tar.xz')])
    def tearDown(self):self.temp.cleanup()
    def run_publish(self, url='https://gitcode.example/releases/test-links', links=None):
        return publish.publish(self.catalog,self.repo,self.key,self.release,self.storage,url,links)
    def test_standard_packages_and_metadata_are_separate_and_immutable(self):
        result=self.run_publish()
        self.assertEqual(result['schemaVersion'],3)
        self.assertNotIn('artifact',result)
        self.assertEqual(set(p.name for p in self.storage.iterdir()),{f['filename'] for f in self.files})
        self.assertFalse(any(p.suffix=='.zip' for p in self.storage.iterdir()))
        for row in result['files']:
            self.assertEqual(row['sha256'],publish.digest(self.storage/row['filename']))
            self.assertTrue(row['url'].endswith(row['filename']))
        response=json.loads((self.release/'applications/imv/1-1/install.json').read_text())
        self.assertEqual((response['appId'],response['version']),('imv','1-1'))
        self.assertEqual(response['filename'],'imv-1-1-aarch64.pkg.tar.xz')
        self.assertEqual(response['catalogSha256'],publish.digest(self.release/'catalog.json'))
        self.assertFalse(any(p.suffix not in ('.json','.sig') for p in self.release.rglob('*') if p.is_file()))
        with self.assertRaises(ValueError):self.run_publish()
    def test_changed_signed_source_does_not_publish(self):
        (self.repo/'spatial.db').write_bytes(b'changed')
        with self.assertRaises(ValueError):self.run_publish()
        self.assertFalse(self.release.exists());self.assertFalse(self.storage.exists())
    def test_source_symlink_and_insecure_link_rejected(self):
        for url in ['http://host/x','file:///x','https://user:pass@host/x']:
            with self.assertRaises(ValueError):self.run_publish(url)
        (self.repo/'spatial.db').unlink();(self.repo/'spatial.db').symlink_to(self.key)
        with self.assertRaises(ValueError):self.run_publish()
    def test_external_links_require_every_file_and_preserve_exact_urls(self):
        links={r['filename']:'https://gitcode.example/attachments/'+str(i) for i,r in enumerate(self.files)}
        with self.assertRaises((ValueError,KeyError)):self.run_publish(links={})
        result=self.run_publish(links=links)
        self.assertEqual({r['filename']:r['url'] for r in result['files']},links)
    def test_inconsistent_application_version_refuses_publication(self):
        self.catalog['apps'][0]['version']='2-1'
        with self.assertRaises(ValueError):self.run_publish()
        self.assertFalse(self.release.exists());self.assertFalse(self.storage.exists())

if __name__=='__main__':unittest.main()
