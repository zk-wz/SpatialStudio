#!/usr/bin/env python3
"""Explicit local patch production; ordinary APK assembly only reads published descriptors."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from urllib.parse import urlsplit

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import validate, sha
from environment_version import version_key, patch_version
from canonical_archive import pack
from budget import installation_budget
from contract import load_recipe

def read(path): return json.loads(path.read_text())
def write(path,body):
    path.parent.mkdir(parents=True,exist_ok=True)
    data=json.dumps(body,ensure_ascii=False,sort_keys=True,indent=2)+'\n'
    if not path.exists() or path.read_text()!=data:
        with tempfile.NamedTemporaryFile(mode='w',dir=path.parent,prefix='.'+path.name,delete=False,encoding='utf-8') as stream:
            stream.write(data); temporary=Path(stream.name)
        temporary.replace(path)

def validate_selection(selection):
    if selection['schemaVersion']!=1 or selection['baselineVersion']!='260815': raise ValueError('Invalid fixed baseline')
    known=selection['knownVersions']; selected=selection['selectedPatches']
    if not isinstance(known,list) or not isinstance(selected,list) or not selected: raise ValueError('Select at least the initial environment patch')
    for value in known+selected: version_key(value)
    if (known!=sorted(set(known),key=version_key) or selected!=sorted(set(selected),key=version_key)
        or selection['baselineVersion'] not in known or selection['targetVersion'] not in known
        or any(p not in known for p in selected)):
        raise ValueError('Invalid patch path/order')

def progress_plan(root,selection):
    patches=[]
    for identity in selection['selectedPatches']:
        _,_,plan=load_recipe(root/'environment-patches'/identity)
        steps=plan['steps']
        if plan['schemaVersion']!=1 or not 1<=len(steps)<=128: raise ValueError('Invalid progress plan')
        ids=[step['id'] for step in steps]
        if len(ids)!=len(set(ids)) or ids[-1]!='catalog' or any(not re.fullmatch('[a-z][a-z0-9-]{0,47}', key) for key in ids):
            raise ValueError('Invalid progress segment identity')
        for step in steps:
            if any(not isinstance(step[key],str) or not step[key].strip() or len(step[key])>96 for key in ('zh','en')):
                raise ValueError('Invalid progress title')
        patches.append(dict(id=identity,steps=steps))
    return dict(schemaVersion=1,patches=patches)


def compile_manifest(require_verified_coverage=False):
    selection=read(ROOT/'versions/environment-patches.json'); validate_selection(selection)
    rootfs=read(ROOT/'versions/rootfs-download.json')
    fixed=read(ROOT/'versions/manifest.json')['upstream']['rootfs']
    if (rootfs['rootfsVersion'] != '20260815' or rootfs['artifact']['size'] != fixed['sourceBytes']): raise ValueError('Rootfs baseline mismatch')
    if rootfs.get('schemaVersion')!=1 or rootfs['artifact'].get('schemaVersion')!=1: raise ValueError('Unsupported rootfs descriptor schema')
    validate(rootfs['artifact'])
    current=selection['baselineVersion']; patches=[]
    for identity in selection['selectedPatches']:
        directory=ROOT/'environment-patches'/identity
        meta,plan,progress=load_recipe(directory); artifact=read(directory/'artifact.json')
        if artifact.get('schemaVersion')!=1 or meta.get('schemaVersion')!=1: raise ValueError('Unsupported patch schema')
        validate(artifact, verify_patch=True)
        if (type(artifact.get('entryCount')) is not int or not 1<=artifact['entryCount']<=1_000_000
            or type(artifact.get('totalBytes')) is not int or not 0<artifact['totalBytes']<=64*1024**3
            or artifact.get('format') not in ('tar','tar.gz','tar.zst')): raise ValueError('Invalid extraction bounds')
        if meta['id']!=identity or meta['version']!=identity or artifact['id']!=identity or artifact['version']!=identity:
            raise ValueError('Patch identity mismatch')
        for version in meta['supportedSourceVersions']+meta['supersedesVersions']: version_key(version)
        if meta['supersedesVersions']:
            evidence=meta.get('equivalenceEvidence',[])
            if not isinstance(evidence,list) or not evidence: raise ValueError('Missing coverage evidence')
            proved=set()
            for name in evidence:
                path=(directory/name).resolve()
                if not path.is_relative_to((directory/'validation').resolve()): raise ValueError('Unsafe coverage evidence path')
                proof=read(path)
                pass
                if proof.get('result')=='passed': proved.update(proof['sourceVersions'])
                elif proof.get('result')!='pending': raise ValueError('Invalid coverage status')
            if require_verified_coverage and not set(meta['supportedSourceVersions']).issubset(proved):
                raise ValueError('Android Release requires verified combined-patch source coverage')
        for part in artifact['parts']:
            for url in part['urls']:
                parsed=urlsplit(url)
                if parsed.hostname!='gitcode.com' or parsed.query or '/releases/download/patches-'+identity+'/' not in parsed.path:
                    raise ValueError('Patch requires a permanent named GitCode release URL')
        if type(artifact.get('installationBytes')) is not int or not 0<artifact['installationBytes']<=64*1024**3: raise ValueError('Invalid installation space budget')
        if current not in meta['supportedSourceVersions']: raise ValueError('Unsupported patch path')
        if plan.get('schemaVersion')!=1: raise ValueError('Unsupported install plan schema')
        if plan.get('executor') not in ('offline-initialization','local-script-v1'): raise ValueError('Unsupported patch executor')
        if plan['version']!=identity or plan['id']!=identity: raise ValueError('Invalid install plan')
        patches.append(dict(metadata=meta,artifact=artifact,installPlan=plan,progress=progress))
        current=identity
    if current!=selection['targetVersion']: raise ValueError('Patch target unreachable')
    for source in selection['knownVersions']:
        if version_key(source)>=version_key(selection['targetVersion']): continue
        current=source
        for patch in patches:
            meta=patch['metadata']
            if version_key(meta['id'])>version_key(current):
                if current not in meta['supportedSourceVersions']: raise ValueError('Published start has no supported path')
                current=meta['id']
        if current!=selection['targetVersion']: raise ValueError('Unsupported known version')
    output=ROOT/'SpatialStudio/app/environment-patch-asset/environment-patches'
    write(output/'downloads.json',dict(schemaVersion=1,selection=selection,rootfs=rootfs,patches=patches))
    write(output/'progress-plan.json',progress_plan(ROOT,selection))
    # Only descriptor files may be exposed through this source directory.
    for p in output.iterdir():
        if p.name not in ('downloads.json','progress-plan.json'): p.unlink()

def produce(identity,payload,output):
    version=patch_version(identity)
    recipe=ROOT/'environment-patches'/identity
    meta,plan,_=load_recipe(recipe)
    if not payload.is_dir(): raise ValueError('Provide the locally prepared complete payload with --payload')
    if 'initialTargets' in plan and read(payload/'initial-apps/manifest.json')['targets']!=plan['initialTargets']:
        raise ValueError('Initial package targets differ from the operation/progress contract')
    files={}
    members=[]
    for path in sorted(payload.rglob('*')):
        if path.is_symlink(): raise ValueError('Patch payload must contain regular files only')
        if path.is_file():
            if path.suffix=='.sh': subprocess.run(['bash','-n',str(path)],check=True)
            if path.suffix=='.py':
                source=path.read_text(encoding='utf-8')
                compile(source,str(path),'exec')
                if 'PATCH_IMPLEMENTATION_REQUIRED' in source:
                    raise ValueError('Complete patch apply and verify implementations before production')
            name=path.relative_to(payload).as_posix()
            if '..' in Path(name).parts: raise ValueError('Unsafe member')
            files['payload/'+name]=path
            members.append(dict(path='payload/'+name,size=path.stat().st_size,sha256=sha(path)))
    names=['patch.json','install-plan.json','progress.json']
    if plan['executor']=='local-script-v1': names += ['apply.sh','verify.sh']
    for name in names:
        files[name]=recipe/name
        members.append(dict(path=name,size=files[name].stat().st_size,sha256=sha(files[name])))
    output.mkdir(parents=True,exist_ok=True)
    write(output/'members.json',dict(schemaVersion=1,files=members))
    files['members.json']=output/'members.json'
    target=output/(f'wine-environment-patch-{version}.tar' if identity.startswith('wine-') else f'environment-patch-{identity}.tar')
    pack(files,target)
    write(output/'artifact-local.json',dict(id=identity,version=version,size=target.stat().st_size,sha256=sha(target),
        entryCount=len(files),totalBytes=sum(p.stat().st_size for p in files.values()),format='tar',
        **(installation_budget(payload) if plan['executor']=='offline-initialization' else dict(installationBytes=meta['installationBytes']))))
    print('Final patch produced:',target.relative_to(ROOT))

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--build-only',action='store_true')
    parser.add_argument('--version')
    parser.add_argument('--payload',type=Path)
    parser.add_argument('--output',type=Path)
    parser.add_argument('--group',choices=['all','sysroot','index'],default='all')
    parser.add_argument('--require-verified-coverage',action='store_true')
    args=parser.parse_args()
    if args.group=='sysroot':
        root=ROOT/'tools/arch-arm-sysroot'
        if not (root/'usr/include').is_dir() or not (root/'usr/lib/libalpm.so').exists():
            raise ValueError('Prepare the project ARM build sysroot with scripts/prepare-arm-sysroot-linux.sh')
        return
    if args.build_only:
        identity=args.version or read(ROOT/'versions/environment-patches.json')['selectedPatches'][0]
        recipe=ROOT/'environment-patches'/identity
        produce(identity,args.payload or recipe/'workspace/output/payload',args.output or recipe/'workspace/final')
    else:
        compile_manifest(args.require_verified_coverage)
        from wine_manifest import compile_wine_manifest
        compile_wine_manifest(ROOT)

if __name__=='__main__': main()
