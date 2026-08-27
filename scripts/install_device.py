#!/usr/bin/env python3
"""Install and launch SpatialStudio from WSL/Linux."""

from __future__ import annotations

import argparse
import sys

from lib.device_common import Adb, DeviceError, apk_path, install_and_launch


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Debug")
    parser.add_argument("--serial", default="")
    parser.add_argument("--adb-server-port", type=int, default=0)
    parser.add_argument("--allow-data-reset", action="store_true")
    args = parser.parse_args()
    try:
        adb = Adb.connect(serial=args.serial, port=args.adb_server_port)
        reset = install_and_launch(
            adb, args.configuration, allow_data_reset=args.allow_data_reset
        )
        print(
            f"INSTALL OK: {apk_path(args.configuration)} -> {adb.serial} "
            f"(adb-port={adb.port})"
        )
        if reset:
            print("已因签名冲突清除应用数据；rootfs 和 Linux home 需要重新安装。")
        return 0
    except DeviceError as error:
        print(f"INSTALL FAILED: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
