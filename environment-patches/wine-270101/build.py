#!/usr/bin/env python3
"""Produce the offline Windows extension from one pinned Proton release."""
import argparse
from importlib import import_module
import shutil

from inputs import RUNTIME, WORK, prepare_sources, prepare_sysroot, toolchain

COMPONENTS = ('wine', 'fex', 'graphics')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('-j', '--jobs', type=int, default=6)
    parser.add_argument('--stage', choices=['prepare', 'sysroot', *COMPONENTS, 'package'])
    args = parser.parse_args()
    if args.jobs < 1:
        parser.error('jobs must be positive')
    if args.stage != 'sysroot':
        toolchain()
    if args.stage in (None, 'prepare', 'sysroot'):
        prepare_sysroot()
    if args.stage in (None, 'prepare'):
        for component in COMPONENTS:
            prepare_sources(component)
        for path in [RUNTIME, WORK / 'wine-build', WORK / 'wine-tools',
                     *WORK.glob('fex-*-build'), *WORK.glob('build-*')]:
            if path.is_dir():
                shutil.rmtree(path)
        RUNTIME.mkdir()
    for component in COMPONENTS:
        if args.stage in (None, component):
            import_module(component).build(args.jobs)
    if args.stage in (None, 'package'):
        from package import package
        package()


if __name__ == '__main__':
    main()
