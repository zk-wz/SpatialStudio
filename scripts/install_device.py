#!/usr/bin/env python3
"""Install SpatialStudio from WSL/Linux, optionally without launching it."""

from __future__ import annotations

import argparse
import sys

from lib.device_common import Adb, DeviceError, apk_path, install_and_launch


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Debug")
    parser.add_argument("--serial", default="")
    parser.add_argument("--no-launch", action="store_true", help="仅安装APK，启动和使用由用户完成")
    parser.add_argument(
        "--allow-data-reset", action="store_true",
        help="签名冲突时允许卸载整个应用，永久删除rootfs、Linux home、已装应用及设置；先备份",
    )
    args = parser.parse_args()
    try:
        if args.allow_data_reset:
            print("已允许签名冲突时卸载重装：这会删除整个Linux环境、home、已装应用和设置，不能自动恢复。", flush=True)
        if args.configuration == "Release":
            print("Release不启用Debug本地测试应用中心；离线rootfs不包含此前下载安装的应用，静态smoke不验证下载来源。", flush=True)
        adb = Adb.connect(serial=args.serial)
        reset = install_and_launch(
            adb, args.configuration, allow_data_reset=args.allow_data_reset, start=not args.no_launch
        )
        print(
            f"INSTALL OK: {apk_path(args.configuration)} -> {adb.serial} "
            f"(adb 由 spatialstudio.local.toml 配置)"
        )
        if reset:
            print("已因签名冲突卸载旧应用：rootfs、Linux home、已装Linux应用和设置已删除；重装rootfs只恢复基础环境，用户文件需从已有备份恢复。")
        return 0
    except DeviceError as error:
        print(f"INSTALL FAILED: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
