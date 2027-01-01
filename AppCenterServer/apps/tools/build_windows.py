"""ARM64-host package containing an original Windows PE and a shared Wine desktop entry."""
import io
import json
import re
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tarfile
import zipfile
from recipes import digest, inside
from desktop_metadata import stage_desktop_metadata

def payload_receipt(package, app, lock, work):
    value = dict(app=app, lock=lock, size=package.stat().st_size, sha256=digest(package))
    (work / 'windows-build.json').write_text(json.dumps(value, ensure_ascii=False, sort_keys=True, indent=2) + '\n')


def validate_lock(app, lock):
    source, spec = lock['source'], lock['build']
    origin = (source.get('format'), source.get('provenance'))
    if (origin not in (('user-zip', 'user-provided'), ('vendor-exe', 'vendor'))
            or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+-]{0,199}', source.get('filename', ''))
            or type(source.get('size')) is not int or not 0 < source['size'] <= 8*1024**3
            or spec.get('windowsArchitecture') not in ('x86_64', 'x86')
            or len(app['client']) != 1 or not any(r['capability'] == 'wine' for r in app['client'][0].get('prerequisites', []))):
        raise ValueError('Windows package requires fixed input, explicit architecture and Wine prerequisite')
    for key in ('archiveRoot', 'executable', *(['assetArchive'] if 'assetArchive' in spec else [])):
        path = Path(spec[key])
        if not path.parts or path.is_absolute() or '..' in path.parts or any(c in spec[key] for c in ('\\', '\0', '\n', '\r')): raise ValueError('Unsafe Windows input path')
    arguments = spec.get('arguments')
    if not isinstance(arguments, list) or len(arguments) > 64 or any(not isinstance(a, str) or any(c in a for c in ('\0','\n','\r')) for a in arguments):
        raise ValueError('Invalid Windows application arguments')


def stage_installer(directory, name, lock, archive, stage, work):
    folder = stage / 'usr/lib' / name
    folder.mkdir(parents=True)
    shutil.copyfile(archive, folder / archive.name)
    for script in lock['build']['inputs']:
        shutil.copyfile(inside(script, directory), inside(script, folder))
    (folder / 'layout.json').write_text(json.dumps(dict(source=lock['source'], build=lock['build'])))
    helper = '/usr/bin/python3 -I /usr/lib/' + name + '/install.py'
    (stage / '.INSTALL').write_text(
        f'post_install() {{ {helper} install; }}\n'
        'post_upgrade() { post_install; }\n'
        f'pre_remove() {{ {helper} remove; }}\n')
    # Only inspect the original program for the shared PE and icon handling.
    executable = work / Path(lock['build']['executable']).name
    subprocess.run([sys.executable, '-I', str(folder / 'install.py'), 'inspect', str(executable)], check=True)
    return executable


def stage_zip(archive, spec, game):
    root = spec['archiveRoot'].rstrip('/') + '/'
    seen = set()
    with zipfile.ZipFile(archive) as source:
        if sum(i.file_size for i in source.infolist()) > 8*1024**3: raise ValueError('Windows archive exceeds extraction budget')
        for info in source.infolist():
            if not info.filename.startswith(root) or info.is_dir(): continue
            name = info.filename[len(root):]
            if not name or name in seen or Path(name).is_absolute() or '..' in Path(name).parts or '\\' in name or (info.external_attr >> 16) & 0o170000 == 0o120000:
                raise ValueError('Unsafe or duplicate Windows archive member')
            seen.add(name)
            if any(name.startswith(directory + '/') for directory in spec.get('excludeDirectories', [])): continue
            target = game / name; target.parent.mkdir(parents=True, exist_ok=True)
            with source.open(info) as src, target.open('xb') as dst: shutil.copyfileobj(src, dst)
            target.chmod(0o644)
    return game / spec['executable']


