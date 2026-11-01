"""本地服务配置、信任与TLS准备；不要求应用目录或安装包。"""
import os
import json
import logging
import re
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config, config_path, DEFAULT_CONFIG, EXAMPLE_CONFIG


def local_config(create=False):
    path = config_path()
    if create and path == DEFAULT_CONFIG and not path.exists():
        shutil.copyfile(EXAMPLE_CONFIG, path)
        print('WARNING: 已创建 spatialstudio.local.toml；默认服务仅监听本机回环地址。', flush=True)
    return load_config()


def prepare(config, roles):
    secrets = ROOT / '.secrets'
    secrets.mkdir(mode=0o700, exist_ok=True)
    secrets.chmod(0o700)
    if 'catalog' in roles:
        (config.path_value('appcenter.data_dir') / 'releases').mkdir(parents=True, exist_ok=True)
        if 'appcenter_build' in config.data:
            public = config.path_value('appcenter.catalog_public_key')
            if not public.exists():
                signing_key(config.path_value('appcenter_build.catalog_signing_key'), public)
    if 'files' in roles:
        subprocess.run([sys.executable, str(ROOT / 'AppCenterServer/scripts/init-local-files.py')], check=True)


def warn_missing(config, manifest='AppCenterServer/bootstrap/gitcode-app.json'):
    """Availability diagnostics only; neither the expected list nor packages gate startup."""
    if 'appcenter_files' not in config.data: return
    if 'appcenter' not in config.data:
        logging.warning('未配置应用目录；文件服务独立启动，不检查应用包清单')
        return
    try:
        source = (ROOT / manifest).resolve()
        if not source.is_relative_to(ROOT): raise ValueError('清单须位于项目内')
        public = json.loads(source.read_text())
        release = config.get('appcenter.release_id')
        metadata = config.path_value('appcenter.data_dir') / 'releases' / release / 'catalog.json'
        rows = json.loads(metadata.read_text())['files'] if metadata.is_file() else public['bundles']
        available = {(r['packageName'], r['version']) for r in public['bundles']}
        directory = config.path_value('appcenter_files.data_dir') / release
        for row in rows:
            name, package = row['filename'], row['packageName']
            if (not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', name) or '..' in name
                    or not re.fullmatch(r'[a-z0-9][a-z0-9@._+-]{0,127}', package)):
                raise ValueError('缺包清单身份不合法')
            path = directory / name
            if path.is_file() and not path.is_symlink() and path.stat().st_size == row['size']: continue
            if (package, row['version']) in available:
                logging.warning('缺少安装包：%s；补充下载：python3 AppCenterServer/scripts/bootstrap-local.py --manifest %s --package %s',
                                package, manifest, package)
            else:
                logging.warning('缺少安装包：%s；当前GitCode清单未提供此版本，请指定匹配的 --manifest', package)
    except (OSError, ValueError, KeyError, TypeError):
        logging.warning('无法读取缺包检查清单；服务继续启动')


def signing_key(key, public):
    if key.is_symlink() or public.is_symlink():
        raise ValueError('签名密钥路径不得为符号链接')
    if subprocess.run(['git', 'check-ignore', '-q', str(key.relative_to(ROOT))], cwd=ROOT).returncode:
        raise ValueError('目录签名私钥必须位于项目内Git忽略目录')
    if not key.exists():
        # New developers generate local trust; never overwrite checked-in publisher trust.
        tracked = subprocess.run(['git', 'ls-files', '--error-unmatch', str(public.relative_to(ROOT))],
                                 cwd=ROOT, capture_output=True).returncode == 0
        if tracked or public.exists():
            raise ValueError('缺少本机签名私钥；catalog_public_key须配置为忽略目录中的新本机公钥路径')
        if subprocess.run(['git', 'check-ignore', '-q', str(public.relative_to(ROOT))], cwd=ROOT).returncode:
            raise ValueError('新生成的本机目录公钥必须位于Git忽略路径')
        key.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        old = os.umask(0o077)
        try:
            subprocess.run(['openssl', 'genpkey', '-algorithm', 'RSA', '-pkeyopt', 'rsa_keygen_bits:3072', '-out', str(key)],
                           check=True, capture_output=True)
        finally:
            os.umask(old)
    if key.stat().st_mode & 0o077:
        raise ValueError('本机签名私钥权限须为0600')
    derived = subprocess.check_output(['openssl', 'pkey', '-in', str(key), '-pubout', '-outform', 'DER'])
    details = subprocess.check_output(['openssl', 'pkey', '-pubin', '-inform', 'DER', '-text', '-noout'], input=derived)
    if b'Public-Key: (3072 bit)' not in details:
        raise ValueError('目录签名密钥必须为RSA-3072，匹配客户端384字节签名契约')
    if public.exists():
        if public.read_bytes() != derived: raise ValueError('本机私钥与配置公钥不匹配')
    else:
        public.parent.mkdir(parents=True, exist_ok=True)
        public.write_bytes(derived)
