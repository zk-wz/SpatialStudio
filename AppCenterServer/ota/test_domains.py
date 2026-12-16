"""Exercise the real Nginx SNI routing and OTA WSGI contract on loopback."""

import argparse
import base64
import hashlib
import http.client
import json
from pathlib import Path
import socket
import socketserver
import ssl
import subprocess
from tempfile import TemporaryDirectory
from threading import Thread
import time
from wsgiref.simple_server import WSGIRequestHandler, make_server

from attach_stream import attach
from server import create_application


class QuietRequestHandler(WSGIRequestHandler):
    def log_message(self, *_):
        pass


class MediaHandler(socketserver.StreamRequestHandler):
    def handle(self):
        header = self.rfile.readline()
        if header.startswith(b"PROXY TCP4 ") and self.rfile.read(1) == b"\x03":
            self.wfile.write(b"media")


class ChallengeHandler(socketserver.BaseRequestHandler):
    def handle(self):
        with self.server.context.wrap_socket(self.request, server_side=True) as connection:
            assert connection.selected_alpn_protocol() == "acme-tls/1"


def run(nginx, stream_module, directory):
    root = Path(__file__).resolve().parent
    directory = Path(directory)
    certificate, key = directory / "test.crt", directory / "test.key"
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
                    "-subj", "/CN=shop.example.com", "-addext", "subjectAltName=DNS:shop.example.com,DNS:upshop.example.com",
                    "-out", str(certificate), "-keyout", str(key)], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    password = directory / "password"
    password.write_text("synthetic-test-password\n")
    backend = make_server("127.0.0.1", 0, create_application(directory, password), handler_class=QuietRequestHandler)
    legacy = socketserver.ThreadingTCPServer(("127.0.0.1", 0), MediaHandler)
    challenge = socketserver.ThreadingTCPServer(("127.0.0.1", 0), ChallengeHandler)
    challenge.context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    challenge.context.load_cert_chain(certificate, key)
    challenge.context.set_alpn_protocols(["acme-tls/1"])
    servers = [backend, legacy, challenge]
    for server in servers:
        Thread(target=server.serve_forever, daemon=True).start()

    reservations = [socket.socket() for _ in range(4)]
    for reservation in reservations:
        reservation.bind(("127.0.0.1", 0))
    ingress, shop, upshop, challenge_proxy = [item.getsockname()[1] for item in reservations]
    for reservation in reservations:
        reservation.close()

    stream = (root / "nginx-stream.conf.example").read_text()
    for previous, target in [(19350, legacy.server_address[1]), (18443, shop), (18444, upshop),
                             (18445, challenge_proxy), (18446, challenge.server_address[1])]:
        stream = stream.replace(f"127.0.0.1:{previous}", f"127.0.0.1:{target}")
    media = f"server {{\n    listen 127.0.0.1:{ingress};\n    proxy_pass 127.0.0.1:19350;\n    proxy_protocol on;\n}}\n"
    assert attach(attach(media)) == attach(media)
    http_config = (root / "nginx.conf.example").read_text()
    http_config = http_config.replace("unix:/run/spatialstudio-ota/http.sock", f"127.0.0.1:{backend.server_port}")
    http_config = http_config.replace("127.0.0.1:18443", f"127.0.0.1:{shop}").replace("127.0.0.1:18444", f"127.0.0.1:{upshop}")
    cert_prefix = "/opt/spatialstudio-ota/.secrets/tls/shop.example.com"
    http_config = http_config.replace(cert_prefix + ".crt", str(certificate)).replace(cert_prefix + ".key", str(key))
    config = directory / "nginx.conf"
    temporary_paths = "\n".join(f"{name}_temp_path {directory}/{name};" for name in
                                ("client_body", "proxy", "fastcgi", "uwsgi", "scgi"))
    config.write_text(f"load_module {stream_module};\npid {directory}/nginx.pid;\nerror_log stderr;\nevents {{}}\n"
                      f"stream {{\n{stream}\n{attach(media)}\n}}\nhttp {{\naccess_log off;\n{temporary_paths}\n{http_config}\n}}\n")
    command = [str(nginx), "-p", str(directory), "-c", str(config)]
    subprocess.run(command + ["-t"], check=True)
    process = subprocess.Popen(command + ["-g", "daemon off;"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    context = ssl.create_default_context(cafile=str(certificate))

    def request(host, method, path, body=None, headers=None):
        connection = http.client.HTTPSConnection(host, ingress, context=context, timeout=4)
        connection._create_connection = lambda _, timeout=None, source_address=None: socket.create_connection(("127.0.0.1", ingress), timeout, source_address)
        try:
            connection.request(method, path, body=body, headers=headers or {})
            reply = connection.getresponse()
            return reply.status, dict(reply.getheaders()), reply.read()
        finally:
            connection.close()

    try:
        for _ in range(40):
            try:
                assert request("shop.example.com", "GET", "/v1/store/catalog.json")[0] == 404
                break
            except OSError:
                time.sleep(.05)
        else:
            raise AssertionError("Local Nginx did not start")

        upload = "/v1/store/upload"
        catalog = "/v1/store/catalog.json"
        fixture = {"releaseId": "test", "catalogVersion": "1.0.59-debug", "apps": [], "files": []}
        payload = json.dumps(fixture).encode()
        headers = {"X-OTA-Password": "synthetic-test-password"}
        assert request("shop.example.com", "PUT", upload, payload, headers)[0] == 404
        assert request("upshop.example.com", "GET", catalog)[0] == 404
        assert request("upshop.example.com", "PUT", upload, payload)[0] == 403
        assert request("upshop.example.com", "PUT", upload, payload, headers)[0] == 200
        status, response, body = request("shop.example.com", "GET", catalog)
        assert status == 200 and json.loads(body)["catalogVersion"] == "1.0.59-debug"
        digest = hashlib.sha256(body).digest()
        assert response["ETag"] == f'"{digest.hex()}"'
        assert response["Content-Digest"] == f"sha-256=:{base64.b64encode(digest).decode()}:"
        assert request("shop.example.com", "GET", catalog, headers={"If-None-Match": response["ETag"]})[0] == 304
        assert request("upshop.example.com", "PUT", upload, b"invalid-json", headers)[0] == 400
        assert request("shop.example.com", "GET", catalog)[2] == body
        fixture["releaseId"] = "test-replacement"
        assert request("upshop.example.com", "PUT", upload, json.dumps(fixture).encode(), headers)[0] == 200
        next_status, next_headers, next_body = request("shop.example.com", "GET", catalog, headers={"If-None-Match": response["ETag"]})
        assert next_status == 200 and next_body != body
        assert json.loads(next_body)["catalogVersion"] == fixture["catalogVersion"]
        fixture["catalogVersion"] = "1.0.58-debug"
        assert request("upshop.example.com", "PUT", upload, json.dumps(fixture).encode(), headers)[0] == 200
        version_status, version_headers, version_body = request("shop.example.com", "GET", catalog, headers={"If-None-Match": next_headers["ETag"]})
        assert version_status == 200 and json.loads(version_body)["catalogVersion"] == "1.0.58-debug"
        assert request("upshop.example.com", "PUT", upload, json.dumps(fixture).encode(), headers)[0] == 200
        assert request("shop.example.com", "GET", catalog, headers={"If-None-Match": version_headers["ETag"]})[0] == 304

        target = "?workbenchVersion=1.1"
        assert request("upshop.example.com", "PUT", upload + target, payload, headers)[0] == 200
        status, selected, selected_body = request("shop.example.com", "GET", catalog + "?workbenchVersion=1.2")
        assert status == 200 and selected["X-OTA-Catalog-Target"] == "1.1" and selected_body == body
        assert request("shop.example.com", "GET", catalog + "?workbenchVersion=1.0")[2] == version_body
        assert request("shop.example.com", "GET", catalog + "?workbenchVersion=")[0] == 400
        assert request("shop.example.com", "GET", catalog + target + "&workbenchVersion=2")[0] == 400

        with socket.create_connection(("127.0.0.1", ingress), timeout=4) as connection:
            connection.sendall(b"\x03" + b"\x00" * 1536)
            assert connection.recv(5) == b"media"
        context.set_alpn_protocols(["acme-tls/1"])
        for host in ("shop.example.com", "upshop.example.com"):
            with socket.create_connection(("127.0.0.1", ingress), timeout=4) as raw:
                with context.wrap_socket(raw, server_hostname=host) as tls:
                    assert tls.selected_alpn_protocol() == "acme-tls/1"
        print("PASS: SNI, upload password, digest, 304, replacement, version routing, plain media fallback and ACME route")
    finally:
        process.terminate()
        process.wait(timeout=5)
        for server in servers:
            server.shutdown()
            server.server_close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--nginx", required=True, type=Path)
    parser.add_argument("--stream-module", required=True, type=Path)
    args = parser.parse_args()
    with TemporaryDirectory(prefix="ota-domains-", dir=Path(__file__).resolve().parents[2] / "tmp") as temporary:
        run(args.nginx.resolve(), args.stream_module.resolve(), temporary)
