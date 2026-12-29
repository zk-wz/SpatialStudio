#!/usr/bin/env python3
"""仅生成 Debug 公钥与本地测试配置，私钥和开发者凭据不得进入 APK。"""
import argparse
import base64
import json
import os
from pathlib import Path
import sys
from urllib.parse import urlsplit
from xml.sax.saxutils import escape
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.project_config import CONFIG_ENV, DEFAULT_CONFIG, load_config
from local_setup import prepare
def write_changed(path, data):
    if not path.is_file() or path.read_bytes() != data:
        part = path.with_name(path.name + '.tmp')
        part.write_bytes(data)
        part.replace(path)


# A clean checkout uses the public catalogue. An explicitly requested local
# configuration must still exist and pass the normal validation.
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--local-wine', help='由 init-local-files.py --wine-source 生成的公开连接信息')
args = parser.parse_args()
cfg = load_config() if DEFAULT_CONFIG.exists() or os.environ.get(CONFIG_ENV) else None
output = ROOT / 'SpatialStudio/app/build/generated/appcenter-assets/appcenter'
debug_packages = cfg.data.get('appcenter', {}).get('debug_packages', []) if cfg else []
if debug_packages:
    prepare(cfg, ['catalog'])
    if 'appcenter_files' in cfg.data and not cfg.path_value('appcenter_files.tls_certificate').exists():
        prepare(cfg, ['files'])
output.mkdir(parents=True,exist_ok=True)
if not debug_packages:
    for path in output.iterdir():
        if path.is_file(): path.unlink()
else:
    row=cfg.data['appcenter']
    write_changed(output/'config.json', json.dumps(dict(baseUrl=row['device_base_url'],releaseId=row['release_id'],debugPackages=debug_packages)).encode())
    for legacy in ('catalog-public.der','repository.asc'):
        (output/legacy).unlink(missing_ok=True)

ota_origin = output / 'ota-origin.txt'
if cfg and 'appcenter_ota' in cfg.data:
    write_changed(ota_origin, cfg.get('appcenter_ota.device_base_url').rstrip('/').encode())
else:
    ota_origin.unlink(missing_ok=True)

# An explicit Debug overlay overrides just the two Wine descriptors. A later
# ordinary Debug must not inherit it, even in the same persistent SBK workspace.
wine = json.loads(base64.b64decode(args.local_wine)) if args.local_wine else None
if wine:
    sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
    from wine_manifest import compile_wine_manifest
    compile_wine_manifest(ROOT, debug_assets=output.parent, origin=wine['origin'])
else:
    for name in ('downloads.json', 'progress-plan.json'):
        (output.parent / 'wine-patches' / name).unlink(missing_ok=True)

# TLS 公钥只进入 Debug 指定下载域；没有 files 配置时维持系统 HTTPS 信任。
res=ROOT/'SpatialStudio/app/build/generated/appcenter-res'
xml=res/'xml';xml.mkdir(parents=True,exist_ok=True)
raw=res/'raw';raw.mkdir(exist_ok=True)
cert=raw/'appcenter_download_ca.pem'
anchors=''
download_host=''
if wine or (debug_packages and 'appcenter_files' in cfg.data):
    if wine:
        write_changed(cert, wine['certificate'].encode('ascii'))
        download_host = urlsplit(wine['origin']).hostname
    else:
        write_changed(cert, cfg.path_value('appcenter_files.tls_certificate').read_bytes())
        download_host = urlsplit(cfg.get('appcenter_files.device_base_url')).hostname
    anchors='<trust-anchors><certificates src="@raw/appcenter_download_ca" /></trust-anchors>'
elif cert.exists(): cert.unlink()
write_changed(xml/'appcenter_network_security.xml', ('<?xml version="1.0" encoding="utf-8"?>\n'
    '<network-security-config><base-config cleartextTrafficPermitted="false" />'
    '<domain-config cleartextTrafficPermitted="true"><domain>127.0.0.1</domain>'+
    (anchors if download_host == '127.0.0.1' else '')+'</domain-config>' +
    ('<domain-config cleartextTrafficPermitted="false"><domain>'+escape(download_host)+'</domain>'+anchors+
     '</domain-config>' if download_host and download_host != '127.0.0.1' else '') +
    '</network-security-config>\n').encode())
