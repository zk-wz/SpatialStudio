#!/usr/bin/env python3
"""Install SpatialStudio from WSL/Linux, optionally without launching it."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from lib.device_common import Adb, DeviceError, apk_path, install_and_launch
from lib.device_common import PACKAGE, REPO_ROOT
from lib.debug_artifact_cache import prepare_shared_environment


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Debug")
    parser.add_argument("--serial", default="")
    parser.add_argument("--no-launch", action="store_true", help="安装主APK后停止旧进程，不启动应用；启动和使用由用户完成")
    parser.add_argument("--apk", type=Path, help="项目内指定Debug APK；需配合--no-launch，适用于独立验证包")
    parser.add_argument("--prepare-debug-cache", action="store_true", help="显式部署旧式只读Debug预置材料；普通安装不依赖此资源包")
    parser.add_argument(
        "--allow-data-reset", action="store_true",
        help="签名冲突时允许卸载整个应用，永久删除rootfs、Linux home、已装应用及设置；先备份",
    )
    args = parser.parse_args()
    try:
        selected = args.apk.resolve() if args.apk else apk_path(args.configuration)
        if args.prepare_debug_cache and args.configuration != 'Debug':
            raise DeviceError('--prepare-debug-cache仅支持Debug')
        if args.apk and (args.configuration != 'Debug' or not args.no_launch or args.allow_data_reset or
                         not selected.is_relative_to(REPO_ROOT)):
            raise DeviceError('--apk仅支持项目内Debug APK及--no-launch，不允许清除数据')
        if args.allow_data_reset:
            print("已允许签名冲突时卸载重装：这会删除整个Linux环境、home、已装应用和设置，不能自动恢复。", flush=True)
        if args.configuration == "Release":
            print("Release不启用Debug本地测试应用中心；离线rootfs不包含此前下载安装的应用，静态smoke不验证下载来源。", flush=True)
        adb = Adb.connect(serial=args.serial)
        if args.prepare_debug_cache:
            try:
                prepare_shared_environment(adb)
            except Exception as error:
                raise DeviceError('共享缓存准备失败，未安装主APK；现有数据保留：' + str(error)) from error
        reset = install_and_launch(
            adb, args.configuration, allow_data_reset=args.allow_data_reset, selected_apk=selected, start=False
        )
        if args.apk is None:
            try:
                adb.shell(f"am force-stop --user current {PACKAGE}")
            except DeviceError as error:
                raise DeviceError(f"APK 已安装，但停止旧进程失败：{error}") from error
        if not args.no_launch:
            adb.start_app()
        print(
            f"INSTALL OK: {selected} -> {adb.serial} "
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
