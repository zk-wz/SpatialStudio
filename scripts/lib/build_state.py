#!/usr/bin/env python3
"""本地增量构建用文件状态；不计算或比较生成产物的哈希。"""
import argparse
import json
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--tag', default='')
    parser.add_argument('files', nargs='+', type=Path)
    args = parser.parse_args()
    rows = []
    for path in sorted(args.files):
        stat = path.stat()
        rows.append([str(path), stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns])
    print(json.dumps(dict(tag=args.tag, files=rows), separators=(',', ':')))


if __name__ == '__main__':
    main()
