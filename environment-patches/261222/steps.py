"""Add the desktop wheel rule only to the stock Arch authorization policy."""
import os
from pathlib import Path
import sys
import tempfile


MAIN = Path('/etc/sudoers')
DIRECTORY = Path('/etc/sudoers.d')
DROP_IN = DIRECTORY / '20-spatialstudio-wheel'
RULE = '%wheel ALL=(ALL:ALL) ALL\n'


def stock_policy():
    if not Path('/usr/bin/sudo').is_file() or not MAIN.is_file() or not DIRECTORY.is_dir():
        return False
    if MAIN.is_symlink() or DIRECTORY.is_symlink() or any(DIRECTORY.iterdir()):
        return False
    directives = []
    for line in MAIN.read_bytes().splitlines():
        line = b' '.join(line.split())
        # A numeric user specification starts with # followed by a UID.
        if not line or (line.startswith(b'#') and not line.startswith(b'#include') and not line[1:2].isdigit()):
            continue
        if line.startswith(b'Defaults!/usr/bin/visudo env_keep '):
            continue
        if line == b'Defaults secure_path="/usr/local/sbin:/usr/local/bin:/usr/bin"':
            continue
        directives.append(line)
    return directives in ([b'root ALL=(ALL:ALL) ALL', b'@includedir /etc/sudoers.d'],
                          [b'root ALL=(ALL) ALL', b'@includedir /etc/sudoers.d'])


def apply():
    if stock_policy():
        # sudo skips names containing a dot until the complete rule is published.
        with tempfile.TemporaryDirectory(dir=DIRECTORY, prefix='.spatialstudio-') as stage:
            rule = Path(stage) / 'wheel'
            rule.write_text(RULE, encoding='ascii')
            rule.chmod(0o440)
            os.rename(rule, DROP_IN)
        if DROP_IN.read_text(encoding='ascii') != RULE or DROP_IN.stat().st_mode & 0o777 != 0o440:
            raise SystemExit('Wheel policy installation failed')


def verify():
    if stock_policy():
        raise SystemExit('Missing wheel policy')


if __name__ == '__main__':
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or sys.argv[2:] != ["261215", "261222", "sudo-policy"]:
        raise SystemExit('Unsupported patch invocation')
    {'apply': apply, 'verify': verify}[sys.argv[1]]()
