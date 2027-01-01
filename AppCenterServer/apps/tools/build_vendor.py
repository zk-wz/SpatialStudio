"""Repackage ARM64 Debs, tar archives and standalone ELF files without running vendor code."""
import copy
import io
import json
import os
from pathlib import Path
import posixpath
import re
import shlex
import shutil
import subprocess
import tarfile
import tempfile
import zipfile

from recipes import desktop_icon, identifier, inside


def command_entries(lock):
    links = lock['build'].get('commandEntries', [])
    if not isinstance(links, list) or len(links) > 16:
        raise ValueError('厂商命令入口必须为有界列表')
    names = set()
    for row in links:
        if (not isinstance(row, dict) or not {'path', 'target'}.issubset(row)
                or set(row) - {'path', 'target', 'arguments'}
                or not isinstance(row['path'], str)
                or not re.fullmatch(r'usr/bin/[A-Za-z0-9][A-Za-z0-9._+-]*', row['path'])
                or row['path'] in names
                or not isinstance(row['target'], str)
                or not re.fullmatch(r'(?:usr|opt)/(?:[A-Za-z0-9._+-]+/)+[A-Za-z0-9._+-]+', row['target'])
                or any(part in ('.', '..') for part in Path(row['target']).parts)):
            raise ValueError('厂商命令入口路径或身份无效')
        arguments = row.get('arguments', [])
        if (not isinstance(arguments, list) or len(arguments) > 16
                or any(not isinstance(a, str) or not re.fullmatch(r'--[a-z][a-z0-9-]*(?:=[A-Za-z0-9._+-]+)?', a) for a in arguments)
                or len({a.split('=', 1)[0] for a in arguments}) != len(arguments)):
            raise ValueError('厂商命令默认参数必须为有界、无重复的选项')
        names.add(row['path'])
    return links


def command_wrapper(row, preload=None):
    script = '#!/bin/sh\n'
    for flag in reversed(row.get('arguments', [])):
        key = flag.split('=', 1)[0]
        script += ('found=\nfor argument in "$@"; do\n'
                   '    [ "$argument" = -- ] && break\n'
                   f'    case "$argument" in {key}|{key}=*) found=1; break ;; esac\n'
                   'done\n'
                   f'[ -n "$found" ] || set -- {shlex.quote(flag)} "$@"\n')
    if preload:
        script += 'export LD_PRELOAD=' + shlex.quote(preload) + '${LD_PRELOAD:+:"$LD_PRELOAD"}\n'
    return script + f'exec {shlex.quote("/" + row["target"])} "$@"\n'


def build_command_preload(stage, lock, directory):
    source = lock['build'].get('commandPreloadSource')
    if not source:
        return None
    path = Path('usr/lib') / lock['package']['name'] / 'command-preload.so'
    output = inside(path, stage)
    output.parent.mkdir(parents=True, exist_ok=True)
    root = directory.parents[2]
    subprocess.run(['bash', '-c', 'source scripts/lib/linux-common.sh && exec zig cc "$@"',
                    'zig', '-target', 'aarch64-linux-gnu.2.38', '-std=c11',
                    '-idirafter', root / 'tools/arch-arm-sysroot/usr/include',
                    '-O2', '-s', '-shared', '-fPIC', '-Wall', '-Wextra', '-Werror',
                    inside(source, directory), '-ldl', '-o', output], cwd=root, check=True)
    return '/' + path.as_posix()


def install_command_entries(stage, lock, directory=None):
    preload = build_command_preload(stage, lock, directory)
    for row in command_entries(lock):
        path, target = stage / row['path'], stage / row['target']
        if (not target.resolve().is_relative_to(stage.resolve()) or target.is_symlink()
                or not target.is_file() or not target.stat().st_mode & 0o111):
            raise ValueError('厂商命令入口必须指向包内锁定的可执行文件')
        with target.open('rb') as stream:
            header = stream.read(4)
        if not (header.startswith(b'#!') or header == b'\x7fELF'):
            raise ValueError('厂商命令入口必须指向包内锁定的可执行文件')
        if not path.parent.resolve().is_relative_to(stage.resolve()):
            raise ValueError('厂商命令入口父目录越界')
        if path.exists() or path.is_symlink():
            raise ValueError('厂商命令入口不能覆盖payload已有文件')
        path.parent.mkdir(parents=True, exist_ok=True)
        if not row.get('arguments') and not preload:
            path.symlink_to(os.path.relpath(target, path.parent))
        else:
            path.write_text(command_wrapper(row, preload))
            path.chmod(0o755)


