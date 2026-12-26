"""两个独立进程共用的有界只读 HTTP 传输；文件表由各自入口决定。"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
from stat import S_ISLNK, S_ISREG
import threading


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 16

    def __init__(self, address, files, role='catalog', tls=None):
        self.files, self.role, self.tls = files, role, tls
        self.bytes_sent = 0
        self.install_requests = 0
        self.slots = threading.BoundedSemaphore(8)
        super().__init__(address, Handler)

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            request.close()
            return
        request.settimeout(30)
        try:
            super().process_request(request, address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, address):
        try:
            if self.tls:
                request = self.tls.wrap_socket(request, server_side=True)
            super().process_request_thread(request, address)
        except OSError:
            request.close()
        finally:
            self.slots.release()


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, fmt, *args):
        pass  # 不复述可能携带凭据或不可信内容的 URL。

    def error(self, status):
        self.send_response(status)
        self.send_header('Content-Length', '0')
        self.send_header('Connection', 'close')
        self.end_headers()
        self.close_connection = True

    def do_HEAD(self): self.serve(False)
    def do_GET(self): self.serve(True)

    def serve(self, body):
        if len(self.path) > 512 or '?' in self.path or self.headers.get('Transfer-Encoding') or self.headers.get('Content-Length', '0') != '0':
            return self.error(400)
        if self.path == '/healthz':
            value = json.dumps(dict(ready=True, role=self.server.role, bytesSent=self.server.bytes_sent, installRequests=self.server.install_requests)).encode()
            self.send_response(200)
            self.send_header('Content-Length', str(len(value)))
            self.end_headers()
            if body: self.wfile.write(value)
            return
        if self.server.role == 'catalog' and self.path.endswith('/directory'):
            routes = self.server.files
            if routes.get(self.path.removesuffix('directory') + 'catalog') is None:
                return self.error(404)
            payload = routes.directory(self.path)
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(payload)))
            self.end_headers()
            if body:
                self.wfile.write(payload)
            return
        match = self.server.files.get(self.path)
        if match is None: return self.error(404)
        if body and self.server.role == 'catalog' and self.path.endswith('/install'):
            self.server.install_requests += 1
        path, sha = match
        try:
            metadata = path.lstat()
        except (FileNotFoundError, NotADirectoryError):
            return self.error(404)
        except OSError:
            # Preserve pathlib's version-specific treatment of inaccessible paths.
            if not path.is_file(): return self.error(404)
            raise
        if S_ISLNK(metadata.st_mode): return self.error(503)
        if not S_ISREG(metadata.st_mode): return self.error(404)
        etag = '"' + sha + '"'
        if self.headers.get('If-None-Match') == etag:
            self.send_response(304)
            self.send_header('ETag', etag)
            self.end_headers()
            return
        size = metadata.st_size
        start, end, status = 0, size - 1, 200
        value = self.headers.get('Range')
        if value and self.headers.get('If-Range', etag) == etag:
            m = re.fullmatch(r'bytes=(\d*)-(\d*)', value)
            if not m or not any(m.groups()): return self.error(416)
            try:
                if m[1]: start, end = int(m[1]), min(int(m[2]) if m[2] else size - 1, size - 1)
                else: start = max(0, size - int(m[2]))
            except ValueError: return self.error(416)
            if start > end or start >= size: return self.error(416)
            status = 206
        try:
            with path.open('rb') as stream:
                self.send_response(status)
                self.send_header('Content-Type', 'application/octet-stream')
                self.send_header('Content-Length', str(end - start + 1))
                self.send_header('ETag', etag)
                self.send_header('Accept-Ranges', 'bytes')
                if status == 206: self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
                self.end_headers()
                if body:
                    stream.seek(start)
                    remaining = end - start + 1
                    while remaining:
                        chunk = stream.read(min(256 * 1024, remaining))
                        if not chunk: raise OSError('发布文件截断')
                        self.wfile.write(chunk)
                        self.server.bytes_sent += len(chunk)
                        remaining -= len(chunk)
        except (OSError, TimeoutError): self.close_connection = True
