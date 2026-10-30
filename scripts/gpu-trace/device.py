#!/usr/bin/env python3
"""Stage a scoped Debug trace, launch once explicitly, and collect outside the guest."""
from pathlib import Path
import argparse,datetime,hashlib,json,os,re,shlex,signal,subprocess,sys,threading,time
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.device_common import Adb,PACKAGE,RUNTIME_SERVICE
from lib.window_debug import debug_request

def write_json(path,data):path.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
def upload(adb,local,remote):
 command=shlex.join(['run-as',PACKAGE,'sh','-c','cat > '+shlex.quote(remote)])
 r=subprocess.run([str(adb.executable),'-s',adb.serial,'shell','-T',command],input=local.read_bytes(),capture_output=True,timeout=60)
 if r.returncode:raise RuntimeError('Private staging failed: '+r.stderr.decode('utf-8','replace')[:200])

def start_service(adb,argv,diagnostic=False):
 # am's string-array representation: arguments here contain no commas.
 if any(',' in s for s in argv):raise ValueError('comma in structured argv')
 return adb.start_service(RUNTIME_SERVICE,PACKAGE+'.action.service.'+('LAUNCH_ARGV' if diagnostic else 'LAUNCH_ROOT_ARGV'),['--esa','argv',','.join(argv),*(['--ez','diagnostic','true'] if diagnostic else [])])

