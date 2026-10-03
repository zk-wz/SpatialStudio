#!/usr/bin/env python3
"""为本地 Python HTTPS 文件宿主创建开发证书；不连接远端服务器。"""
from pathlib import Path
import os
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config

cfg = load_config()
key = cfg.path_value('appcenter_files.tls_private_key')
cert = cfg.path_value('appcenter_files.tls_certificate')
key.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
cert.parent.mkdir(parents=True, exist_ok=True)
if key.exists() != cert.exists(): raise SystemExit('证书/私钥不完整；请先核查，不自动覆盖')
if not key.exists():
    old = os.umask(0o077)
    try:
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:3072', '-sha256', '-nodes', '-days', '30',
                        '-keyout', str(key), '-out', str(cert), '-subj', '/CN=SpatialStudio Local Package Files',
                        '-addext', 'subjectAltName=IP:127.0.0.1,DNS:localhost', '-addext', 'basicConstraints=critical,CA:TRUE',
                        '-addext', 'keyUsage=critical,digitalSignature,keyEncipherment,keyCertSign'],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    finally: os.umask(old)
    cert.chmod(0o644)
cfg.path_value('appcenter_files.data_dir').mkdir(parents=True, exist_ok=True)
print('本地 HTTPS 开发证书已就绪；公钥仅配置于 Debug 回环域，私钥不进入 APK/Git。')
