#!/usr/bin/env python3
"""Bounded Debug contract checks; never install an APK or alter Guest defaults."""
from pathlib import Path
import argparse,json,sys,time,uuid
ROOT=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.device_common import Adb,PACKAGE,RUNTIME_SERVICE,session_output,kotlin_log

def main():
 p=argparse.ArgumentParser();p.add_argument('--build',default='tmp/v4l2-posix');p.add_argument('--mode',choices=('standard','stock','gpu','posix-gpu','preflight','stateful'),default='standard');p.add_argument('--aliases',action='store_true');p.add_argument('--restart',action='store_true');p.add_argument('--hold',action='store_true');p.add_argument('--seconds',type=int,default=10);p.add_argument('--no-capture',action='store_true');p.add_argument('--surface',action='store_true');p.add_argument('--output',default='tmp/v4l2-posix/device');a=p.parse_args()
 build=(ROOT/a.build).resolve();out=(ROOT/a.output).resolve()
 if not build.is_relative_to(ROOT) or not out.is_relative_to(ROOT/'tmp'):raise RuntimeError('project build and tmp output required')
 if not 5<=a.seconds<=60:raise RuntimeError('seconds must be 5..60')
 if a.aliases and a.mode!='stateful':raise RuntimeError('aliases requires stateful mode')
 if a.restart and a.mode!='stateful':raise RuntimeError('restart requires stateful mode')
 if a.hold and a.mode!='standard':raise RuntimeError('hold requires standard mode')
 if a.surface and a.mode not in ('gpu','posix-gpu'):raise RuntimeError('surface requires GPU mode')
 if a.no_capture and a.mode not in ('gpu','posix-gpu'):raise RuntimeError('no-capture requires GPU mode')
 out.mkdir(parents=True,exist_ok=True)
 adb=Adb.connect();assert 'DEBUGGABLE' in adb.package_dump(),'Debug required'
 adb.wake();adb.start_app();name='v4l2-posix-'+uuid.uuid4().hex[:8];private='files/linux/home/.'+name;guest='/home/spatialdesktop/.'+name
 adb.shell(f'run-as {PACKAGE} mkdir {private}')
 files=('consumer-preflight','libspatial-v4l2-posix.so') if a.mode=='preflight' else ('stateful-consumer','libspatial-v4l2-posix.so') if a.mode=='stateful' else ('ffmpeg-exec','libspatial-v4l2-posix.so') if a.mode=='stock' else ('ffmpeg-consumer','libspatial-v4l2-posix.so') if a.mode=='standard' else ('video-consumer','libspatial-v4l2.so.1','libspatial-v4l2-posix.so') if a.mode=='posix-gpu' else ('video-consumer','libspatial-v4l2.so.1')
 for file in files:
  remote='/data/local/tmp/'+name+'-'+file;adb.text(['push',str(build/file),remote]);adb.shell(f'run-as {PACKAGE} cp {remote} {private}/{file}');adb.shell('rm '+remote)
 program=files[0];adb.shell(f'run-as {PACKAGE} chmod 700 {private}/{program}')
 source='/home/spatialdesktop/SpatialStudioTestCases/videos/bbb-resolution-fps/bbb-source-2160p60.mp4'
 if a.mode=='preflight':argv=['/usr/bin/env','SPATIAL_V4L2_DIAGNOSTIC=1','LD_PRELOAD='+guest+'/'+files[1],guest+'/'+program,name];marker='PREFLIGHT_RUN id='+name
 elif a.mode=='stateful':argv=['/usr/bin/env','SPATIAL_V4L2_DIAGNOSTIC=1','LD_PRELOAD='+guest+'/'+files[1],guest+'/'+program,source,name,guest+'/frame.pgm'];marker='STATEFUL_RUN id='+name
 elif a.mode=='stock':argv=['/usr/bin/env','SPATIAL_V4L2_DIAGNOSTIC=1','LD_PRELOAD='+guest+'/'+files[1],guest+'/'+program,source,name];marker='STOCK_RUN id='+name
 elif a.mode=='standard':argv=['/usr/bin/env','SPATIAL_V4L2_DIAGNOSTIC=1','LD_PRELOAD='+guest+'/'+files[1],guest+'/'+program,source,name,guest+'/frame.pgm'];marker='STANDARD_RUN id='+name
 else:
  argv=[guest+'/'+program,source,'posix-contract' if a.mode=='posix-gpu' else 'chromium-contract',str(a.seconds),name,guest+'/frame.ppm'];marker='VIDEO_RUN id='+name
  if a.no_capture:argv=argv[:-1]
  if a.mode=='posix-gpu':argv=['/usr/bin/env','SPATIAL_V4L2_DIAGNOSTIC=1','LD_PRELOAD='+guest+'/libspatial-v4l2-posix.so',*argv]
 if a.mode=='standard' and a.hold:argv.append('--hold')
 if a.restart:argv.append('--restart')
 if a.aliases:argv.append('--aliases')
 (out/(a.mode+'-paths.json')).write_text(json.dumps({'private':private,'guest':guest,'runId':name}))
 known={json.loads(l).get('fields',{}).get('decoder_id') for l in kotlin_log(adb).splitlines() if l.startswith('{') and 'guest_codec_' in l}
 adb.start_service(RUNTIME_SERVICE,PACKAGE+'.action.service.LAUNCH_ARGV',['--esa','argv',','.join(argv)])
 lines=[];captured=False
 for _ in range(a.seconds+75):
  data=session_output(adb);part=data.rsplit(marker,1)[-1] if marker in data else ''
  lines=[l for l in part.splitlines() if l.startswith(('STATEFUL_','PREFLIGHT_','STANDARD_','STOCK_','VIDEO_','SPATIAL_V4L2_','[h264_v4l2m2m','frame=','progress='))]
  if a.surface and not captured and any(l.startswith('VIDEO_PROGRESS') for l in lines):
   import subprocess
   helper=ROOT/'.agents/skills/spatial-device-debug/scripts/device_debug.py'
   windows=subprocess.run([sys.executable,str(helper),'windows'],capture_output=True,text=True,timeout=20)
   (out/'surface-windows.log').write_text(windows.stdout+windows.stderr)
   value=json.JSONDecoder().raw_decode(windows.stdout)[0];targets=[w for w in value['windows'] if w.get('appId')=='spatialdesktop.gpuprobe']
   if len(targets)!=1:raise RuntimeError('expected exactly one own GPU diagnostic window')
   result=subprocess.run([sys.executable,str(helper),'capture','--window-id',targets[0]['windowId']],capture_output=True,text=True,timeout=25)
   (out/'surface-capture.log').write_text(result.stdout+result.stderr);captured=True
   if result.returncode:raise RuntimeError('surface capture failed')
  if any(l.startswith(('STATEFUL_RESTART_RESULT','STATEFUL_RESULT','STATEFUL_ERROR','PREFLIGHT_RESULT','PREFLIGHT_ERROR','STANDARD_RESULT','STANDARD_ERROR','STOCK_ERROR','VIDEO_RESULT','VIDEO_ERROR')) or l.startswith('VIDEO_CONTRACT status=UNSUPPORTED') or l=='progress=end' for l in lines):break
  time.sleep(1)
 else:
  (out/(a.mode+'.log')).write_text('\n'.join(lines)+'\n');raise RuntimeError('bounded check timed out; own device files retained')
 (out/(a.mode+'.log')).write_text('\n'.join(lines)+'\n');print('\n'.join(lines),flush=True)
 artifact='frame.pgm' if a.mode in ('standard','stateful') else 'frame.ppm'
 if a.mode in ('standard','stateful','gpu','posix-gpu') and not a.no_capture:
  capture=adb.command(['exec-out','run-as',PACKAGE,'cat',private+'/'+artifact],binary=True,check=False)
  if capture.returncode==0:(out/artifact).write_bytes(capture.stdout)
 if a.restart:
  capture=adb.command(['exec-out','run-as',PACKAGE,'cat',private+'/'+artifact+'.restart'],binary=True,check=False)
  if capture.returncode==0:(out/(artifact+'.restart')).write_bytes(capture.stdout)
 for file in (*files,artifact,artifact+'.restart'):adb.shell(f'run-as {PACKAGE} rm -f {private}/{file}')
 adb.shell(f'run-as {PACKAGE} rmdir {private}')
 (out/(a.mode+'-events.json')).write_text(json.dumps([json.loads(l) for l in kotlin_log(adb).splitlines() if l.startswith('{') and 'guest_codec_' in l and json.loads(l).get('fields',{}).get('decoder_id') not in known],ensure_ascii=False,indent=2))
 (out/(a.mode+'-thermal.txt')).write_text(adb.shell('dumpsys thermalservice',check=False))
 errors=any(l.startswith(('STATEFUL_ERROR','PREFLIGHT_ERROR','STANDARD_ERROR','VIDEO_ERROR')) or 'status=UNSUPPORTED' in l for l in lines)
 if a.mode=='preflight':errors|=not any(l.startswith('PREFLIGHT_RESULT ') for l in lines)
 elif a.mode=='stateful' and a.restart:errors|=not any('STATEFUL_RESTART_RESULT segments=2 sameFd=1 retainedMappings=1 staleBuffers=0 staleFrames=0 sourceEvents=1' in l for l in lines)
 elif a.mode=='stateful':errors|=not any('STATEFUL_RESULT frames=300 ' in l and 'drained=1 sourceEvents=1 ' in l and 'duplicates=0 regressions=0' in l for l in lines)
 elif a.mode=='stock':errors|=not any(l=='frame=300' for l in lines) or not any(l=='progress=end' for l in lines)
 elif a.mode=='standard':errors|=not any('STANDARD_RESULT frames=300 ' in l and 'drained=1 ' in l and 'duplicates=0 regressions=0' in l for l in lines)
 else:errors|=not any('VIDEO_RESULT ' in l and 'duplicatePts=0 regressingPts=0' in l for l in lines)
 if a.aliases:errors|=not any(l.startswith("STATEFUL_ALIASES dup2=1 dup3=1 displacedObjectReleased=1 cloexec=1 sourceClosed=1") for l in lines)
 return int(errors)
if __name__=='__main__':raise SystemExit(main())
