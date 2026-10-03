#!/usr/bin/env python3
"""显式公网测试：要求管理员已提供写/读密钥，生成独立临时清单；不自动删服务器数据。"""
import argparse
import hashlib
import http.client
import json
from pathlib import Path
import sys
import socket
import tempfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'ArtifactStore/scripts'))
from common import CHUNK, Error, load, repo_path, save
from artifact_store import Api, ApiError, download, settings, sync, upload


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--read-key', required=True)
    parser.add_argument('--loopback', action='store_true', help='仅限在服务服务器内验证；不代表公网可达')
    args = parser.parse_args()
    cfg = settings(ROOT / 'ArtifactStore/config.json')
    if args.loopback:
        original_resolver = socket.getaddrinfo
        hostname = __import__('urllib.parse', fromlist=['urlsplit']).urlsplit(cfg['endpoint']).hostname
        socket.getaddrinfo = lambda host, *args, **kwargs: original_resolver('127.0.0.1' if host == hostname else host, *args, **kwargs)
    writer = Api(cfg)
    reader = Api(dict(cfg, keyPath=repo_path(args.read_key)))
    writer.permissions(write=True)
    assert reader.permissions()['mode'] == 'read'
    connection = http.client.HTTPSConnection(writer.url.hostname, writer.url.port, context=writer.context)
    connection.request('GET', '/v1/permissions')
    response = connection.getresponse()
    assert response.status == 401
    response.read()
    connection.close()
    with tempfile.TemporaryDirectory(dir=ROOT / 'tmp/artifact-service/private') as work, \
            tempfile.TemporaryDirectory(dir=ROOT / 'downloads') as cache:
        work = Path(work)
        fixture = work / 'remote-validation.bin'
        with fixture.open('wb') as out:
            block = bytes(range(256)) * 4096
            for _ in range(9):
                out.write(block)
            out.write(b'validation-tail')
        private_cfg = dict(cfg, manifestPath=work/'manifest.json', documentPath=work/'MEDIA.md', downloadDir=Path(cache))
        save(private_cfg['manifestPath'], {'schemaVersion': 1, 'artifacts': []})
        attributes = {'id': 'remote-validation-v1', 'kind': 'other', 'version': '1',
                      'runtimeId': 'host-protocol-fixture', 'source': 'repository-test-fixture', 'license': 'CC0-1.0'}
        try:
            upload(private_cfg, reader, fixture, attributes)
            raise AssertionError('reader upload accepted')
        except Error:
            pass
        entry = upload(private_cfg, writer, fixture, attributes)
        index = sync(private_cfg, reader)
        target = ROOT / index['artifacts'][0]['path']
        assert target.read_bytes() == fixture.read_bytes()
        target.unlink()
        target.with_name(target.name+'.part').write_bytes(fixture.read_bytes()[:12345])
        assert download(private_cfg, reader, entry).read_bytes() == fixture.read_bytes()
        connection, response = reader.open('HEAD', '/v1/blobs/'+entry['sha256'])
        assert int(response.getheader('Content-Length')) == entry['size']
        assert response.read() == b''
        connection.close()
        with_reader = '/v1/uploads/'+entry['sha256']
        try:
            reader.request('PUT', with_reader, b'x', {'Content-Range': 'bytes 0-0/1'})
            raise AssertionError('reader write accepted')
        except ApiError as error:
            assert error.status == 403
        before = writer.progress(entry['sha256'], entry['size'])
        again = upload(private_cfg, writer, fixture, attributes)
        assert again == entry and writer.progress(entry['sha256'], entry['size']) == before
        report = {'schemaVersion': 1, 'sha256': entry['sha256'], 'size': entry['size'],
                  'result': 'PASS', 'transport': 'server-loopback' if args.loopback else 'public', 'cases': ['TLS', 'unauthorized-401', 'read-write-403', 'chunk-upload',
                                            'verified-sync', 'range-resume', 'HEAD', 'deduplication']}
        save(ROOT/'tmp/artifact-service/private/remote-smoke.json', report)
        print(json.dumps(report))


if __name__ == '__main__':
    main()
