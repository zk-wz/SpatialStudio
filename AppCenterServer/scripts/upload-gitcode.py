#!/usr/bin/env python3
"""按需上传完整合集到 GitCode Release，记录直链及下载摘要，不签名。"""
import argparse
import copy
import getpass
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
from email.utils import parsedate_to_datetime
import hashlib
import http.client
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import tempfile
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'AppCenterServer/server'), str(ROOT / 'AppCenterServer/apps/tools'),
                str(ROOT / 'AppCenterServer/scripts'), str(ROOT / 'scripts')]
from lib.project_config import load_config
from lib.artifact import split as split_artifact, validate as validate_artifact, PART_BYTES
from lib.app_download import require_hashes
from recipes import client_documents, digest, identifier, selection as selected_recipes
from service import load_release

bootstrap_spec = importlib.util.spec_from_file_location('appcenter_bootstrap', ROOT / 'AppCenterServer/scripts/bootstrap-local.py')
bootstrap = importlib.util.module_from_spec(bootstrap_spec)
bootstrap_spec.loader.exec_module(bootstrap)
load_manifest, verify_bundle = bootstrap.load_manifest, bootstrap.verify_bundle


class HTTPSRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        secure_url(newurl)
        if req.has_header('Authorization') and urllib.parse.urlsplit(req.full_url).netloc != urllib.parse.urlsplit(newurl).netloc:
            raise ValueError('携带PAT的API请求不得跨域重定向')
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def secure_url(value):
    parts = urllib.parse.urlsplit(value)
    if parts.scheme != 'https' or not parts.hostname or parts.username or parts.password or parts.fragment:
        raise ValueError('仅接受无用户信息的 HTTPS 地址')
    return value


def inside(value):
    path = (ROOT / value).resolve()
    if not path.is_relative_to(ROOT):
        raise ValueError('路径必须在项目内')
    return path


def ignored(path):
    return subprocess.run(['git', 'check-ignore', '-q', str(path.relative_to(ROOT))],
                          cwd=ROOT).returncode == 0


def token_from_file(path):
    token_location(path)
    if not path.is_file():
        raise ValueError('未找到GitCode PAT；请先运行 upload-gitcode.py --set-token 隐藏输入并保存')
    if not ignored(path) or path.is_symlink() or not path.is_file() or path.stat().st_mode & 0o077:
        raise ValueError('GitCode PAT 必须位于项目内被 Git 忽略的 0600 常规文件')
    token = path.read_text().strip()
    if not token or token == 'REPLACE_WITH_YOUR_GITCODE_PAT' or re.search(r'\s', token):
        raise ValueError('GitCode PAT 内容非法')
    return token


def token_location(path):
    if not path.is_relative_to(ROOT / '.secrets'):
        raise ValueError('GitCode PAT 必须持久保存在项目 .secrets/ 中；请更新 gitcode.token_file 后运行 --set-token')


def store_token(path, token):
    token_location(path)
    if not ignored(path) or path.is_symlink():
        raise ValueError('GitCode PAT 必须位于Git忽略的普通持久路径')
    if not token or token == 'REPLACE_WITH_YOUR_GITCODE_PAT' or re.search(r'\s', token):
        raise ValueError('令牌格式无效；没有写入文件')
    old = os.umask(0o077)
    part = None
    try:
        secret_root = ROOT / '.secrets'
        secret_root.mkdir(mode=0o700, exist_ok=True)
        secret_root.chmod(0o700)
        path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        path.parent.chmod(0o700)
        with tempfile.NamedTemporaryFile(mode='w', dir=path.parent, prefix='.token-', delete=False) as stream:
            part = Path(stream.name)
            stream.write(token + '\n')
            stream.flush()
            os.fsync(stream.fileno())
        part.replace(path)
    finally:
        if part is not None and part.exists(): part.unlink()
        os.umask(old)


