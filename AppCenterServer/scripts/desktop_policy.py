"""构建无脚本的共享应用入口包；所有规则来自 APK 固定注册表。"""
import io
import json
import re
import tarfile
import posixpath
import subprocess
from contextlib import contextmanager
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


@contextmanager
def desktop_archive(path):
    if path.suffix != ".zst":
        with tarfile.open(path) as archive:
            yield archive
        return
    # Use the project Arch toolchain, without a new host Python dependency.
    process = subprocess.Popen([str(ROOT / "scripts/run-arch-linux.sh"),
        "AppCenterServer/scripts/desktop-audit-stream.sh", str(path.relative_to(ROOT))], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=process.stdout, mode="r|") as archive:
            yield archive
        if process.wait() != 0:
            raise ValueError("桌面审查资产解压失败")
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate(); process.wait()


def audit_desktops(registry, packages, resource_dir=None):
    """Audit every installed desktop identity, following in-package aliases.

    This is a supply publication gate, never a runtime allowlist for users.
    """
    visible = {row['desktopId']: row for row in registry['apps'] + registry['entryPolicy'].get('visibleEntries', [])}
    hidden = {row['desktopId']: row for row in registry['entryPolicy']['entries']}
    if visible.keys() & hidden.keys():
        raise ValueError('主入口与隐藏入口冲突')
    if resource_dir:
        for row in visible.values():
            resource = row.get('iconResource', '')
            if not re.fullmatch(r'store_[a-z0-9_]+', resource) or not any(
                (resource_dir / directory / (resource + extension)).is_file()
                for directory, extension in [('drawable-nodpi', '.png'), ('drawable', '.xml'),
                                             (Path(__file__).resolve().parents[1] / 'icons', '.png')]
            ):
                raise ValueError('可见应用缺少图标: ' + row['desktopId'])
    result = []
    for package in packages:
        with desktop_archive(package) as archive:
            members, contents = {}, {}
            for item in archive:
                path = item.name.removeprefix('./')
                if not path.endswith('.desktop'): continue
                members[path] = item
                if item.isfile():
                    if item.size > 65536: raise ValueError('桌面文件超限')
                    contents[path] = archive.extractfile(item).read()

            for path, member in sorted(members.items()):
                if not path.startswith(('usr/share/applications/', 'usr/local/share/applications/')) or not path.endswith('.desktop'):
                    continue
                desktop_id = path.split('/applications/', 1)[1].replace('/', '-')
                target = path
                for _ in range(16):
                    item = members.get(target)
                    if item is None: raise ValueError('桌面软链接目标缺失: ' + path)
                    if item.isfile(): break
                    if not (item.issym() or item.islnk()): raise ValueError('无效桌面成员: ' + path)
                    target = posixpath.normpath(item.linkname.lstrip('/') if item.linkname.startswith('/') or item.islnk()
                                                else posixpath.join(posixpath.dirname(target), item.linkname))
                    if target.startswith('../'): raise ValueError('桌面软链接越界')
                else: raise ValueError('桌面软链接循环')
                if item.size > 65536: raise ValueError('桌面文件超限')
                fields, active = {}, False
                for line in contents[target].decode('utf-8').splitlines():
                    line = line.strip()
                    if line.startswith('['):
                        if active: break
                        active = line == '[Desktop Entry]'
                    elif active and '=' in line and not line.startswith('#'):
                        key, value = line.split('=', 1); fields.setdefault(key, value)
                if desktop_id in visible:
                    role, reason = 'application', visible[desktop_id].get('reason', '当前供给主入口')
                elif desktop_id in hidden:
                    role, reason = 'component', hidden[desktop_id]['reason']
                elif fields.get('Type') != 'Application' or any(fields.get(k, '').lower() == 'true' for k in ('Hidden', 'NoDisplay')):
                    role, reason = 'upstream-hidden', '上游已声明隐藏或非应用'
                else:
                    role, reason = 'local-application', '未被官方供给收录；客户端归其他应用'
                result.append(dict(desktopId=desktop_id, package=package.name, path=path, target=target,
                                   role=role, reason=reason, icon=fields.get('Icon', '')))
    return result


def build_policy(registry, destination, audit=None):
    policy = registry['entryPolicy']
    name, version = policy['packageName'], policy['version']
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]+', name) or not re.fullmatch(r'[0-9.]+-[0-9]+', version):
        raise ValueError('入口包身份非法')
    primary = {app['desktopId'] for app in registry['apps'] + policy.get('visibleEntries', [])}
    payload = {}
    for row in policy['entries']:
        desktop_id = row['desktopId']
        path = 'usr/local/share/applications/' + desktop_id
        if not re.fullmatch(r'[A-Za-z0-9._-]+\.desktop', desktop_id) or desktop_id in primary or path in payload:
            raise ValueError('重复/非法入口或隐藏主应用')
        if any('\n' in row[key] or '\r' in row[key] for key in ('name', 'exec', 'reason')):
            raise ValueError('入口字段包含换行')
        payload[path] = ('[Desktop Entry]\nType=Application\nName=' + row['name'] +
                         '\nExec=' + row['exec'] + '\nNoDisplay=true\n' +
                         'X-SpatialDesktop-EntryRole=component\n').encode()
    payload['usr/share/spatialdesktop/appcenter/desktop-policy.json'] = (
        json.dumps(dict(policy, suppliedEntries=audit or []), ensure_ascii=False, sort_keys=True, indent=2) + '\n').encode()
    payload['usr/share/licenses/' + name + '/LICENSE'] = b"""MIT License

Copyright (c) 2026 SpatialDesktop contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
"""
    payload['.PKGINFO'] = (f'pkgname = {name}\npkgbase = {name}\npkgver = {version}\n'
                          'pkgdesc = SpatialDesktop application entry visibility policy\n'
                          f'builddate = {policy["buildDate"]}\npackager = SpatialDesktop\n'
                          f'size = {sum(map(len, payload.values()))}\narch = any\nlicense = MIT\n').encode()
    destination.mkdir(parents=True, exist_ok=True)
    package = destination / f'{name}-{version}-any.pkg.tar.xz'
    with tarfile.open(package, 'w:xz', format=tarfile.USTAR_FORMAT) as archive:
        for path, content in sorted(payload.items()):
            info = tarfile.TarInfo(path)
            info.size, info.mode, info.mtime = len(content), 0o644, policy['buildDate']
            archive.addfile(info, io.BytesIO(content))
    return package


def require_immutable_policy(current, previous):
    """入口规则内容变化须提升修订；压缩与打包元信息不构成版本变化。"""
    def contents(path):
        with tarfile.open(path) as archive:
            return {member.name: archive.extractfile(member).read() for member in archive
                    if member.isfile() and member.name != '.PKGINFO'}
    if contents(current) != contents(previous):
        raise ValueError('共享入口包内容变化必须提升entryPolicy.version，禁止覆盖同版本制品')


def require_published_policy_revision(current, releases):
    """检查所有已发布快照，不能用较旧输入避开版本不可变约束。"""
    if not releases.exists():
        return
    for release in releases.iterdir():
        if release.is_symlink() or not release.is_dir() or not (release / 'catalog.json').is_file():
            continue
        previous = release / 'repo' / current.name
        if previous.is_file():
            require_immutable_policy(current, previous)
