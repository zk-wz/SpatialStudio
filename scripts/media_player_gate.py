#!/usr/bin/env python3
"""Product MediaPlayer Debug Gate executed entirely from WSL/Linux."""

from __future__ import annotations

import argparse
import hashlib
import re
import shlex
import sys
import time
from datetime import datetime
from pathlib import Path
from typing import Any

from lib.device_common import (
    Adb,
    DeviceError,
    PACKAGE,
    REPO_ROOT,
    RUNTIME_RECEIVER,
    RUNTIME_SERVICE,
    Report,
    apk_path,
    ensure_download,
    ensure_rootfs,
    json_events,
    kotlin_log,
    native_log,
    percentile,
    wait_until,
)


ACTION = "com.zkwz.spatialstudio.action."
SERVICE_ACTION = ACTION + "service."
SOURCE_URL = "https://lafibre.info/videos/test/201411_blender_big_buck_bunny_60fps_1080p_hevc.mp4"
SOURCE_SHA256 = "5085020de4cb74f9955cc6ba38f1eaea98511f4bd650c8f7f97abd92c47a5b58"


def stable_media_id(relative: str) -> str:
    return hashlib.sha256(relative.encode()).digest()[:12].hex()


def truth(value: Any) -> bool:
    return value is True or str(value).lower() == "true"


class MediaEvents:
    def __init__(self, adb: Adb, media_id: str):
        self.adb = adb
        self.media_id = media_id

    def latest(
        self,
        event_name: str,
        *,
        state: str = "",
        request_id: str = "",
        phase: str = "",
    ) -> dict[str, Any] | None:
        result = None
        for event in json_events(kotlin_log(self.adb)):
            fields = event.get("fields", {})
            if event.get("event") != event_name or fields.get("mediaId") != self.media_id:
                continue
            if state and fields.get("state") != state:
                continue
            if request_id and fields.get("requestId") != request_id:
                continue
            if phase and fields.get("phase") != phase:
                continue
            result = event
        return result

    def wait(self, event_name: str, timeout: int = 20, **filters):
        def poll():
            self.adb.wake()
            return self.latest(event_name, **filters)

        return wait_until(poll, timeout)


def broadcast(adb: Adb, action: str, extras: str = "", *, runtime: bool = False):
    adb.wake()
    if not runtime:
        raise ValueError("media controls must use media_service")
    adb.broadcast(RUNTIME_RECEIVER, ACTION + action, extras)


def media_service(adb: Adb, action: str, extras: str = ""):
    adb.wake()
    adb.start_service(
        RUNTIME_SERVICE,
        SERVICE_ACTION + action,
        shlex.split(extras),
    )


def restore_setting(adb: Adb, namespace: str, key: str, value: str):
    if not value or value == "null":
        adb.shell(f"settings delete {namespace} {key}", check=False)
    else:
        adb.shell(f"settings put {namespace} {key} {value}", check=False)