class GitCode:
    def __init__(self, owner, repo, token):
        self.owner, self.repo, self.token = owner, repo, token
        self.base = 'https://api.gitcode.com/api/v5/repos/' + owner + '/' + repo + '/releases'
        self.opener = urllib.request.build_opener(HTTPSRedirect())

    def api(self, method, suffix='', *, body=None, query=None):
        url = self.base + suffix
        if query:
            url += '?' + urllib.parse.urlencode(query)
        headers = {'Authorization': 'Bearer ' + self.token, 'Accept': 'application/json'}
        payload = None if body is None else json.dumps(body, ensure_ascii=False).encode()
        if payload is not None:
            headers['Content-Type'] = 'application/json'
        request = urllib.request.Request(url, data=payload, headers=headers, method=method)
        try:
            with self.opener.open(request, timeout=60) as response:
                if response.status not in (200, 201):
                    raise ValueError('GitCode API 返回非成功状态：' + str(response.status))
                return json.loads(response.read(1024 * 1024))
        except urllib.error.HTTPError as error:
            # 新版接口文档把 access_token 标为必需；优先使用请求头，兼容只接受查询参数的部署。
            if error.code in (400, 401) and 'access_token' not in (query or {}):
                return self.api(method, suffix, body=body, query={**(query or {}), 'access_token': self.token})
            raise ValueError('GitCode API HTTP ' + str(error.code)) from None

    def release(self, tag):
        suffix = '/tags/' + urllib.parse.quote(tag, safe='')
        try:
            return self.api('GET', suffix)
        except ValueError as error:
            if str(error) == 'GitCode API HTTP 404':
                return None
            raise

    def create(self, tag, title, names, description=None):
        return self.api('POST', body={'tag_name': tag, 'name': title,
                                      'body': description or ('SpatialStudio 应用完整依赖合集：' + '、'.join(names)),
                                      'release_status': 'latest'})

    def upload(self, tag, path):
        suffix = '/' + urllib.parse.quote(tag, safe='') + '/upload_url'
        spec = self.api('GET', suffix, query={'file_name': path.name})
        url = urllib.parse.urlsplit(secure_url(spec['url']))
        if not isinstance(spec['headers'], dict):
            raise ValueError('GitCode 上传头格式非法')
        headers = dict(spec['headers'])
        if any(not isinstance(k, str) or not isinstance(v, str) or '\r' in v or '\n' in v
               for k, v in headers.items()):
            raise ValueError('GitCode 上传头非法')
        headers['Content-Length'] = str(path.stat().st_size)
        connection = http.client.HTTPSConnection(url.hostname, url.port or 443, timeout=120)
        try:
            connection.putrequest('PUT', urllib.parse.urlunsplit(('', '', url.path or '/', url.query, '')))
            for key, value in headers.items():
                connection.putheader(key, value)
            connection.endheaders()
            with path.open('rb') as stream:
                while block := stream.read(1024 * 1024):
                    connection.send(block)
            response = connection.getresponse()
            response.read(4096)
            if not 200 <= response.status < 300:
                raise ValueError('GitCode 附件 PUT HTTP ' + str(response.status))
        finally:
            connection.close()


def check_auth(cfg):
    api = GitCode(cfg.get('gitcode.owner'), cfg.get('gitcode.repo'),
                  token_from_file(cfg.path_value('gitcode.token_file')))
    api.base = api.base.removesuffix('/releases') + '/collaborators/self-permission'
    permissions = api.api('GET')
    role = permissions['role_info']
    tag_create = any(row.get('scope') == 'tag' and action.get('action') == 'create'
                     and action.get('selected') is True
                     for row in permissions.get('resource_trees', []) for action in row.get('actions', []))
    return dict(result='ok', repository=api.owner + '/' + api.repo,
                role=role['name'], accessLevel=role['access_level'], tagCreate=tag_create,
                releaseUploadVerified=False)


def public_asset(release, name, owner, repo, tag):
    matches = [a['browser_download_url'] for a in release.get('assets', []) if a.get('name') == name]
    if len(matches) != 1:
        raise ValueError('Release 附件未出现或同名重复：' + name)
    url = secure_url(matches[0])
    prefix = 'https://gitcode.com/' + owner + '/' + repo + '/releases/download/' + urllib.parse.quote(tag, safe='') + '/'
    if url != prefix + urllib.parse.quote(name, safe=''):
        raise ValueError('附件不是目标 Release 的固定公开直链')
    return url


def anonymous_range(url, size):
    request = urllib.request.Request(url, headers={'Accept-Encoding': 'identity', 'Range': 'bytes=0-0'})
    try:
        with urllib.request.build_opener(HTTPSRedirect()).open(request, timeout=60) as response:
            secure_url(response.url)
            if response.status != 206 or response.headers.get('Content-Range') != f'bytes 0-0/{size}' or len(response.read(2)) != 1:
                raise ValueError('匿名附件 Range/大小校验未成功')
    except urllib.error.HTTPError as error:
        raise ValueError('匿名附件 Range HTTP ' + str(error.code)) from None


