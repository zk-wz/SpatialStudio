#!/usr/bin/env python3
"""Run a real authenticated socket peer; no hardware claims from this host test."""
import os,socket,struct,subprocess,sys,threading,uuid
errors=[];keepalives=[]
name='spatial-v4l2-test-'+uuid.uuid4().hex
server=socket.socket(socket.AF_UNIX,socket.SOCK_STREAM);server.bind('\0'+name);server.listen(1);server.settimeout(5)
def exact(s,n):
 data=b''
 while len(data)<n:
  part=s.recv(n-len(data))
  if not part:raise EOFError()
  data+=part
 return data
def serve():
 try:
  with server.accept()[0] as c:
   c.settimeout(10);h=struct.unpack('!8I',exact(c,32));assert h==(0x53434431,2,1,64,64,8,60,0)
   c.sendall(struct.pack('!II',0,9)+b'unit.mock');packets=[];frames=0;eos=False
   while True:
    try:op=struct.unpack('!I',exact(c,4))[0]
    except EOFError:break
    if op==1:
     n,pts=struct.unpack('!Iq',exact(c,12))
     if n:packets.append((exact(c,n),pts))
     else:eos=True
     c.sendall(struct.pack('!I',0))
    elif op==2:
     exact(c,4)
     if frames<len(packets):
      raw,pts=packets[frames];assert raw==bytes([12-frames])*4
      image=bytes([21+frames])*4096+bytes([51])*1024+bytes([61])*1024
      c.sendall(struct.pack('!IIIqIIII',3,64,64,pts,2,1,3,len(image))+image);frames+=1
     else:c.sendall(struct.pack('!I',4 if eos else 2))
    elif op==3:packets=[];frames=0;eos=False;c.sendall(struct.pack('!I',0))
    elif op==5:keepalives.append(1);c.sendall(struct.pack('!I',0))
    else:raise AssertionError(op)
 except BaseException as e:errors.append(e)
 finally:server.close()
t=threading.Thread(target=serve);t.start()
env=os.environ.copy()
if len(sys.argv)>2:env.update(LD_PRELOAD=os.path.abspath(sys.argv[2]),SPATIAL_V4L2_DIAGNOSTIC='1')
r=subprocess.run([sys.argv[1],name,str(os.getuid())],timeout=15,env=env)
t.join(6);assert not t.is_alive(), 'mock thread stuck'
if errors:raise errors[0]
if len(sys.argv)>2:assert keepalives, 'idle full queue must renew Host lease'
raise SystemExit(r.returncode)
