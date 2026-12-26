#!/usr/bin/env python3
"""Debug 真机应用中心 Gate：实际客户端安装/离线卸载/重装；默认保留应用供手测。"""
import argparse
import fcntl
from datetime import datetime
import json
from pathlib import Path
import subprocess
import sys
import time
import uuid

from lib.device_common import Adb, PACKAGE, REPO_ROOT, DeviceError, ensure_rootfs
from lib.project_config import load_config


def invoke(adb, operation, output, app_id):
    request='center-'+operation.replace('_','-')+'-'+uuid.uuid4().hex[:8]
    adb.start_app()
    adb.shell('content call --uri content://'+PACKAGE+'.device-debug --method app_center_'+operation+' --extra request_id:s:'+request+' --extra app_id:s:'+app_id)
    deadline=time.monotonic()+1250
    while time.monotonic()<deadline:
        result=adb.text(['shell','run-as',PACKAGE,'cat',f'cache/device-debug/{request}.json'],check=False)
        if result.startswith('{'):
            value=json.loads(result)
            (output/f'{request}.json').write_text(json.dumps(value,ensure_ascii=False,indent=2))
            adb.text(['shell','run-as',PACKAGE,'rm',f'cache/device-debug/{request}.json'])
            if value.get('result')!='ok': raise DeviceError(f'{operation} 未完成，结果已保存')
            print(f"{operation}: phase={value['phase']} installed={value['appInstalled']} terminal={value['terminalInstalled']}",flush=True)
            return value
        time.sleep(1)
    raise DeviceError('结果等待超时；不重发提交，不删除锁')


def require(value, **expected):
    for key, wanted in expected.items():
        if value.get(key)!=wanted: raise DeviceError(f'{key} 断言失败：预期 {wanted}，实际 {value.get(key)}')


def audit_library(result, registry, curated):
    rows = result['libraryItems']
    # The active OTA directory replaces APK offers, not builtins or registered launchers.
    fixed = curated['builtinApps'] + registry['entryPolicy']['visibleEntries'] + curated['localLaunchers']
    expected = {row['desktopId'] for row in result['discoverItems'] + fixed}
    managed = {row['desktopId'] for row in rows if row['source'] != 'LOCAL'}
    if not expected.issubset(managed):
        raise DeviceError(f'生效目录或内置入口缺失：{sorted(expected - managed)}')
    if any((row['source'] == 'LOCAL') != (row['category'] == 'OTHER') for row in rows):
        raise DeviceError('其他应用分类与本地来源不一致')
    require(result, allItems=[row['desktopId'] for row in rows],
            otherItems=[row['desktopId'] for row in rows if row['source'] == 'LOCAL'])


def server(action):
    subprocess.run([sys.executable,str(REPO_ROOT/'AppCenterServer/scripts/service.py'),action],check=True)


