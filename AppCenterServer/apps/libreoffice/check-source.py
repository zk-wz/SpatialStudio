#!/usr/bin/env python3
"""核验原启动链及procfs检查补丁的适用性，不以版本字符串代替源码机制。"""
import argparse
from pathlib import Path
import subprocess


def check(source, patch=None):
    body = (source / 'desktop/unx/source/start.c').read_text()
    for marker in ['static void system_checks(void)', 'system_checks();', 'exec_javaldx (args);',
                   'connect_pipe(pPipePath)', 'send_args(fd, pCwdPath)',
                   'EXITHELPER_CRASH_WITH_RESTART', 'EXITHELPER_NORMAL_RESTART',
                   'sigterm_handler', 'child_spawn (args, bAllArgs, bShortWait)']:
        if marker not in body:
            raise ValueError('上游初始化、单实例或重启契约改变：' + marker)
    if 'statfs("/proc", &buf)' in body and 'buf.f_type != PROC_SUPER_MAGIC' in body:
        state = 'patched'
    elif 'stat("/proc/version", &buf)' in body:
        state = 'applicable'
    else:
        raise ValueError('上游挂载检查已改变，需重新评估补丁')
    if patch:
        subprocess.run(['git', '-C', str(source), 'apply', '--check'] +
                       (['--reverse'] if state == 'patched' else []) + [str(patch.resolve())], check=True)
    return state


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('--patch', type=Path)
    args = parser.parse_args()
    print(check(args.source, args.patch))
