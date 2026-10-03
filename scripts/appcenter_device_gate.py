#!/usr/bin/env python3
"""Debug 真机应用中心 Gate：实际客户端安装/离线卸载/重装；默认保留应用供手测。"""
import argparse
from datetime import datetime
import json
from pathlib import Path
import subprocess
import sys
import time
import uuid

from lib.device_common import Adb, PACKAGE, REPO_ROOT, DeviceError, ensure_rootfs
from lib.project_config import load_config


def invoke(adb, operation, output):
    request='center-'+operation.replace('_','-')+'-'+uuid.uuid4().hex[:8]
    adb.start_app()
    adb.shell('content call --uri content://'+PACKAGE+'.device-debug --method app_center_'+operation+' --extra request_id:s:'+request)
    deadline=time.monotonic()+1250
    while time.monotonic()<deadline:
        result=adb.text(['shell','run-as',PACKAGE,'cat',f'cache/device-debug/{request}.json'],check=False)
        if result.startswith('{'):
            value=json.loads(result)
            (output/f'{request}.json').write_text(json.dumps(value,ensure_ascii=False,indent=2))
            if value.get('result')!='ok': raise DeviceError(f'{operation} 未完成，结果已保存')
            print(f"{operation}: phase={value['phase']} installed={value['mousepadInstalled']} terminal={value['terminalInstalled']}",flush=True)
            return value
        time.sleep(1)
    raise DeviceError('结果等待超时；不重发提交，不删除锁')


def require(value, **expected):
    for key, wanted in expected.items():
        if value.get(key)!=wanted: raise DeviceError(f'{key} 断言失败：预期 {wanted}，实际 {value.get(key)}')


def server(action):
    subprocess.run([sys.executable,str(REPO_ROOT/'AppCenterServer/scripts/service.py'),action],check=True)


def transaction(adb, output, operation):
    plan=invoke(adb,operation,output);require(plan,phase='AwaitingConfirmation')
    result=invoke(adb,'confirm',output);require(result,phase='Completed',reindexFailed=False)
    return result


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--mode',choices=['install','cycle','open'],default='cycle')
    args=p.parse_args()
    adb=Adb.connect()
    if adb.serial.startswith('emulator-'): raise DeviceError('此入口拒绝模拟器')
    if 'DEBUGGABLE' not in adb.package_dump(): raise DeviceError('只接受Debug APK')
    version=ensure_rootfs(adb)
    output=REPO_ROOT/'tmp'/('appcenter-device-'+datetime.now().strftime('%Y%m%d-%H%M%S'))
    output.mkdir()
    print('证据目录：'+str(output.relative_to(REPO_ROOT)),flush=True)
    value=invoke(adb,'refresh',output);require(value,catalogAvailable=True,terminalInstalled=True,terminalInstallable=False)
    if args.mode=='open':
        require(value,mousepadInstalled=True)
        opened=invoke(adb,'open',output)
        if not opened.get('launchResult','').startswith('Command:'): raise DeviceError('应用未通过真实启动准备')
        print(opened['launchResult'],flush=True)
        return
    if not value['mousepadInstalled']:
        require(transaction(adb,output,'plan_install'),mousepadInstalled=True)
    if args.mode == 'cycle':
        try:
            server('stop')
            require(transaction(adb,output,'plan_remove'),mousepadInstalled=False)
            offline=invoke(adb,'refresh',output)
            require(offline,catalogAvailable=False,mousepadInstalled=False,terminalInstalled=True,terminalInstallable=False)
        finally: server('start')
        online=invoke(adb,'refresh',output);require(online,catalogAvailable=True)
        installed=transaction(adb,output,'plan_install')
        require(installed,mousepadInstalled=True,terminalInstalled=True,terminalInstallable=False)
    # 不复制个人文件，仅读受管来源配置与应用包元信息。
    root=f'files/linux/{version}/rootfs'
    source=adb.text(['shell','run-as',PACKAGE,'cat',root+'/etc/spatialdesktop/appcenter-source'])
    if source != 'file:///usr/local/share/spatialdesktop/appcenter/repos/'+load_config().get('appcenter.release_id')+'/repo':
        raise DeviceError('受管来源不封闭')
    desc=adb.text(['shell','run-as',PACKAGE,'cat',root+'/var/lib/pacman/local/mousepad-0.7.0-1/desc'])
    if '%VERSION%\n0.7.0-1' not in desc: raise DeviceError('实际安装版本不符')
    scope = '安装/列表刷新/离线卸载/缓存重装' if args.mode == 'cycle' else '项目候选已安装/实际来源与版本校验'
    print('PASS: '+scope+'；终端离线自带，应用保留供手测。',flush=True)

if __name__=='__main__':
    try:main()
    except (DeviceError,OSError,subprocess.CalledProcessError) as error:
        print('FAIL: '+str(error),file=sys.stderr);sys.exit(1)
