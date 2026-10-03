#!/usr/bin/env python3
"""只读 testing 发布服务；启动先验签/全量 hash，运行期间不切换集合。"""
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import subprocess
import sys
import threading
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config

MAX_CATALOG = 1024 * 1024
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def load_release(folder, public_key):
    folder = folder.resolve()
    body, signature = folder / 'catalog.json', folder / 'catalog.sig'
    if body.is_symlink() or signature.is_symlink() or body.stat().st_size > MAX_CATALOG:
        raise ValueError('目录无效')
    pem = subprocess.run(['openssl','pkey','-pubin','-inform','DER','-in',str(public_key),'-outform','PEM'],check=True,capture_output=True).stdout
    check = subprocess.run(['openssl','dgst','-sha256','-verify','/dev/stdin','-signature',str(signature),str(body)],input=pem,capture_output=True)
    if check.returncode: raise ValueError('目录验签失败')
    def pairs(items):
        out = {}
        for key, value in items:
            if key in out: raise ValueError('重复 JSON key')
            out[key] = value
        return out
    catalog = json.loads(body.read_bytes(), object_pairs_hook=pairs)
    if catalog['schemaVersion'] != 1 or catalog['channel'] != 'testing' or catalog['releaseId'] != folder.name:
        raise ValueError('发布不兼容')
    files = {}
    prefix = f"/v1/releases/{catalog['releaseId']}/repo/"
    for entry in catalog['files']:
        name = entry['filename']
        if not NAME.fullmatch(name) or '..' in name or name in files: raise ValueError('文件名不安全/重复')
        path = folder / 'repo' / name
        if path.is_symlink() or not path.resolve().is_relative_to(folder) or path.stat().st_size != entry['size'] or digest(path) != entry['sha256']:
            raise ValueError('发布文件不一致')
        files[prefix + name] = (path, entry['sha256'])
    for route, path in [('catalog',body), ('catalog.sig',signature)]:
        value = (path, digest(path))
        files[f"/v1/releases/{catalog['releaseId']}/{route}"] = value
        files[f'/v1/testing/{route}'] = value
    return catalog, files


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 16
    def __init__(self, address, files):
        self.files = files
        self.slots = threading.BoundedSemaphore(8)
        super().__init__(address, Handler)
    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            request.close()
            return
        request.settimeout(30)
        try: super().process_request(request,address)
        except BaseException:
            self.slots.release()
            raise
    def process_request_thread(self, request, address):
        try: super().process_request_thread(request,address)
        finally: self.slots.release()


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, fmt, *args):
        # 默认 access log 会复述不可信 URL。只记录固定状态/方法。
        pass
    def error(self, status):
        self.send_response(status)
        self.send_header('Content-Length','0')
        self.send_header('Connection','close')
        self.end_headers()
        self.close_connection = True
    def do_HEAD(self): self.serve(False)
    def do_GET(self): self.serve(True)
    def serve(self, body):
        if len(self.path) > 512 or urlsplit(self.path).query or self.headers.get('Transfer-Encoding') or self.headers.get('Content-Length','0') != '0':
            return self.error(400)
        if self.path == '/healthz':
            value = b'{"ready":true,"channel":"testing"}\n'
            self.send_response(200); self.send_header('Content-Length',str(len(value))); self.end_headers()
            if body: self.wfile.write(value)
            return
        match = self.server.files.get(self.path)
        if match is None: return self.error(404)
        path, sha = match
        if path.is_symlink() or not path.is_file(): return self.error(503)
        etag = '"' + sha + '"'
        if self.headers.get('If-None-Match') == etag:
            self.send_response(304); self.send_header('ETag',etag); self.end_headers(); return
        size = path.stat().st_size
        start, end, status = 0, size-1, 200
        value = self.headers.get('Range')
        if value and self.headers.get('If-Range',etag) == etag:
            m = re.fullmatch(r'bytes=(\d*)-(\d*)',value)
            if not m or not any(m.groups()): return self.error(416)
            if m[1]: start, end = int(m[1]), min(int(m[2]) if m[2] else size-1, size-1)
            else: start = max(0, size-int(m[2]))
            if start > end or start >= size: return self.error(416)
            status = 206
        try:
            with path.open('rb') as stream:
                self.send_response(status)
                self.send_header('Content-Type','application/octet-stream')
                self.send_header('Content-Length',str(end-start+1))
                self.send_header('ETag',etag); self.send_header('Accept-Ranges','bytes')
                if status == 206: self.send_header('Content-Range',f'bytes {start}-{end}/{size}')
                self.end_headers()
                if body:
                    stream.seek(start); remaining=end-start+1
                    while remaining:
                        chunk=stream.read(min(256*1024,remaining))
                        if not chunk: raise OSError('发布文件截断')
                        self.wfile.write(chunk); remaining-=len(chunk)
        except (OSError,TimeoutError): self.close_connection=True


def main():
    config=load_config(); cfg=config.data['appcenter']
    catalog, files=load_release(config.path_value('appcenter.data_dir')/'releases'/cfg['release_id'],config.path_value('appcenter.catalog_public_key'))
    Server((cfg['listen_host'],cfg['port']),files).serve_forever()

if __name__ == '__main__': main()
