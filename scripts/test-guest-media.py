#!/usr/bin/env python3
"""Shared bus helper on a private session bus with independent media and tray clients."""
import contextlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import uuid

ROOT = Path(__file__).resolve().parents[1]


@contextlib.contextmanager
def child(argv):
    proc = subprocess.Popen(argv, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    try:
        yield proc
    finally:
        if proc.poll() is None:
            proc.terminate()
        proc.wait(timeout=3)
        proc.stdin.close()
        proc.stdout.close()


def same_process(control, peer):
    def pid(sock):
        return struct.unpack('3i', sock.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))[0]
    assert pid(control) == pid(peer)


@contextlib.contextmanager
def listener():
    endpoint = 'guest-bus-test-' + uuid.uuid4().hex
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as server:
        server.bind('\0' + endpoint)
        server.listen()
        server.settimeout(5)
        yield server, endpoint


@contextlib.contextmanager
def attach(control, server, endpoint, magic):
    control.sendall(magic + bytes([len(endpoint)]) + endpoint.encode())
    peer, _ = server.accept()
    with peer:
        same_process(control, peer)
        peer.settimeout(5)
        yield peer


def ping(control):
    with listener() as (server, endpoint), attach(control, server, endpoint, b'SBP1') as probe:
        assert probe.recv(4, socket.MSG_WAITALL) == b'SBP1'
        return probe.recv(1)