def install_helper_environment(stage, lock):
    """Keep the vendor helper's public path and scope its environment to exec."""
    for relative, environment in lock['build'].get('helperEnvironment', {}).items():
        helper = inside(relative, stage)
        private = helper.parent / (helper.name + '.vendor')
        private.mkdir()
        program = helper.rename(private / helper.name)
        assignments = [f'{name}={value}' for name, value in environment.items()]
        command = shlex.join(['/usr/bin/env', *assignments, '/' + program.relative_to(stage).as_posix()])
        helper.write_text(f'#!/bin/sh\nexec {command} "$@"\n')
        helper.chmod(0o755)


def patch_zip_text(data, entry):
    """Patch locked UTF-8 resources inside a ZIP without extracting any member."""
    if (set(entry) not in ({'path', 'beforeSha256', 'members'}, {'path', 'members'})
            or not isinstance(entry['members'], list) or not 0 < len(entry['members']) <= 16):
        raise ValueError('厂商ZIP补丁声明无效')
    replacements = {}
    for member in entry['members']:
        if (not isinstance(member, dict)
                or set(member) not in ({'path', 'beforeSha256', 'replacements'}, {'path', 'replacements'})
                or not isinstance(member['path'], str)
                or not re.fullmatch(r'(?:[A-Za-z0-9._+-]+/)*[A-Za-z0-9._+-]+', member['path'])
                or any(p in ('.', '..') for p in Path(member['path']).parts)
                or member['path'] in replacements
                or not isinstance(member['replacements'], list)
                or not 0 < len(member['replacements']) <= 16):
            raise ValueError('厂商ZIP成员声明无效')
        replacements[member['path']] = member
    output = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as source:
        entries = source.infolist()
        names = [info.filename for info in entries]
        if (len(entries) > 16384 or len(set(names)) != len(names)
                or sum(info.file_size for info in entries) > 256 * 1024 * 1024
                or any(info.file_size > 64 * 1024 * 1024 or info.flag_bits & 1
                       or info.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)
                       or info.filename.startswith('/') or '\\' in info.filename
                       or any(p in ('.', '..') for p in info.filename.rstrip('/').split('/'))
                       for info in entries)
                or not replacements.keys() <= set(names)):
            raise ValueError('厂商ZIP成员重复、越界、缺失或超过预算')
        with zipfile.ZipFile(output, 'w') as target:
            target.comment = source.comment
            for info in entries:
                content = source.read(info)
                member = replacements.get(info.filename)
                if member is not None:
                    if (len(content) > 16 * 1024 * 1024):
                        raise ValueError('厂商ZIP文本原文件漂移')
                    text = content.decode('utf-8')
                    if '\0' in text:
                        raise ValueError('厂商ZIP补丁不能修改二进制')
                    for replacement in member['replacements']:
                        if (not isinstance(replacement, dict) or set(replacement) != {'old', 'new'}
                                or any(not isinstance(replacement[k], str)
                                       or not 0 < len(replacement[k]) <= 32768 for k in ('old', 'new'))
                                or text.count(replacement['old']) != 1):
                            raise ValueError('厂商ZIP文本补丁特征不是唯一匹配')
                        text = text.replace(replacement['old'], replacement['new'], 1)
                    content = text.encode('utf-8')
                target.writestr(copy.copy(info), content, compress_type=info.compress_type,
                                compresslevel=9 if info.compress_type == zipfile.ZIP_DEFLATED else None)
    return output.getvalue()


