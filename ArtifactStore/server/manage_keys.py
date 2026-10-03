#!/usr/bin/env python3
"""管理员本地工具：创建/撤销开发者密钥；从不输出 token 到终端。"""
import argparse
import fcntl
import hashlib
import os
from pathlib import Path
import secrets
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from common import NAME, Error, load, require, save


def manage(database, command, key_id=None, mode=None, output=None):
    database.parent.mkdir(parents=True, exist_ok=True)
    with database.with_suffix('.lock').open('a') as lock:
        os.chmod(lock.name, 0o600)
        fcntl.flock(lock, fcntl.LOCK_EX)
        db = load(database) if database.exists() else {'schemaVersion': 1, 'keys': []}
        if command == 'list':
            return [{'id': k['id'], 'mode': k['mode'], 'revoked': k['revoked']} for k in db['keys']]
        require(NAME.fullmatch(key_id), 'key ID 不安全')
        old = next((k for k in db['keys'] if k['id'] == key_id), None)
        if command == 'create':
            require(old is None, 'ID 已存在，请为轮换使用新 ID')
            require(not output.exists(), '密钥输出文件已经存在')
            token = secrets.token_urlsafe(32)
            credential = {'schemaVersion': 1, 'keyId': key_id, 'mode': mode, 'token': token}
            save(output, credential, private=True)
            db['keys'].append({'id': key_id, 'mode': mode, 'tokenSha256': hashlib.sha256(token.encode()).hexdigest(), 'revoked': False})
            save(database, db, private=True, preserve_access=True)
        else:
            require(old is not None, 'ID 不存在')
            old['revoked'] = True
            save(database, db, private=True, preserve_access=True)
        return {'keyId': key_id, 'operation': command}


if __name__ == '__main__':
    import json
    parser = argparse.ArgumentParser()
    parser.add_argument('--database', required=True)
    sub = parser.add_subparsers(dest='command', required=True)
    create = sub.add_parser('create')
    create.add_argument('--id', required=True)
    create.add_argument('--mode', choices=('read', 'write'), required=True)
    create.add_argument('--output', required=True)
    revoke = sub.add_parser('revoke')
    revoke.add_argument('--id', required=True)
    sub.add_parser('list')
    args = parser.parse_args()
    try:
        result = manage(Path(args.database), args.command, getattr(args, 'id', None),
                        getattr(args, 'mode', None), Path(args.output) if args.command == 'create' else None)
        print(json.dumps(result, ensure_ascii=False))
    except (Error, OSError, ValueError) as error:
        print(str(error) if isinstance(error, Error) else '密钥管理失败', file=sys.stderr)
        sys.exit(1)
