#!/usr/bin/env python3
"""向新目录发布添加一款已上传应用；复用其余GitCode直链，不重做或重传旧合集。"""
import argparse
import copy
import json
from pathlib import Path
import re
import shutil
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT/'scripts'), str(ROOT/'AppCenterServer/apps/tools')]
from lib.project_config import load_config
from recipes import client_documents, inside, write
from lib.environment_identity import environment_identity, require_environment


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--selection', required=True)
    parser.add_argument('--bundle', required=True)
    parser.add_argument('--artifact', required=True)
    parser.add_argument('--app-id', required=True)
    parser.add_argument('--release-id', required=True)
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}',args.release_id): raise ValueError('发布ID无效')
    cfg=load_config()
    source=cfg.path_value('appcenter.data_dir')/'releases'/cfg.get('appcenter.release_id')
    previous=json.loads((source/'catalog.json').read_text())
    bundle=json.loads(inside(args.bundle).read_text())
    artifact=json.loads(inside(args.artifact).read_text())
    require_environment(bundle,environment_identity(ROOT))
    if bundle['filename'] != artifact['fileName'] or bundle['size'] != artifact['size']:
        raise ValueError('应用合集名称或长度不一致')
    registry,_=client_documents(inside(args.selection))
    profile=next(p for p in registry['apps'] if p['appId']==args.app_id)
    if (bundle['packageName'],bundle['version']) != (profile['packageName'],profile['version']):
        raise ValueError('应用包身份或版本不一致')
    catalog=copy.deepcopy(previous)
    catalog['files']=[r for r in catalog['files'] if r['packageName'] != profile['packageName']]
    # New metadata needs only the download layout; legacy hash fields are unnecessary.
    parts=[{k:v for k,v in part.items() if k!='sha256'} for part in artifact['parts']]
    catalog['files'].append(dict(packageName=profile['packageName'], version=profile['version'],
        filename=bundle['filename'],size=bundle['size'],parts=parts))
    catalog['apps']=[r for r in catalog['apps'] if r['appId'] != args.app_id]
    catalog['apps'].append({k:profile[k] for k in ('appId','desktopId','packageName','version','launchProfileId')})
    catalog['apps'][-1]['validationStatus']='candidate'
    # Preserve all previous application routes, including v5 single-file entries.
    for row in catalog['files']:
        if 'parts' not in row:
            row['parts']=[dict(index=1,offset=0,fileName=row['filename'],size=row['size'],urls=[row.pop('url')])]
    now=int(time.time())
    catalog.update(schemaVersion=6,releaseId=args.release_id,sequence=now,generatedAt=now,expiresAt=now+30*86400,**environment_identity(ROOT))
    for key in ('repositorySha256','repositorySignatureSha256'):catalog.pop(key,None)
    destination=source.parent/args.release_id
    staging=source.parent/('.'+args.release_id+'.staging')
    if destination.exists() or staging.exists(): raise ValueError('发布已存在；使用新的发布ID')
    try:
        write(staging/'catalog.json',catalog)
        for app in catalog['apps']:
            row=next(r for r in catalog['files'] if r['packageName']==app['packageName'])
            write(staging/'applications'/app['appId']/app['version']/'install.json',
                  dict(schemaVersion=6,releaseId=args.release_id,appId=app['appId'],**row))
        staging.rename(destination)
    finally:
        if staging.exists():shutil.rmtree(staging)
    print(json.dumps(dict(releaseId=args.release_id, applications=len(catalog['apps']),
                          previousApplicationsReuploaded=0, signed=False),ensure_ascii=False))


if __name__=='__main__':main()