def exercise_media(work, control):
    with listener() as (server, endpoint):
        with attach(control, server, endpoint, b'SMP1') as peer:
            with peer.makefile('rb') as stream:

                def fields(fmt):
                    fmt = '>' + fmt
                    return struct.unpack(fmt, stream.read(struct.calcsize(fmt)))

                def string():
                    return stream.read(fields('I')[0]).decode()

                def receive():
                    kind, token = fields('BI')
                    if kind == 2:
                        return {'event': 'removed', 'token': token}
                    if kind == 4:
                        position, time = fields('qq')
                        return {'event': 'seeked', 'token': token, 'position': position, 'time': time}
                    if kind == 3:
                        rev, size = fields('II')
                        return {'event': 'art', 'bytes': stream.read(size), 'token': token, 'rev': rev}
                    assert kind == 1
                    values = dict(zip(('name', 'identity', 'track', 'title', 'artist', 'album'), (string() for _ in range(6))))
                    values.update(zip(('duration', 'position', 'time', 'rate', 'caps', 'mode', 'modes', 'rev'), fields('qqqdIIII')))
                    return dict(values, token=token, event='player')

                def until(**expected):
                    while True:
                        event = receive()
                        if all(event.get(k) == v for k, v in expected.items()):
                            return event

                def send(kind, token, number=0, track=''):
                    text = track.encode()
                    peer.sendall(struct.pack('>BIQI', kind, token, number, len(text)) + text)

                assert fields('I') == (0x534D5031,)
                with child([work / 'player', 'data:image/png;base64,AQID']) as player:
                    assert player.stdout.readline() == b'ready\n'
                    initial = until(identity='Real bus fixture', title='第一首')
                    token = initial['token']
                    assert initial['artist'] == 'A, B' and initial['duration'] == 60000000 and initial['rate'] == 1.25
                    assert initial['caps'] == 30 and initial['modes'] == 9  # No Previous; read-only LoopStatus.
                    send(6, token, initial['rev']); assert until(event='art', token=token)['bytes'] == bytes([1, 2, 3])
                    with child([work / 'player', '', '--stall']) as slow:
                        assert slow.stdout.readline() == b'ready\n'
                        other = until(name='org.mpris.MediaPlayer2.Slow')['token']
                        send(2, other)
                        assert slow.stdout.readline() == b'blocked\n'
                        # Another owner's method is waiting for input. This seek must
                        # arrive before the blocked D-Bus call's two-second timeout.
                        peer.settimeout(1)
                        send(4, token, 33000, '/first')
                        until(event='seeked', token=token, position=33000)
                        peer.settimeout(5)
                        slow.stdin.write(b'\n'); slow.stdin.flush()
                        until(token=other, title='第二首')
                    until(event='removed', token=other)
                    send(4, token, 460000, '/first'); until(position=460000)
                    send(3, token); until(caps=14)
                    send(5, token, 3); until(mode=3)
                    send(2, token); second = until(title='第二首'); assert second['track'] == '/second'
                    assert second['rev'] != initial['rev']
                    send(6, token, initial['rev']); send(6, token, second['rev'])
                    assert until(event='art', token=token)['rev'] == second['rev']
                until(event='removed', token=token)
                # A replacement with the same well-known name and reused track path must not receive old commands.
                with child([work / 'player', 'file:///etc/hosts']) as replacement:
                    assert replacement.stdout.readline() == b'ready\n'
                    replaced = until(title='第一首'); new = replaced['token']; assert new != token
                    send(2, token); send(4, new, 11000, '/first'); until(event='seeked', token=new, position=11000)
                    send(6, new, replaced['rev']); assert until(event='art', token=new)['bytes'] == b''
                until(event='removed', token=new)
                started, release = threading.Event(), threading.Event()

                class Cover(BaseHTTPRequestHandler):
                    def do_GET(self):
                        if self.path == '/oversize':
                            self.send_response(200); self.end_headers()
                            # No Content-Length: exercise the actual write budget.
                            block = bytes(16 * 1024)
                            try:
                                for _ in range(1024):
                                    self.wfile.write(block)
                                self.wfile.write(b'x')
                            except (BrokenPipeError, ConnectionResetError):
                                pass
                            return
                        if self.path == '/file':
                            self.send_response(302); self.send_header('Location', 'file:///etc/hosts')
                            self.end_headers(); return
                        self.send_response(200); self.end_headers(); started.set()
                        release.wait()
                        try:
                            self.wfile.write(b'cover')
                        except (BrokenPipeError, ConnectionResetError):
                            pass

                    def log_message(self, *args):
                        pass

                with ThreadingHTTPServer(('127.0.0.1', 0), Cover) as http:
                    thread = threading.Thread(target=http.serve_forever, daemon=True); thread.start()
                    try:
                        with child([work / 'player', f'http://127.0.0.1:{http.server_port}/album']) as online:
                            assert online.stdout.readline() == b'ready\n'
                            remote = until(title='第一首'); send(6, remote['token'], remote['rev']); assert started.wait(2)
                            # The download is still blocked; control and Seeked must not wait for it.
                            send(4, remote['token'], 12000, '/first'); until(position=12000)
                            assert ping(control) == b'\1'
                            release.set(); assert until(event='art', token=remote['token'])['bytes'] == b'cover'
                            started.clear(); release.clear()
                            send(6, remote['token'], remote['rev']); assert started.wait(2)
                            send(2, remote['token'])
                            updated = until(token=remote['token'], title='第二首')
                            release.set()
                            send(6, updated['token'], updated['rev'])
                            latest = until(event='art', token=remote['token'])
                            assert latest['rev'] == updated['rev'] and latest['bytes'] == b'cover'
                        until(event='removed', token=remote['token'])
                        for path in ('oversize', 'file'):
                            with child([work / 'player', f'http://127.0.0.1:{http.server_port}/{path}']) as restricted:
                                assert restricted.stdout.readline() == b'ready\n'
                                blocked = until(title='第一首')
                                send(6, blocked['token'], blocked['rev'])
                                assert until(event='art', token=blocked['token'])['bytes'] == b''
                            until(event='removed', token=blocked['token'])
                    finally:
                        release.set(); http.shutdown(); thread.join()


