import hashlib
import http.client
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import threading
import unittest

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('appcenter_service',ROOT/'AppCenterServer/server/service.py')
service=importlib.util.module_from_spec(spec);spec.loader.exec_module(service)

class DistributionTest(unittest.TestCase):
    def setUp(self):
        (ROOT/'tmp').mkdir(exist_ok=True)
        self.temp=tempfile.TemporaryDirectory(dir=ROOT/'tmp',prefix='distribution-test.')
        self.work=Path(self.temp.name);self.release=self.work/'testing-fixture';(self.release/'repo').mkdir(parents=True)
        self.data=b'0123456789'*1000;self.file=self.release/'repo/package.pkg.tar.xz';self.file.write_bytes(self.data)
        self.sha=hashlib.sha256(self.data).hexdigest();self.catalog=dict(schemaVersion=1,channel='testing',releaseId=self.release.name,files=[dict(filename=self.file.name,size=len(self.data),sha256=self.sha)])
        self.key=self.work/'private.pem';self.public=self.work/'public.der'
        subprocess.run(['openssl','genpkey','-algorithm','RSA','-pkeyopt','rsa_keygen_bits:2048','-out',str(self.key)],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        subprocess.run(['openssl','pkey','-in',str(self.key),'-pubout','-outform','DER','-out',str(self.public)],check=True,capture_output=True)
        self.sign();_,files=service.load_release(self.release,self.public)
        self.server=service.Server(('127.0.0.1',0),files)
        self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start()
        self.url=f'/v1/releases/{self.release.name}/repo/{self.file.name}'
    def sign(self):
        body=self.release/'catalog.json';body.write_text(json.dumps(self.catalog))
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(self.release/'catalog.sig'),str(body)],check=True)
    def tearDown(self):
        self.server.shutdown();self.server.server_close();self.thread.join();self.temp.cleanup()
    def request(self,path=None,method='GET',headers=None):
        client=http.client.HTTPConnection('127.0.0.1',self.server.server_port,timeout=3)
        client.request(method,path or self.url,headers=headers or {});response=client.getresponse();body=response.read();result=(response.status,dict(response.getheaders()),body);client.close();return result
    def test_exact_get_and_head(self):
        code,headers,body=self.request();self.assertEqual((code,body),(200,self.data));self.assertEqual(headers['ETag'],'"'+self.sha+'"')
        code,headers,body=self.request(method='HEAD');self.assertEqual((code,body),(200,b''));self.assertEqual(headers['Content-Length'],str(len(self.data)))
    def test_range_and_resume(self):
        self.assertEqual(self.request(headers={'Range':'bytes=100-'})[2],self.data[100:])
        self.assertEqual(self.request(headers={'Range':'bytes=-20'})[2],self.data[-20:])
        code,headers,body=self.request(headers={'Range':'bytes=100-199'});self.assertEqual(code,206);self.assertEqual(headers['Content-Range'],f'bytes 100-199/{len(self.data)}');self.assertEqual(body,self.data[100:200])
    def test_if_range_and_conditional(self):
        self.assertEqual(self.request(headers={'Range':'bytes=10-','If-Range':'"old"'})[0],200)
        self.assertEqual(self.request(headers={'If-None-Match':'"'+self.sha+'"'})[0],304)
    def test_invalid_range_rejected(self):
        for value in ['bytes=999999-','bytes=0-1,3-4','bytes=20-10','bytes=-0','bytes=-','items=0-1']:
            self.assertEqual(self.request(headers={'Range':value})[0],416)
    def test_unpublished_traversal_and_query_rejected(self):
        for path in ['/v1/catalog','/v1/releases/testing-fixture/repo/../../private.pem','/v1/releases/testing-fixture/repo/%2e%2e/private.pem','/staging/','/v1/releases/other/catalog']:
            self.assertEqual(self.request(path)[0],404)
        self.assertEqual(self.request(self.url+'?file=private.pem')[0],400)
    def test_corrupt_data_rejected_on_start(self):
        self.file.write_bytes(b'corrupted')
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_bad_signature_rejected(self):
        (self.release/'catalog.sig').write_bytes(b'wrong')
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_symlink_rejected(self):
        self.file.unlink();self.file.symlink_to(self.key)
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_unsafe_manifest_rejected(self):
        self.catalog['files'][0]['filename']='../private.pem';self.sign()
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_duplicate_key_rejected(self):
        body=self.release/'catalog.json';body.write_text('{"schemaVersion":1,"schemaVersion":1}')
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(self.release/'catalog.sig'),str(body)],check=True)
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)

if __name__=='__main__': unittest.main()
