"""厂商ARM64 Deb转标准pacman包；保留payload，不执行厂商维护脚本。"""
import io
from pathlib import Path
import re
import subprocess
import tarfile

from recipes import digest, verify_package


def validate_lock(lock):
    source = lock['source']
    if (source.get('format') != 'deb' or not source['url'].startswith('https://')
            or not re.fullmatch(r'[a-f0-9]{64}', source['sha256'])
            or Path(source['filename']).name != source['filename']
            or source['architecture'] != 'arm64'):
        raise ValueError('厂商二进制来源必须锁定HTTPS、hash和ARM64 Deb身份')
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
                or '..' in package['filename']
                or any(not re.fullmatch(r'[a-f0-9]{64}', package[f]) for f in ('sha256', 'signatureSha256'))):
            raise ValueError('厂商包依赖必须锁定标准包与签名hash')
    if len({p['name'] for p in lock['dependencies']}) != len(lock['dependencies']):
        raise ValueError('厂商包依赖重复')


def dependency_files(work, lock, config):
    from build_app import download, package_identity
    folder = work / 'dependencies'
    folder.mkdir(exist_ok=True)
    for row in lock['dependencies']:
        path = folder / row['filename']
        download(dict(url=row['source'], sha256=row['sha256']), path)
        signature = Path(str(path) + '.sig')
        download(dict(url=row['source'] + '.sig', sha256=row['signatureSha256']), signature)
        verify_package(path, signature, config)
        package_identity(path, row['name'], row['version'])
    return folder


def build(app, lock, work, config):
    from build_app import download
    source = lock['source']
    archive = work / source['filename']
    download(source, archive)
    identity = subprocess.check_output(['dpkg-deb', '--field', str(archive),
                                        'Package', 'Version', 'Architecture'], text=True)
    fields = dict(line.split(': ', 1) for line in identity.strip().splitlines())
    if fields != dict(Package=source['packageName'], Version=source['version'], Architecture='arm64'):
        raise ValueError('厂商Deb实际身份与锁不符')
    stage = work / 'stage'
    if stage.exists():
        raise ValueError('厂商包暂存已存在，核查后清理，不覆盖产物')
    stage.mkdir()
    proc = subprocess.Popen(['dpkg-deb', '--fsys-tarfile', str(archive)], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=proc.stdout, mode='r|') as tar:
            tar.extractall(stage, filter='data')
    finally:
        proc.stdout.close()
        if proc.wait() != 0:
            raise ValueError('厂商payload解包失败')
    binary = stage / lock['build']['primaryBinary']
    if not binary.resolve().is_relative_to(stage.resolve()):
        raise ValueError('厂商主程序路径越界')
    with binary.open('rb') as stream:
        header = stream.read(20)
    if (header[:4] != b'\x7fELF' or int.from_bytes(header[18:20], 'little') != 183
            or digest(binary) != lock['build']['primaryBinarySha256']):
        raise ValueError('厂商主程序必须为锁定的AArch64 ELF')
    timestamp = lock['build']['buildDate']
    size = sum(p.stat().st_size for p in stage.rglob('*') if p.is_file() and not p.is_symlink())
    metadata = dict(pkgname=[app['packageName']], pkgver=[lock['packageVersion']],
                    pkgdesc=[app['client'][0]['name']], url=[app['client'][0]['homepage']],
                    builddate=[str(timestamp)], packager=['SpatialDesktop application recipes'],
                    size=[str(size)], arch=['aarch64'], license=lock['package']['license'],
                    depend=lock['build']['depends'])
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
