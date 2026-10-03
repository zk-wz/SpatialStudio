import hashlib
import http.client
import json
import os
from pathlib import Path
import ssl
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'ArtifactStore/scripts'))
sys.path.insert(0, str(ROOT / 'ArtifactStore/server'))
from common import Error, save
from service import Server, Store
from manage_keys import manage
from artifact_store import Api, ApiError, download, manifest, settings, sync, upload


class ProtocolTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        (ROOT / 'tmp/artifact-service/tests').mkdir(parents=True, exist_ok=True)
        cls.certdir = tempfile.TemporaryDirectory(dir=ROOT / 'tmp/artifact-service/tests')
        cls.cert = Path(cls.certdir.name) / 'cert.pem'
        cls.certkey = Path(cls.certdir.name) / 'key.pem'
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
                        '-keyout', str(cls.certkey), '-out', str(cls.cert), '-subj', '/CN=127.0.0.1',
                        '-addext', 'subjectAltName=IP:127.0.0.1'], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    @classmethod
    def tearDownClass(cls):
        cls.certdir.cleanup()

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp/artifact-service/tests')
        self.base = Path(self.temp.name)
        self.database = self.base / 'keys.json'
        self.writekey, self.readkey = self.base / 'write.json', self.base / 'read.json'
        manage(self.database, 'create', 'writer', 'write', self.writekey)
        manage(self.database, 'create', 'reader', 'read', self.readkey)
        self.store = Store({'dataDir': str(self.base / 'store'), 'keysPath': str(self.database),
                            'quotaBytes': 1024*1024, 'reserveBytes': 0, 'maxFileBytes': 1024*1024})
        self.server = Server(('127.0.0.1', 0), self.store)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(self.cert, self.certkey)
        self.server.socket = context.wrap_socket(self.server.socket, server_side=True)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.cache_temp = tempfile.TemporaryDirectory(dir=ROOT / 'downloads')
        self.cfg = {'endpoint': f'https://127.0.0.1:{self.server.server_port}',
                    'keyPath': self.writekey, 'certificatePath': self.cert,
                    'manifestPath': self.base / 'manifest.json', 'documentPath': self.base / 'MEDIA.md',
                    'downloadDir': Path(self.cache_temp.name)}
        save(self.cfg['manifestPath'], {'schemaVersion': 1, 'artifacts': []})
        self.api = Api(self.cfg)
        self.data = b'protocol-test\n' * 1000
        self.sha = hashlib.sha256(self.data).hexdigest()
        self.source = self.base / 'test.pkg.tar.zst'
        self.source.write_bytes(self.data)
        self.attributes = {'id': 'test-1', 'kind': 'package', 'version': '1',
                           'runtimeId': 'test-arm64', 'source': 'test-fixture', 'license': 'MIT'}

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()
        self.cache_temp.cleanup()
        self.temp.cleanup()

    def put(self, data, start=0, total=None, sha=None):
        total = total or len(self.data)
        return self.api.request('PUT', '/v1/uploads/' + (sha or self.sha), data,
                                {'Content-Range': f'bytes {start}-{start+len(data)-1}/{total}'})

    def test_permission_required_read_write_and_revocation(self):
        reader = Api(dict(self.cfg, keyPath=self.readkey))
        self.assertEqual(reader.permissions()['mode'], 'read')
        with self.assertRaises(Error):
            upload(self.cfg, reader, self.source, self.attributes)
        self.assertEqual(self.store.usage(), 0)
        with self.assertRaises(ApiError) as denied:
            reader.request('PUT', '/v1/uploads/' + self.sha, b'a', {'Content-Range': 'bytes 0-0/1'})
        self.assertEqual(denied.exception.status, 403)
        manage(self.database, 'revoke', 'writer')
        with self.assertRaises(ApiError) as revoked:
            self.api.permissions()
        self.assertEqual(revoked.exception.status, 401)

    def test_upload_resume_register_deduplicate_and_full_sync(self):
        self.put(self.data[:100])
        self.assertFalse(self.store.progress(self.sha)['complete'])
        self.assertEqual(manifest(self.cfg)['artifacts'], [])
        with patch('artifact_store.CHUNK', 4096):
            entry = upload(self.cfg, self.api, self.source, self.attributes)
        self.assertEqual(self.store.path('blobs', self.sha).read_bytes(), self.data)
        usage = self.store.usage()
        self.assertEqual(upload(self.cfg, self.api, self.source, self.attributes), entry)
        self.assertEqual(len(manifest(self.cfg)['artifacts']), 1)
        self.assertEqual(usage, self.store.usage())
        reader = Api(dict(self.cfg, keyPath=self.readkey))
        index = sync(self.cfg, reader)
        self.assertTrue(index['candidateCacheOnly'])
        target = ROOT / index['artifacts'][0]['path']
        self.assertEqual(target.read_bytes(), self.data)
        target.unlink()
        part = target.with_name(target.name + '.part')
        part.write_bytes(self.data[:125])
        self.assertEqual(download(self.cfg, reader, entry).read_bytes(), self.data)
        self.assertFalse(part.exists())

    def test_unknown_upload_response_recovers_same_sha(self):
        original = self.api.request
        lost = [False]
        def request(method, *args, **kwargs):
            result = original(method, *args, **kwargs)
            if method == 'PUT' and not lost[0]:
                lost[0] = True
                raise ConnectionResetError('test lost response')
            return result
        with patch.object(self.api, 'request', side_effect=request):
            upload(self.cfg, self.api, self.source, self.attributes)
        self.assertEqual(len(list((self.store.root / 'blobs').iterdir())), 1)

    def test_crash_after_last_chunk_can_finalize_on_resume_query(self):
        part = self.store.path('partial', self.sha, '.part')
        part.write_bytes(self.data)
        save(self.store.path('partial', self.sha, '.json'), {'size': len(self.data)}, private=True)
        self.assertFalse(self.store.path('blobs', self.sha).exists())
        info = self.api.progress(self.sha, len(self.data))
        self.assertTrue(info['complete'])
        self.assertFalse(part.exists())
        self.assertEqual(self.store.path('blobs', self.sha).read_bytes(), self.data)

    def test_hash_failure_does_not_publish_and_does_not_register(self):
        with self.assertRaises(ApiError) as mismatch:
            self.put(b'x' * len(self.data))
        self.assertEqual(mismatch.exception.status, 422)
        self.assertFalse(self.store.path('blobs', self.sha).exists())
        self.assertEqual(manifest(self.cfg)['artifacts'], [])
        self.assertEqual(self.store.progress(self.sha)['offset'], 0)

    def test_partial_hidden_offset_and_total_conflicts(self):
        self.put(self.data[:100])
        with self.assertRaises(ApiError) as missing:
            self.api.open('GET', '/v1/blobs/' + self.sha)
        self.assertEqual(missing.exception.status, 404)
        with self.assertRaises(ApiError) as conflict:
            self.put(self.data[100:200], start=99)
        self.assertEqual(conflict.exception.status, 409)
        with self.assertRaises(ApiError):
            self.put(self.data[100:200], start=100, total=len(self.data)+1)
        self.assertEqual(self.store.progress(self.sha)['offset'], 100)

    def test_quota_disk_reserve_and_size_limits_preserve_old_blob(self):
        self.put(self.data)
        old = self.store.path('blobs', self.sha).read_bytes()
        data = b'different'
        sha = hashlib.sha256(data).hexdigest()
        self.store.quota = self.store.usage() + 1
        with self.assertRaises(ApiError) as limit:
            self.put(data, total=len(data), sha=sha)
        self.assertEqual(limit.exception.status, 507)
        self.store.quota = 1024*1024
        with patch('service.shutil.disk_usage') as disk:
            disk.return_value.free = 1
            with self.assertRaises(ApiError) as space:
                self.put(data, total=len(data), sha=sha)
            self.assertEqual(space.exception.status, 507)
        self.store.max_file = 1
        with self.assertRaises(ApiError) as size:
            self.put(data, total=len(data), sha=sha)
        self.assertEqual(size.exception.status, 400)
        self.assertEqual(self.store.path('blobs', self.sha).read_bytes(), old)

    def test_head_range_etag_and_invalid_ranges(self):
        self.put(self.data)
        connection, response = self.api.open('HEAD', '/v1/blobs/' + self.sha)
        self.assertEqual(response.getheader('Content-Length'), str(len(self.data)))
        self.assertEqual(response.read(), b'')
        connection.close()
        connection, response = self.api.open('GET', '/v1/blobs/' + self.sha, headers={'Range': 'bytes=4-20'})
        self.assertEqual(response.status, 206)
        self.assertEqual(response.read(), self.data[4:21])
        connection.close()
        with self.assertRaises(ApiError) as bad:
            self.api.open('GET', '/v1/blobs/' + self.sha, headers={'Range': 'bytes=999999-'})
        self.assertEqual(bad.exception.status, 416)
        connection, response = self.api.open('GET', '/v1/blobs/' + self.sha,
                                               headers={'Range': 'bytes=4-', 'If-Range': '"other"'})
        self.assertEqual(response.status, 200)
        self.assertEqual(response.read(), self.data)
        connection.close()
        with self.assertRaises(ApiError) as cached:
            self.api.open('GET', '/v1/blobs/' + self.sha, headers={'If-None-Match': '"'+self.sha+'"'})
        self.assertEqual(cached.exception.status, 304)

    def test_tls_and_private_credentials_required(self):
        untrusted = Api(self.cfg)
        untrusted.context = ssl.create_default_context()
        with self.assertRaises(ssl.SSLCertVerificationError):
            untrusted.permissions()
        wrong_host = Api(dict(self.cfg, endpoint=f'https://localhost:{self.server.server_port}'))
        with self.assertRaises(ssl.SSLCertVerificationError):
            wrong_host.permissions()
        os.chmod(self.writekey, 0o644)
        with self.assertRaises(Error):
            Api(self.cfg)

    def test_manifest_rejects_redirect_paths_duplicates_and_unsigned_status(self):
        entry = upload(self.cfg, self.api, self.source, self.attributes)
        for altered in [dict(entry, url='https://attacker.invalid/file'),
                        dict(entry, filename='../file'), dict(entry, status='verified')]:
            save(self.cfg['manifestPath'], {'schemaVersion': 1, 'artifacts': [altered]})
            with self.assertRaises(Error):
                manifest(self.cfg)
        save(self.cfg['manifestPath'], {'schemaVersion': 1, 'artifacts': [entry, entry]})
        with self.assertRaises(Error):
            manifest(self.cfg)

    def test_failed_sync_does_not_replace_ready_index_or_accept_bad_cache(self):
        entry = upload(self.cfg, self.api, self.source, self.attributes)
        sync(self.cfg, self.api)
        ready = self.cfg['downloadDir'] / 'ready-index.json'
        before = ready.read_bytes()
        target = self.cfg['downloadDir'] / self.sha / entry['filename']
        target.write_bytes(b'corrupt')
        with self.assertRaises(Error):
            sync(self.cfg, self.api)
        self.assertEqual(ready.read_bytes(), before)
        target.unlink()
        self.store.path('blobs', self.sha).write_bytes(b'x' * len(self.data))
        with self.assertRaises(Error):
            sync(self.cfg, self.api)
        self.assertFalse(target.exists())
        self.assertFalse(target.with_name(target.name+'.part').exists())
        self.assertEqual(ready.read_bytes(), before)

    def test_concurrent_manifest_edit_not_overwritten_or_bound_to_wrong_index(self):
        entry = upload(self.cfg, self.api, self.source, self.attributes)
        before = self.cfg['manifestPath'].read_bytes()
        original = self.api.permissions
        def changed(*args, **kwargs):
            self.cfg['manifestPath'].write_bytes(before + b'\n')
            return original(*args, **kwargs)
        with patch.object(self.api, 'permissions', side_effect=changed):
            with self.assertRaises(Error):
                sync(self.cfg, self.api)
        self.assertFalse((self.cfg['downloadDir'] / 'ready-index.json').exists())
        self.cfg['manifestPath'].write_bytes(before)
        with patch.object(self.api, 'permissions', side_effect=changed):
            with self.assertRaises(Error):
                upload(self.cfg, self.api, self.source, self.attributes)
        self.assertEqual(self.cfg['manifestPath'].read_bytes(), before + b'\n')

    def test_paths_unauthenticated_and_symlink_storage_are_not_exposed(self):
        connection = http.client.HTTPSConnection('127.0.0.1', self.server.server_port,
                                                context=self.api.context)
        connection.request('GET', '/v1/permissions')
        response = connection.getresponse()
        self.assertEqual(response.status, 401)
        response.read()
        connection.close()
        unsafe = self.store.root / 'blobs' / self.sha
        unsafe.symlink_to(self.source)
        with self.assertRaises(ApiError) as denied:
            self.api.open('GET', '/v1/blobs/' + self.sha)
        self.assertEqual(denied.exception.status, 409)
        connection = http.client.HTTPSConnection('127.0.0.1', self.server.server_port,
                                                context=self.api.context)
        connection.request('GET', '/v1/blobs/../../keys.json', headers={'Authorization': 'Bearer '+self.api.token})
        response = connection.getresponse()
        self.assertEqual(response.status, 404)
        response.read()
        connection.close()

    def test_key_lifecycle_uniqueness_list_contains_no_token(self):
        with self.assertRaises(Error):
            manage(self.database, 'create', 'reader', 'read', self.base / 'new.json')
        listing = manage(self.database, 'list')
        self.assertNotIn('token', json.dumps(listing).lower())
        manage(self.database, 'revoke', 'reader')
        self.assertTrue(next(k for k in manage(self.database, 'list') if k['id'] == 'reader')['revoked'])


if __name__ == '__main__':
    unittest.main()
