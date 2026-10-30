"""Execute one staged diagnostic with bounded output and private resource capture."""
import json
import os
from pathlib import Path
import resource
import sys

directory = Path(__file__).resolve().parent
mode = sys.argv[1]
if mode not in ('capture', 'replay', 'info'):
    raise SystemExit('Unknown diagnostic operation')
config = json.loads((directory / (mode + '.json')).read_text())
os.umask(0o077)
resource.setrlimit(resource.RLIMIT_FSIZE, (3 * 1024**3, 3 * 1024**3))
environment = dict(os.environ)
temporary = directory / 'tmp'
temporary.mkdir(mode=0o700, exist_ok=True)
environment['TMPDIR'] = str(temporary)
for key, value in config.get('environment', {}).items():
    environment[key] = value
for key, value in config.get('prepend', {}).items():
    environment[key] = value + (':' + environment[key] if environment.get(key) else '')
output = os.open(directory / (mode + '.stdout'), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
os.dup2(output, 1)
os.dup2(output, 2)
os.close(output)
os.chdir(directory)
os.execvpe(config['argv'][0], config['argv'], environment)
