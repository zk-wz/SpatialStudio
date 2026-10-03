#!/usr/bin/env python3
"""仅生成 Debug 公钥与本地测试配置，私钥和开发者凭据不得进入 APK。"""
import json
from pathlib import Path
import shutil
import sys
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.project_config import load_config
cfg=load_config(); output=ROOT/'SpatialStudio/app/build/generated/appcenter-assets/appcenter';output.mkdir(parents=True,exist_ok=True)
if 'appcenter' not in cfg.data:
    for path in output.iterdir():
        if path.is_file(): path.unlink()
else:
    row=cfg.data['appcenter']
    base=json.loads((ROOT/'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    (output/'config.json').write_text(json.dumps(dict(baseUrl=row['device_base_url'],releaseId=row['release_id'],fingerprint=row['repository_fingerprint'],rootfsAssetSha256=base['rootfsAssetSha256'],overlayAssetSha256=base['assetSha256'])))
    shutil.copyfile(cfg.path_value('appcenter.catalog_public_key'),output/'catalog-public.der')
    shutil.copyfile(cfg.path_value('appcenter.repository_public_key'),output/'repository.asc')
