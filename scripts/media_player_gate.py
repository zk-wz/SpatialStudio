#!/usr/bin/env python3
"""Product MediaPlayer Debug Gate executed entirely from WSL/Linux."""

from __future__ import annotations

import argparse
import hashlib
import http.client
import math
import re
import shlex
import subprocess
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
SOURCE_PROFILES = {
    "hevc": {
        "file": "big-buck-bunny-1080p60-hevc.mp4",
        "url": SOURCE_URL,
        "sha256": SOURCE_SHA256,
        "codec": r"qti.*hevc",
        "seekMs": 30_000,
    },
    "avc": {
        "file": "big-buck-bunny-1080p60-h264.mp4",
        "url": "https://raw.githubusercontent.com/chthomos/video-media-samples/997cb58f16bc3433652506910734be75bc64d768/big-buck-bunny-1080p-60fps-30sec.mp4",
        "sha256": "badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6",
        "codec": r"qti.*avc",
        "seekMs": 10_000,
    },
}


def stable_media_id(relative: str) -> str:
    return hashlib.sha256(relative.encode()).digest()[:12].hex()


def truth(value: Any) -> bool:
    return value is True or str(value).lower() == "true"


def libmpv_budget(fields: dict[str, Any], steady_seconds: int) -> bool:
    """Texture-consumer cadence, not decoder frame count or headset optical FPS."""
    try:
        frames = int(fields.get("surfaceUpdates", -1))
        span_ms = int(fields.get("surfaceUpdateSpanMs", -1))
        dropped = int(fields.get("droppedFrames", -1))
        avsync = float(fields.get("avSyncDeltaMs", "nan"))
        return (
            fields.get("backend") == "LIBMPV_ANDROID"
            and fields.get("decodePath") == "MEDIACODEC"
            and not fields.get("fallbackReason")
            and int(fields.get("errors", -1)) == 0
            and int(fields.get("playingMs", -1)) >= steady_seconds * 1000 - 2000
            and span_ms >= steady_seconds * 1000 - 2000
            and frames > 1
            and 59.0 <= (frames - 1) * 1000 / span_ms <= 61.0
            and 0 <= dropped <= frames * 0.02
            and math.isfinite(avsync) and abs(avsync) <= 100.0
        )
    except (TypeError, ValueError, ZeroDivisionError):
        return False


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
    parser.add_argument("--wait-for-device", type=int, default=None)
    parser.add_argument("--steady-seconds", type=int, default=60)
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--skip-linux-coexistence", action="store_true")
    parser.add_argument("--validate-only", action="store_true")
    parser.add_argument("--source-profile", choices=tuple(SOURCE_PROFILES), default="hevc")
    parser.add_argument("--expected-backend", choices=("LIBMPV_ANDROID", "FRAMEWORK_MEDIAPLAYER"), default="LIBMPV_ANDROID")
    parser.add_argument("--serial", default="")
    args = parser.parse_args()
    if args.steady_seconds < 10:
        parser.error("--steady-seconds must be at least 10 (short runs are not a release Gate)")

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    source_profile = SOURCE_PROFILES[args.source_profile]
    seek_ms = int(source_profile["seekMs"])
    output = REPO_ROOT / f"tmp/media-player-{stamp}"
    report_path = output / "report.md"
    output.mkdir(parents=True, exist_ok=True)
    report = Report(f"SpatialStudio product media-player Debug Gate ({stamp})")
    preflight: Adb | None = None
    try:
        if not args.validate_only:
            preflight = Adb.connect(serial=args.serial, wait_seconds=args.wait_for_device)
            if "mWakefulness=Awake" not in preflight.shell("dumpsys power"):
                raise DeviceError("设备未处于 Awake；请唤醒/佩戴后重跑，不开始下载或安装")
        source = ensure_download(
            REPO_ROOT / "downloads/video" / source_profile["file"],
            source_profile["url"],
            source_profile["sha256"],
        )
    except (DeviceError, OSError, http.client.HTTPException, KeyboardInterrupt) as error:
        report.item("预检/样本准备", False, str(error) or "用户中断")
        report.write(report_path)
        return 1
    control_relative = f"linux/home/SpatialVideoTests/product-controls-{args.source_profile}-1080p60-{stamp}.mp4"
    steady_relative = f"linux/home/SpatialVideoTests/product-steady-{args.source_profile}-1080p60-{stamp}.mp4"
    control_id = stable_media_id(control_relative)
    steady_id = stable_media_id(steady_relative)
    report.item(
        "固定测试流 SHA-256",
        True,
    )
    report.note(
        f"source profile={args.source_profile}, bytes={source.stat().st_size}, "
        f"sha256={source_profile['sha256']}"
    )
    report.note(f"controls mediaId={control_id}")
    report.note(f"steady mediaId={steady_id}")
    report.note(f"expected backend={args.expected_backend}; fallback 不可通过新引擎 Gate")
    if args.validate_only:
        report.note("边界：只校验输入与 Linux 脚本，未访问 ADB。")
        report.write(report_path)
        return 0 if report.failures == 0 else 1

    adb: Adb | None = None
    remote_tmp = f"/data/local/tmp/spatial-media-player-{stamp}.mp4"
    opened = False
    linux_window = ""
    linux_session = False
    linux_session_owned = False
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
        adb = preflight
        assert adb is not None
        model = adb.shell("getprop ro.product.model")
        build = adb.shell("getprop ro.build.display.id")
        report.note(f"Device: {adb.serial} / {model} / {build} / adb 由 spatialstudio.local.toml 配置")
        if "mWakefulness=Awake" not in adb.shell("dumpsys power"):
            raise DeviceError("设备未处于 Awake；请唤醒/佩戴后重跑，不把 ADB 在线视作显示验证")
        data_reset = False
        if not args.skip_install:
            data_reset = adb.install_apk(apk_path("Debug"), allow_data_reset=True)
        package_dump = adb.package_dump()
        if not adb.service_resolves(RUNTIME_SERVICE) or "DEBUGGABLE" not in package_dump:
            raise DeviceError("Debug 媒体测试 Service 不存在")
        if data_reset:
            version = ensure_rootfs(adb)
            report.note(f"签名冲突已重置数据并恢复 rootfs/overlay：{version}")
        else:
            report.note("签名冲突数据重置：False")

        _, _, private_home = adb.guest_account()
        relative_home = private_home.removeprefix("files/")
        control_relative = relative_home + "/" + control_relative.removeprefix("linux/home/")
        steady_relative = relative_home + "/" + steady_relative.removeprefix("linux/home/")
        control_id = stable_media_id(control_relative)
        steady_id = stable_media_id(steady_relative)
        original_timeout = adb.shell("settings get system screen_off_timeout", check=False)
        original_stay_on = adb.shell("settings get global stay_on_while_plugged_in", check=False)
        adb.shell("settings put system screen_off_timeout 1800000")
        adb.shell("settings put global stay_on_while_plugged_in 7")
        settings_applied = True

        adb.text(["push", str(source), remote_tmp], timeout=180)
        staged = adb.shell(
            f"run-as {PACKAGE} sh -c 'mkdir -p {private_home}/SpatialVideoTests; "
            f"cp {remote_tmp} files/{control_relative}; cp {remote_tmp} files/{steady_relative}; "
            f"stat -c %s files/{control_relative} files/{steady_relative}'"
        )
        report.item("媒体复制到 app-private Linux home", str(source.stat().st_size) in staged)
        adb.shell(f"rm -f {remote_tmp}", check=False)

        control = MediaEvents(adb, control_id)
        media_service(adb, "OPEN_MEDIA_PLAYER", f"--es media_path {control_relative} --es title product-controls-{args.source_profile}-1080p60")
        opened = True
        playing = control.wait("media_playback_state", state="PLAYING", timeout=20)
        report.item("播放器进入 PLAYING", playing is not None)
        if playing is None:
            raise DeviceError("产品播放器未进入 PLAYING")
        if playing.get("fields", {}).get("backend") != args.expected_backend:
            raise DeviceError(f"播放器 backend 与 Gate 目标不符：{playing.get('fields', {}).get('backend')}")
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

        media_service(adb, "CONTROL_MEDIA_PLAYER", f"--es command seek --el position_ms {seek_ms}")
        seek_event = wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PAUSED"))
                and abs(int(event["fields"].get("positionMs", 0)) - seek_ms) <= 1000
                else None
            ),
            10,
        )
        report.item(f"seek 到 {seek_ms} ms", seek_event is not None)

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
            adb.pull_private(
                f"cache/media-frame-probe/{fields['windowFile']}", output / fields["windowFile"]
            )
            return event

        first = capture(frame_requests[0])
        media_service(adb, "CONTROL_MEDIA_PLAYER", "--es command play")
        resumed = wait_until(
            lambda: (
                event
                if (event := control.latest("media_playback_state", state="PLAYING"))
                and int(event["fields"].get("positionMs", 0)) >= seek_ms - 1000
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
                and int(event["fields"].get("positionMs", 0)) >= seek_ms + 2000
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
        rounded_frame_ok = all(
            truth(fields.get(key))
            for fields in (first_fields, second_fields)
            for key in (
                "outerFrameTransparent",
                "contentCornersTransparent",
            )
        )
        report.item("媒体窗口透明 frame 与四个内容小圆角", rounded_frame_ok)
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
            and truth(after_recreate["fields"].get("referencePass"))
            and truth(after_recreate["fields"].get("outerFrameTransparent"))
            and truth(after_recreate["fields"].get("contentCornersTransparent")),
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
            current_pid_text = adb.shell(f"pidof {PACKAGE}", check=False).split()
            current_pid = int(current_pid_text[0]) if current_pid_text else -1
            current_runtime_states = [
                event.get("fields", {}).get("state", "")
                for event in json_events(kotlin_log(adb))
                if event.get("event") == "session_state" and int(event.get("pid", -1)) == current_pid
            ]
            linux_session = bool(current_runtime_states and current_runtime_states[-1] == "RUNNING")
            if not linux_session:
                kotlin_mark = len(kotlin_log(adb))
                media_service(adb, "START_RUNTIME")
                linux_session = bool(
                    wait_until(
                        lambda: '"event":"session_state"' in kotlin_log(adb)[kotlin_mark:]
                        and '"state":"RUNNING"' in kotlin_log(adb)[kotlin_mark:],
                        25,
                    )
                )
                linux_session_owned = linux_session
            if not linux_session:
                raise DeviceError("Linux coexistence session 未进入 RUNNING")
            native_mark = len(native_log(adb))
            media_service(adb, "LAUNCH_SHM_PROBE", "--es mode checker")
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

            def capture_checker(request_id: str) -> str:
                time.sleep(2)
                media_service(
                    adb,
                    "CAPTURE_WINDOW",
                    f"--es window_id {linux_window} --es request_id {request_id}",
                )

                def result_event() -> dict[str, Any] | None:
                    matches = [
                        event
                        for event in json_events(kotlin_log(adb))
                        if event.get("event") == "window_capture_result"
                        and event.get("windowId") == linux_window
                        and event.get("fields", {}).get("requestId") == request_id
                    ]
                    return matches[-1] if matches else None

                event = wait_until(result_event, 25)
                if not event or event.get("result") != "ok":
                    raise DeviceError(f"Linux checker Surface 抓取失败：{request_id}")
                relative_path = event.get("fields", {}).get("relativePath", "")
                local_path = output / f"{request_id}.png"
                adb.pull_private(relative_path, local_path)
                return hashlib.sha256(local_path.read_bytes()).hexdigest()

            initial_checker_hash = capture_checker(f"checker-{stamp}-before")

        steady = MediaEvents(adb, steady_id)
        media_service(adb, "OPEN_MEDIA_PLAYER", f"--es media_path {steady_relative} --es title product-steady-{args.source_profile}-1080p60")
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
        # Vendor logcat can contain non-UTF-8 bytes. Preserve the raw evidence;
        # replacement decoding is only for ASCII metric matching, not an IPC parser.
        surface_bytes = adb.command(["logcat", "-d", "-v", "threadtime"], binary=True, timeout=120).stdout
        (output / "surface-fps.log").write_bytes(surface_bytes)
        surface_log = surface_bytes.decode("utf-8", errors="replace")
        fps = sorted(
            float(value)
            for value in re.findall(
                r"[^\n]*MediaPlayerActivity[^\n]*FPS for ecs:([0-9.]+)",
                surface_log,
            )
        )
        surface_ok = (
            len(fps) >= max(5, args.steady_seconds - 8)
            and percentile(fps, 0.05) >= 59.0
            and percentile(fps, 0.5) >= 59.5
        )
        if fps:
            report.item(
                "PICO SurfaceView 稳态帧率",
                surface_ok,
                f"samples={len(fps)}, P05={percentile(fps, 0.05):.2f}, "
                f"median={percentile(fps, 0.5):.2f}",
            )
        else:
            hwui_samples = len(
                re.findall(
                    r"PXR-HWUI:.*processNodeMetrics: Activity: "
                    r"com\.zkwz\.spatialstudio/com\.zkwz\.spatialstudio\.windowhost\.MediaPlayerActivity",
                    surface_log,
                )
            )
            report.item(
                "PICO HWUI TextureView 合成节点持续活跃",
                hwui_samples >= max(2, args.steady_seconds // 6),
                f"samples={hwui_samples}; 合成节点活跃不等于呈现帧率，后续按 backend 校验预算",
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
                adb.pull_private(f"cache/media-frame-probe/{fields['windowFile']}", output / fields["windowFile"])
        report.item(
            "稳态最终帧/reference",
            bool(
                steady_frame
                and steady_frame.get("result") == "ok"
                and truth(steady_frame["fields"].get("contentPass"))
                and truth(steady_frame["fields"].get("referencePass"))
                and truth(steady_frame["fields"].get("outerFrameTransparent"))
                and truth(steady_frame["fields"].get("contentCornersTransparent"))
            ),
        )
        active_metrics = steady.latest("media_playback_metrics")

        if linux_window:
            final_checker_hash = capture_checker(f"checker-{stamp}-after")
            report.item(
                "Linux checker 与视频共存",
                final_checker_hash == initial_checker_hash,
                f"window={linux_window}, sha256={final_checker_hash}",
            )

        media_service(adb, "CLOSE_MEDIA_PLAYER")
        time.sleep(3)
        opened = False
        release_metrics = steady.latest("media_playback_metrics")
        system_media = adb.shell("dumpsys media.metrics", check=False, timeout=120)
        (output / "system-media-metrics.txt").write_text(system_media, encoding="utf-8")

        metrics = release_metrics or active_metrics or {}
        fields = metrics.get("fields", {})
        report.item("实际 backend 与目标一致", fields.get("backend") == args.expected_backend)
        if args.expected_backend == "FRAMEWORK_MEDIAPLAYER":
            report.item(
                f"QTI {args.source_profile.upper()} 硬解",
                bool(re.search(source_profile["codec"], str(fields.get("videoCodec", "")), re.I)),
            )
        else:
            report.item("libmpv MediaCodec 路径", fields.get("decodePath") == "MEDIACODEC")
            report.note("MediaCodec API 不证明实际硬件 codec；Texture 更新率不证明头显光学帧率。")
        report.item("Android 音频轨存在", bool(fields.get("audioMime") or fields.get("audioCodec")))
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
        audio_lines = [line for line in system_media.splitlines() if "{audiotrack," in line and "underrunFrames=" in line
                       and uid and f"({uid}, 0, {uid})" in line]
        underruns = system_metric(audio_lines[-1] if audio_lines else "", "android.media.audiotrack.underrunFrames")
        performance = (
            frames > 0
            and 0 <= drops
            and drop_rate <= 2.0
            and playing_ms >= args.steady_seconds * 1000 - 2000
            and underruns == 0
        )
        if args.expected_backend == "LIBMPV_ANDROID":
            frames = int(fields.get("surfaceUpdates", -1))
            drops = int(fields.get("droppedFrames", -1))
            playing_ms = int(fields.get("playingMs", -1))
            performance = libmpv_budget(fields, args.steady_seconds) and underruns == 0
            drop_rate = 100.0 * drops / frames if frames > 0 and drops >= 0 else 100.0
        report.item(
            "最终 consumer 帧/丢帧/音频预算（按 backend）",
            performance,
            f"frames={frames}, drops={drops} ({drop_rate:.3f}%), playingMs={playing_ms}, underrunFrames={underruns}",
        )
    except (DeviceError, OSError, KeyError, ValueError) as error:
        report.item("执行完成", False, str(error))
    finally:
        if adb is not None:
            try:
                if opened:
                    media_service(adb, "CLOSE_MEDIA_PLAYER")
                    time.sleep(2)
                if linux_window:
                    media_service(adb, "CLOSE_WINDOW", f"--es window_id {linux_window}")
                if linux_session_owned:
                    media_service(adb, "STOP_RUNTIME")
                adb.shell(f"rm -f {remote_tmp}", check=False)
                adb.shell(
                    f"run-as {PACKAGE} rm -f files/{control_relative} files/{steady_relative}",
                    check=False,
                )
                cache_files = " ".join(
                    f"cache/media-frame-probe/{request}-{suffix}.png"
                    for request in frame_requests
                    for suffix in ("actual", "reference", "window")
                )
                cache_files += (
                    f" cache/window-captures/checker-{stamp}-before.png"
                    f" cache/window-captures/checker-{stamp}-after.png"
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
            except (DeviceError, OSError, subprocess.TimeoutExpired, TimeoutError) as cleanup_error:
                report.item("设备清理", False, str(cleanup_error))
        report.write(report_path)
    return 0 if report.failures == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
