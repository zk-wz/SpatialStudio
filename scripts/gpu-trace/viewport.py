"""Read-only CPU viewport markers; no operators, input injection or preferences changes."""
import bpy
import gpu
import json
import os
import time
from bpy.app.handlers import persistent
_path=os.environ['SPATIAL_GPU_TRACE_VIEWPORT']
_fd=os.open(_path,os.O_WRONLY|os.O_CREAT|os.O_APPEND|os.O_CLOEXEC,0o600)
_last={}
_size=0

def emit(event,**fields):
 global _fd,_size
 row=json.dumps(dict(schema=1,event=event,pid=os.getpid(),monoNs=time.monotonic_ns(),wallNs=time.time_ns(),**fields),separators=(',',':')).encode()+b'\n'
 if _size+len(row)>4*1024*1024:
  os.close(_fd)
  if os.path.exists(_path+'.1'):os.replace(_path+'.1',_path+'.2')
  os.replace(_path,_path+'.1')
  _fd=os.open(_path,os.O_WRONLY|os.O_CREAT|os.O_APPEND|os.O_CLOEXEC,0o600)
  _size=0
 _size+=os.write(_fd,row)

def phase(name):
 now=time.monotonic()
 if now-_last.get(name,0)>=0.1:
  _last[name]=now
  emit(name)

@persistent
def loaded(_):
 emit('blend_loaded',engine=bpy.context.scene.render.engine)

def heartbeat():
 try:
  emit('viewport_heartbeat',renderer=gpu.platform.renderer_get(),backend=gpu.platform.backend_type_get(),engine=bpy.context.scene.render.engine)
 except Exception as exc:
  emit('viewport_probe_error',kind=type(exc).__name__)
 return 2.0

for _stage in ['PRE_VIEW','POST_VIEW','POST_PIXEL']:
 bpy.types.SpaceView3D.draw_handler_add(phase,('viewport_'+_stage.lower(),),'WINDOW',_stage)
bpy.app.handlers.load_post.append(loaded)
bpy.app.timers.register(heartbeat,first_interval=2.0,persistent=True)
emit('viewport_probe_ready',version=bpy.app.version_string)
