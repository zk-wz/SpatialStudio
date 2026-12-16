#!/usr/bin/env python3
"""修复并验证头显到应用中心的链路；不启动应用、不执行安装事务。"""
import argparse
import base64
import contextlib
import fcntl
import importlib.util
import json
from pathlib import Path
import shlex
import signal
import subprocess
import sys
import time
from urllib.parse import quote, urlsplit
import uuid

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT/'scripts'))
from lib.app_download import bundle_parts, local_download_path
from lib.device_common import Adb
from lib.project_config import load_config

STATE = ROOT/'tmp/appcenter-device'


class CurlError(RuntimeError):
    def __init__(self, scheme, code):
        super().__init__('头显访问'+scheme+'服务失败（curl='+str(code)+'）')
        self.retryable = code in (7, 28, 52, 55, 56)


def sections(cfg, role='all'):
    return [s for s, r in [('appcenter', 'catalog'), ('appcenter_files', 'files')]
            if s in cfg.data and role in ('all', r)]


def needs_usb(cfg, role='all'):
    return any(urlsplit(cfg.get(s+'.device_base_url')).hostname == '127.0.0.1' for s in sections(cfg, role))


def mappings(adb):
    return {parts[-2]: parts[-1] for line in adb.command(['reverse', '--list'], timeout=10).stdout.splitlines()
            if len(parts := line.split()) >= 3}


def relay_ports(cfg, *, check_only=False, restart=False):
    if 'loopback_relay_executable' not in cfg.data.get('windows', {}).get('network', {}):
        return {}
    script = str(ROOT/'AppCenterServer/scripts/windows-loopback.py')
    if restart:
        subprocess.run([sys.executable, script, 'stop'], check=True, capture_output=True, timeout=10)
    result = subprocess.run([sys.executable, script, 'status' if check_only else 'start'], capture_output=True, timeout=45)
    if result.returncode:
        raise RuntimeError('Windows到WSL回环转发未就绪；查看tmp/appcenter-windows-relay/relay.log')
    state = json.loads((ROOT/'tmp/appcenter-windows-relay/state.json').read_text())
    return dict(zip(state['configuration']['ports'], state['ports']))


def ensure_mappings(adb, cfg, selected, relay, *, check_only=False, force=False):
    existing = mappings(adb)
    changed = False
    for section in selected:
        url = urlsplit(cfg.get(section+'.device_base_url'))
        if url.hostname != '127.0.0.1': continue
        source = 'tcp:'+str(url.port or (443 if url.scheme == 'https' else 80))
        host_port = cfg.get(section+'.port')
        destination = 'tcp:'+str(relay.get(host_port, host_port))
        if existing.get(source) == destination and not force: continue
        if check_only: raise RuntimeError('USB反向端口缺失或目标已失效：'+source)
        if source in existing: adb.command(['reverse', '--remove', source], timeout=10)
        adb.command(['reverse', source, destination], timeout=10)
        changed = True
    return changed


