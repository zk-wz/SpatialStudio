import hashlib
import http.client
import importlib.util
import json
from pathlib import Path
import ssl
import socket
import subprocess
import tempfile
import threading
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
(ROOT / 'tmp').mkdir(exist_ok=True)
def module(name, path):
    spec = importlib.util.spec_from_file_location(name, ROOT / path)
    result = importlib.util.module_from_spec(spec); spec.loader.exec_module(result)
    return result
service = module('catalog_service', 'AppCenterServer/server/service.py')
local = module('local_file_service', 'AppCenterServer/local_files/service.py')


class CatalogTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT/'tmp', prefix='catalog-test.')
        self.work = Path(self.temp.name); self.release = self.work/'testing-fixture'; self.release.mkdir()
        self.key = self.work/'private.pem'; self.public = self.work/'public.der'
        subprocess.run(['openssl','genpkey','-algorithm','RSA','-pkeyopt','rsa_keygen_bits:2048','-out',str(self.key)],check=True,capture_output=True)
        subprocess.run(['openssl','pkey','-in',str(self.key),'-pubout','-outform','DER','-out',str(self.public)],check=True,capture_output=True)
        self.package='imv-1-1-test-aarch64.tar.gz'
        self.catalog = dict(schemaVersion=5,channel='testing',releaseId=self.release.name,
                            sequence=1,generatedAt=1,expiresAt=9999999999,runtimeId='test-runtime',architecture='aarch64',minimumApkVersion=1,rootfsVersion='base',environmentVersion='overlay',
                            apps=[dict(appId='imv',version='1-1',packageName='imv',desktopId='imv.desktop',launchProfileId='imv-test',validationStatus='candidate')],
                            repositorySha256='b'*64,repositorySignatureSha256='b'*64,
                            files=[dict(packageName='imv',version='1-1',filename=name,size=1,sha256='b'*64,url='https://127.0.0.1:9999/files/test/'+name)
                                   for name in [self.package]])
        self.sign(); _, files = service.load_release(self.release,self.public)
        self.server = service.Server(('127.0.0.1',0),files)
        self.thread = threading.Thread(target=self.server.serve_forever,daemon=True); self.thread.start()
    def sign(self):
        (self.release/'catalog.json').write_text(json.dumps(self.catalog))
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(self.release/'catalog.sig'),str(self.release/'catalog.json')],check=True)
        row=self.catalog['files'][0]
        response=dict(schemaVersion=5,releaseId=self.release.name,catalogSha256=service.digest(self.release/'catalog.json'),
                      appId='imv',**row)
        folder=self.release/'applications/imv'/self.catalog['apps'][0]['version'];folder.mkdir(parents=True,exist_ok=True)
        (folder/'install.json').write_text(json.dumps(response))
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(folder/'install.sig'),str(folder/'install.json')],check=True)
    def tearDown(self):
        self.server.shutdown(); self.server.server_close(); self.thread.join(); self.temp.cleanup()
    def request(self,path,method='GET',headers=None):
        client = http.client.HTTPConnection('127.0.0.1',self.server.server_port,timeout=3)
        client.request(method,path,headers=headers or {}); r = client.getresponse(); result = (r.status,dict(r.getheaders()),r.read()); client.close(); return result
    def test_only_metadata_no_package_storage_or_proxy(self):
        self.assertFalse((self.release/'repo').exists())
        code,headers,body = self.request('/v1/testing/catalog')
        self.assertEqual(code,200); self.assertEqual(json.loads(body)['files'][0]['url'],self.catalog['files'][0]['url'])
        for path in ['/files/test.zip','/v1/releases/testing-fixture/repo/spatial.db','/staging/','/v1/releases/other/catalog']:
            self.assertEqual(self.request(path)[0],404)
        self.assertLess(self.server.bytes_sent,4096)
    def test_head_range_conditional(self):
        path = '/v1/testing/catalog'; code,headers,body = self.request(path)
        self.assertEqual(self.request(path,'HEAD')[2],b'')
        self.assertEqual(self.request(path,headers={'Range':'bytes=10-19'})[2],body[10:20])
        self.assertEqual(self.request(path,headers={'If-None-Match':headers['ETag']})[0],304)
        self.assertEqual(self.request(path,headers={'Range':'bytes=2-','If-Range':'"old"'})[0],200)
        for value in ['bytes=999999-','bytes=20-10','bytes=-0','bytes=-','bytes=0-1,3-4']:
            self.assertEqual(self.request(path,headers={'Range':value})[0],416)
    def test_legacy_signature_is_ignored(self):
        (self.release/'catalog.sig').write_bytes(b'wrong')
        catalog, _ = service.load_release(self.release, None)
        self.assertEqual(self.catalog, catalog)
    def test_invalid_link(self):
        for value in ['file:///x','http://host/x','https://user:pass@host/x','https://host/x#fragment']:
            self.catalog['files'][0]['url'] = value; self.sign()
            with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_legacy_hash_field_is_ignored(self):
        self.catalog['files'][0]['sha256'] = 'wrong'; self.sign()
        service.load_release(self.release, None)
    def test_symlink_metadata_rejected(self):
        (self.release/'catalog.json').unlink(); (self.release/'catalog.json').symlink_to(self.key)
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_duplicate_and_unsafe_names(self):
        for name in ['../private.pem','imv.pkg.tar.xz']:
            self.catalog['files'][0]['filename'] = name; self.sign()
            with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_duplicate_keys_rejected(self):
        (self.release/'catalog.json').write_text('{"schemaVersion":2,"schemaVersion":2}')
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(self.release/'catalog.sig'),str(self.release/'catalog.json')],check=True)
        row=self.catalog['files'][0]
        response=dict(schemaVersion=5,releaseId=self.release.name,catalogSha256=service.digest(self.release/'catalog.json'),
                      appId='imv',**row)
        folder=self.release/'applications/imv/1-1';folder.mkdir(parents=True,exist_ok=True)
        (folder/'install.json').write_text(json.dumps(response))
        subprocess.run(['openssl','dgst','-sha256','-sign',str(self.key),'-out',str(folder/'install.sig'),str(folder/'install.json')],check=True)
        with self.assertRaises(ValueError): service.load_release(self.release,self.public)
    def test_query_traversal_post_rejected(self):
        self.assertEqual(self.request('/v1/testing/catalog?path=private.pem')[0],400)
        self.assertEqual(self.request('/../../private.pem')[0],404)
        self.assertEqual(self.request('/v1/testing/catalog','POST')[0],501)

    def test_application_and_version_request_returns_only_matching_link(self):
        route='/v1/releases/testing-fixture/applications/imv/1-1/install'
        status,_,body=self.request(route)
        self.assertEqual(status,200)
        response=json.loads(body)
        self.assertEqual((response['appId'],response['version']),('imv','1-1'))
        self.assertTrue(response['url'].endswith(self.package))
        self.assertEqual(self.request(route+'.sig')[0],200)
        self.assertEqual(self.request(route.replace('/1-1/','/2-1/'))[0],404)
        self.assertEqual(self.request(route.replace('/imv/','/unknown/'))[0],404)

    def add_release(self, name):
        previous_release, previous_catalog = self.release, self.catalog
        self.release = self.work / name
        self.release.mkdir()
        self.catalog = json.loads(json.dumps(previous_catalog))
        self.catalog['releaseId'] = name
        self.catalog['apps'][0]['version'] = '2-1'
        self.catalog['files'][0]['version'] = '2-1'
        self.catalog['files'][0]['filename'] = 'imv-2-1-test-aarch64.tar.gz'
        try:
            self.sign()
        finally:
            self.release, self.catalog = previous_release, previous_catalog
        return self.work / name

    def test_selected_alias_changes_without_removing_pinned_release_routes(self):
        second = self.add_release('testing-next')
        for selected in (second.name, self.release.name):
            self.server.files = service.load_releases(self.work, selected, self.public)
            self.assertEqual(json.loads(self.request('/v1/testing/catalog')[2])['releaseId'], selected)
            for name, version in ((self.release.name, '1-1'), (second.name, '2-1')):
                route = '/v1/releases/' + name
                status, _, body = self.request(route + '/catalog')
                self.assertEqual(status, 200)
                self.assertEqual(json.loads(body)['releaseId'], name)
                self.assertEqual(self.request(route + '/catalog.sig')[0], 200)
                status, _, body = self.request(route + '/applications/imv/' + version + '/install')
                self.assertEqual(status, 200)
                self.assertEqual((json.loads(body)['releaseId'], json.loads(body)['version']), (name, version))
                self.assertEqual(self.request(route + '/applications/imv/' + version + '/install.sig')[0], 200)
                self.assertEqual(self.request(route + '/repo/spatial.db')[0], 404)
            self.assertEqual(self.request('/v1/releases/unpublished/catalog')[0], 404)

    def test_retained_release_does_not_require_a_valid_signature(self):
        second = self.add_release('testing-next')
        (second/'catalog.sig').write_bytes(b'wrong')
        routes = service.load_releases(self.work, self.release.name, None)
        self.assertIn('/v1/releases/testing-next/catalog', routes)

    def test_retained_symlink_and_unpublished_selection_rejected(self):
        (self.work / 'testing-link').symlink_to(self.release, target_is_directory=True)
        with self.assertRaises(ValueError):
            service.load_releases(self.work, self.release.name, self.public)
        (self.work / 'testing-link').unlink()
        with self.assertRaises(ValueError):
            service.load_releases(self.work, '../testing-fixture', self.public)
        with self.assertLogs(level='WARNING'):
            routes = service.load_releases(self.work, 'unpublished', self.public)
        self.assertIn('/v1/releases/testing-fixture/catalog', routes)
        self.assertNotIn('/v1/testing/catalog', routes)

    def test_empty_catalog_starts_and_new_signed_release_is_discovered(self):
        root = self.work / 'fresh-releases'
        with self.assertLogs(level='WARNING'):
            self.server.files = service.CatalogRoutes(root, 'testing-fixture', self.public)
        self.assertEqual(self.request('/healthz')[0], 200)
        self.assertEqual(self.request('/v1/releases/testing-fixture/catalog')[0], 404)
        root.mkdir()
        self.release.rename(root / self.release.name)
        self.assertEqual(self.request('/v1/releases/testing-fixture/catalog')[0], 200)
        self.assertEqual(self.request('/v1/testing/catalog')[0], 200)
        self.assertEqual(self.request('/v1/releases/testing-fixture/applications/imv/1-1/install')[0], 200)
        self.assertEqual(self.request('/v1/releases/testing-fixture/applications/imv/2-1/install')[0], 404)

    def test_signed_empty_catalog_is_valid_and_does_not_block_startup(self):
        self.catalog.update(apps=[], files=[])
        body = self.release / 'catalog.json'
        body.write_text(json.dumps(self.catalog))
        subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(self.key),
                        '-out', str(self.release / 'catalog.sig'), str(body)], check=True)
        with self.assertLogs(level='WARNING'):
            self.server.files = service.CatalogRoutes(self.work, self.release.name, self.public)
        self.assertEqual(self.request('/healthz')[0], 200)
        self.assertEqual(json.loads(self.request('/v1/testing/catalog')[2])['apps'], [])
        self.assertEqual(self.request('/v1/releases/testing-fixture/applications/imv/1-1/install')[0], 404)

    def test_invalid_new_release_is_never_served_and_can_be_repaired(self):
        self.server.files = service.CatalogRoutes(self.work, self.release.name, self.public)
        second = self.add_release('testing-next')
        signature = (second / 'catalog.sig').read_bytes()
        (second / 'catalog.sig').write_bytes(b'wrong')
        with self.assertLogs(level='WARNING'):
            self.assertEqual(self.request('/v1/releases/testing-next/catalog')[0], 404)
        self.assertEqual(self.request('/v1/releases/testing-fixture/catalog')[0], 200)
        (second / 'catalog.sig').write_bytes(signature)
        self.assertEqual(self.request('/v1/releases/testing-next/catalog')[0], 200)

    def test_full_retained_release_capacity_keeps_fixed_routes(self):
        for index in range(service.MAX_RELEASES - 1):
            (self.work / ('extra-' + str(index))).mkdir()
        def loaded(folder, public_key):
            route = '/v1/releases/' + folder.name + '/catalog'
            entry = (folder / 'catalog.json', 'hash')
            return {}, {route: entry, '/v1/testing/catalog': entry}
        with patch.object(service, 'load_release', side_effect=loaded) as verify:
            routes = service.load_releases(self.work, self.release.name, self.public)
        self.assertEqual(verify.call_count, service.MAX_RELEASES)
        self.assertEqual(len(routes), service.MAX_RELEASES + 1)
        self.assertEqual(routes['/v1/testing/catalog'][0].parent, self.release)

    def test_retained_release_count_is_bounded_before_verification(self):
        for index in range(service.MAX_RELEASES):
            (self.work / ('extra-' + str(index))).mkdir()
        with self.assertRaisesRegex(ValueError, '数量超限'):
            service.load_releases(self.work, self.release.name, self.public)


class HttpsFilesTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT/'tmp',prefix='https-files-test.')
        self.work = Path(self.temp.name); self.packages = self.work/'packages'; self.packages.mkdir()
        self.data = b'0123456789'*1000; (self.packages/'test').mkdir(); (self.packages/'test'/'imv-1-1-test-aarch64.tar.gz').write_bytes(self.data)
        self.cert,self.key = self.work/'cert.pem',self.work/'tls.key'
        subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-sha256','-nodes','-days','1','-subj','/CN=localhost',
                        '-addext','subjectAltName=IP:127.0.0.1','-keyout',str(self.key),'-out',str(self.cert)],check=True,capture_output=True)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); context.load_cert_chain(self.cert,self.key)
        self.server = service.Server(('127.0.0.1',0),local.file_table(self.packages),'local-files',context)
        self.thread = threading.Thread(target=self.server.serve_forever,daemon=True); self.thread.start()
        self.trust = ssl.create_default_context(cafile=str(self.cert))
    def tearDown(self):
        self.server.shutdown();self.server.server_close();self.thread.join();self.temp.cleanup()
    def request(self,path='/files/test/imv-1-1-test-aarch64.tar.gz',method='GET',headers=None):
        client = http.client.HTTPSConnection('127.0.0.1',self.server.server_port,context=self.trust,timeout=3)
        client.request(method,path,headers=headers or {}); r = client.getresponse(); result=(r.status,dict(r.getheaders()),r.read());client.close();return result
    def test_actual_https_get_head_and_range(self):
        code,headers,body=self.request();self.assertEqual((code,body),(200,self.data))
        self.assertEqual(headers['ETag'],'"'+hashlib.sha256(self.data).hexdigest()+'"')
        self.assertEqual(self.request(method='HEAD')[2],b'')
        self.assertEqual(self.request(headers={'Range':'bytes=100-'})[2],self.data[100:])
        self.assertEqual(self.request(headers={'Range':'bytes=-20'})[2],self.data[-20:])
    def test_empty_start_and_later_atomic_package_publication(self):
        folder = self.work / 'empty'
        with self.assertLogs(level='WARNING'):
            self.server.files = local.file_table(folder)
        self.assertEqual(self.request('/healthz')[0], 200)
        self.assertEqual(self.request()[0], 404)
        release = folder / 'test'
        release.mkdir(parents=True)
        stage = release / '.imv.partial'
        stage.write_bytes(self.data)
        self.assertEqual(self.request('/files/test/.imv.partial')[0], 404)
        stage.rename(release / 'imv-1-1-test-aarch64.tar.gz')
        code, headers, data = self.request()
        self.assertEqual((code, data), (200, self.data))
        self.assertEqual(headers['ETag'], '"' + hashlib.sha256(self.data).hexdigest() + '"')
        self.assertEqual(self.request(headers={'Range': 'bytes=100-199'})[2], self.data[100:200])
        (release / 'imv-1-1-test-aarch64.tar.gz').unlink()
        self.assertEqual(self.request()[0], 404)
        self.assertEqual(self.request('/healthz')[0], 200)

    def test_wrong_ca_rejected(self):
        client=http.client.HTTPSConnection('127.0.0.1',self.server.server_port,timeout=3)
        try:
            with self.assertRaises(ssl.SSLCertVerificationError):client.request('GET','/healthz')
        finally:client.close()
    def test_trusted_certificate_still_requires_matching_hostname(self):
        with socket.create_connection(('127.0.0.1', self.server.server_port), timeout=3) as connection:
            with self.assertRaises(ssl.SSLCertVerificationError):
                self.trust.wrap_socket(connection, server_hostname='different-download-host.invalid')
    def test_paths_and_private_files_not_exposed(self):
        (self.packages/'private.pem').write_bytes(b'test-secret')
        for path in ['/','/v1/testing/catalog','/files/private.pem','/files/../tls.key','/files/%2e%2e/tls.key']:
            self.assertEqual(self.request(path)[0],404)
        self.assertEqual(self.request('/files/test/imv-1-1-test-aarch64.tar.gz?file=private.pem')[0],400)
    def test_symlink_rejected(self):
        (self.packages/'test'/'evil.tar.gz').symlink_to(self.key)
        with self.assertRaises(ValueError):local.file_table(self.packages)

if __name__=='__main__':unittest.main()
