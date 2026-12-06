#!/usr/bin/env python3
"""Publish a locally produced final artifact and verify every byte anonymously."""
import argparse
import importlib.util
import json
from pathlib import Path
import sys
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import split,validate,PART_BYTES
from lib.project_config import load_config

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--file',required=True,type=Path)
    parser.add_argument('--tag',required=True)
    parser.add_argument('--descriptor',required=True,type=Path)
    parser.add_argument('--part-bytes',default=PART_BYTES,type=int)
    parser.add_argument('--single-file-limit',type=int)
    parser.add_argument('--patch-version')
    parser.add_argument('--scene-id')
    parser.add_argument('--scene-version')
    args=parser.parse_args()
    args.file=args.file.resolve()
    args.descriptor=args.descriptor.resolve()
    for p in (args.file,args.descriptor):
        if not p.resolve().is_relative_to(ROOT): raise ValueError('Paths must stay in the project')
    if not args.tag.startswith(('patches-','apps-','rootfs-','scenes-','models-')): raise ValueError('Invalid final artifact category')
    is_photo_model = args.tag.startswith('models-')
    if is_photo_model:
        import re
        match = re.fullmatch(r'models-photo-depth-da3-([a-f0-9]{40})', args.tag)
        if not match or args.file.name != f'photo-depth-da3-{match[1]}.zip' or args.patch_version:
            raise ValueError('Photo depth model tag and ZIP must use the pinned ONNX revision')
    if args.tag.startswith('scenes-'):
        import re
        import datetime
        if not re.fullmatch(r'scenes-[0-9]{4}-[0-9]{2}-[0-9]{2}(?:-[1-9][0-9]*)?',args.tag): raise ValueError('Invalid scene release tag')
        datetime.date.fromisoformat(args.tag[7:17])
        if not args.scene_id or not re.fullmatch(r'[A-Za-z][A-Za-z0-9-]{0,63}',args.scene_id): raise ValueError('Scene id required')
        if not args.scene_version or not re.fullmatch(r'[0-9]{6}(?:-[1-9][0-9]*)?',args.scene_version): raise ValueError('Scene version required')
        if args.file.suffix != '.bundle': raise ValueError('Scenes must publish complete .bundle files')
    elif args.scene_id or args.scene_version: raise ValueError('Scene fields require scenes category')
    spec=importlib.util.spec_from_file_location('gitcode_upload',ROOT/'AppCenterServer/scripts/upload-gitcode.py')
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    cfg=load_config()
    api=module.GitCode(cfg.get('gitcode.owner'),cfg.get('gitcode.repo'),module.token_from_file(cfg.path_value('gitcode.token_file')))
    output=args.file.parent/'volumes'
    body=split(args.file,output,args.part_bytes,args.single_file_limit)
    description='\n'.join([f'最终成品：{args.file.name}',f'字节数：{body["size"]}',f'SHA-256：{body["sha256"]}',
        '分卷：'+str(len(body['parts'])),f'引用：{args.descriptor.relative_to(ROOT)}', '保留状态：使用中'])
    if api.release(args.tag) is None: api.create(args.tag,'SpatialStudio｜'+args.tag,[args.file.name],description)
    for part in body['parts']:
        release=api.release(args.tag)
        existing=[row for row in release.get('assets',[]) if row.get('name')==part['fileName']]
        if not existing: api.upload(args.tag,output/part['fileName'])
        url=module.public_asset(api.release(args.tag),part['fileName'],api.owner,api.repo,args.tag)
        if args.patch_version or is_photo_model:
            if module.remote_digest(url,part['size']) != (part['size'],part['sha256']): raise ValueError('Published volume differs')
        else: module.anonymous_range(url, part['size'])
        part['urls']=[url]
        print('Published final volume:',part['index'],part['size'],flush=True)
    validate(body)
    import subprocess,urllib.parse
    kind='models' if is_photo_model else 'scenes' if args.scene_id else 'patches' if args.patch_version else 'rootfs' if args.tag.startswith('rootfs-') else 'apps'
    title=(('Wine能力补丁｜Wine '+args.patch_version.removeprefix('wine-') if args.patch_version.startswith('wine-') else '环境补丁｜环境 '+args.patch_version)+'｜'+args.tag) if args.patch_version else '最终成品｜'+args.tag
    revision=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip()
    lines=[f'类别：{kind}',f'批次：{args.tag}',f'源码基准commit：{revision}',f'使用者：{args.descriptor.relative_to(ROOT)}',
        f'完整成品：{body["fileName"]} | {body["size"]} bytes | SHA-256 {body["sha256"]}','保留状态：使用中',
        ('许可证与来源：Depth Anything 3 Small，Apache-2.0；ZIP内LICENSE及NOTICE记录上游模型和固定ONNX导出。' if is_photo_model else
         '许可证与来源：空间环境为PICO固件原始资源，版权归PICO及原权利人。' if args.scene_id else
         '许可证与来源：成品内保留各软件包和组件的许可证及来源信息。')]
    lines += [f'附件 {p["index"]}：{p["fileName"]} | {p["size"]} bytes | SHA-256 {p["sha256"]} | '+p['urls'][0] for p in body['parts']]
    api.api('PATCH','/'+urllib.parse.quote(args.tag,safe=''),body=dict(tag_name=args.tag,name=title,body='\n'.join(lines)))
    body.update(format='spatial-bundle' if args.scene_id else 'tar' if args.file.name.endswith('.tar') else 'tar.zst' if args.file.name.endswith('.tar.zst') else 'tar.gz')
    if is_photo_model: body.update(format='zip', id='photo-depth-da3', version=match[1])
    if args.scene_id: body.update(id=args.scene_id,version=args.scene_version)
    if args.patch_version:
        local=json.loads((args.file.parent/'artifact-local.json').read_text())
        body.update(id=args.patch_version,version=args.patch_version.removeprefix('wine-'),entryCount=local['entryCount'],totalBytes=local['totalBytes'],
            installationBytes=local['installationBytes'])
        if 'overlayExpandedBytes' in local: body['overlayExpandedBytes']=local['overlayExpandedBytes']
    args.descriptor.parent.mkdir(parents=True,exist_ok=True)
    temporary=args.descriptor.with_suffix('.json.partial')
    temporary.write_text(json.dumps(body,ensure_ascii=False,sort_keys=True,indent=2)+'\n')
    temporary.replace(args.descriptor)
    print('Final descriptor written:',args.descriptor.relative_to(ROOT))
if __name__=='__main__': main()
