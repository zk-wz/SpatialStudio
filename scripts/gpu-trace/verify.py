"""Check actual native trace output, forwarding semantics and bounded rotation."""
from pathlib import Path
import json,os,subprocess
root=Path('tmp/gpu-trace')
rows=[json.loads(line) for line in (root/'test.jsonl').read_text().splitlines()]
by_event={}
for row in rows:by_event.setdefault(row['event'],[]).append(row)
assert by_event['command_end'][0]['draw']==2
assert by_event['vulkan_submit_end'][0]['result']==-4
assert by_event['vulkan_wait_end'][0]['result']==2
ends=by_event['kgsl_submit_end']
assert ends[0]['argReadable']==0 and ends[0]['errno']==9
assert ends[1]['context']==71 and ends[1]['timestamp']==2235 and ends[1]['errno']==5
files=[root/('rotate.jsonl'+suffix) for suffix in ['.2','.1','']]
assert all(p.exists() and 0<p.stat().st_size<=4*1024*1024 and p.stat().st_mode & 0o077==0 for p in files)
rotated=[json.loads(line) for p in files for line in p.read_text().splitlines()]
assert rotated[-1]['event']=='rotation_final'
indices=[r['index'] for r in rotated if r['event']=='rotation_test']
assert indices==list(range(indices[0],100000)) and indices[0]>0
assert not any(k in r for r in rows+rotated for k in ['text','shader','data','bufferContents'])
print('TRACE_JSON_ROTATION_OK')
# The logger must not append diagnostics to a symlink or a publicly readable file.
target=root/'private-test-target'
target.write_text('unchanged\n')
target.chmod(0o600)
link=root/'symlink-test.jsonl'
link.unlink(missing_ok=True)
link.symlink_to(target.name)
public=root/'public-test.jsonl'
public.write_text('unchanged\n')
public.chmod(0o644)
for path in [link,public]:
 subprocess.run([str(root/'test-trace-host')],env=dict(os.environ,SPATIAL_GPU_TRACE_FILE=str(path.resolve() if path==public else path.absolute())),check=True,capture_output=True)
assert target.read_text()==public.read_text()=='unchanged\n'
print('TRACE_PRIVATE_OUTPUT_OK')