def previous_links(paths):
    found = {}
    for path in paths:
        source = inside(path)
        if source.parent != ROOT / 'AppCenterServer/bootstrap':
            raise ValueError('旧清单须位于 AppCenterServer/bootstrap')
        body = json.loads(source.read_text())
        if body.get('kind') == 'gitcode-assets':
            if body.get('schemaVersion') != 1 or not isinstance(body.get('bundles'), list):
                raise ValueError('批次附件记录格式不兼容')
        else:
            body = load_manifest(source)
        for row in body['bundles']:
            if not all(k in row for k in ('packageName','version','filename','size')):
                raise ValueError('附件字段不完整')
            if 'parts' in row:
                validate_artifact(row, allow_extra_fields=True); link={'parts':row['parts']}
            else:
                secure_url(row['url']); link={'url':row['url']}
            if 'sha256' in row: link['sha256']=row['sha256']
            identity=(row['packageName'],row['version'],row['filename'],row['size'])
            if identity in found and found[identity]!=link: raise ValueError('成品链接记录冲突')
            found[identity]=link

    return found


def remote_digest(url, expected_size):
    total, sha = 0, hashlib.sha256()
    opener = urllib.request.build_opener(HTTPSRedirect())
    while total < expected_size:
        end = min(total + 8 * 1024 * 1024, expected_size) - 1
        request = urllib.request.Request(url, headers={'Accept-Encoding': 'identity',
                                                      'Range': f'bytes={total}-{end}'})
        for attempt in range(4):
            try:
                response = opener.open(request, timeout=120)
                break
            except urllib.error.HTTPError as error:
                if error.code not in (429, 503) or attempt == 3:
                    raise ValueError('既有附件读取 HTTP ' + str(error.code)) from None
                retry_after = error.headers.get('Retry-After', '')
                error.close()
                try:
                    delay = float(retry_after)
                except ValueError:
                    try:
                        delay = parsedate_to_datetime(retry_after).timestamp() - time.time()
                    except (TypeError, ValueError, OverflowError):
                        delay = 5 * 2 ** attempt
                if not 0 <= delay <= 60:
                    raise ValueError('附件限流等待超过60秒，请稍后续传') from None
                print('附件读取受限，等待 ' + str(round(delay, 1)) + ' 秒后重试', flush=True)
                time.sleep(delay)
        with response:
            secure_url(response.url)
            # Keep temporary CDN authorization only in memory. Reusing the redirect
            # avoids one rate-limited GitCode entry request for every range.
            url = response.url
            if (response.status != 206 or
                    response.headers.get('Content-Range') != f'bytes {total}-{end}/{expected_size}' or
                    response.headers.get('Content-Encoding', 'identity') != 'identity'):
                raise ValueError('既有附件分段位置或总大小不符')
            remaining = end - total + 1
            while remaining:
                block = response.read(min(1024 * 1024, remaining))
                if not block or len(block) > remaining:
                    raise ValueError('既有附件分段长度不符')
                total += len(block)
                remaining -= len(block)
                sha.update(block)
            if response.read(1):
                raise ValueError('既有附件超过分段大小')
    return total, sha.hexdigest()


def verify_existing(release, pending, owner, repo, tag):
    """Reuse attachment URLs without re-downloading or hashing existing application bundles."""
    for row, _ in pending:
        if any(asset.get('name') == row['filename'] for asset in release.get('assets', [])):
            row['url'] = public_asset(release, row['filename'], owner, repo, tag)


def prepare(catalog, package_dir, registry, old_links, selected=None):
    rows, pending = [], []
    for entry in catalog['files']:
        name = entry['filename']
        path = package_dir / name
        row = {k: entry[k] for k in ('packageName', 'version', 'filename', 'size')}
        if 'sha256' in entry: row['sha256'] = entry['sha256']
        if not selected or entry['packageName'] in selected:
            if path.is_symlink() or not path.is_file() or path.stat().st_size != entry['size']:
                raise ValueError('本地合集缺失或与发布目录不符：' + name)
            verify_bundle(path, downloaded=False)
            row['sha256'] = digest(path)
        identity = tuple(row[k] for k in ('packageName', 'version', 'filename', 'size'))
        if identity in old_links:
            row.update(old_links[identity])
        else:
            pending.append((row, path))
        rows.append(row)
    return rows, pending


