import copy
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import subprocess
import unittest
from urllib.parse import quote

ROOT = Path(__file__).resolve().parents[2]
(ROOT / 'tmp').mkdir(exist_ok=True)
spec = importlib.util.spec_from_file_location('bootstrap_local', ROOT / 'AppCenterServer/scripts/bootstrap-local.py')
bootstrap = importlib.util.module_from_spec(spec); spec.loader.exec_module(bootstrap)


class Response(io.BytesIO):
    def __init__(self, body, status=200, headers=None):
        super().__init__(body)
        self.status = status
        self.headers = headers or {}


class Opener:
    def __init__(self, response):
        self.response = response
        self.request = None

    def open(self, request, timeout):
        self.request = request
        return self.response


class BootstrapTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='bootstrap-test.')
        self.work = Path(self.temp.name)
        self.payload = b'complete locked application archive'
        self.row = dict(filename='app-1-1-aarch64.tar.gz', packageName='app', version='1-1',
                        url='https://gitcode.example/asset', size=len(self.payload),
                        sha256=hashlib.sha256(self.payload).hexdigest())
        self.target = self.work / self.row['filename']

    def tearDown(self):
        self.temp.cleanup()

    def test_complete_download_is_reused_without_network(self):
        self.assertTrue(bootstrap.download(self.row, self.target, opener=Opener(Response(self.payload))))
        self.assertFalse(bootstrap.download(self.row, self.target, offline=True))

    def test_partial_download_resumes_with_exact_range(self):
        self.target.with_name(self.target.name + '.part').write_bytes(self.payload[:5])
        opener = Opener(Response(self.payload[5:], 206, {'Content-Range': f'bytes 5-{len(self.payload)-1}/{len(self.payload)}'}))
        bootstrap.download(self.row, self.target, opener=opener)
        self.assertEqual(opener.request.get_header('Range'), 'bytes=5-')
        self.assertEqual(self.target.read_bytes(), self.payload)

    def test_ignored_range_restarts_instead_of_appending(self):
        self.target.with_name(self.target.name + '.part').write_bytes(self.payload[:5])
        bootstrap.download(self.row, self.target, opener=Opener(Response(self.payload)))
        self.assertEqual(self.target.read_bytes(), self.payload)

    def test_wrong_range_or_transformed_content_is_rejected(self):
        for headers in ({'Content-Range': f'bytes 3-{len(self.payload)-1}/{len(self.payload)}'},
                        {'Content-Encoding': 'gzip'}, {'Content-Length': '5'}):
            with self.subTest(headers=headers), self.assertRaises(ValueError):
                bootstrap.download(self.row, self.target, opener=Opener(Response(self.payload, 206 if 'Content-Range' in headers else 200, headers)))
        self.assertFalse(self.target.exists())

    def test_truncated_download_is_retained_for_retry(self):
        with self.assertRaises(ValueError):
            bootstrap.download(self.row, self.target, opener=Opener(Response(self.payload[:5])))
        self.assertEqual(self.target.with_name(self.target.name + '.part').read_bytes(), self.payload[:5])

    def test_wrong_hash_never_becomes_public_file(self):
        with self.assertRaises(ValueError):
            bootstrap.download(self.row, self.target, opener=Opener(Response(b'x' * len(self.payload))))
        self.assertFalse(self.target.exists())

    def test_existing_corruption_and_symlinks_are_preserved_and_rejected(self):
        self.target.write_bytes(b'corrupt')
        with self.assertRaises(ValueError): bootstrap.download(self.row, self.target)
        self.assertEqual(self.target.read_bytes(), b'corrupt')
        self.target.unlink(); self.target.symlink_to(self.work / 'elsewhere')
        with self.assertRaises(ValueError): bootstrap.download(self.row, self.target)

    def test_https_downgrade_and_credentials_are_rejected(self):
        for url in ('http://host/file', 'https://user:password@host/file', 'https://host/file#fragment'):
            with self.subTest(url=url), self.assertRaises(ValueError): bootstrap.https_url(url)
        with self.assertRaises(ValueError):
            bootstrap.HTTPSRedirect().redirect_request(None, None, 302, '', {}, 'http://host/file')

    def test_download_origins_never_leak_into_local_catalog(self):
        body = bootstrap.load_manifest(ROOT / bootstrap.DEFAULT_MANIFEST)
        catalog = bootstrap.local_catalog(body, 'local-test', 'https://127.0.0.1:14222', now=100)
        self.assertTrue(all(r['url'].startswith('https://127.0.0.1:14222/files/local-test/') for r in catalog['files']))
        self.assertNotIn('gitcode.com', json.dumps(catalog))
        self.assertEqual(catalog['expiresAt'], 100 + 30 * 86400)
        self.assertTrue(all('gitcode.com' in r['url'] for r in body['bundles']))

    def test_manifest_traversal_and_duplicate_files_are_rejected(self):
        original = bootstrap.load_manifest(ROOT / bootstrap.DEFAULT_MANIFEST)
        for name in ('../app.tar.gz', 'bad/name.tar.gz', 'file.pkg.tar.xz'):
            body = copy.deepcopy(original); body['bundles'][0]['filename'] = name
            p = self.work / 'manifest.json'; p.write_text(json.dumps(body))
            with self.assertRaises(ValueError): bootstrap.load_manifest(p)
        body = copy.deepcopy(original); body['bundles'].append(body['bundles'][0])
        p.write_text(json.dumps(body))
        with self.assertRaises(ValueError): bootstrap.load_manifest(p)

    def test_new_developer_generates_local_trust_and_signed_install_metadata(self):
        key, public = self.work / 'private/catalog.pem', self.work / 'catalog.der'
        bootstrap.signing_key(key, public)
        body = bootstrap.load_manifest(ROOT / bootstrap.DEFAULT_MANIFEST)
        catalog = bootstrap.local_catalog(body, 'local-test', 'https://127.0.0.1:14222')
        folder = self.work / 'catalog/releases/local-test'
        self.assertTrue(bootstrap.publish_catalog(catalog, folder, key, public))
        value, routes = bootstrap.load_release(folder, public)
        self.assertEqual(value['apps'], body['catalog']['apps'])
        for app in body['catalog']['apps']:
            self.assertIn(f'/v1/releases/local-test/applications/{quote(app["appId"], safe="")}/{quote(app["version"], safe="")}/install', routes)
        self.assertFalse(bootstrap.publish_catalog(catalog, folder, key, public))
        changed = bootstrap.local_catalog(body, 'local-test', 'https://127.0.0.1:9999')
        with self.assertRaises(ValueError): bootstrap.publish_catalog(changed, folder, key, public)
        self.assertEqual(bootstrap.load_release(folder, public)[0], value)

    def test_missing_private_key_never_overwrites_publisher_trust(self):
        public = ROOT / 'AppCenterServer/trust/catalog-public.der'
        before = public.read_bytes()
        with self.assertRaises(ValueError): bootstrap.signing_key(self.work / 'private.pem', public)
        self.assertEqual(public.read_bytes(), before)

    def test_incompatible_existing_key_is_rejected_before_publication(self):
        key, public = self.work / 'private.pem', self.work / 'public.der'
        subprocess.run(['openssl', 'genpkey', '-algorithm', 'RSA', '-pkeyopt', 'rsa_keygen_bits:2048', '-out', str(key)],
                       check=True, capture_output=True)
        with self.assertRaisesRegex(ValueError, 'RSA-3072'):
            bootstrap.signing_key(key, public)
        self.assertFalse(public.exists())
