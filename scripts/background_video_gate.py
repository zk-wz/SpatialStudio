#!/usr/bin/env python3
"""Headless Android video baseline executed from WSL/Linux."""

from __future__ import annotations

import argparse
import hashlib
import re
import time
from datetime import datetime
from pathlib import Path
from typing import Any

from lib.device_common import (
    Adb, DeviceError, PACKAGE, REPO_ROOT, Report, apk_path,
    ensure_download, ensure_rootfs, json_events, kotlin_log, wait_until,
)

ACTION = "com.zkwz.spatialstudio.action."
SERVICE = f"{PACKAGE}/.windowhost.BackgroundVideoBenchmarkService"
SOURCES: dict[str, dict[str, Any]] = {
    "1080p60": {"file": "big-buck-bunny-1080p60-h264.mp4", "url": "https://raw.githubusercontent.com/chthomos/video-media-samples/997cb58f16bc3433652506910734be75bc64d768/big-buck-bunny-1080p-60fps-30sec.mp4", "size": 14423025, "sha256": "badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6", "evidence": "Git commit 997cb58f16bc3433652506910734be75bc64d768"},
    "2k30": {"file": "video-1440p.mp4", "url": "https://remotion.media/video-1440p.mp4", "size": 32472765, "sha256": "d77a54f1debd6f8f51577a456536d897058a4d9e05adfe818b1a9cf1acb5a536", "evidence": "Remotion public media fixture catalog"},
    "4k30": {"file": "aosp-4k30-hevc.mp4", "url": "https://android.googlesource.com/platform/media/cts/+/cea163f6fda61461bcb0e8d0d9e57865edce0074/cts/tests/media/CtsMediaV2TestCases/bbb_3840x2160_30fps_hevc_main_l50.mp4?format=TEXT", "size": 204956, "sha256": "c97181316d9b5282ee3db7a88495b444c6a42a926c8fc54d3cf38af89083bbde", "evidence": "AOSP blob 761f8fe569525d489a314467cad3e17515f692bc", "gitiles": True},
    "4k60": {"file": "bbb-4k60-h264.mp4", "url": "https://mirrors.mit.edu/kodi/demo-files/BBB/bbb_sunflower_2160p_60fps_normal.mp4", "size": 155471534, "sha256": "c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6", "evidence": "Blender Big Buck Bunny 2160p60 fixture via MIT Kodi mirror"},
}
SCENARIOS: dict[str, dict[str, Any]] = {
    "1080p60": {"source": "1080p60", "width": 1920, "height": 1080, "fps": 60, "streams": 1},
    "2k30": {"source": "2k30", "width": 2560, "height": 1440, "fps": 30, "streams": 1},
    "4k30": {"source": "4k30", "width": 3840, "height": 2160, "fps": 30, "streams": 1},
    "4k60": {"source": "4k60", "width": 3840, "height": 2160, "fps": 60, "streams": 1},
    "multi-2x1080p60": {"source": "1080p60", "width": 1920, "height": 1080, "fps": 60, "streams": 2},
    "multi-4x1080p60": {"source": "1080p60", "width": 1920, "height": 1080, "fps": 60, "streams": 4},
    "seek-1080p60": {"source": "1080p60", "width": 1920, "height": 1080, "fps": 60, "streams": 1, "seek": "20000,5000"},
}


