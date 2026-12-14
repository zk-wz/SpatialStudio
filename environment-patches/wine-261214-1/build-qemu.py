#!/usr/bin/env python3
"""构建当前Wine能力使用的QEMU；不连接设备、不执行Wine或切换设备运行时。"""
import argparse
import json
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import tarfile

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
GRAPHICS=HERE/'workspace/build-inputs'
WORK=HERE/'workspace/qemu-build'
PATCHES=['0001-linux-user-forward-known-lp64-gpu-ioctls.patch','0009-linux-user-x86-64-int80-tls-compat.patch','0010-linux-user-x86-preserve-synchronous-signal-trap.patch','0011-linux-user-x86-64-init-compat-user-code-segment.patch','0012-linux-user-x86-decode-current-code-segment.patch']

def run(args,**kwargs):subprocess.run([str(a) for a in args],check=True,**kwargs)
def tool(name):
    value=shutil.which(name)
    if not value:
        cached=ROOT/'tools/arch-host/usr/bin'/name
        if cached.is_file():value=str(cached)
    if not value:raise ValueError('Missing host compiler tool: '+name)
    return value

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--jobs',type=int,default=8);args=parser.parse_args()
    WORK.mkdir(parents=True,exist_ok=True)
    source=WORK/'qemu-10.0.13';archive=GRAPHICS/'qemu-10.0.13.tar.xz'
    if not source.exists():
        with tarfile.open(archive) as t:t.extractall(WORK,members=(m for m in t if not m.name.startswith('qemu-10.0.13/roms')),filter='data')
    if (source/'VERSION').read_text().strip()!='10.0.13':raise ValueError('Unexpected QEMU source version')
    for name in PATCHES:
        run(['bash','-c','source "$1"; apply_patch_once "$2" "$3"','_',ROOT/'scripts/lib/apply-patch.sh',source,ROOT/'upstream/patches/qemu'/name])
    cc,cxx=tool('aarch64-linux-gnu-gcc'),tool('aarch64-linux-gnu-g++');sysroot=GRAPHICS/'arm64'
    internal=subprocess.check_output([cc,'-print-file-name=include'],text=True).strip()
    flags=['--sysroot='+str(sysroot),'-nostdinc','-isystem',internal,'-isystem',str(sysroot/'usr/include/aarch64-linux-gnu'),'-isystem',str(sysroot/'usr/include'),'-B'+str(sysroot/'usr/lib/aarch64-linux-gnu')+'/', '-L'+str(sysroot/'usr/lib/aarch64-linux-gnu'),'-L'+str(sysroot/'usr/lib/gcc/aarch64-linux-gnu/14')]
    for name,compiler,extra in [('cc',cc,[]),('cxx',cxx,['-nostdinc++'])]:
        p=WORK/name;p.write_text('#!/bin/sh\nexec '+shlex.join([compiler,*flags,*extra])+' "$@" -UNDEBUG\n');p.chmod(0o755)
    pc=WORK/'pkg-config';pc.write_text('#!/bin/sh\nexport PKG_CONFIG_SYSROOT_DIR='+shlex.quote(str(sysroot))+'\nexport PKG_CONFIG_LIBDIR='+shlex.quote(str(sysroot/'usr/lib/aarch64-linux-gnu/pkgconfig'))+'\nexec '+shlex.quote(tool('pkg-config'))+' "$@"\n');pc.chmod(0o755)
    env=dict(os.environ,CC=str(WORK/'cc'),CXX=str(WORK/'cxx'),PKG_CONFIG=str(pc),AR=tool('aarch64-linux-gnu-gcc-ar'),NM=tool('aarch64-linux-gnu-gcc-nm'),RANLIB=tool('aarch64-linux-gnu-gcc-ranlib'),READELF=tool('readelf'))
    build=WORK/'build';build.mkdir(exist_ok=True)
    if not (build/'build.ninja').is_file():
        run([source/'configure','--target-list=x86_64-linux-user','--disable-system','--static','--enable-pie','--cpu=aarch64','--cross-prefix=aarch64-linux-gnu-','--disable-docs','--disable-tools','--disable-guest-agent','--disable-plugins','--disable-capstone','--disable-bsd-user','--disable-download','--disable-rust','--disable-werror','--disable-lto'],cwd=build,env=env)
    run([tool('ninja'),'-C',build,'-j',args.jobs,'qemu-x86_64'],env=env)
    options={o['name']:o['value'] for o in json.loads((build/'meson-info/intro-buildoptions.json').read_text())}
    for k,v in {'optimization':'2','b_lto':False,'b_ndebug':'false','debug_tcg':False,'debug_mutex':False}.items():
        if options.get(k)!=v:raise ValueError('Unexpected build option: '+k)
    headers=subprocess.check_output([tool('readelf'),'-h','-l',build/'qemu-x86_64'],text=True)
    if 'AArch64' not in headers or 'DYN' not in headers or 'INTERP' in headers:raise ValueError('Expected AArch64 static PIE')
    receipt={'version':'10.0.13','upstream':'https://download.qemu.org/qemu-10.0.13.tar.xz','patches':PATCHES,'optimization':2,'lto':False,'assertions':True,'namespaceRequired':False,'instrumentation':False,'testsExecuted':False}
    (WORK/'build-receipt.json').write_text(json.dumps(receipt,indent=2)+'\n')
    print('SIGNAL-QEMU-BUILT:',(build/'qemu-x86_64').relative_to(ROOT),flush=True)

if __name__=='__main__':main()
