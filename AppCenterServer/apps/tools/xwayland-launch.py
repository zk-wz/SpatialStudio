#!/usr/bin/python3
"""Start a package-local rootless X display on the first GUI invocation."""
import fcntl
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys

APPLICATION_ENV = {}


def field(value):
    return len(value).to_bytes(2, 'big') + value


def start_display(owner, authority):
    # Queue the first X connection even while Xwayland is starting.
    number = str(1000 + secrets.randbelow(9000))
    address = Path('/tmp/.X11-unix') / ('X' + number)
    address.parent.mkdir(exist_ok=True)
    with socket.socket(socket.AF_UNIX) as listener:
        listener.bind(str(address))
        listener.listen()
        # FamilyWild avoids depending on the Android hostname.
        authority.write_bytes(b'\xff\xff' + field(b'') + field(number.encode()) +
                              field(b'MIT-MAGIC-COOKIE-1') + field(secrets.token_bytes(16)))
        owner.seek(0)
        owner.truncate()
        owner.write(number)
        owner.flush()
        subprocess.Popen(
            ['/usr/bin/xwayland-satellite', ':' + number, '-listenfd', str(listener.fileno()),
             '-nolisten', 'tcp', '-auth', str(authority)],
            pass_fds=(owner.fileno(), listener.fileno()), stdin=subprocess.DEVNULL)
    return number


def launch():
    folder = Path(__file__).parent
    runtime = Path(os.environ['XDG_RUNTIME_DIR']) / (folder.name + '-x11')
    runtime.mkdir(mode=0o700, exist_ok=True)
    authority = runtime / 'authority'
    # Serialize publication. The satellite inherits the owner lock for its lifetime.
    with (runtime / 'start').open('a') as gate, (runtime / 'display').open('a+') as owner:
        fcntl.flock(gate, fcntl.LOCK_EX)
        try:
            fcntl.flock(owner, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            owner.seek(0)
            number = owner.read()
        else:
            number = start_display(owner, authority)
    os.environ.update(DISPLAY=':' + number, XAUTHORITY=str(authority), QT_QPA_PLATFORM='xcb')
    os.environ.update(APPLICATION_ENV)
    os.execv(sys.argv[1], sys.argv[1:])


if __name__ == '__main__':
    launch()