def transaction(adb, output, operation, app_id):
    result=invoke(adb,operation,output,app_id)
    require(result,phase='Completed',reindexFailed=False)
    return result


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--mode',choices=['install','cycle','open','open-twice','audit'],default='cycle')
    sys.path.insert(0, str(REPO_ROOT / 'AppCenterServer/apps/tools'))
    from recipes import DEFAULT_SELECTION, client_documents, inside
    p.add_argument('--selection', default=DEFAULT_SELECTION)
    options, _ = p.parse_known_args()
    registry, curated = client_documents(inside(options.selection))
    profiles = registry['apps']
    hidden_ids = {entry['desktopId'].removesuffix('.desktop') for entry in registry['entryPolicy']['entries']}
    choices = {('mousepad' if profile['appId'] == 'org.xfce.mousepad' else profile['appId']): profile for profile in profiles}
    p.add_argument('--app', choices=list(choices), default='mousepad' if 'mousepad' in choices else next(iter(choices)))
    args=p.parse_args()
    profile = choices[args.app]
    app_id = profile['appId']
    expected_version = profile['version']
    adb=Adb.connect()
    if adb.serial.startswith('emulator-'): raise DeviceError('此入口拒绝模拟器')
    if 'DEBUGGABLE' not in adb.package_dump(): raise DeviceError('只接受Debug APK')
    version=ensure_rootfs(adb)
    output=REPO_ROOT/'tmp'/('appcenter-device-'+datetime.now().strftime('%Y%m%d-%H%M%S'))
    output.mkdir()
    print('证据目录：'+str(output.relative_to(REPO_ROOT)),flush=True)
    value=invoke(adb,'refresh',output,app_id);require(value,catalogAvailable=True,terminalInstalled=True,terminalInstallable=False)
    def audit_icons(result):
        bundled = curated.get('builtinApps', []) + registry['entryPolicy']['visibleEntries']
        resources = {e['desktopId']: e['iconResource'] for e in bundled}
        downloads = {e['desktopId'] for e in profiles}
        audit_library(result, registry, curated)
        actual = set(result['installedApps'])
        if hidden_ids & actual: raise DeviceError('完整列表仍含辅助/重复入口')
        for row in result['installedItems']:
            if args.mode != 'audit' and row['desktopId'] != profile['desktopId']:
                continue
            if row['desktopId'] in result['otherItems']:
                continue
            expected = resources.get(row['desktopId'])
            if (expected or row['desktopId'] in downloads) and row['iconSource'] == 'generic':
                raise DeviceError('官方/内置卡片仍使用通用占位: '+row['desktopId'])
            if not expected:
                continue
            if row.get('iconResource') != expected or row.get('iconDistinctPixels',0) <= 2:
                raise DeviceError('APK 应用图标身份/实际绘制不符: '+row['desktopId'])
            if row['iconWidth'] < 512 or row['iconHeight'] < 512:
                raise DeviceError('APK 应用图标源清晰度不足: '+row['desktopId'])
    if args.mode == 'audit':
        value=invoke(adb,'icon_audit',output,app_id); audit_icons(value)
        supplied = {e['desktopId'] for e in value['libraryItems'] if e['source'] == 'DOWNLOAD'}
        if not supplied.issubset(set(e['desktopId'] for e in value['installedItems'])):
            raise DeviceError('当前设备供给主入口不完整')
        print('PASS: 全部包含本地入口，其他应用仅含本地入口；已安装列表及图标正确。',flush=True)
        return
    if args.mode in ('open','open-twice'):
        require(value,appInstalled=True)
        opened=invoke(adb,'open_twice' if args.mode == 'open-twice' else 'open',output,app_id)
        if args.mode == 'open-twice': require(opened, startingDuring=True, duplicateBusy=True, startingAfter=False)
        if not opened.get('launchResult','').startswith('Command:'): raise DeviceError('应用未通过真实启动准备')
        print(opened['launchResult'],flush=True)
        return
    shared_ids = {entry['appId'] for entry in profiles if entry['packageName'] == profile['packageName']}
    def shared(result, installed):
        actual = set(result['installedApps']) & shared_ids
        if actual != (shared_ids if installed else set()): raise DeviceError('共包多入口索引不完整')
    if not value['appInstalled']:
        value = transaction(adb,output,'install',app_id)
        require(value,appInstalled=True)
    shared(value,True)
    if args.mode == 'cycle':
        others = set(value['installedApps']) & {entry['appId'] for entry in profiles} - shared_ids
        def preserve(result):
            if not others.issubset(set(result['installedApps'])): raise DeviceError('无关应用索引丢失')
            if hidden_ids & set(result['installedApps']): raise DeviceError('辅助入口在卸载/重装后错误显示')
        try:
            server('stop')
            removed=transaction(adb,output,'remove',app_id)
            require(removed,appInstalled=False);preserve(removed);shared(removed,False)
            offline=invoke(adb,'refresh',output,app_id)
            require(offline,catalogAvailable=True,appInstalled=False,terminalInstalled=True,terminalInstallable=False)
            if {row["desktopId"] for row in offline["discoverItems"]} != {row["desktopId"] for row in value["discoverItems"]}:
                raise DeviceError("离线时生效下载列表发生变化")
            preserve(offline)
        finally: server('start')
        online=invoke(adb,'refresh',output,app_id);require(online,catalogAvailable=True)
        installed=transaction(adb,output,'install',app_id)
        value = installed
        require(installed,appInstalled=True,terminalInstalled=True,terminalInstallable=False);preserve(installed);shared(installed,True)
    # 不复制个人文件，仅读受管来源配置与应用包元信息。
    root=f'files/linux/{version}/rootfs'
    source=adb.text(['shell','run-as',PACKAGE,'cat',root+'/etc/spatialdesktop/appcenter-source'])
    if source != 'file:///usr/local/share/spatialdesktop/appcenter/repos/'+load_config().get('appcenter.release_id')+'/repo':
        raise DeviceError('受管来源不封闭')
    policy = registry['entryPolicy']
    policy_desc = adb.text(['shell','run-as',PACKAGE,'cat',root+'/var/lib/pacman/local/'+policy['packageName']+'-'+policy['version']+'/desc'])
    if '%VERSION%\n'+policy['version']+'\n' not in policy_desc: raise DeviceError('共享入口包未安装')
    if hidden_ids & set(value['installedApps']): raise DeviceError('辅助入口错误显示为已安装应用')
    value=invoke(adb,'icon_audit',output,app_id);audit_icons(value)
    desktop_policy=json.loads(adb.text(['shell','run-as',PACKAGE,'cat',root+'/usr/share/spatialdesktop/appcenter/desktop-policy.json']))
    supplied_ids={row['desktopId'] for row in desktop_policy['suppliedEntries']}
    visible_ids={row['desktopId'] for row in profiles + policy['visibleEntries'] + value['discoverItems']}
    if any(row['desktopId'] in supplied_ids and row['desktopId'] not in visible_ids
           and row['desktopId'] not in value['otherItems'] for row in value['installedItems']):
        raise DeviceError('未收录入口混入官方分类')
    desc=adb.text(['shell','run-as',PACKAGE,'cat',root+'/var/lib/pacman/local/'+profile['packageName']+'-'+expected_version+'/desc'])
    if '%VERSION%\n'+expected_version+'\n' not in desc: raise DeviceError('实际安装版本不符')
    scope = '安装/列表刷新/离线卸载/缓存重装' if args.mode == 'cycle' else '项目候选已安装/实际来源与版本校验'
    print('PASS: '+scope+'；终端离线自带，应用保留供手测。',flush=True)

if __name__=='__main__':
    try:
        with (REPO_ROOT/'tmp/appcenter-device-gate.lock').open('a') as lock:
            try: fcntl.flock(lock,fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError: raise DeviceError('已有应用中心真机 Gate 正在运行；请等待结束')
            main()
    except (DeviceError,OSError,subprocess.CalledProcessError) as error:
        print('FAIL: '+str(error),file=sys.stderr);sys.exit(1)
