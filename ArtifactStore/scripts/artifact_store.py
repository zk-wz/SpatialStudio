#!/usr/bin/env python3
"""开发者密钥文件授权的 HTTPS 上传、清单登记与同步。"""
import argparse
from contextlib import contextmanager
import fcntl
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import socket
import ssl
import sys
import time
from urllib.parse import urlsplit

from common import CHUNK, NAME, ROOT, SHA, Error, digest, load, repo_path, require, save


class ApiError(Error):
    def __init__(self, status):
        super().__init__(f'服务器返回 HTTP {status}')
        self.status = status


def settings(path):
    value = load(path)
    required = {'schemaVersion', 'endpoint', 'certificatePath', 'keyPath', 'manifestPath', 'documentPath', 'downloadDir'}
    require(set(value) == required and value['schemaVersion'] == 1, '配置 schema 不支持')
    url = urlsplit(value['endpoint'])
    require(url.scheme == 'https' and url.hostname and not url.username and not url.password and
            url.path in ('', '/') and not url.query and not url.fragment, 'endpoint 必须为纯 HTTPS 地址')
    value['endpoint'] = value['endpoint'].rstrip('/')
    for name in required - {'schemaVersion', 'endpoint'}:
        value[name] = repo_path(value[name])
    require(value['keyPath'].is_relative_to(ROOT / 'tmp'), '密钥必须在仓库 tmp 内')
    require(value['downloadDir'].is_relative_to(ROOT / 'downloads'), '缓存必须在仓库 downloads 内')
    require(len(set(value[k] for k in ('keyPath', 'manifestPath', 'documentPath', 'certificatePath'))) == 4,
            '配置文件路径不能重叠')
    return value


@contextmanager
def locked(cfg):
    path = ROOT / 'tmp/artifact-service/private/client.lock'
    path.parent.mkdir(parents=True, exist_ok=True)
    os.chmod(path.parent, 0o700)
    with path.open('a') as stream:
        os.chmod(path, 0o600)
        try:
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            raise Error('另一项制品操作正在运行') from error
        yield


class Api:
    def __init__(self, cfg):
        key_path = cfg['keyPath']
        require(key_path.is_file(), '缺少开发者密钥文件，请向服务器管理员领取')
        require(key_path.stat().st_mode & 0o077 == 0, '请先 chmod 600 密钥文件')
        key = load(key_path)
        require(key.get('schemaVersion') == 1 and isinstance(key.get('token'), str) and
                re.fullmatch(r'[A-Za-z0-9_-]{43,128}', key['token']), '密钥文件格式错误')
        self.token = key['token']
        self.url = urlsplit(cfg['endpoint'])
        self.context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        self.context.minimum_version = ssl.TLSVersion.TLSv1_2
        self.context.load_verify_locations(cafile=cfg['certificatePath'])

    def open(self, method, path, data=None, headers=None):
        require(re.fullmatch(r'/v1/(permissions|(?:blobs|uploads)/[0-9a-f]{64})', path), '非协议路径')
        connection = http.client.HTTPSConnection(self.url.hostname, self.url.port or 443,
                                                 context=self.context, timeout=12)
        request_headers = {'Authorization': 'Bearer ' + self.token, 'Connection': 'close'}
        request_headers.update(headers or {})
        try:
            connection.connect()
            connection.sock.settimeout(90 if method == 'GET' and '/blobs/' in path else 3600)
            connection.request(method, path, body=data, headers=request_headers)
            response = connection.getresponse()
            if response.status not in (200, 201, 202, 206):
                status = response.status
                response.close()
                connection.close()
                raise ApiError(status)
            return connection, response
        except BaseException:
            connection.close()
            raise

    def request(self, method, path, data=None, headers=None):
        connection, response = self.open(method, path, data, headers)
        try:
            raw = response.read(1024 * 1024 + 1)
            require(len(raw) <= 1024 * 1024, '服务器 JSON 超限')
            value = json.loads(raw)
            require(isinstance(value, dict) and value.get('schemaVersion') == 1, '服务器协议错误')
            return value
        finally:
            response.close()
            connection.close()

    def permissions(self, write=False):
        info = self.request('GET', '/v1/permissions')
        require(info.get('mode') in ('read', 'write'), '服务器权限响应错误')
        require(not write or info['mode'] == 'write', '此密钥没有写入权限')
        return info

    def progress(self, sha, total):
        value = self.request('GET', '/v1/uploads/' + sha)
        require(value.get('sha256') == sha and type(value.get('offset')) is int and
                0 <= value['offset'] <= total and value.get('size') in (None, total) and
                type(value.get('complete')) is bool, '上传状态不匹配')
        require(not value['complete'] or value['offset'] == total, '完成状态不匹配')
        return value


