#!/usr/bin/env python3
"""Debug 本机文件管理 Gate：在产品 UID 下只使用独立的合成测试文件。

保留已安装 APK/rootfs，临时改变并恢复所有文件授权，通过进程重启验证文件保留。
请先保存并关闭用户应用。当前 Linux 环境需要已有 /usr/bin/python；不会联网安装。
"""
from __future__ import annotations

import json
import hashlib
import argparse
import re
import shlex
import uuid
from pathlib import Path

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT, RUNTIME_SERVICE, wait_until


GUEST = r'''
import errno, json, os, shutil, sys
from pathlib import Path
token, phase = sys.argv[1:]
name = '.spatialstudio-file-gate-' + token
home = Path('/home/spatialdesktop')
shared = Path('/mnt/shared')
document = shared / 'Documents' / name
download = shared / 'Download' / name
picture = shared / 'Pictures' / name
result = {'phase': phase, 'checks': []}
step = 'host_root'
def passed(check):
    result['checks'].append(check)
try:
    assert os.getuid() == 1000
    result['guestUid'] = os.getuid()
    assert Path('/mnt/android/system').is_dir()
    assert Path('/mnt/android/etc').is_dir()
    try:
        os.listdir('/mnt/android/data/system')
        raise AssertionError('restricted directory unexpectedly readable')
    except OSError as error:
        assert error.errno in (errno.EACCES, errno.EPERM)
    passed('host_root_and_restricted_directory')
    source = document / 'host.txt'
    if phase == 'denied':
        for operation in ('read', 'write'):
            step = 'revoked_' + operation
            try:
                if operation == 'read':
                    source.read_bytes()
                else:
                    with source.open('ab') as stream:
                        stream.write(b'synthetic-forbidden')
                raise AssertionError('revoked access unexpectedly succeeded: ' + operation)
            except OSError as error:
                result['deniedErrno'] = error.errno
                assert error.errno in (errno.EACCES, errno.EPERM)
        passed('revoked_read_and_write')
    elif phase == 'allowed':
        step = 'host_to_guest'
        assert source.read_bytes() == b'synthetic-host'
        passed('host_to_guest')
        for prefix in ('/mnt/android/sdcard', '/mnt/android/storage/self/primary', '/mnt/android/storage/emulated/0'):
            step = 'absolute_storage_alias'
            assert (Path(prefix) / 'Documents' / name / 'host.txt').read_bytes() == b'synthetic-host'
        passed('absolute_storage_aliases')
        created = document / '测试 文件.txt'
        step = 'file_operations'
        created.write_bytes(b'synthetic-guest')
        with created.open('ab') as stream:
            stream.write(b'-edited')
        shutil.copyfile(created, download / 'copy.txt')
        shutil.move(str(created), str(picture / 'moved.txt'))
        doomed = download / 'delete.txt'
        doomed.write_bytes(b'synthetic-delete')
        doomed.unlink()
        shutil.copyfile(source, home / (name + '.local'))
        passed('create_edit_copy_move_delete_and_private_copy')
    elif phase == 'restarted':
        step = 'restart'
        assert (picture / 'moved.txt').read_bytes() == b'synthetic-guest-edited'
        assert (download / 'copy.txt').read_bytes() == b'synthetic-guest-edited'
        assert (home / (name + '.local')).read_bytes() == b'synthetic-host'
        passed('session_restart_persistence')
    else:
        raise AssertionError('unknown phase')
    result['result'] = 'ok'
except Exception as error:
    result['result'] = 'error'
    result['errorType'] = type(error).__name__
    result['failedStep'] = step
(home / (name + '-' + phase + '.json')).write_text(json.dumps(result))
'''


