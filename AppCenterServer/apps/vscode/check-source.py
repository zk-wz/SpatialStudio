#!/usr/bin/env python3
"""核验固定厂商文本补丁适用性，不修改输入。"""
import argparse
import hashlib
import json
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('source', type=Path)
parser.add_argument('--patch', required=True, type=Path)
args = parser.parse_args()
source = args.source.resolve()
states = set()
for row in json.loads(args.patch.read_text())['files']:
    path = source / row['path']
    if path.is_symlink() or not path.resolve().is_relative_to(source):
        raise SystemExit('补丁目标越界')
    data = path.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    if digest == row['beforeSha256']:
        states.add('before')
        for change in row['replacements']:
            if data.decode().count(change['old']) != 1:
                raise SystemExit('补丁原始特征漂移')
    elif all(data.decode().count(change['new']) == 1 and change['old'] not in data.decode()
             for change in row['replacements']):
        states.add('after')
    else:
        raise SystemExit('补丁目标hash漂移')
if len(states) != 1:
    raise SystemExit('补丁处于不完整状态')
print('VS Code CLI补丁核验通过：' + states.pop())