def system_metric(line: str, key: str, fallback: int = -1) -> int:
    match = re.search(re.escape(key) + r"=([^,}\)]+)", line)
    if not match:
        return fallback
    try:
        return int(match.group(1).strip())
    except ValueError:
        return fallback


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--wait-for-device", type=int, default=30)
    parser.add_argument("--adb-server-port", type=int, default=0)
    parser.add_argument("--steady-seconds", type=int, default=60)
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--skip-linux-coexistence", action="store_true")
    parser.add_argument("--validate-only", action="store_true")
    parser.add_argument("--serial", default="")
    args = parser.parse_args()

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    output = REPO_ROOT / f"tmp/media-player-{stamp}"
    report_path = output / "report.md"
    output.mkdir(parents=True, exist_ok=True)
    source = ensure_download(
        REPO_ROOT / "downloads/video/big-buck-bunny-1080p60-hevc.mp4",
        SOURCE_URL,
        SOURCE_SHA256,
    )
    control_relative = f"linux/home/SpatialVideoTests/product-controls-hevc-1080p60-{stamp}.mp4"
    steady_relative = f"linux/home/SpatialVideoTests/product-steady-hevc-1080p60-{stamp}.mp4"
    control_id = stable_media_id(control_relative)
    steady_id = stable_media_id(steady_relative)
    report = Report(f"SpatialStudio product media-player Debug Gate ({stamp})")
    report.item("固定测试流 SHA-256", hashlib.sha256(source.read_bytes()).hexdigest() == SOURCE_SHA256)
    report.note(f"source bytes={source.stat().st_size}, sha256={SOURCE_SHA256}")
    report.note(f"controls mediaId={control_id}")
    report.note(f"steady mediaId={steady_id}")
    if args.validate_only:
        report.note("边界：只校验输入与 Linux 脚本，未访问 ADB。")
        report.write(report_path)
        return 0 if report.failures == 0 else 1

    adb: Adb | None = None
    remote_tmp = f"/data/local/tmp/spatial-media-player-{stamp}.mp4"
    opened = False
    linux_window = ""
    linux_session = False
    original_timeout = ""
    original_stay_on = ""
    settings_applied = False
    frame_requests = [
        f"frame-{stamp}-a",
        f"frame-{stamp}-b",
        f"frame-{stamp}-after-recreate",
        f"frame-{stamp}-steady-final",
    ]
    active_metrics = None
    release_metrics = None
    system_media = ""
    surface_log = ""
    try:
        adb = Adb.connect(
            serial=args.serial,
            port=args.adb_server_port,
            wait_seconds=args.wait_for_device,
        )
        model = adb.shell("getprop ro.product.model")
        build = adb.shell("getprop ro.build.display.id")
        report.note(f"Device: {adb.serial} / {model} / {build} / adb-port={adb.port}")
        data_reset = False
        if not args.skip_install:
            data_reset = adb.install_apk(apk_path("Debug"), allow_data_reset=True)
        adb.launch_app()
        time.sleep(8)
        package_dump = adb.package_dump()
        if not adb.service_resolves(RUNTIME_SERVICE) or "DEBUGGABLE" not in package_dump:
            raise DeviceError("Debug 媒体测试 Service 不存在")
        if data_reset:
            version = ensure_rootfs(adb)
            report.note(f"签名冲突已重置数据并恢复 rootfs/overlay：{version}")
        else:
            report.note("签名冲突数据重置：False")

        original_timeout = adb.shell("settings get system screen_off_timeout", check=False)
        original_stay_on = adb.shell("settings get global stay_on_while_plugged_in", check=False)
        adb.shell("settings put system screen_off_timeout 1800000")
        adb.shell("settings put global stay_on_while_plugged_in 7")
        settings_applied = True

        adb.text(["push", str(source), remote_tmp], timeout=180)
        staged = adb.shell(
            f"run-as {PACKAGE} sh -c 'mkdir -p files/linux/home/SpatialVideoTests; "
            f"cp {remote_tmp} files/{control_relative}; cp {remote_tmp} files/{steady_relative}; "
            f"stat -c %s files/{control_relative} files/{steady_relative}'"
        )
        report.item("媒体复制到 app-private Linux home", str(source.stat().st_size) in staged)
        adb.shell(f"rm -f {remote_tmp}", check=False)

        control = MediaEvents(adb, control_id)
        media_service(adb, "OPEN_MEDIA_PLAYER", f"--es media_path {control_relative} --es title product-controls-hevc-1080p60")
        opened = True
        playing = control.wait("media_playback_state", state="PLAYING", timeout=20)
        report.item("播放器进入 PLAYING", playing is not None)
        if playing is None:
            raise DeviceError("产品播放器未进入 PLAYING")
        time.sleep(8)

        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command pause")
        paused = wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PAUSED"))
                and int(event.get("fields", {}).get("positionMs", 0)) >= 1000
                else None
            ),
            10,
            0.5,
        )
        if paused is None:
            raise DeviceError("pause 未进入 PAUSED")
        paused_at = int(paused["fields"]["positionMs"])
        time.sleep(3)
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command volume --ef volume 0.35")
        time.sleep(1)
        paused_after = control.latest("media_playback_state", state="PAUSED")
        pause_ok = paused_after is not None and abs(int(paused_after["fields"]["positionMs"]) - paused_at) <= 250
        report.item("暂停位置稳定且音量控制不推进播放", pause_ok)

        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command seek --el position_ms 30000")
        seek_event = wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PAUSED"))
                and abs(int(event["fields"].get("positionMs", 0)) - 30000) <= 1000
                else None
            ),
            10,
        )
        report.item("seek 到 30 秒", seek_event is not None)

        def capture(request_id: str) -> dict[str, Any]:
            media_service(adb, "CAPTURE_MEDIA_FRAME", f"--es request_id {request_id}")
            event = control.wait("media_frame_probe", request_id=request_id, timeout=30)
            if event is None or event.get("result") != "ok":
                raise DeviceError(f"实际帧/reference 捕获失败：{request_id}")
            fields = event.get("fields", {})
            adb.pull_private(
                f"cache/media-frame-probe/{fields['actualFile']}", output / fields["actualFile"]
            )
            adb.pull_private(
                f"cache/media-frame-probe/{fields['referenceFile']}", output / fields["referenceFile"]
            )
            return event

        first = capture(frame_requests[0])
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command play")
        resumed = wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PLAYING"))
                and int(event["fields"].get("positionMs", 0)) >= 29000
                else None
            ),
            10,
        )
        report.item("seek 后恢复播放", resumed is not None)
        time.sleep(3)
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command pause")
        wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PAUSED"))
                and int(event["fields"].get("positionMs", 0)) >= 32000
                else None
            ),
            10,
            0.5,
        )
        second = capture(frame_requests[1])
        first_fields, second_fields = first["fields"], second["fields"]
        picture_ok = all(
            truth(fields.get(key))
            for fields in (first_fields, second_fields)
            for key in ("contentPass", "referencePass")
        )
        report.item("实际 Surface 帧与 reference 一致", picture_ok)
        report.item("视频画面动态变化", first_fields.get("frameHash") != second_fields.get("frameHash"))

        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command play")
        time.sleep(1)
        surface_request = f"surface-{stamp}"
        media_service(adb, "RECREATE_MEDIA_SURFACE", f"--es request_id {surface_request}")
        recreated = control.wait(
            "media_surface_lifecycle",
            request_id=surface_request,
            phase="recreate_completed",
            timeout=15,
        )
        recreate_ok = bool(
            recreated
            and recreated.get("result") == "ok"
            and int(recreated["fields"].get("generation", 0))
            > int(recreated["fields"].get("beforeGeneration", 0))
            and int(recreated["fields"].get("destroyedCount", 0))
            > int(recreated["fields"].get("beforeDestroyedCount", 0))
        )
        report.item("播放中 Surface destroy/create 收敛", recreate_ok)
        time.sleep(3)
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command pause")
        time.sleep(2)
        after_recreate = capture(frame_requests[2])
        report.item(
            "Surface 重建后画面仍正确",
            truth(after_recreate["fields"].get("contentPass"))
            and truth(after_recreate["fields"].get("referencePass")),
        )
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command play")
        resumed_after = wait_until(
            lambda: control.latest("media_playback_state", state="PLAYING"), 10
        )
        report.item("Surface 重建后继续播放", resumed_after is not None)
        media_service(adb, "CLOSE_MEDIA_PLAYER")
        time.sleep(3)
        opened = False

        initial_checker_hash = ""
        if not args.skip_linux_coexistence:
            broadcast(adb, "STAGE_CLIENT", runtime=True)
            time.sleep(5)
            broadcast(adb, "COMPOSITOR_START", runtime=True)
            time.sleep(8)
            kotlin_mark = len(kotlin_log(adb))
            broadcast(adb, "START_SESSION", runtime=True)
            linux_session = bool(
                wait_until(
                    lambda: '"state":"RUNNING"' in kotlin_log(adb)[kotlin_mark:], 25
                )
            )
            if not linux_session:
                raise DeviceError("Linux coexistence session 未进入 RUNNING")
            native_mark = len(native_log(adb))
            command = "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client checker"
            adb.broadcast(RUNTIME_RECEIVER, ACTION + "RUN_CMD", f"--es cmd '{command}'")
            mapped = wait_until(
                lambda: re.findall(
                    r'"event":"toplevel_mapped"[^\n]*"window_id":"(win-[a-f0-9-]+)"',
                    native_log(adb)[native_mark:],
                ),
                25,
            )
            if not mapped:
                raise DeviceError("Linux checker 未映射")
            linux_window = mapped[-1]
            broadcast(adb, "READBACK", f"--es window_id {linux_window}", runtime=True)
            time.sleep(4)
            readbacks = re.findall(
                rf'"event":"frame_readback_hash"[^\n]*"hash":(\d+)[^\n]*"window_id":"{re.escape(linux_window)}"',
                native_log(adb)[native_mark:],
            )
            if not readbacks:
                raise DeviceError("Linux checker 初始 readback 缺失")
            initial_checker_hash = readbacks[-1]

        steady = MediaEvents(adb, steady_id)
        media_service(adb, "OPEN_MEDIA_PLAYER", f"--es media_path {steady_relative} --es title product-steady-hevc-1080p60")
        opened = True
        if steady.wait("media_playback_state", state="PLAYING", timeout=20) is None:
            raise DeviceError("稳态播放器未进入 PLAYING")
        adb.text(["logcat", "-c"], check=False)
        deadline = time.monotonic() + args.steady_seconds
        while time.monotonic() < deadline:
            time.sleep(1)
            if steady.latest("media_playback_state", state="ERROR"):
                raise DeviceError("稳态播放进入 ERROR")
            adb.wake()
        surface_log = adb.text(["logcat", "-d", "-v", "threadtime"], timeout=120)
        (output / "surface-fps.log").write_text(surface_log, encoding="utf-8")
        fps = sorted(
            float(value)
            for value in re.findall(
                r"SurfaceView\[com\.zkwz\.spatialstudio/com\.zkwz\.spatialstudio\.windowhost\.MediaPlayerActivity\].*FPS for ecs:([0-9.]+)",
                surface_log,
            )
        )
        surface_ok = (
            len(fps) >= max(5, args.steady_seconds - 8)
            and percentile(fps, 0.05) >= 59.0
            and percentile(fps, 0.5) >= 59.5
        )
        report.item(
            "PICO Surface 稳态帧率",
            surface_ok,
            f"samples={len(fps)}, P05={percentile(fps, 0.05):.2f}, median={percentile(fps, 0.5):.2f}",
        )
        report.item("稳态无意外 Surface destroy", f"mediaId={steady_id}" not in surface_log or "phase=destroyed" not in surface_log)
        report.item("未因无人佩戴进入 fallback sleep", "fallback_sleep" not in surface_log or "no_eye_and_psensor_far" not in surface_log)

        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command pause")
        paused_steady = steady.wait("media_playback_state", state="PAUSED", timeout=10)
        steady_position_ok = bool(
            paused_steady
            and int(paused_steady["fields"].get("positionMs", 0))
            >= args.steady_seconds * 1000 - 2000
        )
        report.item("稳态播放位置达到预算", steady_position_ok)
        steady_frame = None
        if paused_steady:
            request_id = frame_requests[3]
            media_service(adb, "CAPTURE_MEDIA_FRAME", f"--es request_id {request_id}")
            steady_frame = steady.wait("media_frame_probe", request_id=request_id, timeout=30)
            if steady_frame:
                fields = steady_frame["fields"]
                adb.pull_private(f"cache/media-frame-probe/{fields['actualFile']}", output / fields["actualFile"])
                adb.pull_private(f"cache/media-frame-probe/{fields['referenceFile']}", output / fields["referenceFile"])
        report.item(
            "稳态最终帧/reference",
            bool(
                steady_frame
                and steady_frame.get("result") == "ok"
                and truth(steady_frame["fields"].get("contentPass"))
                and truth(steady_frame["fields"].get("referencePass"))
            ),
        )
        active_metrics = steady.latest("media_playback_metrics")

        if linux_window:
            broadcast(adb, "READBACK", f"--es window_id {linux_window}", runtime=True)
            time.sleep(4)
            readbacks = re.findall(
                rf'"event":"frame_readback_hash"[^\n]*"hash":(\d+)[^\n]*"window_id":"{re.escape(linux_window)}"',
                native_log(adb),
            )
            frame_count = len(
                re.findall(
                    rf'"event":"frame_presented"[^\n]*"window_id":"{re.escape(linux_window)}"',
                    native_log(adb),
                )
            )
            coexist = bool(readbacks and readbacks[-1] == initial_checker_hash and frame_count >= 2)
            report.item("Linux checker 与视频共存", coexist, f"window={linux_window}, frames={frame_count}")

        media_service(adb, "CLOSE_MEDIA_PLAYER")
        time.sleep(3)
        opened = False
        release_metrics = steady.latest("media_playback_metrics")
        system_media = adb.shell("dumpsys media.metrics", check=False, timeout=120)
        (output / "system-media-metrics.txt").write_text(system_media, encoding="utf-8")

        metrics = release_metrics or active_metrics or {}
        fields = metrics.get("fields", {})
        report.item("QTI HEVC 硬解", bool(re.search(r"qti.*hevc", str(fields.get("videoCodec", "")), re.I)))
        report.item("Android 音频轨存在", bool(fields.get("audioMime")))
        report.item("播放器无 ERROR 状态", steady.latest("media_playback_state", state="ERROR") is None)

        package_uid_match = re.search(r"(?:appId|userId)=(\d+)", package_dump)
        uid = package_uid_match.group(1) if package_uid_match else ""
        nuplayer_lines = [
            line
            for line in system_media.splitlines()
            if "{nuplayer," in line and (not uid or f"({uid}, 0, {uid})" in line)
        ]
        nuplayer = nuplayer_lines[-1] if nuplayer_lines else ""
        frames = system_metric(nuplayer, "android.media.mediaplayer.frames")
        drops = system_metric(nuplayer, "android.media.mediaplayer.dropped")
        playing_ms = system_metric(nuplayer, "android.media.mediaplayer.playingMs")
        drop_rate = 100.0 * drops / frames if frames > 0 and drops >= 0 else 100.0
        audio_lines = [line for line in system_media.splitlines() if "{audiotrack," in line and "underrunFrames=" in line]
        underruns = system_metric(audio_lines[-1] if audio_lines else "", "android.media.audiotrack.underrunFrames")
        performance = (
            frames > 0
            and 0 <= drops
            and drop_rate <= 2.0
            and playing_ms >= args.steady_seconds * 1000 - 2000
            and underruns == 0
        )
        report.item(
            "最终帧/丢帧/音频预算",
            performance,
            f"frames={frames}, drops={drops} ({drop_rate:.3f}%), playingMs={playing_ms}, underrunFrames={underruns}",
        )
    except (DeviceError, OSError, KeyError, ValueError) as error:
        report.item("执行完成", False, str(error))
    finally:
        if adb is not None:
            if opened:
                media_service(adb, "CLOSE_MEDIA_PLAYER")
                time.sleep(2)
            if linux_window:
                broadcast(adb, "CLOSE_WINDOW", f"--es window_id {linux_window}", runtime=True)
            if linux_session:
                broadcast(adb, "STOP_SESSION", runtime=True)
            adb.shell(f"rm -f {remote_tmp}", check=False)
            adb.shell(
                f"run-as {PACKAGE} rm -f files/{control_relative} files/{steady_relative}",
                check=False,
            )
            cache_files = " ".join(
                f"cache/media-frame-probe/{request}-actual.png cache/media-frame-probe/{request}-reference.png"
                for request in frame_requests
            )
            adb.shell(f"run-as {PACKAGE} sh -c 'rm -f {cache_files}'", check=False)
            if settings_applied:
                restore_setting(adb, "system", "screen_off_timeout", original_timeout)
                restore_setting(adb, "global", "stay_on_while_plugged_in", original_stay_on)
                restored_timeout = adb.shell("settings get system screen_off_timeout", check=False)
                restored_stay = adb.shell("settings get global stay_on_while_plugged_in", check=False)
                report.item(
                    "临时常亮设置已恢复",
                    restored_timeout == original_timeout and restored_stay == original_stay_on,
                )
        report.write(report_path)
    return 0 if report.failures == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
