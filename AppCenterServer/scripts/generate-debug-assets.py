#!/usr/bin/env python3
"""仅生成 Debug 公钥与本地测试配置，私钥和开发者凭据不得进入 APK。"""
import json
import argparse
import tarfile
from pathlib import Path
import shutil
import sys
from urllib.parse import urlsplit
from xml.sax.saxutils import escape
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.project_config import load_config
from client_source import validate_client_source, validate_bundle_source
sys.path.insert(0, str(ROOT/'AppCenterServer/apps/tools'))
sys.path.insert(0, str(ROOT/'AppCenterServer/server'))
from recipes import client_documents, inside
from service import load_release
def write_changed(path, data):
    if not path.is_file() or path.read_bytes() != data:
        part = path.with_name(path.name + '.tmp')
        part.write_bytes(data)
        part.replace(path)


parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--selection', required=True)
args=parser.parse_args()
cfg=load_config(); output=ROOT/'SpatialStudio/app/build/generated/appcenter-assets/appcenter'
if 'appcenter' in cfg.data:
    folder=cfg.path_value('appcenter.data_dir')/'releases'/cfg.get('appcenter.release_id')
    if not (folder/'catalog.json').is_file():
        raise SystemExit('应用中心来源尚未发布：'+cfg.get('appcenter.release_id')+'；请先完成供给发布，或使用已发布的本机配置')
    catalog,_=load_release(folder,cfg.path_value('appcenter.catalog_public_key'))
    baseline=json.loads((ROOT/'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    registry=client_documents(inside(args.selection))[0]
    validate_client_source(catalog,registry,baseline)
    directory=cfg.path_value('appcenter_files.data_dir')/cfg.get('appcenter.release_id')
    for row in catalog['files']:
        path=directory/row['filename']
        if path.is_symlink() or not path.is_file() or path.stat().st_size != row['size']:
            raise SystemExit('本地合集缺失或大小不匹配；先完成bootstrap或制品发布：'+row['filename'])
        with tarfile.open(path,'r:gz') as archive:
            first=archive.next()
            if first is None or first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
                raise SystemExit('本地合集清单非法')
            validate_bundle_source(json.loads(archive.extractfile(first).read()),row,catalog,registry)
output.mkdir(parents=True,exist_ok=True)
if 'appcenter' not in cfg.data:
    for path in output.iterdir():
        if path.is_file(): path.unlink()
else:
    row=cfg.data['appcenter']
    base=json.loads((ROOT/'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    write_changed(output/'config.json', json.dumps(dict(baseUrl=row['device_base_url'],releaseId=row['release_id'],fingerprint=row['repository_fingerprint'],rootfsAssetSha256=base['rootfsAssetSha256'],overlayAssetSha256=base['assetSha256'])).encode())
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
