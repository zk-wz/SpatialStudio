#!/usr/bin/env python3
"""通过 SSH root 管理制品密钥；开发者同步不需要 SSH。"""
import argparse
import ipaddress
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
from urllib.parse import urlsplit

from common import NAME, ROOT, Error, load, repo_path, require, save


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--config', default='ArtifactStore/config.json')
    commands = parser.add_subparsers(dest='command', required=True)
    for command in ('create', 'fetch', 'revoke'):
        sub = commands.add_parser(command)
        sub.add_argument('--id', required=True)
        if command in ('create', 'fetch'):
            sub.add_argument('--output')
        if command == 'create':
            sub.add_argument('--mode', choices=('read', 'write'), required=True)
    commands.add_parser('list')
    args = parser.parse_args()
    cfg = load(repo_path(args.config))
    host = urlsplit(cfg['endpoint']).hostname
    ipaddress.IPv4Address(host)
    state = ROOT / 'tmp/artifact-service/private'
    state.mkdir(parents=True, exist_ok=True)
    os.chmod(state, 0o700)
    ssh = ['ssh', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=12', '-o', 'StrictHostKeyChecking=accept-new',
           '-o', 'UserKnownHostsFile=' + str(state / 'known_hosts'), 'root@' + host]
    base = ['/usr/bin/python3', '-B', '/opt/spatial-artifacts/ArtifactStore/server/manage_keys.py',
            '--database', '/etc/spatial-artifacts/keys.json']
    if args.command != 'list':
        require(NAME.fullmatch(args.id), 'key ID 不安全')
        remote_key = '/etc/spatial-artifacts/issued/' + args.id + '.json'
    target = None
    if args.command in ('create', 'fetch'):
        target = repo_path(args.output or 'tmp/artifact-service/private/issued/' + args.id + '.json')
        require(target.is_relative_to(ROOT / 'tmp') and not target.exists(), '输出必须为 tmp 下尚不存在的文件')
        target.parent.mkdir(parents=True, exist_ok=True)
        os.chmod(target.parent, 0o700)
    if args.command == 'create':
        command = base + ['create', '--id', args.id, '--mode', args.mode, '--output', remote_key]
        result = subprocess.run(ssh + [shlex.join(command)], check=True, capture_output=True)
        print(result.stdout.decode().strip())
    elif args.command in ('revoke', 'list'):
        command = base + [args.command]
        if args.command == 'revoke':
            command += ['--id', args.id]
        result = subprocess.run(ssh + [shlex.join(command)], check=True, capture_output=True)
        print(result.stdout.decode().strip())
        return
    if target:
        result = subprocess.run(ssh + [shlex.join(['cat', remote_key])], check=True, capture_output=True)
        key = json.loads(result.stdout)
        require(key.get('schemaVersion') == 1 and key.get('keyId') == args.id and key.get('mode') in ('read', 'write'), 'SSH 密钥响应错误')
        save(target, key, private=True)
        print('密钥已保存到仓库内指定的忽略文件；请通过私密渠道分发')


if __name__ == '__main__':
    try:
        main()
    except Error as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError):
        print('SSH 密钥管理失败；若 create 已在远端执行，可用 fetch 获取原密钥', file=sys.stderr)
        sys.exit(1)