class DeviceHttp:
    def __init__(self, adb, cfg, selected):
        self.adb, self.cfg, self.selected = adb, cfg, selected
        self.remote_ca = None

    def __enter__(self):
        available = self.adb.command(['shell', 'command', '-v', 'curl'], check=False, timeout=10)
        self.curl = available.stdout.strip()
        if available.returncode or not self.curl.startswith('/') or '\n' in self.curl:
            raise RuntimeError('头显缺少系统curl，不能将端口映射存在视为可达')
        if 'appcenter_files' in self.selected:
            self.remote_ca = '/data/local/tmp/spatialstudio-appcenter-'+uuid.uuid4().hex+'.pem'
            try:
                self.adb.command(['push', str(self.cfg.path_value('appcenter_files.tls_certificate')), self.remote_ca], timeout=15)
            except BaseException:
                self.__exit__(None, None, None)
                raise
        return self

    def __exit__(self, *_):
        if self.remote_ca:
            self.adb.command(['shell', 'rm', '-f', self.remote_ca], check=False, timeout=10)

    def get(self, url, *, limit=1024*1024, byte_range=None, headers=False):
        args = [self.curl, '--silent', '--show-error', '--fail', '--noproxy', '*',
                '--connect-timeout', '3', '--max-time', '8', '--max-filesize', str(limit), '--proto', '=http,https']
        if urlsplit(url).scheme == 'https' and self.remote_ca:
            args += ['--cacert', self.remote_ca]
        if byte_range: args += ['--range', byte_range]
        if headers: args += ['--include']
        # Windows adb shell expands LF to CRLF. Preserve the HTTP bytes and curl exit status.
        command = 'set -o pipefail; ' + shlex.join([*args, url]) + ' | base64'
        result = self.adb.command(['shell', command], check=False, binary=True, timeout=12)
        if result.returncode:
            raise CurlError(urlsplit(url).scheme, result.returncode)
        response = base64.b64decode(result.stdout)
        if len(response) > limit + (8192 if headers else 0): raise RuntimeError('服务响应超过检查上限')
        return response

    def health(self):
        for section in self.selected:
            body = self.get(self.cfg.get(section+'.device_base_url')+'/healthz', limit=4096)
            data = json.loads(body)
            expected = 'catalog' if section == 'appcenter' else 'local-files'
            if data.get('ready') is not True or data.get('role') != expected:
                raise RuntimeError('头显收到的服务健康响应不匹配：'+expected)

    def supply(self):
        if 'appcenter' not in self.selected: return
        release = self.cfg.get('appcenter.release_id')
        local = self.cfg.path_value('appcenter.data_dir')/'releases'/release
        if not (local/'catalog.json').exists():
            print('WARNING: 尚无所选应用目录；设备健康可达，应用供给未就绪', flush=True)
            return
        # Reuse catalog parsing and compare the device response bytes.
        sys.path.insert(0, str(ROOT/'AppCenterServer/server'))
        spec = importlib.util.spec_from_file_location('appcenter_catalog_verifier', ROOT/'AppCenterServer/server/service.py')
        verifier = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(verifier)
        catalog, _ = verifier.load_release(local, None)
        base = self.cfg.get('appcenter.device_base_url')+'/v1/releases/'+release
        for stem in ('catalog',):
            expected = local/('catalog.json' if stem == 'catalog' else stem)
            if self.get(base+'/'+stem) != expected.read_bytes(): raise RuntimeError('头显收到的应用目录与本机发布不匹配')
        if not catalog['apps']: return
        available = []
        if 'appcenter_files' in self.selected:
            storage = self.cfg.path_value('appcenter_files.data_dir')
            for row in catalog['files']:
                paths = [local_download_path(storage, part['urls'][0]) for part in bundle_parts(row)]
                if all(path is not None and path.is_file() for path in paths):
                    available.append(row)
        package = min(available, key=lambda row: row['size']) if available else catalog['files'][0]
        app = next(row for row in catalog['apps'] if row['packageName'] == package['packageName'])
        suffix = '/applications/'+quote(app['appId'], safe='')+'/'+quote(app['version'], safe='')+'/install'
        folder = local/'applications'/app['appId']/app['version']
        for ending, name in [('', 'install.json')]:
            if self.get(base+suffix+ending, limit=16384) != (folder/name).read_bytes():
                raise RuntimeError('头显收到的版本直链响应与目录发布不匹配')
        if not available: return
        part = bundle_parts(package)[0]
        url = part['urls'][0]
        origin = urlsplit(url)
        configured = urlsplit(self.cfg.get('appcenter_files.device_base_url'))
        if (origin.scheme, origin.netloc) != (configured.scheme, configured.netloc):
            raise RuntimeError('下载直链的文件origin与本机配置不匹配')
        result = self.get(url, limit=16384, byte_range='0-0', headers=True)
        head, separator, body = result.partition(b'\r\n\r\n')
        fields = {key.strip().lower(): value.strip() for line in head.split(b'\r\n')[1:]
                  if b':' in line for key, value in [line.split(b':', 1)]}
        if not separator or b' 206 ' not in head.split(b'\r\n')[0] or len(body) != 1:
            raise RuntimeError('HTTPS合集Range检查未返回206及1字节')
        if fields.get(b'content-range') != ('bytes 0-0/'+str(part['size'])).encode():
            raise RuntimeError('HTTPS合集Range大小与应用目录不匹配')
        print('设备应用目录、版本直链及HTTPS合集Range检查通过（1字节）', flush=True)


