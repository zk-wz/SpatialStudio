#!/usr/bin/env python3
"""Package and install verified rootfs/patches as resource-only Debug cache APK splits."""
import argparse
import sys
from lib.debug_artifact_cache import prepare_shared_environment
from lib.device_common import Adb, DeviceError


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', default='')
    args = parser.parse_args()
    try:
        prepare_shared_environment(Adb.connect(serial=args.serial))
    except (DeviceError, OSError, ValueError) as error:
        print('Debug cache preparation failed:', error, file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
