#!/usr/bin/env python3
"""Deterministic Debug-device evidence capture for SpatialStudio."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import struct
import sys
import time
from datetime import datetime
from pathlib import Path
from typing import Any


REPO_ROOT = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(REPO_ROOT / "scripts" / "lib"))

from device_common import (  # noqa: E402
    Adb,
    DeviceError,
    PACKAGE,
    kotlin_log,
    native_log,
    session_output,
)


AUTHORITY = f"{PACKAGE}.device-debug"
REMOTE_RESULT_DIR = "cache/device-debug"
SAFE_ID = re.compile(r"^[A-Za-z0-9._-]{1,96}$")
WINDOW_ID = re.compile(r"^win-[a-f0-9-]{36}$")
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"


def output_directory(operation: str) -> Path:
    stamp = datetime.now().astimezone().strftime("%Y%m%d-%H%M%S-%f")
    directory = REPO_ROOT / "tmp" / "spatial-device-debug" / f"{stamp}-{operation}"
    directory.mkdir(parents=True, exist_ok=False)
    return directory


def request_id(operation: str) -> str:
    value = f"{operation}-{int(time.time() * 1000)}"
    if not SAFE_ID.fullmatch(value):
        raise DeviceError("内部 request ID 不合法")
    return value


def write_json(path: Path, value: Any) -> None:
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def provider_call(
    adb: Adb,
    method: str,
    rid: str,
    window_id: str = "",
    typed_extras: tuple[tuple[str, str, str], ...] = (),
) -> str:
    if not SAFE_ID.fullmatch(rid):
        raise DeviceError("request ID 不合法")
    if window_id and not WINDOW_ID.fullmatch(window_id):
        raise DeviceError(f"window ID 不合法：{window_id}")
    extras = f" --extra request_id:s:{rid}"
    if window_id:
        extras += f" --extra window_id:s:{window_id}"
    for key, value_type, value in typed_extras:
        if not re.fullmatch(r"[a-z_]{1,32}", key):
            raise DeviceError(f"Provider extra key 不合法：{key}")
        if value_type not in {"i", "f"} or not re.fullmatch(r"-?[0-9]+(?:\.[0-9]+)?", value):
            raise DeviceError(f"Provider extra value 不合法：{key}={value}")
        extras += f" --extra {key}:{value_type}:{value}"
    output = adb.shell(
        f"content call --uri content://{AUTHORITY} --method {method}{extras}",
        check=False,
    )
    failure_markers = ("Error", "Exception", "Permission Denial", "Unknown URI")
    if any(marker in output for marker in failure_markers) or "accepted=true" not in output:
        raise DeviceError(f"Debug provider 请求失败：{output or '无输出'}")
    return output


def wait_result(adb: Adb, rid: str, timeout: float = 20.0) -> dict[str, Any]:
    remote = f"{REMOTE_RESULT_DIR}/{rid}.json"
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        ready = adb.shell(
            f"run-as {PACKAGE} sh -c 'test -f {remote} && echo ready'",
            check=False,
        )
        if "ready" in ready:
            raw = adb.shell(f"run-as {PACKAGE} cat {remote}", timeout=30)
            try:
                result = json.loads(raw)
            except json.JSONDecodeError as exc:
                raise DeviceError(f"Provider 结果不是 JSON：{raw}") from exc
            if not isinstance(result, dict) or result.get("requestId") != rid:
                raise DeviceError("Provider 返回了不匹配的请求结果")
            return result
        time.sleep(0.2)
    raise DeviceError(f"等待 Provider 结果超时：{rid}")


def remove_remote(adb: Adb, *paths: str) -> None:
    safe_paths = [path for path in paths if re.fullmatch(r"cache/[A-Za-z0-9._/-]+", path)]
    if len(safe_paths) != len(paths):
        raise DeviceError("拒绝清理不安全的设备路径")
    if safe_paths:
        adb.shell(f"run-as {PACKAGE} rm -f {' '.join(safe_paths)}", check=False)


def live_windows(adb: Adb, *, cleanup: bool = True) -> dict[str, Any]:
    rid = request_id("windows")
    remote = f"{REMOTE_RESULT_DIR}/{rid}.json"
    provider_call(adb, "list-windows", rid)
    try:
        result = wait_result(adb, rid)
    finally:
        if cleanup:
            remove_remote(adb, remote)
    if result.get("result") != "ok" or not isinstance(result.get("windows"), list):
        raise DeviceError(f"无法列出当前窗口：{json.dumps(result, ensure_ascii=False)}")
    return result


def select_target(windows: list[dict[str, Any]], requested: str = "") -> dict[str, Any]:
    valid = [item for item in windows if item.get("surfaceValid") is True]
    if requested:
        if not WINDOW_ID.fullmatch(requested):
            raise DeviceError(f"window ID 不合法：{requested}")
        matches = [item for item in valid if item.get("windowId") == requested]
        if len(matches) != 1:
            raise DeviceError(f"当前快照中不存在有效目标：{requested}")
        return matches[0]
    if not valid:
        raise DeviceError("当前进程没有可截图的 Linux Surface")
    if len(valid) > 1:
        candidates = ", ".join(
            f"{item.get('windowId')} ({item.get('title') or item.get('appId') or '未命名'})"
            for item in valid
        )
        raise DeviceError(f"存在多个有效窗口，请使用 --window-id 显式选择：{candidates}")
    return valid[0]


def inspect_png(path: Path) -> tuple[int, int, str]:
    data = path.read_bytes()
    if len(data) < 24 or data[:8] != PNG_SIGNATURE or data[12:16] != b"IHDR":
        raise DeviceError(f"拉回文件不是有效 PNG：{path}")
    width, height = struct.unpack(">II", data[16:24])
    if width <= 0 or height <= 0:
        raise DeviceError(f"PNG 尺寸无效：{width}x{height}")
    return width, height, hashlib.sha256(data).hexdigest()


def connect(args: argparse.Namespace) -> Adb:
    return Adb.connect(
        serial=args.serial,
        port=args.adb_server_port,
        wait_seconds=args.wait_seconds,
    )


def has_debug_provider(package_dump: str) -> bool:
    """The provider authority is present in the installed package."""
    return AUTHORITY in package_dump


def command_preflight(args: argparse.Namespace) -> int:
    adb = connect(args)
    package = adb.package_dump()
    # android:permission on a provider is an access gate, not an application
    # requested permission, so dumpsys package does not list DUMP in the
    # package permission section. provider_call below is the access check.
    if not has_debug_provider(package):
        raise DeviceError("设备上的 APK 未暴露 Debug DeviceDebugProvider")
    snapshot = live_windows(adb)
    print(f"设备：{adb.serial}@{adb.port}")
    print(f"应用 PID：{snapshot.get('pid')}；当前 Linux Surface：{len(snapshot['windows'])}")
    return 0


def command_windows(args: argparse.Namespace) -> int:
    adb = connect(args)
    snapshot = live_windows(adb)
    directory = output_directory("windows")
    path = directory / "windows.json"
    write_json(path, snapshot)
    print(json.dumps(snapshot, ensure_ascii=False, indent=2))
    print(f"窗口快照：{path}")
    return 0


def command_capture(args: argparse.Namespace) -> int:
    adb = connect(args)
    directory = output_directory("capture")
    snapshot = live_windows(adb)
    write_json(directory / "windows.json", snapshot)
    target = select_target(snapshot["windows"], args.window_id)
    rid = request_id("capture")
    remote_result = f"{REMOTE_RESULT_DIR}/{rid}.json"
    provider_call(adb, "capture-window", rid, str(target["windowId"]))
    remote_png = ""
    try:
        result = wait_result(adb, rid, timeout=args.capture_timeout)
        write_json(directory / "capture-result.json", result)
        if result.get("result") != "ok":
            raise DeviceError(f"窗口截图失败：{result.get('detail', '未知错误')}")
        if result.get("pid") != snapshot.get("pid"):
            raise DeviceError("process_changed：列举与截图之间应用进程已改变")
        relative = result.get("relativePath")
        if not isinstance(relative, str) or not re.fullmatch(
            r"cache/window-captures/[A-Za-z0-9._-]+\.png", relative
        ):
            raise DeviceError("Provider 返回了不安全的截图路径")
        remote_png = relative
        local_png = directory / "frame.png"
        adb.pull_private(remote_png, local_png)
        width, height, digest = inspect_png(local_png)
        expected = (int(result.get("width", 0)), int(result.get("height", 0)))
        if (width, height) != expected:
            raise DeviceError(
                f"PNG 尺寸 {width}x{height} 与 Surface {expected[0]}x{expected[1]} 不一致"
            )
        report = {
            "schemaVersion": 1,
            "device": {"serial": adb.serial, "adbServerPort": adb.port},
            "pid": snapshot.get("pid"),
            "window": target,
            "png": {
                "path": str(local_png.resolve()),
                "width": width,
                "height": height,
                "sha256": digest,
            },
        }
        write_json(directory / "report.json", report)
        print(f"截图：{local_png.resolve()}")
        print(f"尺寸：{width}x{height}；SHA-256：{digest}")
        print(f"报告：{(directory / 'report.json').resolve()}")
    finally:
        if not args.keep_device_copy:
            paths = [remote_result]
            if remote_png:
                paths.append(remote_png)
            remove_remote(adb, *paths)
    return 0


def command_click(args: argparse.Namespace) -> int:
    if not WINDOW_ID.fullmatch(args.window_id):
        raise DeviceError(f"window ID 不合法：{args.window_id}")
    if not (0 <= args.x <= 5400 and 0 <= args.y <= 3600):
        raise DeviceError("点击坐标超出 PICO planar 范围")
    if not (1 <= args.button <= 0x2FF):
        raise DeviceError("button 不合法")
    adb = connect(args)
    rid = request_id("click")
    remote = f"{REMOTE_RESULT_DIR}/{rid}.json"
    provider_call(
        adb,
        "click-window",
        rid,
        args.window_id,
        (
            ("x", "f", f"{args.x:.3f}"),
            ("y", "f", f"{args.y:.3f}"),
            ("button", "i", str(args.button)),
        ),
    )
    try:
        result = wait_result(adb, rid)
    finally:
        remove_remote(adb, remote)
    if result.get("result") != "ok":
        raise DeviceError(f"窗口点击失败：{json.dumps(result, ensure_ascii=False)}")
    print(
        f"已点击：{args.window_id} @ ({args.x:.1f}, {args.y:.1f}) button={args.button}"
    )
    return 0


def command_collect(args: argparse.Namespace) -> int:
    adb = connect(args)
    directory = output_directory("collect")
    (directory / "events.jsonl").write_text(kotlin_log(adb), encoding="utf-8")
    (directory / "events-native.jsonl").write_text(native_log(adb), encoding="utf-8")
    (directory / "session-output.log").write_text(session_output(adb), encoding="utf-8")
    (directory / "package.txt").write_text(adb.package_dump(), encoding="utf-8")
    (directory / "activities.txt").write_text(
        adb.shell(f"dumpsys activity activities {PACKAGE}", check=False), encoding="utf-8"
    )
    try:
        snapshot: dict[str, Any] = live_windows(adb)
    except DeviceError as exc:
        snapshot = {"result": "error", "detail": str(exc)}
    write_json(directory / "windows.json", snapshot)
    print(f"证据包：{directory.resolve()}")
    return 0


def parser() -> argparse.ArgumentParser:
    result = argparse.ArgumentParser(description=__doc__)
    result.add_argument("--serial", default="", help="ADB 设备序列号")
    result.add_argument("--adb-server-port", type=int, default=0, help="Windows ADB server 端口")
    result.add_argument("--wait-seconds", type=int, default=10, help="等待设备上线秒数")
    commands = result.add_subparsers(dest="command", required=True)
    commands.add_parser("preflight", help="验证 Debug provider 和设备连接").set_defaults(
        handler=command_preflight
    )
    commands.add_parser("windows", help="列出当前进程实际持有的 Linux Surface").set_defaults(
        handler=command_windows
    )
    capture = commands.add_parser("capture", help="抓取一个当前 Linux Surface")
    capture.add_argument("--window-id", default="", help="从 windows 输出选择的精确 windowId")
    capture.add_argument("--capture-timeout", type=float, default=20.0)
    capture.add_argument("--keep-device-copy", action="store_true")
    capture.set_defaults(handler=command_capture)
    click = commands.add_parser("click", help="按精确 windowId 注入一次 Debug 点击")
    click.add_argument("--window-id", required=True)
    click.add_argument("--x", type=float, required=True, help="Surface x 坐标")
    click.add_argument("--y", type=float, required=True, help="Surface y 坐标")
    click.add_argument("--button", type=int, default=0x110, help="Linux evdev button code")
    click.set_defaults(handler=command_click)
    commands.add_parser("collect", help="收集相关日志和 dumpsys 上下文").set_defaults(
        handler=command_collect
    )
    return result


def main() -> int:
    args = parser().parse_args()
    try:
        return int(args.handler(args))
    except (DeviceError, OSError, subprocess.TimeoutExpired, TimeoutError) as exc:
        print(f"错误：{exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