def manifest(cfg):
    value = load(cfg['manifestPath'])
    require(set(value) == {'schemaVersion', 'artifacts'} and value['schemaVersion'] == 1 and
            isinstance(value['artifacts'], list), '介质清单格式错误')
    ids = set()
    keys = {'id', 'filename', 'sha256', 'size', 'url', 'kind', 'version', 'runtimeId', 'source', 'license', 'status'}
    for item in value['artifacts']:
        require(isinstance(item, dict) and set(item) == keys, '制品字段缺失或未知')
        for key in ('id', 'filename'):
            require(isinstance(item[key], str) and NAME.fullmatch(item[key]), '制品 ID/文件名不安全')
        require(isinstance(item['sha256'], str) and SHA.fullmatch(item['sha256']), 'SHA 格式错误')
        require(type(item['size']) is int and 0 < item['size'] <= 20 * 1024**3, '制品大小不支持')
        require(item['url'] == cfg['endpoint'] + '/v1/blobs/' + item['sha256'], '下载链接不属于配置服务')
        require(item['status'] == 'candidate', '共享清单只能登记候选制品')
        require(item['kind'] in ('package', 'package-signature', 'repository', 'repository-signature', 'overlay', 'other'), '制品类型不支持')
        for key in ('version', 'runtimeId', 'source', 'license'):
            require(isinstance(item[key], str) and 0 < len(item[key]) <= 1024 and
                    not any(c in item[key] for c in ('\n', '\r', '\x00')), '制品元数据错误')
        require(item['id'] not in ids, '重复制品 ID')
        ids.add(item['id'])
    return value


def render(cfg, value):
    def cell(text):
        return str(text).replace('|', '\\|').replace('<', '&lt;').replace('>', '&gt;')
    rows = ['# 制品介质文档', '', '由 media-manifest.json 派生；链接需要密钥，不表示应用已审核。', '',
            '|ID|版本|字节数|SHA-256|下载|', '|---|---|---:|---|---|']
    for item in value['artifacts']:
        rows.append(f"|{cell(item['id'])}|{cell(item['version'])}|{item['size']}|{item['sha256']}|[文件]({item['url']})|")
    if not value['artifacts']:
        rows.append('\n尚无登记的真实制品。')
    # Atomic derived view; JSON remains authority if rendering is interrupted.
    target = cfg['documentPath']
    tmp = target.with_suffix('.md.part')
    tmp.write_text('\n'.join(rows) + '\n', encoding='utf-8')
    os.replace(tmp, target)


def upload(cfg, api, path, attributes):
    snapshot = cfg['manifestPath'].read_bytes()
    value = manifest(cfg)
    sha, total = digest(path)
    require(0 < total <= 20 * 1024**3, '文件为空或超过 20GiB')
    entry = dict(attributes, filename=path.name, sha256=sha, size=total,
                 url=cfg['endpoint'] + '/v1/blobs/' + sha, status='candidate')
    # Validate metadata before making any remote changes.
    # Inline checks use the same manifest validator without writing trial files.
    require(NAME.fullmatch(path.name) and NAME.fullmatch(entry['id']), '文件名/ID 格式错误')
    for key in ('version', 'runtimeId', 'source', 'license'):
        require(entry[key] and len(entry[key]) <= 1024 and not any(c in entry[key] for c in '\r\n\x00'), '元数据为空或非法')
    old = next((item for item in value['artifacts'] if item['id'] == entry['id']), None)
    require(old is None or old == entry, '此 ID 已登记不同制品；请使用新版本 ID')
    api.permissions(write=True)
    progress = api.progress(sha, total)
    failures = 0
    with path.open('rb') as stream:
        while not progress['complete']:
            offset = progress['offset']
            stream.seek(offset)
            data = stream.read(min(CHUNK, total - offset))
            require(data, '源文件在上传期间改变')
            try:
                api.request('PUT', '/v1/uploads/' + sha, data,
                            {'Content-Type': 'application/octet-stream',
                             'Content-Range': f'bytes {offset}-{offset+len(data)-1}/{total}'})
                next_progress = api.progress(sha, total)
                require(next_progress['offset'] > offset, '服务器没有接受上传数据')
                progress = next_progress
                failures = 0
            except (OSError, http.client.HTTPException, ApiError) as error:
                if isinstance(error, ApiError) and error.status not in (409, 429, 500, 502, 503, 504):
                    raise
                failures += 1
                require(failures <= 3, '上传重试已达上限；重新运行会从已存偏移续传')
                time.sleep(0.5 * failures)
                progress = api.progress(sha, total)
    require(digest(path) == (sha, total), '上传期间源文件改变，未登记清单')
    require(cfg['manifestPath'].read_bytes() == snapshot, '清单被其它编辑改变，请重新执行登记')
    if old is None:
        value['artifacts'].append(entry)
        save(cfg['manifestPath'], value)
    render(cfg, value)
    return entry