def build(app, lock, work, config, directory=None):
    validate_lock(app, lock)
    archive = work / lock['source']['filename']
    vendor = lock['source']['format'] == 'vendor-exe'
    if vendor and not archive.exists():
        from build_app import download
        from urllib.request import Request
        request = Request(lock['source']['url'], headers={'Referer': app['client'][0]['homepage']})
        download({'url': request}, archive)
    if archive.is_symlink() or not archive.is_file():
        raise ValueError('Provide the exact source file in this recipe workspace')
    package = work / 'output' / lock['package']['filename']
    receipt = work / 'windows-build.json'
    if package.exists():
        cached = json.loads(receipt.read_text()) if receipt.is_file() else {}
        def input_identity(value):
            if isinstance(value, dict):
                return {k:input_identity(v) for k,v in value.items() if 'sha256' not in k.lower() and 'signature' not in k.lower()}
            if isinstance(value, list): return [input_identity(v) for v in value]
            return value
        if input_identity(cached.get('app')) != input_identity(app) or input_identity(cached.get('lock')) != input_identity(lock):
            raise ValueError('已有版本的安装内容声明已改变，请更新包修订后重新制作')
        return package
    stage = work / 'package'
    if stage.exists(): shutil.rmtree(stage)
    game = stage / 'opt/spatial-apps' / app['id']
    game.mkdir(parents=True)
    spec = lock['build']
    if vendor:
        executable = stage_installer(directory, app['id'], lock, archive, stage, work)
    else:
        executable = stage_zip(archive, spec, game)
    with executable.open('rb') as stream:
        header = stream.read(64); stream.seek(struct.unpack_from('<I', header, 60)[0]); pe = stream.read(6)
    machine = {'x86_64': b'\x64\x86', 'x86': b'\x4c\x01'}[spec['windowsArchitecture']]
    if pe != b'PE\0\0' + machine: raise ValueError('Windows PE architecture differs from recipe')
    executable.chmod(0o755)
    if 'assetArchive' in spec:
        asset = game / spec['assetArchive']
        output = asset.with_name(asset.name + '.none')
        receipt = work / 'asset-conversion.json'
        receipt.unlink(missing_ok=True)
        subprocess.run([sys.executable, str(Path(__file__).with_name('uncompress_unityfs.py')),
                        '--input', str(asset), '--output', str(output), '--receipt', str(receipt),
    ], check=True)
        output.replace(asset)
    icon = stage / 'usr/share/icons/hicolor/256x256/apps' / (app['id'] + '.png')
    icon.parent.mkdir(parents=True)
    from pe_icon import extract_icon
    extract_icon(executable, work / 'original.ico', icon)
    client = app['client'][0]
    desktop = stage / 'usr/share/applications' / client['desktopId']; desktop.parent.mkdir(parents=True)
    command = ['/usr/local/bin/spatial-wine', '/opt/spatial-apps/' + app['id'] + '/' + spec['executable'], *spec['arguments']]
    if any(' ' in value for value in command): raise ValueError('Use canonical package paths for desktop argv')
    categories = ';'.join(client['categories'])
    desktop.write_text('[Desktop Entry]\nType=Application\nName=' + client['name'] + '\nExec=' + ' '.join(command) + '\nTryExec=' + command[1] + '\nIcon=' + app['id'] + '\nTerminal=false\nCategories=' + categories + ';\n')
    stage_desktop_metadata(stage, lock)
    # Retire only the exact shortcut created by the earlier preparation tool; custom entries remain untouched.
    legacy = spec.get('legacyDesktopSha256')
    if legacy:
        helper = stage / 'usr/lib' / app['id'] / 'retire-shortcut.py'; helper.parent.mkdir(parents=True)
        helper.write_text("import os,pwd\nfrom pathlib import Path\np=Path(pwd.getpwuid(1000).pw_dir)/'.local/share/applications/" + client['desktopId'] + "'\nif p.is_file() and not p.is_symlink() and '.local/share/spatialstudio-wine-validation/' in p.read_text():\n d=p.parent.parent/'spatialstudio/retired-shortcuts'\n if not any(x.is_symlink() for x in [d,*d.parents]):\n  d.mkdir(parents=True,exist_ok=True)\n  target=d/(p.name+'.pre-package')\n  if not target.exists(): p.rename(target)\n")
        (stage / '.INSTALL').write_text('post_install() { /usr/bin/python3 -I /usr/lib/' + app['id'] + '/retire-shortcut.py; }\npost_upgrade() { post_install; }\n')
    notices = stage / 'usr/share/licenses' / app['id']; notices.mkdir(parents=True)
    notice = 'User-provided ' + client['name'] + ' archive.\nOriginal Windows executable and game resources preserved.\n'
    if 'assetArchive' in spec:
        notice = 'User-provided Plants vs. Zombies Fusion 4.1 archive.\nOriginal Windows executable and non-target assets preserved. Only UnityFS storage compression is changed without changing logical bytes.\n'
    if vendor:
        source = lock['source']
        notice = (f"{client['name']} {lock['version']}\n{source['url']}\n{source['terms']}\n"
                  "The original Windows installer and its contents belong to their respective rights holders.\n")
    else:
        notice += 'Game assets remain the property of their respective rights holders.\n'
    (notices / 'SOURCE.txt').write_text(notice)
    metadata = dict(pkgname=[app['packageName']], pkgver=[lock['packageVersion']], pkgdesc=[client['name']],
        url=[client['homepage']], builddate=[str(spec['buildDate'])], packager=['SpatialStudio application recipes'],
        size=[str(sum(p.stat().st_size for p in stage.rglob('*') if p.is_file()) + spec.get('expandedSize', 0))], arch=['aarch64'],
        license=lock['package']['license'], depend=spec.get('depends', ['python']))
    content = ''.join(f'{key} = {value}\n' for key, values in metadata.items() for value in values).encode()
    output = work / 'output'; output.mkdir(exist_ok=True)
    package = output / lock['package']['filename']
    if package.exists(): raise ValueError('Published package versions cannot be overwritten')
    part = package.with_suffix(package.suffix + '.partial')
    def write_payload(target):
        row = tarfile.TarInfo('.PKGINFO'); row.size=len(content); row.mode=0o644; row.mtime=spec['buildDate']; target.addfile(row, io.BytesIO(content))
        for path in sorted(stage.rglob('*')):
            row = target.gettarinfo(str(path), str(path.relative_to(stage))); row.uid=row.gid=0; row.uname=row.gname='root'; row.mtime=spec['buildDate']
            if row.isfile():
                with path.open('rb') as stream: target.addfile(row, stream)
            else: target.addfile(row)
    if spec.get('parallelCompression'):
        with part.open('wb') as sink:
            compressor = subprocess.Popen(['xz', '-T8', '-1', '-c'], stdin=subprocess.PIPE, stdout=sink)
            try:
                with tarfile.open(fileobj=compressor.stdin, mode='w|') as target:
                    write_payload(target)
            finally:
                compressor.stdin.close()
                status = compressor.wait()
            if status:
                raise subprocess.CalledProcessError(status, compressor.args)
    else:
        with tarfile.open(part, 'w:xz', preset=1) as target:
            write_payload(target)
    part.replace(package)
    payload_receipt(package, app, lock, work)
    return package