def exercise_tray(work, control):
    with listener() as (server, endpoint):
        with attach(control, server, endpoint, b'SST1') as peer:
            with peer.makefile('rb') as stream:
                assert stream.read(4) == b'SST1'

                def text():
                    return stream.read(struct.unpack('>I', stream.read(4))[0]).decode()

                def update(app, title, flags):
                    while True:
                        kind, token, pid, actions = struct.unpack('>BIIB', stream.read(10))
                        assert kind == 1 and pid == app.pid
                        label, identifier = text(), text()
                        assert identifier == 'indicator'
                        if label == title and actions == flags:
                            return token

                def send(action, token):
                    peer.sendall(struct.pack('>BI', action, token))

                with child([work / 'tray-fixture']) as app:
                    token = update(app, 'Indicator', 3)
                    assert app.stdout.readline() == b'registered\n'
                    with listener() as (server2, name), attach(control, server2, name, b'SMP1') as media:
                        assert media.recv(4, socket.MSG_WAITALL) == b'SMP1'
                        with child([work / 'player', '']) as player:
                            assert player.stdout.readline() == b'ready\n'
                            assert media.recv(1) == b'\1'
                            media.sendall(b'\x02')  # Partial command must not stall the other clients.
                            assert ping(control) == b'\1'
                            # Existing connections live on, but a new authentication must fail.
                            (work / 'bus').rename(work / 'held')
                            try:
                                assert ping(control) == b'\0'
                                peer.settimeout(1)
                                send(1, token)
                                assert update(app, 'Visible', 3) == token
                                assert app.stdout.readline() == b'shown\n'
                            finally:
                                (work / 'held').rename(work / 'bus')
                                peer.settimeout(5)
                    assert ping(control) == b'\1'
                    send(2, token)
                    assert app.stdout.readline() == b'quit\n'
                    assert update(app, 'Visible', 1) == token
                    # A disabled Quit must not signal the process. Show now uses Activate.
                    send(2, token); send(1, token)
                    assert app.stdout.readline() == b'Activate\n'
                    assert update(app, 'Visible', 1) == token
                    assert update(app, 'Visible', 1) == token
                assert struct.unpack('>BI', stream.read(5)) == (2, token)
                with child([work / 'tray-fixture']) as replacement:
                    current = update(replacement, 'Indicator', 3)
                    assert current != token and replacement.stdout.readline() == b'registered\n'
                    send(2, token); send(1, current)
                    assert replacement.stdout.readline() == b'shown\n'


def exercise(work):
    with listener() as (server, endpoint):
        with child([work / 'mpris', endpoint, str(os.getuid() + 1)]) as mismatch:
            peer, _ = server.accept()
            with peer:
                assert mismatch.wait(timeout=3) == 4 and peer.recv(1) == b''
        with child([work / 'mpris', endpoint, str(os.getuid())]) as bridge:
            control, _ = server.accept()
            with control:
                control.settimeout(5)
                assert control.recv(4, socket.MSG_WAITALL) == b'SBC1'
                exercise_tray(work, control)
                exercise_media(work, control)
                assert ping(control) == b'\1'
            assert bridge.wait(timeout=3) == 0


def build(work):
    sysroot = ROOT / 'tools/arch-arm-sysroot'
    env = os.environ.copy()
    libs = []
    # The builder can have runtime libraries without the development .pc files.
    for name in ('gio', 'gobject', 'glib', 'curl'):
        library = name if name == 'curl' else name + '-2.0'
        soname = 'lib' + library + ('.so.4' if name == 'curl' else '.so.0')
        path = Path(subprocess.check_output(['cc', '-print-file-name=' + soname], text=True).strip())
        (work / ('lib' + library + '.so')).symlink_to(path)
        if name != 'curl':
            libs.append(str(path))
            key = 'SYSTEM_DEPS_' + name.upper() + '_2_0_'
            env[key + 'NO_PKG_CONFIG'] = '1'
            env[key + 'LIB'] = library
            env[key + 'SEARCH_NATIVE'] = str(work)
    subprocess.run(['cc', '-std=c11', '-O2', '-Wall', '-Wextra', '-Werror',
                    '-I' + str(sysroot / 'usr/include/glib-2.0'),
                    '-I' + str(sysroot / 'usr/lib/glib-2.0/include'),
                    str(ROOT / 'native/guest-media/test/player.c'), *libs, '-o', str(work / 'player')], check=True)
    built = subprocess.run(['cargo', 'build', '--locked', '-p', 'guest-media', '--features', 'service',
                            '--bin', 'mpris', '--example', 'tray-fixture', '--message-format=json-render-diagnostics'],
                           cwd=ROOT / 'native', env=env, text=True, stdout=subprocess.PIPE, check=True)
    for line in built.stdout.splitlines():
        message = json.loads(line)
        if message.get('executable'):
            (work / message['target']['name']).symlink_to(message['executable'])


def main():
    if len(sys.argv) == 2:
        work = Path(sys.argv[1])
        with child(['dbus-daemon', '--session', '--nofork', '--nopidfile', '--print-address=1',
                    '--address=unix:path=' + str(work / 'bus')]) as daemon:
            os.environ['DBUS_SESSION_BUS_ADDRESS'] = daemon.stdout.readline().decode().strip()
            exercise(work)
        return
    scratch = ROOT / 'tmp'; scratch.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='mpris-', dir=scratch) as directory:
        work = Path(directory)
        build(work)
        subprocess.run([sys.executable, __file__, str(work)], check=True, timeout=25)
        print('Shared PID, independent media and tray, fresh Ping, owner changes, controls and covers PASS')


if __name__ == '__main__':
    main()
