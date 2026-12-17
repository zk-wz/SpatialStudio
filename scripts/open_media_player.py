#!/usr/bin/env python3
"""Open one app-private video through the Debug media Service and verify playback."""

from __future__ import annotations

import argparse
import hashlib
import shlex

from lib.device_common import (
    Adb,
    BASE_PACKAGE,
    DeviceError,
    PACKAGE,
    RUNTIME_SERVICE,
    json_events,
    kotlin_log,
    wait_until,
)
from lib.project_config import ConfigError, load_config


ACTION = f"{BASE_PACKAGE}.action.service.OPEN_MEDIA_PLAYER"


def valid_media_path(value: str) -> bool:
    return (
        len(value) <= 512
        and value.startswith("linux/home/")
        and ".." not in value
        and all(character.isalnum() or character in "/._- " for character in value)
    )


def stable_media_id(relative_path: str) -> str:
    return hashlib.sha256(relative_path.encode()).digest()[:12].hex()


def is_new_media_state(event: dict, media_id: str, known_windows: set[str]) -> bool:
    return (
        event.get("event") == "media_playback_state"
        and event.get("fields", {}).get("mediaId") == media_id
        and bool(event.get("windowId"))
        and event["windowId"] not in known_windows
    )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("media_path")
    parser.add_argument("title", nargs="?", default=None)
    parser.add_argument("--benchmark-decode", choices=("HARDWARE", "SOFTWARE"), help="Debug libmpv 对照；固定30秒起点，不允许引擎初始化回退")
    parser.add_argument("--serial", default="")
    parser.add_argument("--wait-for-device", type=int, default=None)
    parser.add_argument("--timeout", type=int, default=None)
    args = parser.parse_args()
    try:
        config = load_config()
    except ConfigError as error:
        raise DeviceError(str(error)) from error
    timeout = (
        args.timeout
        if args.timeout is not None
        else int(config.get("timeouts.media_open_seconds"))
    )

    if not valid_media_path(args.media_path):
        raise DeviceError("media_path 必须是无路径穿越的 linux/home/ 相对路径")
    if args.title is not None and (len(args.title) > 160 or "\n" in args.title or "\r" in args.title):
        raise DeviceError("title 必须不超过 160 字符且不能包含换行")
    if timeout < 1:
        raise DeviceError("--timeout 必须是正整数")

    adb = Adb.connect(
        serial=args.serial,
        wait_seconds=args.wait_for_device,
    )
    package_dump = adb.package_dump()
    if not adb.service_resolves(RUNTIME_SERVICE) or "DEBUGGABLE" not in package_dump:
        raise DeviceError("当前安装包没有可用的 Debug RuntimeProbeService")

    media_file = f"files/{args.media_path}"
    exists = adb.shell(
        f"run-as {PACKAGE} test -f {shlex.quote(media_file)}; echo $?",
        check=False,
    ).splitlines()
    if not exists or exists[-1].strip() != "0":
        raise DeviceError(f"设备 app-private 文件不存在：{args.media_path}")

    events = json_events(kotlin_log(adb))
    media_id = stable_media_id(args.media_path)
    # Each open allocates a new stable window ID. Monotonic timestamps in rolling
    # logs cannot be ordered across device boots, and old windows may still emit.
    known_windows = {event["windowId"] for event in events if event.get("windowId")}
    title = args.title or args.media_path.rsplit("/", 1)[-1]
    adb.wake()
    extras = ["--es", "media_path", args.media_path, "--es", "title", title]
    if args.benchmark_decode:
        extras += ["--es", "benchmark_decode", args.benchmark_decode]
    adb.start_service(RUNTIME_SERVICE, ACTION, extras)

    def latest_state():
        result = None
        for event in json_events(kotlin_log(adb)):
            fields = event.get("fields", {})
            if not is_new_media_state(event, media_id, known_windows):
                continue
            if fields.get("state") == "ERROR":
                detail = fields.get("detail", "unknown media error")
                raise DeviceError(f"播放器进入 ERROR：{detail}")
            if fields.get("state") == "PLAYING":
                result = event
        return result

    playing = wait_until(latest_state, timeout, 0.5)
    if playing is None:
        raise DeviceError(
            f"{timeout} 秒内没有观察到本次媒体进入 PLAYING；"
            "Service 接收结果本身不算播放器成功"
        )
    fields = playing.get("fields", {})
    print(
        "打开成功："
        f"window={playing.get('windowId')} mediaId={media_id} "
        f"state=PLAYING size={fields.get('width')}x{fields.get('height')}"
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except DeviceError as error:
        print(f"错误：{error}", file=__import__("sys").stderr)
        raise SystemExit(70)
