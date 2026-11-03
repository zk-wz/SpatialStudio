"""Obtain the fixed baseline from final published artifacts for explicit app production."""
import json
from pathlib import Path
import shutil
import sys
import tarfile
ROOT=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import download,sha,open_tar

def final_archives():
    rootfs=json.loads((ROOT/'versions/rootfs-download.json').read_text())['artifact']
    selection=json.loads((ROOT/'versions/environment-patches.json').read_text())
    initial=json.loads((ROOT/'environment-patches'/selection['selectedPatches'][0]/'artifact.json').read_text())
    cache=ROOT/'downloads/appcenter/environment-baseline'
    cache.mkdir(parents=True,exist_ok=True)
    original=ROOT/'downloads/archlinuxarm'/rootfs['fileName']
    if not (original.is_file() and original.stat().st_size==rootfs['size'] and sha(original)==rootfs['sha256']):
        original=download(rootfs,cache/rootfs['fileName'])
    payload=ROOT/'environment-patches'/initial['id']/'workspace/final'/initial['fileName']
    if not (payload.is_file() and payload.stat().st_size==initial['size'] and sha(payload)==initial['sha256']):
        payload=download(initial,cache/initial['fileName'])
    overlay=cache/(initial['sha256']+'-guest-base.tar.zst')
    with open_tar(payload) as archive:
        inventory=json.load(archive.extractfile('members.json'))
        member=next(row for row in inventory['files'] if row['path']=='payload/guest-base.tar.zst')
        if not (overlay.is_file() and overlay.stat().st_size==member['size'] and sha(overlay)==member['sha256']):
            temporary=overlay.with_suffix('.partial')
            with archive.extractfile(member['path']) as source,temporary.open('wb') as sink: shutil.copyfileobj(source,sink,1024*1024)
            if sha(temporary)!=member['sha256']: raise ValueError('Final overlay checksum mismatch')
            temporary.replace(overlay)
    return original,overlay
