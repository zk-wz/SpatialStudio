#!/usr/bin/env python3
"""仅生成 Debug 公钥与本地测试配置，私钥和开发者凭据不得进入 APK。"""
import json
from pathlib import Path
import sys
from urllib.parse import urlsplit
from xml.sax.saxutils import escape
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.project_config import load_config
from local_setup import prepare
from lib.environment_identity import environment_identity
def write_changed(path, data):
    if not path.is_file() or path.read_bytes() != data:
        part = path.with_name(path.name + '.tmp')
        part.write_bytes(data)
        part.replace(path)


cfg=load_config(); output=ROOT/'SpatialStudio/app/build/generated/appcenter-assets/appcenter'
if 'appcenter' in cfg.data:
    prepare(cfg, ['catalog'])
    if 'appcenter_files' in cfg.data and not cfg.path_value('appcenter_files.tls_certificate').exists():
        prepare(cfg, ['files'])
output.mkdir(parents=True,exist_ok=True)
if 'appcenter' not in cfg.data:
    for path in output.iterdir():
        if path.is_file(): path.unlink()
else:
    row=cfg.data['appcenter']
    write_changed(output/'config.json', json.dumps(dict(baseUrl=row['device_base_url'],releaseId=row['release_id'],fingerprint=row['repository_fingerprint'],**environment_identity(ROOT))).encode())
    write_changed(output/'catalog-public.der',cfg.path_value('appcenter.catalog_public_key').read_bytes())
    write_changed(output/'repository.asc',cfg.path_value('appcenter.repository_public_key').read_bytes())

# TLS 公钥只进入 Debug 指定下载域；没有 files 配置时维持系统 HTTPS 信任。
res=ROOT/'SpatialStudio/app/build/generated/appcenter-res'
xml=res/'xml';xml.mkdir(parents=True,exist_ok=True)
raw=res/'raw';raw.mkdir(exist_ok=True)
cert=raw/'appcenter_download_ca.pem'
anchors=''
download_host=''
if 'appcenter_files' in cfg.data:
    write_changed(cert,cfg.path_value('appcenter_files.tls_certificate').read_bytes())
    anchors='<trust-anchors><certificates src="@raw/appcenter_download_ca" /></trust-anchors>'
    download_host=urlsplit(cfg.get('appcenter_files.device_base_url')).hostname
elif cert.exists(): cert.unlink()
write_changed(xml/'appcenter_network_security.xml', ('<?xml version="1.0" encoding="utf-8"?>\n'
    '<network-security-config><base-config cleartextTrafficPermitted="false" />'
    '<domain-config cleartextTrafficPermitted="true"><domain>127.0.0.1</domain>'+
    (anchors if download_host == '127.0.0.1' else '')+'</domain-config>' +
    ('<domain-config cleartextTrafficPermitted="false"><domain>'+escape(download_host)+'</domain>'+anchors+
     '</domain-config>' if download_host and download_host != '127.0.0.1' else '') +
    '</network-security-config>\n').encode())
