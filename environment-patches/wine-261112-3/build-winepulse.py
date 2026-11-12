#!/usr/bin/env python3
"""构建当前Wine Pulse主循环修复；不编译观察器、不连接或部署到设备。"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import urllib.request
import uuid

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = HERE / 'workspace/winepulse-build'


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def run(argv, **kwargs):
    return subprocess.run([str(x) for x in argv], cwd=ROOT, check=True, **kwargs)


def fetch(row):
    target = WORK / row['filename']
    if target.is_symlink():
        raise ValueError('download cache is a symlink')
    if not target.exists():
        part = target.with_suffix(target.suffix + '.part-' + uuid.uuid4().hex)
        try:
            with urllib.request.urlopen(row['url'], timeout=45) as source, part.open('xb') as dest:
                shutil.copyfileobj(source, dest)
            if part.stat().st_size != row['size']:
                raise ValueError('download integrity mismatch')
            part.rename(target)
        finally:
            part.unlink(missing_ok=True)
    if target.stat().st_size != row['size']:
        raise ValueError('cached input integrity mismatch')
    return target


def relative(path):
    return str(path.relative_to(ROOT))


def prepare(lock):
    WORK.mkdir(parents=True, exist_ok=True)
    for row in lock['sources']:
        fetch(row)
    dev = fetch(lock['pulseDevelopment'])
    run(['dpkg-deb', '-x', relative(dev), relative(WORK/'development')])
    source = WORK/'source'
    for name, location in (('pulse.c', 'dlls/winepulse.drv/pulse.c'), ('mult.h', 'dlls/winepulse.drv/mult.h'), ('unixlib.h', 'dlls/mmdevapi/unixlib.h'), ('list.h', 'include/wine/list.h')):
        target = source/location
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(WORK/name, target)
    patch = ROOT/lock['localPatch']
    subprocess.run(['patch', '--batch', '--fuzz=0', '-p1', '-i', str(patch)], cwd=source, check=True, capture_output=True, text=True)
    headers = HERE/'workspace/build-inputs/wine-11.21/include'
    native = HERE/'workspace/build-inputs/wine-11.21/lib/wine/x86_64-unix'
    pulse = HERE/'workspace/build-inputs/audio-libraries/usr/lib/x86_64-linux-gnu'
    if not (headers/'wine/windows/winternl.h').is_file() or not (pulse/'libpulse.so.0').is_file():
        raise ValueError('先准备固定Wine11.21分发和261110-13私有音频依赖；不修改宿主包数据库')
    # The native module uses SysV imports while Windows data types retain their ABI.
    compiler = shutil.which('gcc')
    if not compiler or not subprocess.check_output([compiler, '-dumpmachine'], text=True).strip().startswith('x86_64'):
        raise ValueError('此私有模块构建需要全局Linux x86_64 GCC')
    command = [compiler, '-shared', '-fPIC', '-O2', '-fshort-wchar', '-fno-strict-aliasing', '-fwrapv', '-D_REENTRANT', '-DWINE_UNIX_LIB', '-D__WINESRC__', '-Wall', '-I'+relative(source/'include'), '-I'+relative(headers), '-I'+relative(headers/'wine/windows'), '-I'+relative(WORK/'development/usr/include'), relative(source/'dlls/winepulse.drv/pulse.c'), '-o', relative(WORK/'winepulse.so'), '-L'+relative(native), '-l:ntdll.so', '-L'+relative(pulse), '-l:libpulse.so.0', '-lm', '-lpthread', '-Wl,-soname,winepulse.so,-z,defs,-rpath-link,'+relative(pulse)+',-rpath-link,'+relative(pulse/'pulseaudio')]
    with (WORK/'build.log').open('w') as log:
        run(command, stdout=log, stderr=subprocess.STDOUT)
    symbols = subprocess.check_output(['readelf', '-Ws', str(WORK/'winepulse.so')], text=True)
    for name in ('__wine_unix_call_funcs', '__wine_unix_call_wow64_funcs'):
        rows = [line.split() for line in symbols.splitlines() if line.split() and line.split()[-1] == name]
        if not rows or any(int(row[2]) != 37*8 for row in rows):
            raise ValueError('Wine Unix ABI table size mismatch')
    if 'NtDelayExecution' in symbols or 'pa_stream_update_timing_info' in symbols:
        raise ValueError('old synchronous timer path remains')
    receipt = {'runtime':'Wine261112-3', 'winePulseSha256':digest(WORK/'winepulse.so'), 'namespacePolicy':'forbidden', 'audioBufferOverride':False, 'volumeChanged':False, 'guestExecuted':False}
    (WORK/'build-receipt.json').write_text(json.dumps(receipt, indent=2)+'\n')
    return receipt


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.parse_args()
    lock = json.loads((HERE/'inputs/runtime-sources.json').read_text())['winePulse']
    prepare(lock)
    print('WINEPULSE-BUILT: namespaceUsed=false observerIncluded=false deviceConnected=false')

if __name__ == '__main__': main()
