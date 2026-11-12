#!/usr/bin/python3
"""Run the self-contained ARM64 application with its private native libraries."""
import os
from pathlib import Path
import sys

base = Path(__file__).resolve().parent
config = Path.home() / '.local/share/osu/framework.ini'
config.parent.mkdir(parents=True, exist_ok=True)
try:
    with config.open('x') as stream:
        stream.write('WindowMode = Windowed\nWindowedSize = 1366x768\nFrameSync = Limit2x\n')
except FileExistsError:
    pass
env = os.environ.copy()
env['LD_LIBRARY_PATH'] = str(base)
os.chdir(base)
os.execve(str(base / 'osu!'), [str(base / 'osu!'), *sys.argv[1:]], env)