def apply_payload_patches(stage, lock, directory):
    """Apply the locked text patches only after every target has matched."""
    pending = {}
    for row in lock.get('patches', []):
        patch = directory / row['file']
        if (not patch.resolve().is_relative_to(directory.resolve()) or patch.is_symlink()
                or patch.stat().st_size > 65536):
            raise ValueError('厂商文本补丁未锁定或越界')
        document = json.loads(patch.read_text())
        is_zip_schema = document.get('schemaVersion') == 2
        if (set(document) != ({'schemaVersion', 'files', 'archives'} if is_zip_schema
                              else {'schemaVersion', 'files'})
                or document['schemaVersion'] not in (1, 2)
                or not isinstance(document['files'], list) or len(document['files']) > 16
                or (not is_zip_schema and not document['files'])
                or (is_zip_schema and (not isinstance(document['archives'], list)
                                      or not 0 < len(document['archives']) <= 4))):
            raise ValueError('厂商文本补丁格式无效')
        for entry in document['files']:
            if (not isinstance(entry, dict)
                    or set(entry) - {'beforeSha256'} != {'path', 'replacements'}
                    or not isinstance(entry['path'], str)
                    or not re.fullmatch(r'usr/(?:[A-Za-z0-9._+-]+/)+[A-Za-z0-9._+-]+', entry['path'])
                    or any(part in ('.', '..') for part in Path(entry['path']).parts)
                    or entry['path'] == lock['build']['primaryBinary']
                    or not isinstance(entry['replacements'], list)
                    or not 0 < len(entry['replacements']) <= 16):
                raise ValueError('厂商文本补丁文件声明无效')
            path = stage / entry['path']
            if (path in pending or not path.resolve().is_relative_to(stage.resolve()) or path.is_symlink() or (not path.is_file()) or (path.stat().st_size > 16 * 1024 * 1024)):
                raise ValueError('厂商文本补丁原文件漂移或越界')
            content = path.read_text(encoding='utf-8')
            if '\0' in content:
                raise ValueError('厂商文本补丁不能修改二进制')
            for replacement in entry['replacements']:
                if (not isinstance(replacement, dict) or set(replacement) != {'old', 'new'}
                        or any(not isinstance(replacement[key], str) or not 0 < len(replacement[key]) <= 32768
                               for key in ('old', 'new'))
                        or content.count(replacement['old']) != 1):
                    raise ValueError('厂商文本补丁特征不是唯一匹配')
                content = content.replace(replacement['old'], replacement['new'], 1)
            data = content.encode('utf-8')
            pending[path] = data
        for entry in document.get('archives', []):
            if (not isinstance(entry, dict)
                    or set(entry) - {'beforeSha256'} != {'path', 'members'}
                    or not isinstance(entry['path'], str)
                    or not re.fullmatch(r'usr/(?:[A-Za-z0-9._+-]+/)+[A-Za-z0-9._+-]+\.(?:ja|zip|jar|asar)', entry['path'])
                    or any(p in ('.', '..') for p in Path(entry['path']).parts)
                    or entry['path'] == lock['build']['primaryBinary']):
                raise ValueError('厂商归档补丁文件声明无效')
            path = stage / entry['path']
            if (path in pending or not path.resolve().is_relative_to(stage.resolve()) or path.is_symlink() or (not path.is_file()) or (path.stat().st_size > 128 * 1024 * 1024)):
                raise ValueError(f'厂商归档补丁原文件漂移或越界，检查 {patch.name}')
            if path.suffix == '.asar':
                rule, = entry['members']
                with tempfile.TemporaryDirectory(dir=stage.parent) as work:
                    subprocess.run(['node', Path(__file__).with_name('asar_text.cjs'), path.resolve(), patch.name],
                                   input=json.dumps(rule), text=True, cwd=work, check=True)
                    pending[path] = (Path(work) / 'app.asar').read_bytes()
            else:
                pending[path] = patch_zip_text(path.read_bytes(), entry)
    for path, data in pending.items():
        path.write_bytes(data)


