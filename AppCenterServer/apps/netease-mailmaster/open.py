"""Pass a desktop mailto URI or a local message to Mail Master via Wine."""
import os
import sys
from urllib.parse import unquote, urlsplit


command = ['/usr/local/bin/spatial-wine', '/opt/spatial-apps/netease-mailmaster/mailmaster.exe']
if len(sys.argv) > 1:
    target = sys.argv[1]
    if target.startswith('file://'):
        target = unquote(urlsplit(target).path)
    if target.startswith('/'):
        target = 'Z:' + target.replace('/', '\\')
    # spatial-wine consumes its separator. The vendor's open command uses a second one.
    command += ['--', '--', target]
os.execv(command[0], command)
