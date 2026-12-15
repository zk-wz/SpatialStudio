#!/usr/bin/env python3
"""只读设备回归：不安装、启动应用/会话、创建窗口或注入输入。"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import shlex
import time
import zipfile
from datetime import datetime
from pathlib import Path

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT, Report, apk_path


def selected_gpu() -> tuple[str, str]:
    # The build input can be ahead of the anonymously available release.
    selection = json.loads((REPO_ROOT / "versions/environment-patches.json").read_text())
    for identity in reversed(selection["selectedPatches"]):
        directory = REPO_ROOT / "environment-patches" / identity
        if "gpu-mesa" not in json.loads((directory / "patch.json").read_text())["effects"]:
            continue
        if identity == "261214":
            return "26.3.0", "gpu-rev-19-mesa-26.3.0-incremental"
        provision = json.loads((directory / "gpu-provision.json").read_text())
        return provision["version"], provision["revision"]
    raise DeviceError("环境清单未声明 GPU 供给版本")


def matches_mesa_driver(output: str, probe: str, version: str) -> bool:
    """Require the selected driver and exact version on the same probe line."""
    version_pattern = re.escape(version) + r"(?=\s|$)"
    if probe == "vk":
        pattern = r"^vk-probe .*driver=turnip Mesa driver driverinfo=Mesa " + version_pattern
    elif probe == "egl":
        pattern = r"^egl-probe .*GL_RENDERER=zink .*MESA_TURNIP.*GL_VERSION=.*Mesa " + version_pattern
    else:
        return False
    return re.search(pattern, output, re.MULTILINE) is not None


def owned_window_probe_ids(existing: set[str], windows: list[dict], events: list[dict]) -> list[str]:
    """Never close unrelated live windows or IDs recovered from a rotated historical log."""
    roots = [str(window["windowId"]) for window in windows
             if window.get("windowId") not in existing
             and window.get("appId") == "com.zkwz.spatialstudio.testprobe"]
    children = [str(event["window_id"]) for event in events
                if event.get("event") == "embedded_toplevel_positioned"
                and event.get("root_id") in roots and event.get("window_id")]
    return list(dict.fromkeys(roots + children))


def private_read(adb: Adb, path: str) -> str:
    return adb.shell(shlex.join(["run-as", PACKAGE, "cat", path]), check=False)


def private_exists(adb: Adb, path: str, flag: str = "-f") -> bool:
    return adb.command(["shell", "run-as", PACKAGE, "test", flag, path], check=False).returncode == 0


def inspect_rootfs(adb: Adb, report: Report, *, full: bool) -> None:
    try:
        state = json.loads(private_read(adb, "files/linux/rootfs-state.json"))
    except (ValueError, TypeError):
        raise DeviceError("没有可读取的rootfs状态；请在产品界面完成环境准备，回归不会自动安装") from None
    version = state.get("rootfsVersion", "")
    ready = state.get("state") == "READY" and isinstance(version, str) and re.fullmatch(r"20[0-9]{6}", version) is not None
    report.item("持久化rootfs状态 READY", ready)
    if not ready:
        return
    root = f"files/linux/{version}/rootfs"
    for label, path, flag in (
        ("guest-base foot", "usr/bin/foot", "-x"),
        ("guest-base yay", "usr/local/bin/yay", "-x"),
        ("guest-base AppStream 元数据", "usr/share/swcatalog/xml/extra.xml.gz", "-f"),
    ):
        report.item(label, private_exists(adb, root + "/" + path, flag))
    report.note(f"rootfs版本：{version}；只读已安装文件，不执行Guest命令")
    if full:
        marker = private_read(adb, root + "/usr/local/share/spatialdesktop/gpu-provision-v1").splitlines()
        mesa, revision = selected_gpu()
        report.item("GPU供给marker修订与版本", revision in marker and f"mesa-{mesa}" in marker)
        report.item("Turnip资产存在", private_exists(adb, root + "/opt/spatial-gpu/lib/libvulkan_freedreno.so"))
        report.note("GPU项仅证明静态供给，不证明实际渲染或窗口行为")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Debug")
    parser.add_argument("--serial", default="")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--full", action="store_true", help="增加只读GPU资产检查，仍不创建任何窗口")
    parser.add_argument("--skip-install", action="store_true", help="兼容旧命令；所有模式均不安装或启动")
    parser.add_argument("--quick", action="store_true", help="兼容旧命令；不执行开窗用例")
    parser.add_argument("--loop-count", type=int, help="兼容旧命令；忽略次数，不执行开闭循环")
    parser.add_argument("--allow-data-reset", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args(argv)
    if args.allow_data_reset:
        parser.error("smoke只读检查，不允许清除数据；安装请使用install-linux.sh")
    started = time.monotonic()
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    report_path = REPO_ROOT / f"tmp/smoke-device-{stamp}/report.md"
    report = Report(f"SpatialStudio 只读设备回归 ({stamp})")
    report.note("所有模式均不安装/启动应用或会话、不创建/关闭窗口、不注入输入、不执行GPU供给")
    if args.loop_count is not None:
        report.note("--loop-count已忽略；批量窗口与开闭循环已移除")
    try:
        apk = args.apk.resolve() if args.apk else apk_path(args.configuration)
        if not apk.is_relative_to(REPO_ROOT) or not apk.is_file():
            raise DeviceError("APK必须是项目内已有文件；先运行构建入口")
        with zipfile.ZipFile(apk) as archive:
            report.item("APK包含下载清单且不含系统负载", "assets/environment-patches/downloads.json" in archive.namelist() and "assets/guest-base.tar.zst" not in archive.namelist())
        adb = Adb.connect(serial=args.serial)
        locations = adb.shell(shlex.join(["pm", "path", PACKAGE])).strip().splitlines()
        if len(locations) != 1 or not locations[0].startswith("package:"):
            raise DeviceError("未找到已安装的单APK；回归不会自动安装或启动")
        installed_hash = adb.shell(shlex.join(["sha256sum", locations[0][8:]]), timeout=90).split()[0]
        with apk.open("rb") as stream:
            local_hash = hashlib.file_digest(stream, "sha256").hexdigest()
        if not report.item("已安装APK与本地产物SHA-256一致", installed_hash == local_hash):
            raise DeviceError("版本不一致，停止检查；保留当前安装和窗口")
        package_dump = adb.package_dump()
        report.item("targetSdk 36", "targetSdk=36" in package_dump)
        report.item("arm64-only 安装", "primaryCpuAbi=arm64-v8a" in package_dump)
        if args.configuration == "Release":
            report.item("Release无RuntimeProbeReceiver", "RuntimeProbeReceiver" not in package_dump)
            report.item("Release无DevProbeReceiver", "DevProbeReceiver" not in package_dump)
            report.item("Release非DEBUGGABLE", "DEBUGGABLE" not in package_dump)
        else:
            report.item("Debug RuntimeProbeReceiver存在", "RuntimeProbeReceiver" in package_dump)
            report.item("Debug DevProbeReceiver存在", "DevProbeReceiver" in package_dump)
            inspect_rootfs(adb, report, full=args.full)
    except (DeviceError, OSError, ValueError, IndexError, zipfile.BadZipFile) as error:
        report.item("执行完成", False, str(error))
    report.note(f"TOTAL: {time.monotonic() - started:.1f} s")
    report.write(report_path)
    return 0 if report.failures == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