def stage(adb):
 build=ROOT/'tmp/gpu-trace'
 run='gpu-trace-'+datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%d%H%M%S')
 out=ROOT/'tmp/spatial-device-debug'/run
 out.mkdir(parents=True,exist_ok=False)
 guest='/home/spatialdesktop/.cache/'+run
 private='files/linux/home/.cache/'+run
 adb.shell(shlex.join(['run-as',PACKAGE,'mkdir','-m','700','-p',private]))
 layer={'file_format_version':'1.1.2','layer':{'name':'VK_LAYER_SPATIAL_gpu_trace','type':'GLOBAL','library_path':'./libspatial_gpu_trace.so','api_version':'1.4.0','implementation_version':'1','description':'Process scoped GPU metadata diagnostics'}}
 write_json(out/'layer.json',layer)
 wrapper='''#!/usr/bin/bash
set -euo pipefail
trace_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export LD_PRELOAD="$trace_dir/libspatial_gpu_trace.so${LD_PRELOAD:+:$LD_PRELOAD}"
export VK_LAYER_PATH="$trace_dir${VK_LAYER_PATH:+:$VK_LAYER_PATH}"
export VK_INSTANCE_LAYERS="VK_LAYER_SPATIAL_gpu_trace${VK_INSTANCE_LAYERS:+:$VK_INSTANCE_LAYERS}"
export SPATIAL_GPU_TRACE_FILE="$trace_dir/gpu.jsonl"
export SPATIAL_GPU_TRACE_VIEWPORT="$trace_dir/viewport.jsonl"
exec /usr/lib/blender/blender --gpu-backend opengl --python "$trace_dir/viewport.py"
'''
 (out/'launch.sh').write_text(wrapper)
 hashes={}
 for local,name in [(build/'libspatial_gpu_trace.so','libspatial_gpu_trace.so'),(build/'test-trace-aarch64','test-trace'),(build/'layer-probe-aarch64','layer-probe'),(out/'layer.json','layer.json'),(ROOT/'scripts/gpu-trace/viewport.py','viewport.py'),(out/'launch.sh','launch.sh')]:
  upload(adb,local,private+'/'+name)
  digest=hashlib.sha256(local.read_bytes()).hexdigest()
  actual=adb.shell(shlex.join(['run-as',PACKAGE,'sha256sum',private+'/'+name])).split()[0]
  if actual!=digest:raise RuntimeError('Staged file hash mismatch: '+name)
  hashes[name]=digest
 adb.shell(shlex.join(['run-as',PACKAGE,'chmod','700',private+'/test-trace',private+'/layer-probe']))
 meta={'run':run,'guest':guest,'private':private,'out':str(out.relative_to(ROOT)),'stagedUtc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'launchRequested':False,'hashes':hashes}
 write_json(out/'manifest.json',meta)
 start_service(adb,['/usr/bin/env','SPATIAL_GPU_TRACE_FILE='+guest+'/selftest.jsonl',guest+'/test-trace'])
 deadline=time.monotonic()+25
 while time.monotonic()<deadline:
  raw=adb.shell(shlex.join(['run-as',PACKAGE,'cat',private+'/selftest.jsonl']),check=False)
  try:rows=[json.loads(s) for s in raw.splitlines()]
  except ValueError:rows=[]
  ends=[r for r in rows if r.get('event')=='kgsl_submit_end' and r.get('context')==71]
  if ends:
   if not (ends[-1]['argReadable']==1 and ends[-1]['timestamp']==2235 and ends[-1]['errno']==5):raise RuntimeError('Guest selftest forwarding failed')
   (out/'selftest.jsonl').write_text(raw)
   meta['guestSelftest']=True
   write_json(out/'manifest.json',meta)
   print(out.relative_to(ROOT),flush=True)
   return
  time.sleep(1)
 raise RuntimeError('Guest selftest not confirmed; no graphical launch attempted')

def launch(adb,out,meta):
 if not meta.get('guestSelftest') or meta['launchRequested']:raise RuntimeError('A confirmed selftest and an unused launch budget are required')
 obs=debug_request(adb,'observe-windows')
 if obs.get('registeredLinuxWindows')!=0:raise RuntimeError('Existing guest windows: do not launch or replace them')
 guest=meta['guest']
 if not (out/'monitor-ready').exists() or (out/'monitor-finished.json').exists():raise RuntimeError('Start the external monitor before launching')
 os.kill(meta['monitorPid'],0)
 for name,digest in meta['hashes'].items():
  actual=adb.shell(shlex.join(['run-as',PACKAGE,'sha256sum',meta['private']+'/'+name])).split()[0]
  if actual!=digest:raise RuntimeError('Staged files changed; no launch attempted')
 argv=['/usr/bin/bash',guest+'/launch.sh']
 meta['launchRequested']=True
 write_json(out/'manifest.json',meta) # No automatic second launch if the request times out.
 print(start_service(adb,argv,diagnostic=True))

def monitor(adb,out,meta):
 stop=threading.Event()
 signal.signal(signal.SIGTERM,lambda *_:stop.set())
 signal.signal(signal.SIGINT,lambda *_:stop.set())
 children=[]
 host=adb.shell('pidof '+PACKAGE).strip()
 meta['monitorPid']=os.getpid();meta['hostPid']=host
 write_json(out/'manifest.json',meta)
 def stream():
  proc=subprocess.Popen([str(adb.executable),'-s',adb.serial,'logcat','-b','all','-v','epoch','-T','1'],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
  children.append(proc)
  pattern=re.compile(r'kgsl|adreno|GPU_NO_RETIRE|STAB_GPU|Preemption Fault|stabd|spatialstudio|RenderWatchdog|Fatal signal|am_proc_died|am_kill|lmkd',re.I)
  with (out/'system-live.log').open('ab') as f:
   for raw in proc.stdout:
    if stop.is_set():break
    if pattern.search(raw.decode('utf-8','replace')) and not re.search(rb'(?:text|clipboard|password|token|commitText|setComposingText)\s*[:=]',raw,re.I):f.write(raw);f.flush()
 threading.Thread(target=stream,daemon=True).start()
 # Rotating file inode+byte offsets survive producer death and rotation without rereading full files.
 offsets={}
 def pull_trace():
  for stem in ['gpu','viewport']:
   paths=[meta['private']+'/'+stem+'.jsonl'+suffix for suffix in ['.2','.1','']]
   cmd=shlex.join(['run-as',PACKAGE,'stat','-c','%i %s %n',*paths])
   r=adb.command(['shell',cmd],check=False,timeout=10,binary=True)
   for line in r.stdout.decode('utf-8','replace').splitlines():
    parts=line.split(' ',2)
    if len(parts)!=3 or not parts[0].isdigit() or parts[2] not in paths:continue
    inode,size,remote=parts
    size=int(size);offset=offsets.get(inode,0)
    if size<=offset:continue
    command=shlex.join(['run-as',PACKAGE,'tail','-c','+'+str(offset+1),remote])
    raw=adb.command(['exec-out',command],check=False,timeout=15,binary=True).stdout
    # Keep a file per inode; partial writes are completed on the next poll.
    with (out/(stem+'-'+inode+'.jsonl')).open('ab') as f:f.write(raw)
    offsets[inode]=offset+len(raw)
 def snapshot(name,cmd):
  try:(out/name).write_bytes(adb.command(['shell',cmd],check=False,timeout=25,binary=True).stdout)
  except Exception:pass
 snapshot('dropbox-before.txt','dumpsys dropbox --print GPU_NO_RETIRE')
 (out/'monitor-ready').write_text('ready\n')
 print('MONITOR_READY',flush=True)
 began=time.monotonic();lost=None;last_logs=0
 seen=set()
 try:
  with (out/'resources.jsonl').open('a',buffering=1) as resource:
   while not stop.is_set() and time.monotonic()-began<3600:
    pull_trace()
    script='date +%s.%N\npidof '+PACKAGE+'\npidof blender\nhead -n 5 /proc/meminfo'
    status=adb.shell(script,check=False,timeout=10)
    resource.write(json.dumps({'hostUtc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'deviceStatus':status})+'\n')
    lines=status.splitlines()
    if len(lines)>1 and host not in lines[1].split() and lost is None:
     lost=time.monotonic();print('HOST_EXIT_OBSERVED',flush=True)
    if time.monotonic()-last_logs>=10:
     for stem in ['events','events-native']:
      cmd=shlex.join(['run-as',PACKAGE,'sh','-c',f'tail -n 1400 files/logs/{stem}-1.jsonl files/logs/{stem}-0.jsonl 2>/dev/null'])
      raw=adb.command(['shell',cmd],check=False,timeout=15,binary=True).stdout
      with (out/(stem+'-live.jsonl')).open('ab') as f:
       for line in raw.splitlines():
        digest=hashlib.blake2b(line,digest_size=16).digest()
        if line.startswith(b'{') and digest not in seen:seen.add(digest);f.write(line+b'\n')
     last_logs=time.monotonic()
    if lost is not None and time.monotonic()-lost>75:break
    stop.wait(3)
 finally:
  try:pull_trace()
  except Exception:pass
  snapshot('dropbox-after.txt','dumpsys dropbox --print GPU_NO_RETIRE')
  snapshot('exit-info-after.txt','dumpsys activity exit-info '+PACKAGE)
  stop.set()
  for child in children:child.terminate()
  write_json(out/'monitor-finished.json',{'endedUtc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'hostExit':lost is not None})
  print('MONITOR_FINISHED',flush=True)

def main():
 parser=argparse.ArgumentParser()
 parser.add_argument('operation',choices=['stage','launch','monitor','status'])
 parser.add_argument('--directory',type=Path)
 args=parser.parse_args()
 os.chdir(ROOT)
 adb=Adb.connect(wait_seconds=10)
 if args.operation=='stage':stage(adb);return
 if args.directory is None:parser.error('--directory is required for this operation')
 out=args.directory.resolve()
 if out.parent!=ROOT/'tmp/spatial-device-debug' or not re.fullmatch('gpu-trace-[0-9]{14}',out.name):parser.error('directory must identify one generated diagnostic run')
 meta=json.loads((out/'manifest.json').read_text())
 if args.operation=='launch':launch(adb,out,meta)
 elif args.operation=='monitor':monitor(adb,out,meta)
 else:
  print(json.dumps(debug_request(adb,'list-windows'),ensure_ascii=False))
  for p in out.glob('gpu-*.jsonl'):
   rows=[]
   for line in p.read_text().splitlines():
    try:rows.append(json.loads(line))
    except ValueError:pass
   from collections import Counter
   print(p.name,dict(Counter(r.get('event') for r in rows)))
if __name__=='__main__':main()
