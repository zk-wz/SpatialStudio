import importlib.util
import hashlib
import io
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch
import urllib.error

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('gitcode_upload', ROOT / 'AppCenterServer/scripts/upload-gitcode.py')
upload = importlib.util.module_from_spec(spec)
spec.loader.exec_module(upload)


class Response:
    def __init__(self, body=b'{}', status=200, headers=None, url='https://gitcode.com/x'):
        self.body = io.BytesIO(body)
        self.status, self.headers, self.url = status, headers or {}, url

    def __enter__(self): return self
    def __exit__(self, *_): pass
    def read(self, size=-1): return self.body.read(size)


class Opener:
    def __init__(self, responses): self.responses, self.requests = list(responses), []
    def open(self, request, timeout=None):
        self.requests.append(request)
        value = self.responses.pop(0)
        if isinstance(value, Exception): raise value
        return value


class GitCodeUploadTest(unittest.TestCase):
    def test_selected_upload_does_not_require_unselected_package_files(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            folder = Path(directory)
            payload = b'selected-archive'
            (folder / 'selected.tar.gz').write_bytes(payload)
            rows = [dict(packageName=name, version='1-1', filename=filename, size=len(payload),
                         sha256=hashlib.sha256(payload).hexdigest())
                    for name, filename in [('selected', 'selected.tar.gz'), ('missing', 'missing.tar.gz')]]
            with patch.object(upload, 'verify_bundle') as verify:
                prepared, pending = upload.prepare(dict(files=rows), folder, {}, {}, {'selected'})
                self.assertEqual(2, len(prepared))
                self.assertEqual(2, len(pending))
                verify.assert_called_once()
                self.assertEqual('selected', verify.call_args.args[1]['packageName'])
                with self.assertRaises(ValueError): upload.prepare(dict(files=rows), folder, {}, {})

    def test_token_storage_is_private_atomic_and_outside_temporary_directories(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            root = Path(directory)
            path = root / '.secrets/gitcode/token'
            with patch.object(upload, 'ROOT', root), patch.object(upload, 'ignored', return_value=True):
                upload.store_token(path, 'fixture-private-value')
                self.assertEqual('fixture-private-value', upload.token_from_file(path))
                self.assertEqual(0o600, path.stat().st_mode & 0o777)
                self.assertEqual(0o700, path.parent.stat().st_mode & 0o777)
                with self.assertRaises(ValueError): upload.store_token(path, 'invalid value')
                self.assertEqual('fixture-private-value', upload.token_from_file(path))
                self.assertEqual([path], list(path.parent.iterdir()))
                with self.assertRaisesRegex(ValueError, '持久'):
                    upload.store_token(root / 'tmp/gitcode/token', 'fixture-private-value')

    def test_token_setup_never_overwrites_a_symbolic_link(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            root = Path(directory)
            path = root / '.secrets/gitcode/token'
            path.parent.mkdir(parents=True)
            other = root / '.secrets/other'
            other.write_text('original')
            path.symlink_to(other)
            with patch.object(upload, 'ROOT', root), patch.object(upload, 'ignored', return_value=True):
                with self.assertRaises(ValueError): upload.store_token(path, 'fixture-private-value')
            self.assertEqual('original', other.read_text())

    def test_resume_digest_reads_every_byte_in_order_with_exact_range_bounds(self):
        body = b'a' * (8 * 1024 * 1024) + b'tail'
        opener = Opener([
            Response(body[:-4], 206, {'Content-Range': f'bytes 0-8388607/{len(body)}'}, url='https://cdn.example/a?signature=fixture'),
            Response(body[-4:], 206, {'Content-Range': f'bytes 8388608-8388611/{len(body)}'}),
        ])
        with patch.object(upload.urllib.request, 'build_opener', return_value=opener):
            self.assertEqual((len(body), hashlib.sha256(body).hexdigest()), upload.remote_digest('https://gitcode.com/a', len(body)))
        self.assertEqual(['bytes=0-8388607', 'bytes=8388608-8388611'],
                         [r.get_header('Range') for r in opener.requests])
        self.assertEqual('https://cdn.example/a?signature=fixture', opener.requests[1].full_url)

    def test_resume_digest_obeys_bounded_retry_after_without_skipping_bytes(self):
        limited = urllib.error.HTTPError('https://gitcode.com/a', 429, 'Too Many Requests', {'Retry-After': '2'}, None)
        opener = Opener([limited, Response(b'ab', 206, {'Content-Range': 'bytes 0-1/2'})])
        with patch.object(upload.urllib.request, 'build_opener', return_value=opener), patch.object(upload.time, 'sleep') as sleep, patch('builtins.print'):
            self.assertEqual((2, hashlib.sha256(b'ab').hexdigest()), upload.remote_digest('https://gitcode.com/a', 2))
        sleep.assert_called_once_with(2)
        self.assertEqual(['bytes=0-1', 'bytes=0-1'], [r.get_header('Range') for r in opener.requests])

    def test_resume_digest_does_not_wait_past_the_bounded_retry_window(self):
        limited = urllib.error.HTTPError('https://gitcode.com/a', 429, 'Too Many Requests', {'Retry-After': '120'}, None)
        with patch.object(upload.urllib.request, 'build_opener', return_value=Opener([limited])), patch.object(upload.time, 'sleep') as sleep:
            with self.assertRaises(ValueError): upload.remote_digest('https://gitcode.com/a', 2)
        sleep.assert_not_called()

    def test_resume_digest_rejects_short_extra_shifted_and_ignored_ranges(self):
        responses = [Response(b'a', 206, {'Content-Range': 'bytes 0-1/2'}),
                     Response(b'abc', 206, {'Content-Range': 'bytes 0-1/2'}),
                     Response(b'ab', 206, {'Content-Range': 'bytes 1-2/2'}),
                     Response(b'ab', 200, {'Content-Range': 'bytes 0-1/2'})]
        for response in responses:
            with self.subTest(response=response), patch.object(upload.urllib.request, 'build_opener', return_value=Opener([response])):
                with self.assertRaises(ValueError): upload.remote_digest('https://gitcode.com/a', 2)

    def test_resume_checks_existing_bytes_with_bounded_parallel_reads(self):
        rows = [dict(filename=f'app-{i}.tar.gz', size=12, sha256='a' * 64) for i in range(6)]
        prefix = 'https://gitcode.com/owner/repo/releases/download/batch/'
        release = {'assets': [dict(name=r['filename'], browser_download_url=prefix+r['filename']) for r in rows]}
        barrier, lock = threading.Barrier(3), threading.Lock()
        active = peak = 0
        def check(url, size):
            nonlocal active, peak
            with lock:
                active += 1
                peak = max(peak, active)
            barrier.wait(timeout=5)
            with lock:
                active -= 1
            return size, 'a' * 64
        with patch.object(upload, 'remote_digest', side_effect=check), patch('builtins.print'):
            upload.verify_existing(release, [(r, None) for r in rows], 'owner', 'repo', 'batch')
        self.assertEqual(3, peak)
        self.assertTrue(all(r['url'] == prefix+r['filename'] for r in rows))

    def test_resume_rejects_wrong_existing_bytes_without_granting_a_link(self):
        row = dict(filename='app.tar.gz', size=12, sha256='a' * 64)
        release = {'assets': [dict(name=row['filename'], browser_download_url='https://gitcode.com/owner/repo/releases/download/batch/app.tar.gz')]}
        with patch.object(upload, 'remote_digest', return_value=(12, 'b' * 64)), self.assertRaises(ValueError):
            upload.verify_existing(release, [(row, None)], 'owner', 'repo', 'batch')
        self.assertNotIn('url', row)

    def test_auth_check_reads_permissions_without_uploading_or_returning_token(self):
        class Config:
            def get(self, key): return {'gitcode.owner': 'CookedMelon', 'gitcode.repo': 'SpatialStudioApp'}[key]
            def path_value(self, key): return ROOT / '.secrets/gitcode/token'
        permissions = {'role_info': {'name': 'Owner', 'access_level': 50},
                       'resource_trees': [{'scope': 'tag', 'actions': [{'action': 'create', 'selected': True}]}]}
        with patch.object(upload, 'token_from_file', return_value='private-value'), patch.object(upload.GitCode, 'api', return_value=permissions) as request:
            result = upload.check_auth(Config())
        request.assert_called_once_with('GET')
        self.assertEqual(result['role'], 'Owner')
        self.assertTrue(result['tagCreate'])
        self.assertFalse(result['releaseUploadVerified'])
        self.assertNotIn('private-value', str(result))

    def test_authenticated_redirect_does_not_forward_pat_to_another_host(self):
        request = upload.urllib.request.Request('https://api.gitcode.com/api/v5/user', headers={'Authorization': 'Bearer private-value'})
        with self.assertRaises(ValueError):
            upload.HTTPSRedirect().redirect_request(request, None, 302, 'Found', {}, 'https://other.example/')

    def test_api_uses_header_then_documented_query_fallback_without_printing_token(self):
        api = upload.GitCode('CookedMelon', 'SpatialStudioApp', 'private-value')
        error = urllib.error.HTTPError('https://api.gitcode.com/x', 401, 'Unauthorized', {}, None)
        opener = Opener([error, Response(b'{"url":"ok"}')])
        api.opener = opener
        self.assertEqual(api.api('GET', '/tag/upload_url', query={'file_name': 'a.tar.gz'}), {'url': 'ok'})
        self.assertEqual(len(opener.requests), 2)
        self.assertEqual(opener.requests[0].get_header('Authorization'), 'Bearer private-value')
        self.assertNotIn('access_token=', opener.requests[0].full_url)
        self.assertIn('access_token=private-value', opener.requests[1].full_url)

    def test_release_asset_rejects_archives_other_tags_and_duplicates(self):
        name = 'a.tar.gz'
        good = 'https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/apps-2026-10-13/a.tar.gz'
        args = ('CookedMelon', 'SpatialStudioApp', 'apps-2026-10-13')
        self.assertEqual(upload.public_asset({'assets': [{'name': name, 'browser_download_url': good}]}, name, *args), good)
        for url in (good.replace('/releases/download/', '/-/archive/'), good.replace('2026-10-13', '2026-10-12')):
            with self.assertRaises(ValueError):
                upload.public_asset({'assets': [{'name': name, 'browser_download_url': url}]}, name, *args)
        with self.assertRaises(ValueError):
            upload.public_asset({'assets': [{'name': name, 'browser_download_url': good}] * 2}, name, *args)

    def test_anonymous_range_checks_total_size(self):
        good = Response(b'a', 206, {'Content-Range': 'bytes 0-0/12'})
        bad = Response(b'a', 206, {'Content-Range': 'bytes 0-0/13'})
        with patch.object(upload.urllib.request, 'build_opener', side_effect=[Opener([good]), Opener([bad])]):
            upload.anonymous_range('https://gitcode.com/a', 12)
            with self.assertRaises(ValueError): upload.anonymous_range('https://gitcode.com/a', 12)

    def test_put_streams_bytes_and_sends_exact_server_headers(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            path = Path(directory) / 'a.tar.gz'
            path.write_bytes(b'a' * (1024 * 1024 + 5))
            api = upload.GitCode('CookedMelon', 'SpatialStudioApp', 'private-value')
            api.api = lambda *a, **k: {'url': 'https://uploads.example/object?signature=private', 'headers': {'x-obs-acl': 'public-read', 'Content-Type': 'application/gzip'}}
            class Connection:
                def __init__(self, *a, **k): self.data = bytearray(); self.headers = {}
                def putrequest(self, method, path): self.method, self.path = method, path
                def putheader(self, key, value): self.headers[key] = value
                def endheaders(self): pass
                def send(self, block): self.data.extend(block)
                def getresponse(self): return Response(b'', 200)
                def close(self): pass
            connection = Connection()
            with patch.object(upload.http.client, 'HTTPSConnection', return_value=connection): api.upload('apps-2026-10-13', path)
            self.assertEqual(connection.method, 'PUT')
            self.assertEqual(connection.path, '/object?signature=private')
            self.assertEqual(connection.headers['Content-Length'], str(path.stat().st_size))
            self.assertEqual(bytes(connection.data), path.read_bytes())

    def test_partial_batch_receipt_can_supply_next_batch_links(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            fake_root = Path(directory)
            folder = fake_root / 'AppCenterServer/bootstrap'
            folder.mkdir(parents=True)
            row = dict(packageName='chromium', version='1-1', filename='chromium-1-1-aarch64.tar.gz',
                       size=12, sha256='a' * 64,
                       url='https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/apps-2026-10-13/chromium-1-1-aarch64.tar.gz')
            path = folder / 'gitcode-apps-2026-10-13-assets.json'
            with patch.object(upload, 'ROOT', fake_root):
                upload.output_assets(path, 'b' * 64, [row], 'AppCenterServer/apps/client-versions/1.0.25.json',
                                     'https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-10-13')
                self.assertEqual(upload.previous_links([str(path.relative_to(fake_root))]),
                                 {('chromium', '1-1', row['filename'], 12): {'url': row['url'], 'sha256': row['sha256']}})
                with self.assertRaises(ValueError): upload.output_assets(path, 'b' * 64, [row], 'x', 'https://gitcode.com/x')


if __name__ == '__main__': unittest.main()
