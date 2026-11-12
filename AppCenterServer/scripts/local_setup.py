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