def download(cfg, api, item):
    directory = cfg['downloadDir'] / item['sha256']
    target = directory / item['filename']
    require(target.resolve().is_relative_to(cfg['downloadDir'].resolve()) and
            not target.is_symlink(), '缓存路径不安全')
    directory.mkdir(parents=True, exist_ok=True)
    if target.exists():
        require(digest(target) == (item['sha256'], item['size']), '缓存内容损坏，请删除该缓存后重试')
        return target
    part = target.with_name(target.name + '.part')
    require(not part.is_symlink(), 'partial 不能是符号链接')
    offset = part.stat().st_size if part.exists() else 0
    require(offset <= item['size'], 'partial 超出目标大小')
    if offset < item['size']:
        headers = {'Range': f'bytes={offset}-', 'If-Range': '"' + item['sha256'] + '"'} if offset else {}
        connection, response = api.open('GET', '/v1/blobs/' + item['sha256'], headers=headers)
        try:
            remaining = item['size'] - offset
            if response.status == 206:
                require(response.getheader('Content-Range') == f"bytes {offset}-{item['size']-1}/{item['size']}", '续传范围不匹配')
            elif response.status == 200:
                offset, remaining = 0, item['size']
            else:
                raise Error('下载响应状态错误')
            require(response.getheader('ETag') == '"' + item['sha256'] + '"' and
                    response.getheader('Content-Length') == str(remaining), '下载长度或摘要标签不匹配')
            with part.open('ab' if offset else 'wb') as out:
                while remaining:
                    block = response.read(min(remaining, 256 * 1024))
                    require(block, '下载中断；再次运行会续传')
                    out.write(block)
                    remaining -= len(block)
                out.flush()
                os.fsync(out.fileno())
        finally:
            response.close()
            connection.close()
    if digest(part) != (item['sha256'], item['size']):
        part.unlink(missing_ok=True)
        raise Error('下载 SHA-256 校验失败，已移除坏 partial')
    os.replace(part, target)
    return target


def sync(cfg, api):
    snapshot = cfg['manifestPath'].read_bytes()
    value = manifest(cfg)
    require(value['artifacts'], '介质清单为空，尚无真实包可同步')
    api.permissions()
    result = []
    for item in value['artifacts']:
        path = download(cfg, api, item)
        result.append({'id': item['id'], 'sha256': item['sha256'], 'size': item['size'],
                       'path': str(path.relative_to(ROOT))})
    require(cfg['manifestPath'].read_bytes() == snapshot, '清单在同步期间改变，未发布 ready index')
    index = {'schemaVersion': 1, 'manifestSha256': hashlib.sha256(snapshot).hexdigest(),
             'candidateCacheOnly': True, 'artifacts': result}
    save(cfg['downloadDir'] / 'ready-index.json', index)
    return index


def main():
    parser = argparse.ArgumentParser(description='开发者制品上传/下载（不安装或发布应用）')
    parser.add_argument('--config', default='ArtifactStore/config.json')
    commands = parser.add_subparsers(dest='command', required=True)
    permission = commands.add_parser('permissions')
    permission.add_argument('--write', action='store_true')
    put = commands.add_parser('upload')
    for field in ('file', 'artifact-id', 'version', 'runtime-id', 'source', 'license'):
        put.add_argument('--' + field, required=True)
    put.add_argument('--kind', default='package', choices=('package', 'package-signature', 'repository', 'repository-signature', 'overlay', 'other'))
    for command in ('sync', 'validate', 'render'):
        commands.add_parser(command)
    args = parser.parse_args()
    try:
        cfg = settings(repo_path(args.config))
        with locked(cfg):
            if args.command in ('validate', 'render'):
                value = manifest(cfg)
                if args.command == 'render':
                    render(cfg, value)
                print(f"介质清单有效：{len(value['artifacts'])} 项")
            else:
                api = Api(cfg)
                if args.command == 'permissions':
                    print(json.dumps(api.permissions(args.write), ensure_ascii=False))
                elif args.command == 'upload':
                    result = upload(cfg, api, repo_path(args.file), {
                        'id': args.artifact_id, 'kind': args.kind, 'version': args.version,
                        'runtimeId': args.runtime_id, 'source': args.source, 'license': args.license})
                    print('已完成上传并登记：' + result['url'])
                else:
                    result = sync(cfg, api)
                    print(f"已验证同步 {len(result['artifacts'])} 个候选制品；尚未发布或安装")
    except Error as error:
        print(str(error), file=sys.stderr)
        return 1
    except (OSError, ValueError, TypeError, KeyError, http.client.HTTPException, RecursionError):
        print('配置/网络/存储操作失败；未跳过证书或完整性验证', file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print('已中止；partial 可在下次运行时续传', file=sys.stderr)
        return 130
    return 0


if __name__ == '__main__':
    sys.exit(main())