def ensure_connection(cfg, role='all', *, check_only=False, full=True):
    selected = sections(cfg, role)
    adb = Adb.connect(wait_seconds=5)
    if adb.serial.startswith('emulator-'): raise RuntimeError('此入口拒绝模拟器')
    relay = relay_ports(cfg, check_only=check_only) if needs_usb(cfg, role) else {}
    changed = ensure_mappings(adb, cfg, selected, relay, check_only=check_only)
    with DeviceHttp(adb, cfg, selected) as http:
        try:
            http.health()
        except CurlError as error:
            if check_only or not needs_usb(cfg, role) or not error.retryable: raise
            # Retry once even if --list claims the stale mapping exists.
            relay = relay_ports(cfg, restart=True)
            ensure_mappings(adb, cfg, selected, relay, force=True)
            http.health()
            changed = True
        if full or changed: http.supply()
    return changed


def write_state(**fields):
    part = STATE/'status.part'
    part.write_text(json.dumps(dict(checkedAt=int(time.time()), **fields)))
    part.replace(STATE/'status.json')


def watch(role):
    stopping = False
    def stop(*_):
        nonlocal stopping
        stopping = True
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    with (STATE/'watch.lock').open('w') as lock:
        try: fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError: raise SystemExit('USB链路守护已运行，不重复启动')
        status = json.loads((STATE/'status.json').read_text()) if (STATE/'status.json').exists() else {}
        healthy = True if status.get('ready') is True and time.time()-status.get('checkedAt', 0) < 30 else None
        delay = 5
        while not stopping:
            try:
                with connection_lock():
                    changed = ensure_connection(load_config(), role, full=healthy is not True)
                if healthy is not True or changed: print('USB链路可达；已检查并恢复所需映射', flush=True)
                write_state(ready=True)
                healthy, delay = True, 5
            except Exception as error:
                if healthy is not False: print('USB链路不可达；自动等待设备并重建，详情运行service.py start', flush=True)
                write_state(ready=False, error=type(error).__name__)
                healthy, delay = False, min(delay*2, 30)
            for _ in range(delay):
                if stopping: break
                time.sleep(1)


@contextlib.contextmanager
def connection_lock():
    STATE.mkdir(parents=True, exist_ok=True)
    with (STATE/'connection.lock').open('w') as lock:
        deadline = time.monotonic()+60
        while True:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except BlockingIOError:
                if time.monotonic() >= deadline: raise RuntimeError('USB链路正在恢复，等待锁超时')
                time.sleep(0.1)
        yield


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--role', choices=['catalog', 'files', 'all'], default='all')
    parser.add_argument('--check-only', action='store_true', help='检查真实可达性，不修复映射')
    parser.add_argument('--watch', action='store_true', help='持续恢复断连后的USB访问')
    parser.add_argument('--health-only', action='store_true', help='只检查实际健康访问，不读取供给或合集')
    args = parser.parse_args()
    STATE.mkdir(parents=True, exist_ok=True)
    if args.watch:
        watch(args.role)
        return
    try:
        with connection_lock(): ensure_connection(load_config(), args.role, check_only=args.check_only, full=not args.health_only)
    except Exception as error:
        write_state(ready=False, error=type(error).__name__)
        message = str(error) if isinstance(error, RuntimeError) else type(error).__name__
        raise SystemExit('USB链路检查失败：'+message)
    write_state(ready=True)
    print('device_ready=true；头显实际HTTP/HTTPS访问通过，未启动或安装应用', flush=True)


if __name__ == '__main__': main()
