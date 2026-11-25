#!/usr/bin/env python3
"""Debug 真机窗口名称回归：只关闭本轮新建窗口，保留原有窗口与用户文件。"""
import argparse
import uuid
import base64
import json
import shlex
import sys
import time
from datetime import datetime
from pathlib import Path

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT, RUNTIME_SERVICE, ensure_rootfs, wait_until
from lib.window_debug import debug_request, debug_windows
from appcenter_device_gate import invoke


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--display-only', action='store_true', help='仅验证共享空间显示、复用和失效窗口拒绝')
    args = parser.parse_args()
    adb = Adb.connect()
    if adb.serial.startswith('emulator-') or 'DEBUGGABLE' not in adb.package_dump():
        raise DeviceError('此 Gate 只接受真机 Debug APK')
    adb.start_app()
    version = ensure_rootfs(adb)
    output = REPO_ROOT/'tmp'/('window-names-'+datetime.now().strftime('%Y%m%d-%H%M%S'))
    output.mkdir()
    original = {w['windowId'] for w in debug_windows(adb)}
    owned = set()
    checks = []
    _, guest_home, home = adb.guest_account()
    desktop = home+'/.local/share/applications/org.spatialstudio.name-test.desktop'
    child_script = home+'/.cache/window-names-gate.sh'

    def check(name, condition):
        checks.append({'name': name, 'passed': bool(condition)})
        print(('PASS: ' if condition else 'FAIL: ')+name, flush=True)
        if not condition:
            raise DeviceError(name)

    def private_write(path, content):
        # adb shell preserves the remote test's exit code; do not overwrite even a test-named file.
        probe = adb.command(['shell',shlex.join(['run-as',PACKAGE,'sh','-c','test -e '+shlex.quote(path)+' || test -L '+shlex.quote(path)])],check=False)
        if probe.returncode == 0:
            raise DeviceError('测试路径已存在，拒绝覆盖')
        encoded = base64.b64encode(content.encode()).decode()
        command = 'mkdir -p '+shlex.quote(str(Path(path).parent))+' && printf %s '+shlex.quote(encoded)+' | base64 -d > '+shlex.quote(path)
        adb.shell(shlex.join(['run-as',PACKAGE,'sh','-c',command]))

    def launch(argv):
        if any(',' in arg for arg in argv): raise DeviceError('不支持含逗号的测试 argv')
        adb.start_app()
        adb.start_service(RUNTIME_SERVICE,'com.zkwz.spatialstudio.action.service.LAUNCH_ARGV',['--esa','argv',','.join(argv)])

    def find(predicate):
        windows = debug_windows(adb)
        target = next((w for w in windows if w['windowId'] not in original and w['surfaceValid'] and predicate(w)),None)
        if target is not None: owned.add(target['windowId'])
        return target

    def await_window(predicate):
        result = wait_until(lambda: find(predicate),30,interval=.5)
        if result is None: raise DeviceError('窗口及名称未在期限内就绪')
        return result

    def task_has(label):
        return 'label="'+label+'"' in adb.shell('dumpsys activity activities')

    def close(window):
        adb.start_app()
        adb.start_service(RUNTIME_SERVICE,'com.zkwz.spatialstudio.action.service.CLOSE_WINDOW',['--es','window_id',window['windowId']])
        check('关闭后名称记录移除',wait_until(lambda: all(w['windowId'] != window['windowId'] for w in debug_windows(adb)),15,interval=.5))
        owned.discard(window['windowId'])

    def show(window):
        adb.start_app()
        before_ids = {w['windowId'] for w in debug_windows(adb)}
        shown = debug_request(adb, 'show-window', window['windowId'])
        check('显示请求已发送且真实Android窗口获得焦点', shown.get('requested') and shown.get('focused'))
        check('原窗口tag/generation/peer保持', all(shown.get(key) for key in ('sameWindow', 'sameTag', 'sameGeneration', 'samePeer')))
        check('显示不会新增Linux窗口', before_ids == {w['windowId'] for w in debug_windows(adb)})
        return shown

    created_files = []
    try:
        if args.display_only:
            prefix = 'Display-' + uuid.uuid4().hex[:8]
            launch(['/usr/bin/foot', '--title=' + prefix + '-A', '/usr/bin/sleep', '180'])
            a = await_window(lambda w: w['title'] == prefix + '-A')
            launch(['/usr/bin/foot', '--title=' + prefix + '-B', '/usr/bin/sleep', '180'])
            b = await_window(lambda w: w['title'] == prefix + '-B')
            show(a); show(b); show(a)
            unknown = debug_request(adb, 'show-window', 'win-' + str(uuid.uuid4()))
            check('失效WindowId拒绝并通过产品反馈提示', not unknown.get('requested') and unknown.get('feedback') == '无法显示窗口，请稍后重试')
            close(a); close(b)
            rejected = debug_request(adb, 'show-window', a['windowId'])
            check('已关闭窗口拒绝且不重建', not rejected.get('requested') and a['windowId'] not in {w['windowId'] for w in debug_windows(adb)})
            return
        private_write(desktop,'[Desktop Entry]\nType=Application\nName=自行安装测试应用\nExec=/usr/local/bin/guest-window-probe metadata\nNoDisplay=true\n')
        created_files.append(desktop)
        invoke(adb,'refresh',output,'org.xfce.mousepad')
        launch(['/usr/local/bin/guest-window-probe','metadata'])
        metadata = await_window(lambda w: w['appId']=='org.spatialstudio.name-test' and w['title']=='Metadata final' and w['nameSource']=='desktop-app-id')
        check('晚设 app_id + 最后一次标题 + NoDisplay 本地应用命名',metadata['displayLabel']=='自行安装测试应用 · Metadata final')
        check('动态名称传入真实 Android Task',wait_until(lambda: task_has(metadata['displayLabel']),10))
        recreated=debug_request(adb,'recreate-window-activity',metadata['windowId'],timeout=20)
        check('Activity 重建后新的 Surface 已就绪',recreated['result']=='ok' and recreated.get('surfaceRecreated') is True)
        metadata = await_window(lambda w: w['windowId']==metadata['windowId'] and w['displayLabel']=='自行安装测试应用 · Metadata final')
        check('Activity/Surface 重建后名称和窗口保留',task_has(metadata['displayLabel']))
        adb.start_service(RUNTIME_SERVICE,'com.zkwz.spatialstudio.action.service.RESIZE_WINDOW',['--es','window_id',metadata['windowId'],'--ei','width','1280','--ei','height','720'])
        check('窗口 resize 后名称保留',await_window(lambda w: w['windowId']==metadata['windowId'] and w['width']==1280 and w['height']==720)['displayLabel']==metadata['displayLabel'])
        close(metadata)
        launch(['/usr/local/bin/guest-window-probe','orient'])
        executable=await_window(lambda w: w['appId']=='com.zkwz.spatialstudio.testprobe' and w['title']=='probe-win-a')
        check('Wayland peer 进程匹配本地 Exec 名称',executable['nameSource']=='desktop-executable' and executable['displayLabel']=='自行安装测试应用 · probe-win-a' and task_has(executable['displayLabel']))
        close(executable)
        adb.shell(shlex.join(['run-as',PACKAGE,'rm',desktop])); created_files.remove(desktop)
        invoke(adb,'refresh',output,'org.xfce.mousepad')

        launch(['/usr/bin/foot','--app-id=com.zkwz.spatialstudio.terminal','--title=Name-A','/usr/bin/sleep','180'])
        a=await_window(lambda w: w['title']=='Name-A' and w['displayLabel']=='终端 · Name-A')
        launch(['/usr/bin/foot','--app-id=com.zkwz.spatialstudio.terminal','--title=Name-B','/usr/bin/sleep','180'])
        b=await_window(lambda w: w['title']=='Name-B' and w['displayLabel']=='终端 · Name-B')
        check('同应用不同窗口 Task 名称独立',task_has(a['displayLabel']) and task_has(b['displayLabel']))
        show(a)
        check('显示后两个名称仍独立',task_has(a['displayLabel']) and task_has(b['displayLabel']))
        close(a);close(b)

        invoke(adb,'open',output,'org.xfce.mousepad')
        app=await_window(lambda w: w['displayLabel'].startswith('Mousepad') or w['displayLabel'].startswith('文本编辑器'))
        check('应用中心真实启动名称',app['nameSource'] in ('launch','desktop-app-id','desktop-executable') and task_has(app['displayLabel']))
        close(app)
        invoke(adb,'open',output,'vim')
        vim=await_window(lambda w: w['displayLabel'].startswith('Vim') and w['nameSource']=='launch')
        check('应用中心 Terminal=true 显式名称保留',task_has(vim['displayLabel']))
        close(vim)
        private_write(child_script,'#!/bin/bash\nexec /usr/local/bin/guest-window-probe orient\n')
        created_files.append(child_script)
        launch(['/usr/bin/foot','--app-id=com.zkwz.spatialstudio.terminal','--title=Parent-terminal','/usr/bin/bash',guest_home+'/.cache/window-names-gate.sh'])
        await_window(lambda w: w['title']=='Parent-terminal' and w['appId']=='com.zkwz.spatialstudio.terminal')
        compiled=await_window(lambda w: w['appId']=='com.zkwz.spatialstudio.testprobe' and w['title']=='probe-win-a')
        check('终端派生独立应用不继承终端名称',compiled['displayLabel']=='probe-win-a' and task_has(compiled['displayLabel']))
        close(compiled)
    finally:
        # Only controlled test windows: never use stop-session or close a pre-existing window.
        for wid in owned:
            adb.start_service(RUNTIME_SERVICE,'com.zkwz.spatialstudio.action.service.CLOSE_WINDOW',['--es','window_id',wid])
        for path in created_files:
            adb.shell(shlex.join(['run-as',PACKAGE,'rm',path]),check=False)
        if not args.display_only: invoke(adb,'refresh',output,'org.xfce.mousepad')
        (output/'report.json').write_text(json.dumps({'checks':checks,'preexistingWindowCount':len(original)},ensure_ascii=False,indent=2)+'\n')
        print('证据：'+str(output.relative_to(REPO_ROOT)),flush=True)


if __name__=='__main__':
    try: main()
    except (DeviceError,OSError) as error:
        print('FAIL: '+str(error),file=sys.stderr)
        sys.exit(1)