def output_manifest(path, catalog, rows, selection, release_url, cfg):
    for row in rows: require_hashes(row)
    if path.exists():
        raise ValueError('输出清单已存在，不能覆盖')
    if path.parent != ROOT / 'AppCenterServer/bootstrap':
        raise ValueError('公开清单须写入 AppCenterServer/bootstrap')
    body = dict(schemaVersion=1, sourceReleaseUrl=release_url, selection=selection,
                catalog={k: catalog[k] for k in ('apps', 'architecture', 'channel', 'minimumApkVersion',
                                                  'environmentVersion', 'rootfsVersion',
                                                  'runtimeId', 'schemaVersion')}, bundles=rows)
    if any('parts' in row for row in rows): body['catalog']['schemaVersion']=6
    temp = path.with_name('.' + path.name + '.tmp')
    if temp.exists():
        raise ValueError('存在未完成清单暂存，请先核查')
    try:
        temp.write_text(json.dumps(body, ensure_ascii=False, indent=2) + '\n')
        load_manifest(temp)
        temp.rename(path)
    finally:
        if temp.exists():
            temp.unlink()


def output_assets(path, catalog_hash, rows, selection, release_url):
    if path.exists() or path.parent != ROOT / 'AppCenterServer/bootstrap':
        raise ValueError('批次附件记录已存在或输出路径非法')
    body = dict(schemaVersion=1, kind='gitcode-assets', sourceReleaseUrl=release_url,
                selection=selection, catalogSha256=catalog_hash, bundles=rows)
    temp = path.with_name('.' + path.name + '.tmp')
    if temp.exists():
        raise ValueError('存在未完成附件记录暂存，请先核查')
    try:
        temp.write_text(json.dumps(body, ensure_ascii=False, indent=2) + '\n')
        previous_links([str(temp.relative_to(ROOT))])
        temp.rename(path)
    finally:
        if temp.exists():
            temp.unlink()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--release-id', help='使用独立发布目录，不切换本机服务')
    parser.add_argument('--selection', help='与发布目录匹配的客户端清单；上传或干跑时必填')
    parser.add_argument('--check-auth', action='store_true', help='仅检查本机PAT与目标仓库成员权限，不创建Release或上传')
    parser.add_argument('--set-token', action='store_true', help='交互隐藏输入PAT，安全保存至持久 .secrets/ 路径；不上传')
    parser.add_argument('--tag', default='apps-' + datetime.now().strftime('%Y-%m-%d'), help='唯一批次 tag；同日再次发布须显式指定新 tag')
    parser.add_argument('--previous', action='append', default=[], help='可复用相同字节的旧恢复清单，可重复')
    parser.add_argument('--package', action='append', default=[], help='本批要上传的包身份，可重复；省略则上传当前发布中缺少直链的全部合集')
    parser.add_argument('--selected-only', action='store_true', help='仅生成所选应用的独立恢复清单，保持原数据库与基线；须指定--package')
    parser.add_argument('--resume', action='store_true', help='继续同名未完成批次；匿名完整核验已有附件后跳过')
    parser.add_argument('--part-bytes',type=int,default=PART_BYTES,help='每卷最大字节数')
    parser.add_argument('--single-file-limit',type=int,help='已核实的平台单附件上限')
    parser.add_argument('--dry-run', action='store_true', help='只校验并列出需上传的文件，不读取 PAT 或创建 Release')
    args = parser.parse_args()
    if args.part_bytes<=0 or (args.single_file_limit is not None and not args.part_bytes<args.single_file_limit): parser.error("分卷大小必须为正且小于平台上限")
    if not re.fullmatch(r'apps-\d{4}-\d{2}-\d{2}(?:-[1-9]\d*)?', args.tag):
        parser.error('Tag必须为apps-YYYY-MM-DD或apps-YYYY-MM-DD-N')
    datetime.strptime(args.tag[5:15], '%Y-%m-%d')
    cfg = load_config()
    if args.set_token:
        store_token(cfg.path_value('gitcode.token_file'), getpass.getpass('粘贴 GitCode PAT（输入不显示）：'))
        print('GitCode PAT 已以0600权限保存至配置的 .secrets/ 持久路径；未上传任何文件。')
        return
    if args.check_auth:
        print(json.dumps(check_auth(cfg), ensure_ascii=False))
        return
    if not args.selection:
        parser.error('上传或干跑须指定 --selection')
    owner, repo = cfg.get('gitcode.owner'), cfg.get('gitcode.repo')
    selection = str(inside(args.selection).relative_to(ROOT))
    registry = client_documents(inside(selection))[0]
    release_id = identifier(args.release_id or cfg.get('appcenter.release_id'), r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}')
    catalog, _ = load_release(cfg.path_value('appcenter.data_dir') / 'releases' / release_id,
                              None)
    package_dir = cfg.path_value('appcenter_files.data_dir') / release_id
    selected = set(args.package)
    if len(selected) != len(args.package) or selected - {row['packageName'] for row in catalog['files']}:
        raise ValueError('上传包身份未知或重复')
    if args.selected_only and not selected:
        raise ValueError('--selected-only须明确指定--package')
    rows, missing = prepare(catalog, package_dir, registry, previous_links(args.previous), selected)
    pending = [(row, path) for row, path in missing if not selected or row['packageName'] in selected]
    remaining = [row['filename'] for row, _ in missing if selected and row['packageName'] not in selected]
    output = ROOT / 'AppCenterServer/bootstrap' / ('gitcode-' + args.tag + '.json')
    receipt = ROOT / 'AppCenterServer/bootstrap' / ('gitcode-' + args.tag + '-assets.json')
    print(json.dumps({'tag': args.tag, 'releaseId': release_id, 'selection': selection,
                      'total': len(rows), 'upload': [row['filename'] for row, _ in pending],
                      'reuse': len(rows) - len(missing), 'unlinked': remaining,
                      'receipt': str(receipt.relative_to(ROOT)), 'manifestIfComplete': str(output.relative_to(ROOT))}, ensure_ascii=False), flush=True)
    if args.dry_run:
        return
    if output.exists() or receipt.exists():
        raise ValueError('该批次记录已存在，不可重新发布')
    token = token_from_file(cfg.path_value('gitcode.token_file'))
    api = GitCode(owner, repo, token)
    existing = api.release(args.tag)
    if existing is not None and not args.resume:
        raise ValueError('GitCode 已存在同名 tag；继续本批次须显式使用 --resume')
    if existing is None and args.resume:
        raise ValueError('GitCode 不存在同名 tag，无法继续')
    if not pending:
        raise ValueError('没有新合集需要上传；复用旧清单即可')
    # GitCode 分卷是上传中间文件，独立于本地服务当前目录中的完整合集。
    volume_dir = ROOT / 'downloads/appcenter/gitcode-volumes' / release_id
    volumes = {row['filename']: split_artifact(path, volume_dir, args.part_bytes, args.single_file_limit)
               for row, path in pending if row['size'] > args.part_bytes and 'parts' not in row and 'url' not in row}
    title = f'应用中心合集｜客户端 {Path(selection).stem}｜{args.tag}'
    if existing is not None and (existing.get('name') != title or not existing.get('body', '').startswith('类别：apps')):
        raise ValueError('既有 Release 不是本工具创建的日期批次，不可继续')
    archives = {args.tag + ext for ext in ('.zip', '.tar.gz', '.tar.bz2', '.tar')}
    if existing is None or (volumes and all(a['name'] in archives for a in existing['assets'])):
        recipes = {a['packageName']: (a, lock) for _, a, lock, _ in selected_recipes(inside(selection))[1]}
        details = []
        base = f'https://gitcode.com/{owner}/{repo}/releases/download/{args.tag}/'
        for row, _ in pending:
            name = row['filename']
            app, lock = recipes[row['packageName']]
            info = app['client'][0]
            licenses = ', '.join(lock.get('package', {}).get('license', [])) or info.get('license', '')
            origin = lock.get('source', {})
            source = (origin.get('url') or origin.get('provenance')) if isinstance(origin, dict) else None
            details.append(f'{row["packageName"]} {row["version"]} · {licenses} · {source or info.get("homepage", "")}')
            details.append(f'{name} | {row["size"]} bytes | SHA-256 {row["sha256"]}')
            if name in volumes:
                for part in volumes[name]['parts']:
                    url = base + urllib.parse.quote(part['fileName'], safe='')
                    details.append(f'{part["fileName"]} | {part["size"]} bytes | SHA-256 {part["sha256"]} | {url}')
            else:
                details.append(base + urllib.parse.quote(name, safe=''))
        description = '\n'.join(['类别：apps', f'批次：{args.tag}', f'客户端版本：{Path(selection).stem}',
                              f'供给releaseId：{release_id}', f'环境版本：{catalog["environmentVersion"]}',
                              f'基础镜像版本：{catalog["rootfsVersion"]}', f'消费清单：{selection}、{receipt.relative_to(ROOT)}',
                              '源码提交：' + subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip() + '（含本轮工作区修改）',
                              '发布日期：' + datetime.now().strftime('%Y-%m-%d'), '保留状态：保留',
                              *details])
        if existing is None:
            api.create(args.tag, title, [row['packageName'] for row, _ in pending], description)
        else:
            api.api('PATCH', '/' + urllib.parse.quote(args.tag, safe=''),
                    body=dict(tag_name=args.tag, name=title, body=description))
    if existing is not None:
        verify_existing(existing, pending, owner, repo, args.tag)
    verified_existing = sum('url' in row for row, _ in pending)
    uploaded = 0
    if volumes:
        batch = existing or api.release(args.tag)
        assets = {a['name'] for a in batch['assets']}

        def upload_part(part):
            name = part['fileName']
            if name not in assets:
                api.upload(args.tag, volume_dir / name)
            # 只重试只读查询及公开下载，不自动重复 PUT。
            for attempt in range(5):
                try:
                    release = batch if name in assets else api.release(args.tag)
                    url = public_asset(release or {}, name, owner, repo, args.tag)
                    anonymous_range(url, part['size'])
                    break
                except (ValueError, OSError, http.client.HTTPException):
                    if attempt == 4:
                        raise
                    time.sleep(3)
            part['urls'] = [url]
            print('已确认分卷 ' + name, flush=True)
            return int(name not in assets)

        # 所有应用共用同一组上传连接，按原清单顺序写回分卷。
        parts = [part for row, _ in pending if 'url' not in row and row['filename'] in volumes
                 for part in volumes[row['filename']]['parts']]
        with ThreadPoolExecutor(max_workers=4) as pool:
            uploaded += sum(pool.map(upload_part, parts))
    for index, (row, path) in enumerate(pending, 1):
        if 'url' in row or 'parts' in row:
            continue
        if row['filename'] in volumes:
            descriptor = volumes[row['filename']]
            require_hashes(descriptor)
            row['sha256'] = descriptor['sha256']
            row['parts'] = descriptor['parts']
            continue
        print(f'[{index}/{len(pending)}] 上传 {row["filename"]}', flush=True)
        api.upload(args.tag, path)
        uploaded += 1
        if path.stat().st_size != row['size']:
            raise ValueError('上传过程中本地合集发生变化：' + row['filename'])
        for attempt in range(5):
            release = api.release(args.tag)
            try:
                row['url'] = public_asset(release or {}, row['filename'], owner, repo, args.tag)
                anonymous_range(row['url'], row['size'])
                break
            except ValueError:
                if attempt == 4:
                    raise
                time.sleep(3)
    release_url = 'https://gitcode.com/' + owner + '/' + repo + '/releases/' + urllib.parse.quote(args.tag, safe='')
    output_assets(receipt, digest(cfg.path_value('appcenter.data_dir') / 'releases' / release_id / 'catalog.json'),
                  [row for row, _ in pending], selection, release_url)
    manifest_rows = [row for row in rows if not args.selected_only or row['packageName'] in selected]
    if all('url' in row or 'parts' in row for row in manifest_rows):
        scoped = copy.deepcopy(catalog)
        scoped['apps'] = [app for app in catalog['apps'] if not args.selected_only or app['packageName'] in selected]
        output_manifest(output, scoped, manifest_rows, selection, release_url, cfg)
    print(json.dumps({'result': 'ok', 'receipt': str(receipt.relative_to(ROOT)),
                      'manifest': str(output.relative_to(ROOT)) if output.exists() else None,
                      'uploaded': uploaded, 'verifiedExisting': verified_existing,
                      'unlinked': len(remaining)}, ensure_ascii=False))


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, KeyError, http.client.HTTPException) as error:
        raise SystemExit('GitCode 批次发布失败：' + str(error))
    except urllib.error.URLError:
        raise SystemExit('GitCode 批次发布失败：网络连接错误')
