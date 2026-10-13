#!/usr/bin/env python3
"""拒绝漂移的Firefox共享内存源码；支持应用补丁前后检查。"""
import argparse
from pathlib import Path
import subprocess

p = argparse.ArgumentParser(description=__doc__)
p.add_argument('source', type=Path)
p.add_argument('--patch', type=Path, required=True)
a = p.parse_args()
source = a.source.resolve()
patch = a.patch.resolve()
for name, token in {
    'ipc/glue/SharedMemoryPlatform_posix.cpp': 'bool Platform::Freeze(FreezableHandle& aHandle)',
    'ipc/glue/SharedMemoryMapping.cpp': 'FreezeWithMutableMapping',
    'ipc/glue/SharedMemoryHandle.cpp': 'Shared memory PlatformHandle is not safe to map',
}.items():
    if token not in (source / name).read_text():
        raise SystemExit('Firefox共享内存接口漂移：' + name)
forward = subprocess.run(['git', '-C', str(source), 'apply', '--check', str(patch)],
                         capture_output=True)
if forward.returncode:
    subprocess.run(['git', '-C', str(source), 'apply', '--reverse', '--check', str(patch)], check=True)
print('Firefox共享内存补丁适用性检查通过')
