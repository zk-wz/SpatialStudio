#!/usr/bin/env python3
"""Host-only MPRIS integration with actual GLib, a private D-Bus and replaceable owners."""
import contextlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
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
    proc = subprocess.Popen(argv, stdout=subprocess.PIPE)
    try:
        yield proc
    finally:
        if proc.poll() is None:
            proc.terminate()
        proc.wait(timeout=3)
        proc.stdout.close()


def exercise(work):
    endpoint = 'guest-mpris-test-' + uuid.uuid4().hex
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as server:
        server.bind('\0' + endpoint)
        server.listen()
        server.settimeout(5)
        with child([work / 'mpris', endpoint, str(os.getuid())]) as bridge:
            peer, _ = server.accept()
            with peer, peer.makefile('rb') as stream:
                peer.settimeout(5)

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
                    send(4, token, 460000, '/first'); until(position=460000)
                    send(3, token); until(caps=14)
                    send(5, token, 3); until(mode=3)
                    send(2, token); second = until(title='第二首'); assert second['track'] == '/second'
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
                        self.send_response(200); self.end_headers(); started.set()
                        release.wait(); self.wfile.write(b'cover')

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
                            release.set(); assert until(event='art', token=remote['token'])['bytes'] == b'cover'
                    finally:
                        release.set(); http.shutdown(); thread.join()
            assert bridge.wait(timeout=3) == 0


def main():
    if len(sys.argv) == 2:
        exercise(Path(sys.argv[1]))
        return
    scratch = ROOT / 'tmp'; scratch.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='mpris-', dir=scratch) as directory:
        work = Path(directory)
        sysroot = ROOT / 'tools/arch-arm-sysroot'
        libs = [subprocess.check_output(['cc', '-print-file-name=lib' + lib + '-2.0.so.0'], text=True).strip() for lib in ('gio', 'gobject', 'glib')]
        libs.append(subprocess.check_output(['cc', '-print-file-name=libcurl.so.4'], text=True).strip())
        for source, target in [('mpris.c', 'mpris'), ('test/player.c', 'player')]:
            subprocess.run(['cc', '-std=c11', '-O2', '-Wall', '-Wextra', '-Werror', '-I' + str(sysroot / 'usr/include/glib-2.0'),
                            '-I' + str(sysroot / 'usr/include/curl'),
                            '-I' + str(sysroot / 'usr/lib/glib-2.0/include'), str(ROOT / 'native/guest-media' / source), *libs, '-o', str(work / target)], check=True)
        subprocess.run(['dbus-run-session', '--', sys.executable, __file__, str(work)], check=True, timeout=20)
        print('MPRIS discovery, owner replacement, properties, seek, capabilities, modes and artwork PASS')


if __name__ == '__main__':
    main()