def find_result(adb: Adb, run_id: str):
    found = None
    for event in json_events(kotlin_log(adb)):
        if event.get("event") == "background_video_benchmark_result" and event.get("fields", {}).get("runId") == run_id:
            found = event
    return found


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--wait-for-device", type=int, default=30)
    parser.add_argument("--adb-server-port", type=int, default=0)
    parser.add_argument("--scenario", choices=(*SCENARIOS, "all"), default="1080p60")
    parser.add_argument("--duration-seconds", type=int, choices=range(10, 121), default=20)
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--validate-only", action="store_true")
    parser.add_argument("--serial", default="")
    args = parser.parse_args()

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    report_path = REPO_ROOT / f"tmp/background-video-{stamp}/report.md"
    report = Report(f"SpatialStudio headless background-video baseline ({stamp})")
    selected = list(SCENARIOS) if args.scenario == "all" else [args.scenario]
    source_paths: dict[str, Path] = {}
    for source_name in dict.fromkeys(SCENARIOS[name]["source"] for name in selected):
        source = SOURCES[source_name]
        path = ensure_download(
            REPO_ROOT / "downloads/video" / source["file"], source["url"], source["sha256"],
            size=source["size"], gitiles_base64=source.get("gitiles", False),
        )
        source_paths[source_name] = path
        report.item(f"输入 {source_name}", path.stat().st_size == source["size"] and hashlib.sha256(path.read_bytes()).hexdigest() == source["sha256"], f"bytes={source['size']}, sha256={source['sha256']}, {source['evidence']}")
    report.note(f"scenarios={', '.join(selected)}")
    if args.validate_only:
        report.note("边界：只校验输入与 Linux 脚本，未访问 ADB。")
        report.write(report_path)
        return 0 if report.failures == 0 else 1

    adb = None
    staged: list[str] = []
    try:
        adb = Adb.connect(serial=args.serial, port=args.adb_server_port, wait_seconds=args.wait_for_device)
        report.note(f"Device: {adb.serial} / {adb.shell('getprop ro.product.model')} / {adb.shell('getprop ro.build.display.id')} / adb-port={adb.port}")
        reset = False if args.skip_install else adb.install_apk(apk_path("Debug"), allow_data_reset=True)
        # The exported service is Debug-only and shell-startable. Do not launch
        # an Activity and do not synthesize HOME: on PICO, HOME opens the user's
        # resource library and makes a headless benchmark visibly disruptive.
        adb.shell(f"am force-stop {PACKAGE}", check=False)
        package_dump = adb.package_dump()
        service_query = adb.shell(
            f"cmd package query-services --brief -n {SERVICE}", check=False
        )
        components_ok = (
            "BackgroundVideoBenchmarkService" in service_query
            and "DEBUGGABLE" in package_dump
        )
        report.item("Debug 后台视频组件存在", components_ok)
        if not components_ok:
            raise DeviceError("Debug background-video receiver/service 不存在")
        if reset:
            report.note(f"签名冲突重置后 rootfs/overlay 恢复：{ensure_rootfs(adb)}")
        else:
            report.note("签名冲突数据重置：False")

        for scenario_name in selected:
            case = SCENARIOS[scenario_name]
            source = SOURCES[case["source"]]
            path = source_paths[case["source"]]
            run_id = f"background-video-{scenario_name}-{stamp}"
            remote = f"/data/local/tmp/spatial-background-video-{stamp}.mp4"
            private = f"media-gate/{scenario_name}.mp4"
            staged.append(private)
            adb.text(["push", str(path), remote], timeout=240)
            size_text = adb.shell(f"run-as {PACKAGE} sh -c 'mkdir -p files/media-gate; cp {remote} files/{private}; stat -c %s files/{private}'")
            if str(source["size"]) not in size_text:
                raise DeviceError(f"{scenario_name} 私有媒体复制失败：{size_text}")
            adb.shell(f"rm -f {remote}", check=False)
            duration_ms = max(args.duration_seconds * 1000, 14000 if case.get("seek") else 10000)
            extras = f"--es media_path '{private}' --es run_id '{run_id}' --es scenario '{scenario_name}' --ei stream_count {case['streams']} --el duration_ms {duration_ms} --ei expected_width {case['width']} --ei expected_height {case['height']} --ef minimum_fps {case['fps']}"
            if case.get("seek"):
                extras += f" --es seek_targets_ms '{case['seek']}'"
            adb.shell(
                f"am start-foreground-service -n {SERVICE} "
                f"-a {ACTION}START_BACKGROUND_VIDEO_BENCHMARK {extras}"
            )
            time.sleep(1)
            activities = adb.shell("dumpsys activity activities", check=False)
            report.item(
                f"{scenario_name} 无前台应用/视频窗口",
                not re.search(
                    rf"mResumedActivity.*({re.escape(PACKAGE)}|MediaPlayerActivity)",
                    activities,
                ),
            )
            result = wait_until(lambda: find_result(adb, run_id), duration_ms / 1000 + 35, 2)
            if result is None:
                raise DeviceError(f"{scenario_name} 在时限内没有结果")
            fields = result.get("fields", {})
            report.item(f"{scenario_name} 性能 Gate", result.get("result") == "ok", f"failedChecks={fields.get('failedChecks')}, detail={fields.get('detail')}")
            for index in range(int(fields.get("streamCount", 0))):
                report.note(f"{scenario_name}/stream{index}: codec={fields.get(f'stream{index}Codec')}, hardware={fields.get(f'stream{index}Hardware')}, surface/player/drop={fields.get(f'stream{index}Frames')}/{fields.get(f'stream{index}PlayerFrames')}/{fields.get(f'stream{index}DroppedFrames')}, actual={fields.get(f'stream{index}ActualFps')}fps, P50/P95/P99={fields.get(f'stream{index}P50Ms')}/{fields.get(f'stream{index}P95Ms')}/{fields.get(f'stream{index}P99Ms')}ms, deadlineMissRate={fields.get(f'stream{index}DeadlineMissRate')}, dropRate={fields.get(f'stream{index}DropRate')}, firstFrame={fields.get(f'stream{index}FirstFrameMs')}ms, seekCompleteMax={fields.get(f'stream{index}SeekCompleteMaxMs')}ms, seekFrameMax={fields.get(f'stream{index}SeekFrameMaxMs')}ms")
        report.note("边界：证明 Android Codec2 硬解与离屏 Surface queue；不证明 PICO WindowContainer 或 guest Turnip/Zink。")
    except (DeviceError, OSError, ValueError) as error:
        report.item("执行完成", False, str(error))
    finally:
        if adb is not None:
            adb.shell(f"am stopservice -n {SERVICE}", check=False)
            adb.shell(f"rm -f /data/local/tmp/spatial-background-video-{stamp}.mp4", check=False)
            for private in staged:
                adb.shell(f"run-as {PACKAGE} rm -f files/{private}", check=False)
        report.write(report_path)
    return 0 if report.failures == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
