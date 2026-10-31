#!/usr/bin/env python3
"""Exercise the production GIO worker with isolated XDG data, defaults and real monitors."""
import os
from pathlib import Path
import socket
import struct
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
HEADER = 0x53464131

def main():
    with tempfile.TemporaryDirectory(prefix='file-associations-', dir=ROOT / 'tmp') as directory:
        work = Path(directory)
        sysroot = ROOT / 'tools/arch-arm-sysroot'
        binary = work / 'service'
        # The public GLib declarations are platform-independent for these 64-bit Linux APIs.
        # Link the host GLib implementation; ARM/PRoot remains a separate device check.
        libraries = [Path(subprocess.check_output(['cc', '-print-file-name='+f'lib{name}-2.0.so.0'], text=True).strip()) for name in ['gio', 'gobject', 'glib']]
        if not all(p.is_file() for p in libraries):
            raise RuntimeError('host GLib libraries unavailable')
        subprocess.run(['cc', '-std=c11', '-O2', '-Wall', '-Wextra', '-Werror',
                        '-I'+str(sysroot / 'usr/include/glib-2.0'), '-I'+str(sysroot / 'usr/lib/glib-2.0/include'),
                        '-I'+str(sysroot / 'usr/include/gio-unix-2.0'), str(ROOT / 'native/file-associations/service.c'),
                        *map(str, libraries), '-o', str(binary)], check=True)
        apps = work / 'data/applications'; apps.mkdir(parents=True)
        config = work / 'config'; config.mkdir()
        sample = work / 'sample.txt'; sample.touch()
        def desktop(name):
            (apps / name).write_text('[Desktop Entry]\nType=Application\nName=Fixture\nExec=/bin/true %U\nMimeType=text/plain;\n')
        desktop('fixture-first.desktop')
        env = dict(os.environ, HOME=str(work), XDG_CONFIG_HOME=str(config), XDG_DATA_HOME=str(work / 'data'),
                   XDG_DATA_DIRS='/usr/share', XDG_CACHE_HOME=str(work / 'cache'), XDG_CURRENT_DESKTOP='SpatialDesktop')
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as listener:
            endpoint = 'spatial-file-test-' + work.name
            listener.bind('\0'+endpoint); listener.listen(); listener.settimeout(3)
            process = subprocess.Popen([str(binary), endpoint, str(os.getuid())], env=env)
            try:
                connection, _ = listener.accept()
                with connection:
                    connection.settimeout(3)
                    def read(size):
                        out = bytearray()
                        while len(out) < size:
                            part = connection.recv(size-len(out))
                            if not part: raise RuntimeError('worker disconnected')
                            out.extend(part)
                        return bytes(out)
                    def query(default=''):
                        payload = struct.pack('!IB', HEADER, bool(default))
                        for value in [str(sample), default]:
                            text = value.encode(); payload += struct.pack('!H', len(text)) + text
                        connection.sendall(payload)
                        size, = struct.unpack('!I', read(4)); assert 19 <= size <= 1048576
                        body = read(size); magic, status, generation = struct.unpack_from('!IBQ', body)
                        assert magic == HEADER and status == 0
                        offset = 13
                        def text():
                            nonlocal offset
                            length, = struct.unpack_from('!H', body, offset); offset += 2
                            value = body[offset:offset+length].decode(); offset += length
                            return value
                        mime, selected = text(), text()
                        count, = struct.unpack_from('!H', body, offset); offset += 2
                        ids = {text() for _ in range(count)}
                        assert offset == len(body)
                        return mime, selected, ids, generation
                    first = query(); assert 'fixture-first.desktop' in first[2]
                    assert query('fixture-first.desktop')[1] == 'fixture-first.desktop'
                    desktop('fixture-second.desktop')
                    deadline = time.monotonic() + 4
                    while True:
                        updated = query()
                        if 'fixture-second.desktop' in updated[2]: break
                        assert time.monotonic() < deadline, 'GAppInfoMonitor did not invalidate its cache'
                        time.sleep(.05)
                    assert updated[3] > first[3]
                    assert query('fixture-second.desktop')[1] == 'fixture-second.desktop'
                    start = time.monotonic()
                    for _ in range(10): assert query()[1] == 'fixture-second.desktop'
                    print(f'GIO worker: real defaults, app monitor invalidation, 10 cached queries {(time.monotonic()-start)*1000:.1f} ms PASS')
                assert process.wait(timeout=3) == 0
            finally:
                if process.poll() is None: process.terminate(); process.wait(timeout=3)
        # Wrong real UID must be rejected before any request can run.
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as listener:
            listener.bind('\0'+endpoint); listener.listen(); listener.settimeout(3)
            process = subprocess.Popen([str(binary), endpoint, str(os.getuid()+1)], env=env)
            connection, _ = listener.accept(); connection.close()
            assert process.wait(timeout=3) == 4
        print('GIO worker: real peer UID rejection and disconnect exit PASS')
    return 0

if __name__ == '__main__':
    raise SystemExit(main())