def validate_lock(lock):
    from user_defaults import validate_defaults
    validate_defaults(lock)
    command_entries(lock)
    source = lock['source']
    if (source.get('format') not in ('deb', 'tar.gz', 'tar.xz', 'elf')
            or not source['url'].startswith('https://')
            or Path(source['filename']).name != source['filename'] or source['architecture'] != 'arm64'):
        raise ValueError('厂商二进制来源必须声明HTTPS和ARM64身份')
    if source['format'] != 'deb':
        if source['format'] == 'elf':
            target, root = posixpath.split(lock['build']['primaryBinary'])
        else:
            root = source.get('archiveRoot', '')
            target = lock['build'].get('installDirectory', '')
        if (not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+-]*', root)
                or not re.fullmatch(r'usr/lib/[a-z0-9][a-z0-9-]*', target)):
            raise ValueError('厂商归档根及安装目录必须固定且不越界')
        desktop = lock['build'].get('desktopId', '')
        if not re.fullmatch(r'[A-Za-z0-9._-]+\.desktop', desktop):
            raise ValueError('厂商归档必须提供固定desktop身份')
    if (not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]*\.pkg\.tar\.xz', lock['package']['filename'])
            or '..' in lock['package']['filename']
            or lock['package']['version'] != lock['packageVersion']
            or not isinstance(lock['build']['buildDate'], int)
            or any(not re.fullmatch(r'[a-z0-9][a-z0-9-]*', name) for name in lock['build']['depends'])):
        raise ValueError('厂商封装包身份或依赖无效')
    for package in lock['dependencies']:
        if (not re.fullmatch(r'[a-z0-9][a-z0-9-]*', package['name'])
                or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]*\.pkg\.tar\.xz', package['filename'])
                or not package['source'].startswith('https://')
                or '..' in package['filename']):
            raise ValueError('厂商包依赖必须声明标准包身份及来源')
    if len({p['name'] for p in lock['dependencies']}) != len(lock['dependencies']):
        raise ValueError('厂商包依赖重复')


def dependency_files(work, lock, config):
    from build_app import download, package_identity
    folder = work / 'dependencies'
    folder.mkdir(exist_ok=True)
    for row in lock['dependencies']:
        path = folder / row['filename']
        download(dict(url=row['source'], sha256=row['sha256']), path)

        package_identity(path, row['name'], row['version'])
    return folder


def extract_vendor_tar(archive, stage, source, build):
    """只映射锁定归档根，拒绝越界、重复、特殊文件和跨根链接。"""
    root, target = source['archiveRoot'], build['installDirectory']
    seen = set()
    with tarfile.open(archive, 'r:gz' if source['format'] == 'tar.gz' else 'r:xz') as tar:
        for member in tar:
            name = member.name.removeprefix('./').rstrip('/')
            if name == root and member.isdir():
                continue
            if (not name.startswith(root + '/')
                    or any(part in ('', '.', '..') for part in name.split('/'))):
                raise ValueError('厂商归档成员不属于锁定根')
            relative = name[len(root) + 1:]
            if not relative or relative in seen:
                raise ValueError('厂商归档成员重复或为空')
            seen.add(relative)
            if not (member.isdir() or member.isfile() or member.issym()):
                raise ValueError('厂商归档包含不支持的成员类型')
            if member.issym():
                link = posixpath.normpath(posixpath.join(posixpath.dirname(relative), member.linkname))
                if member.linkname.startswith('/') or link == '..' or link.startswith('../'):
                    raise ValueError('厂商归档链接越界')
            mapped = copy.copy(member)
            mapped.name = target + '/' + relative
            destination = stage / mapped.name
            if any(parent.is_symlink() for parent in destination.parents if parent != stage):
                raise ValueError('厂商归档不能通过目录链接写入')
            tar.extract(mapped, stage, filter='data')


