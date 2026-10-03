#!/usr/bin/env python3
"""只在 loopback 提供制品 API，由 Nginx 管理公网 TLS。"""
import argparse
import hashlib
import hmac
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import shutil
import socket
import sys
import threading

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from common import CHUNK, SHA, Error, digest, load, require, save, sync_dir


class Failure(Exception):
    def __init__(self, status, code):
        self.status, self.code = status, code


class Store:
    def __init__(self, settings):
        self.root = Path(settings['dataDir']).resolve()
        self.keys = Path(settings['keysPath'])
        self.quota = settings['quotaBytes']
        self.reserve = settings['reserveBytes']
        self.max_file = settings['maxFileBytes']
        self.write_lock = threading.Lock()
        for child in ('blobs', 'partial'):
            (self.root / child).mkdir(parents=True, exist_ok=True)

    def path(self, child, sha, suffix=''):
        path = self.root / child / (sha + suffix)
        if path.is_symlink() or not path.resolve().is_relative_to(self.root):
            raise Failure(409, 'UNSAFE_PATH')
        return path

    def auth(self, header, write=False):
        if not header or not header.startswith('Bearer ') or len(header) > 512:
            raise Failure(401, 'AUTH_REQUIRED')
        supplied = hashlib.sha256(header[7:].encode()).hexdigest()
        for key in load(self.keys)['keys']:
            if hmac.compare_digest(supplied, key['tokenSha256']) and not key.get('revoked', False):
                if write and key['mode'] != 'write':
                    raise Failure(403, 'WRITE_DENIED')
                return {'schemaVersion': 1, 'keyId': key['id'], 'mode': key['mode']}
        raise Failure(401, 'INVALID_KEY')

    def usage(self):
        return sum(p.stat().st_size for child in ('blobs', 'partial')
                   for p in (self.root / child).iterdir() if p.is_file())

    def progress(self, sha, recover=False):
        blob = self.path('blobs', sha)
        if blob.exists():
            return {'schemaVersion': 1, 'sha256': sha, 'offset': blob.stat().st_size,
                    'size': blob.stat().st_size, 'complete': True}
        part = self.path('partial', sha, '.part')
        meta = self.path('partial', sha, '.json')
        size = load(meta)['size'] if meta.exists() else None
        if recover and size is not None and part.exists() and part.stat().st_size == size:
            if not self.write_lock.acquire(blocking=False):
                raise Failure(409, 'WRITE_BUSY')
            try:
                if not self.path('blobs', sha).exists():
                    self.finalize(sha, size)
                return self.progress(sha)
            finally:
                self.write_lock.release()
        return {'schemaVersion': 1, 'sha256': sha,
                'offset': part.stat().st_size if part.exists() else 0,
                'size': size, 'complete': False}

    def finalize(self, sha, total):
        part = self.path('partial', sha, '.part')
        meta = self.path('partial', sha, '.json')
        actual, size = digest(part)
        if actual != sha or size != total:
            part.unlink()
            meta.unlink(missing_ok=True)
            raise Failure(422, 'HASH_MISMATCH')
        os.replace(part, self.path('blobs', sha))
        sync_dir(self.root / 'blobs')
        meta.unlink(missing_ok=True)

    def put(self, handler, sha, start, end, total, length):
        if not (0 <= start <= end < total <= self.max_file and
                end - start + 1 == length and 0 < length <= CHUNK):
            raise Failure(400, 'BAD_CHUNK')
        if not self.write_lock.acquire(blocking=False):
            raise Failure(409, 'WRITE_BUSY')
        try:
            info = self.progress(sha)
            if info['complete']:
                if info['size'] != total:
                    raise Failure(409, 'SIZE_CONFLICT')
                return info
            if info['offset'] != start or info['size'] not in (None, total):
                raise Failure(409, 'OFFSET_CONFLICT')
            if self.usage() + length + 1024 > self.quota or shutil.disk_usage(self.root).free < length + self.reserve:
                raise Failure(507, 'STORAGE_LIMIT')
            part = self.path('partial', sha, '.part')
            meta = self.path('partial', sha, '.json')
            # Persist declared total before bytes; an interrupted write may resume at actual offset.
            save(meta, {'size': total}, private=True)
            with part.open('ab') as out:
                remaining = length
                while remaining:
                    block = handler.rfile.read(min(remaining, 256 * 1024))
                    if not block:
                        raise Failure(400, 'INCOMPLETE_CHUNK')
                    out.write(block)
                    remaining -= len(block)
                out.flush()
                os.fsync(out.fileno())
            if end + 1 == total:
                self.finalize(sha, total)
            return self.progress(sha)
        finally:
            self.write_lock.release()


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    server_version = 'ArtifactStore/1'

    def setup(self):
        super().setup()
        self.connection.settimeout(90)

    def log_message(self, fmt, *args):
        # Never log request target, headers or tokens (Nginx has a bounded status-only log).
        pass

    def respond(self, status, value, extra=None):
        data = json.dumps(value, separators=(',', ':')).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Connection', 'close')
        for key, val in (extra or {}).items():
            self.send_header(key, str(val))
        self.end_headers()
        if self.command != 'HEAD':
            self.wfile.write(data)
        self.close_connection = True

    def do_GET(self):
        self.run()

    def do_HEAD(self):
        self.run()

    def do_PUT(self):
        self.run()

    def run(self):
        try:
            # Reject ambiguous framing, including duplicate headers.
            for name in ('Authorization', 'Content-Length', 'Content-Range', 'Range'):
                if len(self.headers.get_all(name, [])) > 1:
                    raise Failure(400, 'DUPLICATE_HEADER')
            if self.headers.get('Transfer-Encoding'):
                raise Failure(400, 'UNSUPPORTED_ENCODING')
            identity = self.server.store.auth(self.headers.get('Authorization'), self.command == 'PUT')
            if self.path == '/v1/permissions' and self.command == 'GET':
                self.respond(200, identity)
                return
            match = re.fullmatch(r'/v1/(blobs|uploads)/([0-9a-f]{64})', self.path)
            if not match:
                raise Failure(404, 'NOT_FOUND')
            kind, sha = match.groups()
            if kind == 'uploads':
                self.server.store.auth(self.headers.get('Authorization'), True)
                if self.command == 'GET':
                    self.respond(200, self.server.store.progress(sha, recover=True))
                elif self.command == 'PUT':
                    content_range = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', self.headers.get('Content-Range', ''))
                    length = self.headers.get('Content-Length', '')
                    if not content_range or not length.isdigit():
                        raise Failure(400, 'BAD_CHUNK')
                    result = self.server.store.put(self, sha, *map(int, content_range.groups()), int(length))
                    self.respond(200 if result['complete'] else 202, result)
                else:
                    raise Failure(405, 'METHOD_DENIED')
            elif self.command in ('GET', 'HEAD'):
                self.download(sha)
            else:
                raise Failure(405, 'METHOD_DENIED')
        except Failure as error:
            self.respond(error.status, {'schemaVersion': 1, 'error': error.code})
        except (BrokenPipeError, ConnectionResetError, socket.timeout):
            self.close_connection = True
        except (OSError, Error, ValueError, KeyError, TypeError, json.JSONDecodeError):
            self.respond(503, {'schemaVersion': 1, 'error': 'STORAGE_UNAVAILABLE'})

    def download(self, sha):
        path = self.server.store.path('blobs', sha)
        if not path.is_file():
            raise Failure(404, 'NOT_FOUND')
        size = path.stat().st_size
        etag = '"' + sha + '"'
        start, end, status = 0, size - 1, 200
        if self.headers.get('If-None-Match') == etag:
            self.send_response(304)
            self.send_header('ETag', etag)
            self.send_header('Content-Length', '0')
            self.send_header('Connection', 'close')
            self.end_headers()
            self.close_connection = True
            return
        value = self.headers.get('Range')
        if value and self.headers.get('If-Range', etag) == etag:
            match = re.fullmatch(r'bytes=(\d+)-(\d*)', value)
            if not match:
                self.respond(416, {'error': 'BAD_RANGE'}, {'Content-Range': f'bytes */{size}'})
                return
            start = int(match[1])
            end = min(int(match[2]) if match[2] else size - 1, size - 1)
            if start > end or start >= size:
                self.respond(416, {'error': 'BAD_RANGE'}, {'Content-Range': f'bytes */{size}'})
                return
            status = 206
        with path.open('rb') as stream:
            self.send_response(status)
            self.send_header('Content-Type', 'application/octet-stream')
            self.send_header('Content-Length', str(end - start + 1))
            self.send_header('ETag', etag)
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('Cache-Control', 'private, no-cache')
            self.send_header('Connection', 'close')
            if status == 206:
                self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
            self.end_headers()
            if self.command != 'HEAD':
                stream.seek(start)
                remaining = end - start + 1
                while remaining:
                    block = stream.read(min(remaining, 256 * 1024))
                    if not block:
                        break
                    self.wfile.write(block)
                    remaining -= len(block)
        self.close_connection = True


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 32

    def __init__(self, address, store):
        self.store = store
        self.slots = threading.BoundedSemaphore(16)
        super().__init__(address, Handler)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--config', required=True)
    args = parser.parse_args()
    cfg = load(Path(args.config))
    Server(('127.0.0.1', cfg['backendPort']), Store(cfg)).serve_forever()
