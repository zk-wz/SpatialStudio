#!/usr/bin/env python3
"""Compare Debug Host libmpv hardware/software decoding with the same GPU VO."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import statistics
import time
from datetime import datetime, timezone
from pathlib import Path

from lib.device_common import Adb, BASE_PACKAGE, DeviceError, PACKAGE, REPO_ROOT, RUNTIME_SERVICE, json_events, kotlin_log

ACTION = f"{BASE_PACKAGE}.action.service."
MEDIA_FIXTURE = "SpatialStudioTestCases/videos/bbb-resolution-fps/bbb-source-2160p60.mp4"
SHA = "c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6"


def summarize(events: list[dict], mode: str) -> dict:
    if len(events) < 2:
        raise DeviceError("不足两个有效统计点")
    for e in events:
        f = e["fields"]
        expected = "mediacodec" if mode == "HARDWARE" else "no"
        if (f.get("backend") != "LIBMPV_ANDROID" or f.get("currentVo") != "gpu"
                or f.get("hwdecApi") != expected or int(f.get("errors", -1)) != 0
                or f.get("fallbackReason") or f.get("benchmarkDecode") != mode):
            raise DeviceError(f"播放器模式/后端/错误断言失败：{f}")
    a, b = events[0], events[-1]
    seconds = (int(b["timestampMono"]) - int(a["timestampMono"])) / 1e9
    if seconds <= 0:
        raise DeviceError("无效的单调时间区间")
    x, y = a["fields"], b["fields"]
    if any(e["fields"]["surfaceGeneration"] != x["surfaceGeneration"] for e in events):
        raise DeviceError("采样期间Surface重建，不能合并计数")
    def delta(key):
        start, end = int(x[key]), int(y[key])
        if start < 0 or end < start:
            raise DeviceError(f"计数器未知或重置：{key}")
        return end - start
    updates = delta("surfaceUpdates")
    return dict(mode=mode, wallSeconds=seconds, surfaceUpdates=updates,
                surfaceUpdateFps=updates / seconds,
                decoderDrops=delta("decoderDrops"), outputDrops=delta("outputDrops"),
                videoAdvanceSeconds=delta("positionMs") / 1000,
                surfaceGeneration=y["surfaceGeneration"],
                decodedFrames=None, opticalFps=None,
                note="TextureView接收GPU输出的更新次数；不是独立视频帧/解码总数/头显光学帧数")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--seconds", type=int, default=30)
    p.add_argument("--samples", type=int, default=3)
    p.add_argument("--output", type=Path)
    args = p.parse_args()
    if not 10 <= args.seconds <= 60 or not 1 <= args.samples <= 3:
        p.error("seconds=10..60，samples=1..3")
    output = args.output or REPO_ROOT / "tmp" / "video-decode-ab" / datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    output = output.resolve()
    if not output.is_relative_to(REPO_ROOT / "tmp"):
        p.error("output 必须位于项目 tmp 中")
    output.mkdir(parents=True, exist_ok=False)
    adb = Adb.connect()
    if "DEBUGGABLE" not in adb.package_dump():
        raise DeviceError("要求已安装Debug APK")
    _, _, private_home = adb.guest_account()
    MEDIA = private_home.removeprefix("files/") + "/" + MEDIA_FIXTURE
    identity = adb.shell(f"run-as {PACKAGE} sha256sum files/{MEDIA}").split()[0]
    if identity != SHA:
        raise DeviceError("视频摘要不匹配")
    env = dict(schema=1, suite="host-video-decode-ab-v1", sourceSha256=SHA,
               sourceDimensions="3840x2160", sourceFps=60, sourceStartSeconds=30,
               renderer="libmpv vo=gpu gpu-api=opengl gpu-context=android", samples=args.samples,
               device=adb.shell("getprop ro.build.display.id; uname -r; getconf PAGESIZE"),
               coexistingWindows="保留已有用户窗口；环境原始状态见 environment-window.txt",
               opticalVerified=False)
    (output / "environment.json").write_text(json.dumps(env, ensure_ascii=False, indent=2))
    (output / "environment-window.txt").write_text("SurfaceFlinger layer count=" + str(len(adb.shell("dumpsys SurfaceFlinger --list").splitlines())) + "\n用户窗口保持原状，未采集标题。\n")
    results = []
    active = None
    try:
        for sample in range(args.samples):
            modes = ("HARDWARE", "SOFTWARE") if sample % 2 == 0 else ("SOFTWARE", "HARDWARE")
            for mode in modes:
                old = {e.get("windowId") for e in json_events(kotlin_log(adb))}
                adb.wake()
                adb.start_service(RUNTIME_SERVICE, ACTION + "OPEN_MEDIA_PLAYER",
                    ["--es", "media_path", MEDIA, "--es", "title", f"4K60 {mode}", "--es", "benchmark_decode", mode])
                deadline = time.monotonic() + args.seconds + 50
                collected = {}
                baseline = None
                while time.monotonic() < deadline:
                    for e in json_events(kotlin_log(adb)):
                        if e.get("windowId") in old or not e.get("windowId"):
                            continue
                        f = e.get("fields", {})
                        pass
                        active = e["windowId"]
                        if e.get("event") == "media_playback_state" and f.get("state") == "ERROR":
                            raise DeviceError("播放失败：" + str(f.get("error", f.get("detail"))))
                        if e.get("event") == "media_playback_metrics" and f.get("benchmarkDecode") == mode:
                            collected[e["timestampMono"]] = e
                    points = sorted(collected.values(), key=lambda e: e["timestampMono"])
                    ready = [e for e in points if int(e["fields"].get("playingMs", -1)) >= 5000]
                    if ready:
                        baseline = ready[0]
                        eligible = [e for e in ready if e["timestampMono"] >= baseline["timestampMono"]]
                        if (eligible[-1]["timestampMono"] - baseline["timestampMono"]) / 1e9 >= args.seconds:
                            break
                    time.sleep(1)
                else:
                    raise DeviceError("超时：没有完整采样区间")
                prefix = f"{sample + 1}-{mode.lower()}"
                (output / f"{prefix}.json").write_text(json.dumps(points, ensure_ascii=False, indent=2))
                codec_dump = adb.shell("dumpsys media.codec; dumpsys media.metrics", check=False)
                codec_names = sorted(set(re.findall(r"(?:c2|OMX)\.[A-Za-z0-9_.-]+", codec_dump)))
                (output / f"{prefix}-codec.txt").write_text("\n".join(codec_names) + "\n")
                (output / f"{prefix}-thermal.txt").write_text(adb.shell("dumpsys thermalservice; dumpsys battery", check=False))
                result = summarize(eligible, mode)
                result["sample"] = sample + 1
                results.append(result)
                (output / "results.json").write_text(json.dumps(results, ensure_ascii=False, indent=2))
                print(json.dumps(result, ensure_ascii=False), flush=True)
                adb.start_service(RUNTIME_SERVICE, ACTION + "CLOSE_MEDIA_PLAYER", ["--es", "window_id", active])
                active = None
                time.sleep(5)
        lines = ["# 4K60 Host 播放器软硬解对照", "", "|模式|样本数|Surface更新fps中位数|VO丢帧中位数|", "|---|---:|---:|---:|"]
        for mode in ("HARDWARE", "SOFTWARE"):
            rows = [r for r in results if r["mode"] == mode]
            lines.append(f"|{mode}|{len(rows)}|{statistics.median(r['surfaceUpdateFps'] for r in rows):.2f}|{statistics.median(r['outputDrops'] for r in rows):.0f}|")
        lines += ["", "Surface更新为TextureView接收GPU输出的次数，不等于独立视频帧或头显光学帧；解码总帧数未知。硬件codec身份需结合codec原始记录确认。Chromium与Guest标准适配器未在本测试验证。"]
        (output / "summary.md").write_text("\n".join(lines) + "\n")
        print(output, flush=True)
    except Exception as error:
        (output / "FAILED.txt").write_text(str(error))
        raise
    finally:
        if active:
            adb.start_service(RUNTIME_SERVICE, ACTION + "CLOSE_MEDIA_PLAYER", ["--es", "window_id", active])


if __name__ == "__main__":
    main()
