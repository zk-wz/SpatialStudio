#!/usr/bin/env python3
"""从同一选择列表生成APK本地应用身份与启动策略，无下载/编译/发布副作用。"""
import argparse
from recipes import ROOT, DEFAULT_SELECTION, client_documents, inside, write


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--selection', default=str(DEFAULT_SELECTION.relative_to(ROOT)))
    p.add_argument('--output', required=True)
    args = p.parse_args()
    registry, launches = client_documents(inside(args.selection))
    output = inside(args.output)
    write(output / 'package-manager/candidate-apps.json', registry)
    write(output / 'app-catalog/curated-catalog.json', launches)
    print(f'应用配方生成：{len(registry["apps"])}入口')


if __name__ == '__main__':
    main()
