#!/usr/bin/env python3
"""从锁定官方源码及已应用补丁编译；CIPD和工具chain由固定DEPS解析。"""
import argparse,hashlib,json,os,shutil,subprocess,sys,zipfile,urllib.request
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('version');p.add_argument('--jobs',type=int,default=24);a=p.parse_args();app=Path(__file__).resolve().parent;work=app/'workspace'/a.version;lock=json.loads((app/'versions'/f'{a.version}.json').read_text());source=work/'source'
def sha(p):return hashlib.file_digest(p.open('rb'),'sha256').hexdigest()
for row in (r for r in lock['patches'] if not r['file'].startswith('patches/0003-')):subprocess.run([sys.executable,str(app/'check-source.py'),str(source),'--patch',str(app/row['file'])],check=True)
for name,value in lock['build']['inputs'].items():
 if sha(app/name)!=value:raise SystemExit('构建输入漂移：'+name)
# 官方发行源码已包含git依赖，补齐其DEPS指定的CIPD工具即可。
tools=work/'depot_tools';archive=work/'depot_tools.zip';depot=lock['build']['depotTools']
if not tools.exists():
 if not archive.exists():
  with urllib.request.urlopen(depot['url'],timeout=60)as r,archive.open('wb')as f:shutil.copyfileobj(r,f)
 if sha(archive)!=depot['sha256']:raise SystemExit('depot_tools hash不符')
 tools.mkdir()
 with zipfile.ZipFile(archive)as t:
  for item in t.infolist():
   if not (tools/item.filename).resolve().is_relative_to(tools.resolve()):raise SystemExit('depot_tools成员越界')
   t.extract(item,tools)
   if not item.is_dir():
    mode=(item.external_attr>>16)&0o777
    if mode:(tools/item.filename).chmod(mode)
env=os.environ.copy();env.update(DEPOT_TOOLS_UPDATE='0',DEPOT_TOOLS_METRICS='0',VPYTHON_BYPASS='manually managed python not supported by chrome operations',PATH=str(tools)+os.pathsep+env.get('PATH',''),CIPD_CACHE_DIR=str(work/'cipd-cache'),VPYTHON_VIRTUALENV_ROOT=str(work/'vpython-env'),XDG_CACHE_HOME=str(work/'cache'),TMPDIR=str(work/'tmp'))
(work/'tmp').mkdir(exist_ok=True);(work/'.gclient').write_text("solutions = [{'name': 'src', 'url': None, 'managed': False, 'deps_file': 'DEPS', 'custom_deps': {}, 'custom_vars': {'checkout_pgo_profiles': False}}]\ntarget_os = ['linux']\ntarget_cpu = ['arm64', 'x64']\n")
link=work/'src'
if not link.exists():link.symlink_to('source',target_is_directory=True)
subprocess.run([sys.executable,str(tools/'gclient.py'),'sync','--ignore-dep-type=git','--nohooks','--noprehooks','-j','6'],cwd=work,env=env,check=True)
subprocess.run([sys.executable,str(tools/'gclient.py'),'runhooks'],cwd=work,env=env,check=True)
out=source/'out/SpatialStudioArm64';out.mkdir(parents=True,exist_ok=True);shutil.copyfile(app/'args.gn',out/'args.gn')
subprocess.run([str(source/'buildtools/linux64/gn'),'gen',str(out)],cwd=source,env=env,check=True)
subprocess.run([str(source/'third_party/ninja/ninja'),'-C',str(out),'-j',str(a.jobs),'chrome'],cwd=source,env=env,check=True)
subprocess.run([sys.executable,str(app/'import-runtime.py'),a.version,'--build-output',str(out),'--stage-only'],check=True)
