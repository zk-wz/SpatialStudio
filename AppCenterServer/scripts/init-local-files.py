#!/usr/bin/env python3
"""为本地 Python HTTPS 文件宿主创建开发证书；不连接远端服务器。"""
from pathlib import Path
import argparse
import base64
import ipaddress
import json
import os
import subprocess
import sys
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import EXAMPLE_CONFIG, config_path, load_config

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--renew', action='store_true', help='根据配置的下载主机重新生成开发证书；须重建Debug APK')
parser.add_argument('--wine-source', action='store_true', help='输出本地 Wine Debug 构建使用的 HTTPS 地址和公钥证书')
args=parser.parse_args()
cfg = load_config(EXAMPLE_CONFIG if args.wine_source and not config_path().exists() else None)
key = cfg.path_value('appcenter_files.tls_private_key')
cert = cfg.path_value('appcenter_files.tls_certificate')
key.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
cert.parent.mkdir(parents=True, exist_ok=True)
if key.exists() != cert.exists(): raise SystemExit('证书/私钥不完整；请先核查，不自动覆盖')
host=urlsplit(cfg.get('appcenter_files.device_base_url')).hostname
try:
    ipaddress.ip_address(host)
    san='IP:'+host
    check_option='-checkip'
except ValueError:
    san='DNS:'+host
    check_option='-checkhost'
if cert.exists() and not args.renew:
    result=subprocess.run(['openssl','x509','-in',str(cert),'-noout',check_option,host],capture_output=True)
    expiry=subprocess.run(['openssl','x509','-in',str(cert),'-noout','-checkend','0'],capture_output=True)
    if result.returncode != 0 or expiry.returncode != 0:
        raise SystemExit('配置主机与证书SAN不一致；停止文件服务并使用--renew，然后重建Debug APK')
if not key.exists() or args.renew:
    old = os.umask(0o077)
    try:
        key_part=key.with_name(key.name+'.part')
        cert_part=cert.with_name(cert.name+'.part')
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:3072', '-sha256', '-nodes', '-days', '30',
                        '-keyout', str(key_part), '-out', str(cert_part), '-subj', '/CN=SpatialStudio Local Package Files',
                        '-addext', 'subjectAltName='+san, '-addext', 'basicConstraints=critical,CA:TRUE',
                        '-addext', 'keyUsage=critical,digitalSignature,keyEncipherment,keyCertSign'],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        key_part.replace(key)
        cert_part.replace(cert)
    finally:
        for part in (key_part, cert_part):
            if part.exists(): part.unlink()
        os.umask(old)
    cert.chmod(0o644)
cfg.path_value('appcenter_files.data_dir').mkdir(parents=True, exist_ok=True)
if args.wine_source:
    # SBK mirrors source files only. Pass the public certificate, never the key or local TOML.
    pem = subprocess.check_output(['openssl', 'x509', '-in', str(cert), '-outform', 'PEM'])
    source = dict(origin=cfg.get('appcenter_files.device_base_url').rstrip('/'), certificate=pem.decode('ascii'))
    print(base64.b64encode(json.dumps(source).encode()).decode('ascii'))
else:
    print('本地 HTTPS 开发证书已就绪；公钥仅配置于 Debug 指定下载域，私钥不进入 APK/Git。')
