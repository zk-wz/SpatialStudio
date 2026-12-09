#!/usr/bin/python
"""SpatialStudio input method v1. Text stays in memory; stdout/stderr are never used as IPC."""
import json,os,pathlib,socket,struct,subprocess,sys,threading,time
ROOT=pathlib.Path(__file__).resolve().parent
sys.path.insert(0,str(ROOT/'usr/lib'/('python%d.%d'%sys.version_info[:2])/'site-packages'))
import gi
gi.require_version('Gio','2.0')
from gi.repository import Gio,GLib
ROOT=pathlib.Path(__file__).resolve().parent
UID=int(sys.argv[1]);SOCKET='/run/spatialdesktop/chinese-ime.sock';LIMIT=65536
home=pathlib.Path.home()/'.config/spatialstudio/chinese-ime';home.mkdir(parents=True,exist_ok=True)
profile=home/'fcitx5/profile'
profile.parent.mkdir(parents=True,exist_ok=True)
if not profile.exists():profile.write_text('[Groups/0]\nName=Default\nDefault Layout=us\nDefaultIM=pinyin\n\n[Groups/0/Items/0]\nName=keyboard-us\nLayout=\n\n[Groups/0/Items/1]\nName=pinyin\nLayout=\n\n[GroupOrder]\n0=Default\n')
env=os.environ.copy();env.update({'LD_LIBRARY_PATH':str(ROOT/'usr/lib'),'FCITX_ADDON_DIRS':str(ROOT/'usr/lib/fcitx5')+':/usr/lib/fcitx5','FCITX_DATA_DIRS':str(ROOT/'usr/share/fcitx5')+':/usr/share/fcitx5','XDG_DATA_DIRS':str(ROOT/'usr/share')+':/usr/share','LIBIME_MODEL_DIRS':str(ROOT/'usr/lib/libime')+':/usr/lib/libime','XDG_CONFIG_HOME':str(home),'XDG_CACHE_HOME':str(pathlib.Path.home()/'.cache/spatialstudio/chinese-ime'),'XDG_DATA_HOME':str(pathlib.Path.home()/'.local/share/spatialstudio/chinese-ime'),'DISPLAY':'','WAYLAND_DISPLAY':''})
import atexit
engine=subprocess.Popen([str(ROOT/'usr/bin/fcitx5'),'--disable=classicui,kimpanel,xcb,wayland,waylandim,ibusfrontend,fcitx4frontend,xim,notificationitem,notifications,clipboard,cloudpinyin','--enable=keyboard,dbus,dbusfrontend,pinyin,punctuation'],env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
atexit.register(lambda: engine.terminate() if engine.poll() is None else None)
bus=Gio.bus_get_sync(Gio.BusType.SESSION,None);dest='org.fcitx.Fcitx5';iface='org.fcitx.Fcitx.InputContext1';contexts={}
last_method=''
def call(path,interface,method,signature=None,args=()):
 global last_method
 last_method=method
 return bus.call_sync(dest,path,interface,method,GLib.Variant(signature,args) if signature else None,None,Gio.DBusCallFlags.NONE,3000,None).unpack()
for attempt in range(100):
 try:
  bus.call_sync('org.freedesktop.DBus','/org/freedesktop/DBus','org.freedesktop.DBus','GetNameOwner',GLib.Variant('(s)',(dest,)),None,Gio.DBusCallFlags.NONE,100,None);break
 except GLib.Error:
  if engine.poll() is not None:raise RuntimeError('input engine exited')
  time.sleep(.05)
else:raise RuntimeError('input engine not ready')
class Context:
 def __init__(self,window,epoch,chinese,engine_name):
  self.window=window;self.epoch=epoch;self.preedit='';self.display='';self.cursor=0;self.candidates=[];self.index=-1;self.commits=[];self.hasPrev=False;self.hasNext=False
  self.last_ui=None;self.language_dirty=True;self.chinese=chinese
  available=call('/controller','org.fcitx.Fcitx.Controller1','AvailableInputMethods')[0]
  if not any(e[0]==engine_name for e in available) or not any(e[0]=='keyboard-us' for e in available):raise ValueError('input method unavailable')
  group=call('/controller','org.fcitx.Fcitx.Controller1','InputMethodGroupInfo','(s)',('Default',))
  # A previous engine build may have saved a group containing only pinyin. The first entry is Fcitx's English fallback.
  items=[('keyboard-us','')]+[e for e in group[1] if e[0]!='keyboard-us']
  if not any(e[0]==engine_name for e in items):items.append((engine_name,''))
  if list(group[1])!=items:call('/controller','org.fcitx.Fcitx.Controller1','SetInputMethodGroupInfo','(ssa(ss))',('Default',group[0],items))
  self.path=call('/org/freedesktop/portal/inputmethod','org.fcitx.Fcitx.InputMethod1','CreateInputContext','(a(ss))',([('program','SpatialStudio'),('display','wayland:spatialstudio')],))[0]
  self.subscription=bus.signal_subscribe(dest,iface,None,self.path,None,Gio.DBusSignalFlags.NONE,self.signal)
  call(self.path,iface,'SetCapability','(t)',((1<<1)|(1<<4)|(1<<39)|(1<<37),))
  call(self.path,iface,'FocusIn')
  call('/controller','org.fcitx.Fcitx.Controller1','SetCurrentIM','(s)',(engine_name,))
  call('/controller','org.fcitx.Fcitx.Controller1','Activate' if chinese else 'Deactivate')
 def signal(self,connection,sender,path,interface,name,parameters,*unused):
  values=parameters.unpack()
  if name=='CurrentIM':self.language_dirty=True
  elif name=='CommitString':self.commits.append(values[0])
  elif name=='UpdateClientSideUI':
   self.display=''.join(t[0] for t in values[0]) or ''.join(t[0] for t in values[2]);self.candidates=[{'label':t[0],'text':t[1]} for t in values[4]][:32];self.index=values[5];self.hasPrev=values[7];self.hasNext=values[8]
  elif name=='UpdateFormattedPreedit':
   self.preedit=''.join(t[0] for t in values[0]);self.cursor=values[1]
 def reset(self):
  call(self.path,iface,'Reset');call(self.path,iface,'FocusOut');call(self.path,iface,'DestroyIC');bus.signal_unsubscribe(self.subscription)
 def result(self,handled,force=False):
  done=threading.Event();GLib.idle_add(lambda:(done.set(),False)[1]);done.wait(1)
  # CurrentIM is emitted on input method activation; keep State authoritative on changes.
  if self.language_dirty:
   self.language_dirty=False
   self.chinese=call('/controller','org.fcitx.Fcitx.Controller1','State')[0]==2
  commits=self.commits[:];self.commits.clear()
  ui={'preedit':self.preedit,'display':self.display,'cursor':self.cursor,'candidates':self.candidates,'index':self.index,'previous':self.hasPrev,'next':self.hasNext}
  r={'v':1,'chinese':self.chinese,'handled':handled,'commits':commits}
  if not force and not commits and ui==self.last_ui:r['sameUI']=True
  else:r.update(ui);self.last_ui=ui
  return r
current=None
def request(r):
 global current
 if not isinstance(r,dict) or type(r.get('v')) is not int or r['v']!=1:raise ValueError('protocol')
 window=r.get('window','');epoch=int(r.get('epoch',0));op=r.get('op')
 if op=='methods':
  call('/controller','org.fcitx.Fcitx.Controller1','Refresh')
  entries=call('/controller','org.fcitx.Fcitx.Controller1','AvailableInputMethods')[0]
  items=[('keyboard-us','')]+[(e[0],'') for e in entries if not e[0].startswith('keyboard-')][:64]
  call('/controller','org.fcitx.Fcitx.Controller1','SetInputMethodGroupInfo','(ssa(ss))',('Default','us',items))
  return {'v':1,'methods':[{'id':'fcitx5:'+e[0],'name':'Fcitx5 '+(e[2] or e[1]),'engine':e[0]} for e in entries if not e[0].startswith('keyboard-')][:64]}
 if op=='reset':
  if current:current.reset();current=None
  return {'v':1,'handled':True,'preedit':'','cursor':0,'candidates':[],'index':-1,'previous':False,'next':False,'commits':[]}
 if not isinstance(window,str) or len(window)>128 or not window.startswith('win-'):raise ValueError('window')
 if current is None or (current.window,current.epoch)!=(window,epoch):
  if current:current.reset()
  current=Context(window,epoch,r.get('chinese',True),r.get('engine','pinyin'))
 if op=='prepare':return {'v':1,'prepared':True}
 if op=='key':
  if type(r.get('pressed')) is not bool or type(r.get('scan')) is not int or not 1<=r['scan']<=255 or type(r.get('sym')) is not int or not 0<=r['sym']<=0x1fffffff or type(r.get('state')) is not int or not 0<=r['state']<=0xffffffff:raise ValueError('key schema')
  handled=call(current.path,iface,'ProcessKeyEvent','(uuubu)',(int(r['sym']),int(r['scan'])+8,int(r['state']),not bool(r['pressed']),int(r['time'])&0xffffffff))[0]
 elif op=='select':call(current.path,iface,'SelectCandidate','(i)',(int(r['index']),));handled=True
 elif op=='previous':call(current.path,iface,'PrevPage');handled=True
 elif op=='next':call(current.path,iface,'NextPage');handled=True
 else:raise ValueError('operation')
 return current.result(handled,r.get("fullUI",False))
def serve():
 if os.path.lexists(SOCKET):
  import stat
  if not stat.S_ISSOCK(os.lstat(SOCKET).st_mode):raise RuntimeError('socket occupied')
  os.unlink(SOCKET)
 server=socket.socket(socket.AF_UNIX,socket.SOCK_STREAM);server.bind(SOCKET);os.chmod(SOCKET,0o600);server.listen(1)
 while True:
  client,_=server.accept()
  with client:
   if struct.unpack('3i',client.getsockopt(socket.SOL_SOCKET,socket.SO_PEERCRED,12))[1]!=UID:continue
   client.settimeout(None);stream=client.makefile('rb')
   try:
    while True:
     line=stream.readline(LIMIT+1)
     if not line:break
     if len(line)>LIMIT or not line.endswith(b'\n'):raise ValueError('frame')
     r=request(json.loads(line));reply=json.dumps(r,ensure_ascii=False,separators=(',',':')).encode()+b'\n'
     if len(reply)>LIMIT:raise ValueError('reply')
     client.sendall(reply)
   except (ValueError,KeyError,TypeError,OSError,GLib.Error) as error:
    response={'v':1,'error':'engine_api_error','method':last_method,'kind':type(error).__name__}
    if isinstance(error,GLib.Error):response['dbusError']=Gio.DBusError.get_remote_error(error)
    try:client.sendall((json.dumps(response)+'\n').encode())
    except OSError:pass
   finally:
    if current:
     try:request({'v':1,'op':'reset'})
     except GLib.Error:pass
threading.Thread(target=serve,daemon=True).start()
try:GLib.MainLoop().run()
finally:engine.terminate()