def install_vendor_desktop(stage, app, lock):
    desktop = lock['build']['desktopId']
    rows = [row for row in app['client'] if row['desktopId'] == desktop]
    commands = command_entries(lock)
    if len(rows) != 1 or len(commands) != 1:
        raise ValueError('厂商归档desktop必须绑定唯一应用及包内命令')
    row = rows[0]
    for value in [row['name'], row['homepage'], *row['categories']]:
        if any(ord(c) < 32 for c in value):
            raise ValueError('厂商desktop字段含控制字符')

    def write_entry(name, command, fields):
        path = stage / 'usr/share/applications' / name
        if path.exists() or path.is_symlink():
            raise ValueError('不能覆盖厂商desktop文件')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('[Desktop Entry]\nType=Application\n'
                        f'Name={row["name"]}\nExec={command}\nIcon={app["packageName"]}\n' + fields)

    build = lock['build']
    terminal = 'true' if build.get('terminal') else 'false'
    urls = ' %U' if build.get('desktopAcceptsUrls', True) else ''
    command = '/' + commands[0]['path']
    write_entry(desktop, command + urls,
                f'Terminal={terminal}\nCategories={";".join(row["categories"])};\n' +
                ('MimeType=text/html;x-scheme-handler/http;x-scheme-handler/https;\n'
                 if 'WebBrowser' in row['categories'] else ''))
    # A terminal's file and URI handlers may require different flags from its launcher.
    # stage_desktop_metadata supplies each handler's versioned Exec and MimeType.
    for entry in lock.get('desktopEntries', []):
        if entry.get('noDisplay'):
            name = identifier(entry['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
            write_entry(name, command, 'NoDisplay=true\nTerminal=false\n')
    if 'desktopIcon' in build:
        icon = inside('usr/share/pixmaps/' + app['packageName'] + '.png', stage)
        icon.parent.mkdir(parents=True, exist_ok=True)
        with icon.open('xb') as output, desktop_icon(build).open('rb') as source:
            shutil.copyfileobj(source, output)


def install_xwayland_commands(stage, app, commands, adapter=None, directory=None):
    folder = inside('usr/lib/' + app['packageName'], stage)
    folder.mkdir(parents=True, exist_ok=True)
    launcher = folder / 'xwayland-launch.py'
    script = Path(__file__).with_name(launcher.name).read_text()
    if adapter:
        root = directory.parents[2]
        sysroot = root / 'tools/arch-arm-sysroot/usr'
        subprocess.run(['bash', '-c', 'source scripts/lib/linux-common.sh && exec zig cc "$@"',
                        'zig', '-target', 'aarch64-linux-gnu.2.38', '-idirafter', sysroot / 'include',
                        '-O2', '-s', '-shared', '-fPIC', '-Wall', '-Wextra', '-Werror',
                        inside(adapter['source'], directory), sysroot / 'lib/libxcb.so',
                        '-o', inside(adapter['library'], folder)], cwd=root, check=True)
        script = script.replace('APPLICATION_ENV = {}', f"APPLICATION_ENV = {adapter['environment']!r}")
    launcher.write_text(script)
    launcher.chmod(0o755)
    for name in commands:
        command = inside('usr/bin/' + name, stage)
        program = command.rename(folder / command.name)
        argv = shlex.join('/' + path.relative_to(stage).as_posix() for path in (launcher, program))
        command.write_text(f'#!/bin/sh\nexec {argv} "$@"\n')
        command.chmod(0o755)


def deb_payload_filter(build):
    excluded = tuple(build.get('excludePaths', []))
    links = build.get('relativeLinks', {})

    def select(member, destination):
        name = member.name.removeprefix('./')
        if member.issym() and links.get(name) == member.linkname:
            member = copy.copy(member)
            member.linkname = posixpath.relpath(member.linkname.lstrip('/'), posixpath.dirname(name))
        member = tarfile.data_filter(member, destination)
        if any(name == path or name.startswith(path + '/') for path in excluded):
            return None
        return member

    return select


def build(app, lock, work, config, directory=None):
    from build_app import download
    source = lock['source']
    archive = work / source['filename']
    download(source, archive)
    if source['format'] == 'deb':
        identity = subprocess.check_output(['dpkg-deb', '--field', str(archive),
                                            'Package', 'Version', 'Architecture'], text=True)
        fields = dict(line.split(': ', 1) for line in identity.strip().splitlines())
        if fields != dict(Package=source['packageName'], Version=source['version'], Architecture='arm64'):
            raise ValueError('厂商Deb实际身份与锁不符')
    stage = work / 'stage'
    if stage.exists():
        raise ValueError('厂商包暂存已存在，核查后清理，不覆盖产物')
    stage.mkdir()
    if source['format'] in ('tar.gz', 'tar.xz'):
        extract_vendor_tar(archive, stage, source, lock['build'])
    elif source['format'] == 'elf':
        executable = inside(lock['build']['primaryBinary'], stage)
        executable.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(archive, executable)
        executable.chmod(0o755)
        if 'LICENSE' in lock['build'].get('inputs', []):
            license_dir = stage / 'usr/share/licenses' / app['packageName']
            license_dir.mkdir(parents=True)
            shutil.copyfile(inside('LICENSE', directory or work.parent.parent), license_dir / 'LICENSE')
    else:
        proc = subprocess.Popen(['dpkg-deb', '--fsys-tarfile', str(archive)], stdout=subprocess.PIPE)
        try:
            with tarfile.open(fileobj=proc.stdout, mode='r|') as tar:
                tar.extractall(stage, filter=deb_payload_filter(lock['build']))
        finally:
            proc.stdout.close()
            if proc.wait() != 0:
                raise ValueError('厂商payload解包失败')
    binary = stage / lock['build']['primaryBinary']
    if not binary.resolve().is_relative_to(stage.resolve()):
        raise ValueError('厂商主程序路径越界')
    with binary.open('rb') as stream:
        header = stream.read(20)
    if (header[:4] != b'\x7fELF' or int.from_bytes(header[18:20], 'little') != 183):
        raise ValueError('厂商主程序必须为锁定的AArch64 ELF')
    apply_payload_patches(stage, lock, directory or work.parent.parent)
    from gecko_window_context import stage_integration
    stage_integration(stage, lock)
    from gecko_policies import stage_policies
    stage_policies(stage, lock)
    install_command_entries(stage, lock, directory or work.parent.parent)
    install_helper_environment(stage, lock)
    if commands := lock['build'].get('xwaylandCommands'):
        install_xwayland_commands(stage, app, commands, lock['build'].get('xwaylandAdapter'), directory)
    if source['format'] != 'deb':
        install_vendor_desktop(stage, app, lock)
    from desktop_metadata import stage_desktop_metadata
    stage_desktop_metadata(stage, lock)
    from browser_defaults import stage_defaults
    stage_defaults(stage, app, lock)
    from user_defaults import stage_defaults as stage_user_defaults
    stage_user_defaults(stage, app, lock)
    timestamp = lock['build']['buildDate']
    size = sum(p.stat().st_size for p in stage.rglob('*') if p.is_file() and not p.is_symlink())
    metadata = dict(pkgname=[app['packageName']], pkgver=[lock['packageVersion']],
                    pkgdesc=[app['client'][0]['name']], url=[app['client'][0]['homepage']],
                    builddate=[str(timestamp)], packager=['SpatialDesktop application recipes'],
                    size=[str(size)], arch=['aarch64'], license=lock['package']['license'],
                    depend=list(dict.fromkeys(lock['build']['depends'] +
                        (['xdg-utils', 'util-linux'] if any('WebBrowser' in row['categories'] for row in app['client']) else []))))
    content = ''.join(f'{key} = {value}\n' for key, values in metadata.items() for value in values).encode()
    output = work / 'output'
    output.mkdir(exist_ok=True)
    package = output / lock['package']['filename']
    if package.exists():
        raise ValueError('不可覆盖已生成厂商包')
    part = package.with_name(package.name + '.part')
    with tarfile.open(part, 'w:xz', preset=1) as tar:
        info = tarfile.TarInfo('.PKGINFO')
        info.size, info.mode, info.mtime = len(content), 0o644, timestamp
        info.uname = info.gname = 'root'
        tar.addfile(info, io.BytesIO(content))
        for path in sorted(stage.rglob('*')):
            info = tar.gettarinfo(str(path), str(path.relative_to(stage)))
            info.uid = info.gid = 0
            info.uname = info.gname = 'root'
            info.mtime = timestamp
            if info.isfile():
                with path.open('rb') as stream:
                    tar.addfile(info, stream)
            else:
                tar.addfile(info)
    part.replace(package)
    dependency_files(work, lock, config)
    return package