def main() -> int:
    argparse.ArgumentParser(description=__doc__).parse_args()
    adb = Adb.connect()
    dump = adb.package_dump()
    if 'DEBUGGABLE' not in dump or 'android.permission.MANAGE_EXTERNAL_STORAGE' not in dump:
        raise DeviceError('需要已安装声明所有文件访问权限的 Debug APK')
    rootfs = json.loads(adb.shell(f'run-as {PACKAGE} cat files/linux/rootfs-state.json'))['rootfsVersion']
    if not re.fullmatch(r'[A-Za-z0-9_.-]+', rootfs):
        raise DeviceError('无效的已安装 rootfs 版本')
    interpreter = f'files/linux/{rootfs}/rootfs/usr/bin/python'
    if adb.command(['shell', shlex.join(['run-as', PACKAGE, 'test', '-x', interpreter])], check=False).returncode != 0:
        raise DeviceError('当前 Linux 环境缺少 /usr/bin/python；未更改文件授权')
    token = uuid.uuid4().hex
    name = '.spatialstudio-file-gate-' + token
    directory = REPO_ROOT / 'tmp' / 'file-access-gate' / token
    directory.mkdir(parents=True)
    source = directory / 'guest.py'
    source.write_text(GUEST, encoding='utf-8')
    fixture = directory / 'host.txt'
    fixture.write_bytes(b'synthetic-host')
    remote = '/data/local/tmp/' + name + '.py'
    private = 'files/linux/home/' + name + '.py'
    original = adb.shell(f'appops get --uid {PACKAGE} MANAGE_EXTERNAL_STORAGE')
    match = re.search(r'MANAGE_EXTERNAL_STORAGE:\s*(allow|ignore|deny|default|foreground)', original)
    if not match:
        raise DeviceError('无法确认原文件授权状态；未更改权限')
    original_mode = match.group(1)
    folders = [f'/sdcard/{folder}/{name}' for folder in ('Documents', 'Download', 'Pictures')]
    created_folders: list[str] = []
    report: dict = {'schemaVersion': 1, 'originalMode': original_mode, 'phases': []}

    def private_text(path: str) -> str:
        return adb.shell(shlex.join(['run-as', PACKAGE, 'cat', path]), check=False)

    def state() -> dict:
        request = 'files-' + uuid.uuid4().hex
        adb.shell(shlex.join(['content', 'call', '--uri', f'content://{PACKAGE}.device-debug',
                              '--method', 'file_access_state', '--extra', 'request_id:s:' + request]))
        path = 'cache/device-debug/' + request + '.json'
        try:
            body = wait_until(lambda: private_text(path).startswith('{') and private_text(path), 15)
            if not body:
                raise DeviceError('产品授权状态查询超时')
            return json.loads(body)
        finally:
            adb.shell(shlex.join(['run-as', PACKAGE, 'rm', '-f', path]), check=False)

    def permission(mode: str, expected: bool) -> None:
        adb.shell(f'appops set --uid {PACKAGE} MANAGE_EXTERNAL_STORAGE {mode}')
        # Android may kill/remount the UID when its storage app-op changes.
        # Restore the actual foreground entry before querying/starting services.
        adb.start_app()
        if state().get('granted') is not expected:
            raise DeviceError('Environment 授权状态与测试 app-op 不一致')

    def run(phase: str) -> dict:
        path = 'files/linux/home/' + name + '-' + phase + '.json'
        adb.shell(shlex.join(['run-as', PACKAGE, 'rm', '-f', path]))
        adb.start_service(RUNTIME_SERVICE, f'{PACKAGE}.action.service.LAUNCH_ARGV',
                          ['--esa', 'argv', f'/usr/bin/python,/home/spatialdesktop/{name}.py,{token},{phase}'])
        body = wait_until(lambda: private_text(path).startswith('{') and private_text(path), 60)
        if not body:
            raise DeviceError('Guest 文件操作回执超时：' + phase)
        outcome = json.loads(body)
        report['phases'].append(outcome)
        if outcome.get('result') != 'ok':
            raise DeviceError('Guest 文件操作失败：' + json.dumps(outcome))
        return outcome

    try:
        adb.start_app()
        for folder in folders:
            # mkdir without -p refuses an existing entry; never remove a foreign tree.
            adb.shell(shlex.join(['mkdir', folder]))
            created_folders.append(folder)
        adb.command(['push', str(fixture), folders[0] + '/host.txt'])
        adb.command(['push', str(source), remote])
        adb.shell(shlex.join(['run-as', PACKAGE, 'cp', remote, private]))
        permission('ignore', False)
        run('denied')
        permission('allow', True)
        run('allowed')
        for folder, file in ((folders[1], 'copy.txt'), (folders[2], 'moved.txt')):
            digest = adb.shell(shlex.join(['sha256sum', folder + '/' + file])).split()[0]
            if digest != hashlib.sha256(b'synthetic-guest-edited').hexdigest():
                raise DeviceError('宿主未观察到 Guest 保存的文件')
        for path in (folders[0] + '/测试 文件.txt', folders[1] + '/delete.txt'):
            if adb.command(['shell', shlex.join(['test', '-e', path])], check=False).returncode == 0:
                raise DeviceError('移动/删除的宿主后置条件失败')
        permission('ignore', False)
        run('denied')
        permission('allow', True)
        adb.launch_app()
        run('restarted')
        report['result'] = 'ok'
    except Exception:
        report['result'] = 'error'
        raise
    finally:
        restored = adb.command(['shell', f'appops set --uid {PACKAGE} MANAGE_EXTERNAL_STORAGE {original_mode}'], check=False)
        report['permissionRestored'] = restored.returncode == 0
        if restored.returncode == 0:
            report['restoredMode'] = original_mode
            try:
                adb.start_app()
                report['finalGranted'] = state().get('granted')
            except DeviceError:
                report['finalStateUnconfirmed'] = True
        for folder in created_folders:
            adb.shell(shlex.join(['rm', '-rf', folder]), check=False)
        own_files = [private, 'files/linux/home/' + name + '.local'] + [
            'files/linux/home/' + name + '-' + phase + '.json' for phase in ('allowed', 'denied', 'restarted')]
        adb.shell(shlex.join(['run-as', PACKAGE, 'rm', '-f', *own_files]), check=False)
        adb.shell(shlex.join(['rm', '-f', remote]), check=False)
        source.unlink()
        fixture.unlink()
        if restored.returncode != 0 or report.get('finalStateUnconfirmed'):
            report['result'] = 'error'
        (directory / 'report.json').write_text(json.dumps(report, ensure_ascii=False, indent=2))
        if restored.returncode != 0:
            raise DeviceError('无法恢复原文件权限，请检查系统授权状态')
        if report.get('finalStateUnconfirmed'):
            raise DeviceError('原 app-op 已恢复，产品授权状态尚未确认')
    print('Debug 本机文件 Gate 通过：授权/撤销、目录别名、双向读写、复制/移动/删除和会话重启。')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
