#!/usr/bin/env python3
"""编译实际system_checks分支，检查真实procfs通过及失败路径仍拒绝。"""
import argparse
from pathlib import Path
import re
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    body = (args.source / 'desktop/unx/source/start.c').read_text()
    match = re.search(r'static void system_checks\(void\)\n\{.*?\n\}', body, re.S)
    if match is None:
        raise ValueError('找不到实际挂载检查函数')
    args.output.mkdir(parents=True, exist_ok=True)
    fixture = args.output / 'procfs-check.c'
    fixture.write_text('''#define LINUX 1
#include <sys/vfs.h>
#include <linux/magic.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static int scenario;
static int checked_statfs(const char *path, struct statfs *buf) {
    if (strcmp(path, "/proc") != 0) abort();
    if (scenario == 1 || scenario == 2) {
        errno = scenario == 1 ? ENOENT : EACCES;
        return -1;
    }
    buf->f_type = scenario == 3 ? 0xEF53 : PROC_SUPER_MAGIC;
    return 0;
}
#define statfs(path, buf) checked_statfs(path, buf)
''' + match.group(0) + '''
int main(int argc, char **argv) {
    scenario = argc > 1 ? atoi(argv[1]) : 0;
    system_checks();
    return 0;
}
''')
    binary = args.output / 'procfs-check'
    subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror', str(fixture), '-o', str(binary)], check=True)
    for scenario, expected, message in [(0, 0, ''), (1, 1, 'cannot inspect /proc'),
                                        (2, 1, 'cannot inspect /proc'), (3, 1, '/proc not mounted')]:
        result = subprocess.run([str(binary), str(scenario)], capture_output=True, text=True, timeout=5)
        if result.returncode != expected or message not in result.stderr:
            raise ValueError('真实挂载检查失败语义改变：' + str(scenario))
    print('procfs mounted / missing / denied / wrong filesystem: 4 passed')


if __name__ == '__main__':
    main()
