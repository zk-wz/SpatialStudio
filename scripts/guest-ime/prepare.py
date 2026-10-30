#!/usr/bin/env python3
"""Build a pinned, signature-checked private Fcitx component; never change pacman's database."""
import base64,hashlib,io,json,pathlib,subprocess,tarfile,urllib.request,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[2]
manifest=ROOT/'scripts/guest-ime/packages.json'
rows=json.loads(manifest.read_text())['packages']
cache=ROOT/'downloads/guest-ime';cache.mkdir(parents=True,exist_ok=True)
out=ROOT/'SpatialStudio/app/guest-ime-asset/chinese-ime';out.mkdir(parents=True,exist_ok=True)
identity=hashlib.sha256(manifest.read_bytes()).hexdigest()
selected={}
for row in rows:
 package=cache/row['filename']
 if not package.exists():
  with urllib.request.urlopen(row['url'],timeout=90) as source:package.write_bytes(source.read())
 if hashlib.file_digest(package.open('rb'),'sha256').hexdigest()!=row['sha256']:raise ValueError('input method package hash mismatch')
 sig=package.with_name(package.name+'.sig');sig.write_bytes(base64.b64decode(row['signature']))
 subprocess.run([str(ROOT/'scripts/run-arch-linux.sh'),'AppCenterServer/apps/tools/verify-upstream.sh',str(package.relative_to(ROOT)),str(sig.relative_to(ROOT))],check=True,stdout=subprocess.DEVNULL)
 with tarfile.open(package) as archive:
  for member in archive:
   name=member.name.removeprefix('./')
   keep=(name=='usr/bin/fcitx5' or ('/site-packages/gi/' in name) or name.startswith(('usr/lib/libFcitx5Core.so','usr/lib/libFcitx5Config.so','usr/lib/libFcitx5Utils.so','usr/lib/libIMECore.so','usr/lib/libIMEPinyin.so','usr/lib/libime/zh_CN.lm','usr/share/licenses/')) or name in ['usr/lib/fcitx5/lib'+a+'.so' for a in ['dbus','dbusfrontend','pinyin','punctuation']] or name in ['usr/share/fcitx5/addon/'+a+'.conf' for a in ['keyboard','dbus','dbusfrontend','pinyin','punctuation']] or name=='usr/share/fcitx5/inputmethod/pinyin.conf' or name in ['usr/share/libime/sc.dict','usr/share/libime/extb.dict','usr/share/fcitx5/pinyin/chaizi.dict','usr/share/fcitx5/pinyin/symbols'] or name.startswith('usr/share/fcitx5/punctuation/'))
   if keep and (member.isfile() or member.issym() or member.islnk()):
    stream=archive.extractfile(member)
    if stream:selected[name]=(stream.read(),bool(member.mode&0o111))
selected['helper.py']=((ROOT/'scripts/guest-ime/helper.py').read_bytes(),False)
selected['packages.json']=(manifest.read_bytes(),False)
record={'schemaVersion':1,'files':{name:{'sha256':hashlib.sha256(body).hexdigest(),'bytes':len(body),'executable':executable} for name,(body,executable) in sorted(selected.items())}}
encoded=json.dumps(record,sort_keys=True,separators=(',',':')).encode()
record['identity']=hashlib.sha256(encoded).hexdigest()
with zipfile.ZipFile(out/'component.zip','w',zipfile.ZIP_DEFLATED,compresslevel=1) as archive:
 for name,(body,_) in sorted(selected.items()):
  info=zipfile.ZipInfo(name,(2026,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;archive.writestr(info,body)
record['archiveSha256']=hashlib.file_digest((out/'component.zip').open('rb'),'sha256').hexdigest()
(out/'manifest.json').write_text(json.dumps(record,sort_keys=True,separators=(',',':'))+'\n')
print('Prepared private Fcitx/pinyin component:',len(selected),'files')
