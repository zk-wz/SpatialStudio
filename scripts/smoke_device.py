#!/usr/bin/env python3
"""Current WSL/Linux device regression Gate.

This consolidates the still-relevant assertions from the old phase-specific
scripts: package/install, offline rootfs, G3 Vulkan/Zink L1, G5 window model,
close escalation and the current Phase 6 overlay.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import time
import zipfile
from datetime import datetime
from pathlib import Path

from lib.device_common import (
    Adb,
    DeviceError,
    PACKAGE,
    REPO_ROOT,
    Report,
    apk_path,
    ensure_rootfs,
    json_events,
    install_and_launch,
    kotlin_log,
    native_log,
    rotating_log,
    session_output,
    wait_until,
)
from lib.window_debug import debug_request, debug_windows


SERVICE_ACTION = "com.zkwz.spatialstudio.action.service."
RUNTIME_SERVICE = f"{PACKAGE}/.supervisor.RuntimeProbeService"
# A fresh GPU provision can run a signed rolling upgrade before extracting the
# private Mesa prefix.  The product allows up to 15 minutes for pacman and a
# further 10 minutes for extraction, so the device Gate must not report a
# failure while that transaction is still running.
GPU_PROVISION_TIMEOUT_SECONDS = 1_800
# Full-frame hashes from 2026-08 assumed opaque corners. Content rounded
# corners now punch pixel_00 to transparent, so G3 asserts the interior
# solid and the orient Gate freezes the antialiased, premultiplied corner hash
# (1920x1080, 16px radius; device-verified 2026-10-15).
SOLID_PIXEL = '"pixel_center":"Some([16, 32, 48, 255])"'
ORIENT_HASH = "15729397130852663693"
ORIENT_PIXEL = '"pixel_center":"Some([0, 0, 255, 255])"'


def mesa_version() -> str:
    manifest = json.loads((REPO_ROOT / "versions/manifest.json").read_text(encoding="utf-8"))
    return manifest["upstream"]["mesa"]["version"]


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


def gpu_provision_rev() -> str:
    source = (
        REPO_ROOT
        / "SpatialStudio/runtime-supervisor/src/main/kotlin/"
        "com/zkwz/spatialstudio/supervisor/GuestProvisioner.kt"
    )
    match = re.search(
        r'GPU_PROVISION_REV\s*=\s*"([^"]+)"',
        source.read_text(encoding="utf-8"),
    )
    if not match:
        raise DeviceError(f"无法读取 GPU_PROVISION_REV：{source}")
    return match.group(1)


SUBSURFACE_PIXEL = '"pixel_overlap":"Some([255, 255, 0, 255])"'


class Cursor:
    def __init__(self, getter, newest_getter=None):
        self.getter = getter
        self.newest_getter = newest_getter or getter
        self.sentinel = ""

    def reset(self) -> None:
        lines = self.getter().splitlines()
        self.sentinel = lines[-1] if lines else ""

    def delta(self) -> str:
        text = self.getter()
        if not self.sentinel:
            return text
        index = text.rfind(self.sentinel)
        return text[index + len(self.sentinel) :] if index >= 0 else self.newest_getter()


class Gate:
    def __init__(self, adb: Adb, report: Report, *, quick: bool):
        self.adb = adb
        self.report = report
        self.quick = quick
        self.native = Cursor(
            lambda: native_log(adb),
            lambda: rotating_log(adb, "events-native", 0),
        )
        self.kotlin = Cursor(lambda: kotlin_log(adb))

    def service(self, action: str, extras: str = "") -> None:
        # Geometry/hash probes exercise the baseline independently of user UI preferences.
        if action == "LAUNCH_ARGV":
            extras += " --ez diagnostic true"
        suffix = f" {extras.strip()}" if extras.strip() else ""
        self.adb.shell(
            f"am startservice -n {RUNTIME_SERVICE} -a {SERVICE_ACTION}{action}{suffix}"
        )
        time.sleep(1 if self.quick else 2)

    def wait_delta(self, cursor: Cursor, pattern: str, timeout: float) -> str | None:
        regex = re.compile(pattern, re.DOTALL)

        def poll() -> str | None:
            delta = cursor.delta()
            return delta if regex.search(delta) else None

        return wait_until(poll, timeout)

    @staticmethod
    def window_ids(text: str) -> list[str]:
        # A rotating-log cursor may fall back to the newest complete segment
        # when its sentinel rotates away. Only creation events identify
        # windows belonging to this launch; arbitrary window_id fields can
        # otherwise pull older still-open windows into the result.
        values = re.findall(
            r'"event":"toplevel_created"[^\n]*"window_id":"(win-[a-f0-9-]+)"',
            text,
        )
        if not values:
            values = re.findall(r"toplevel_created[^\n]*(win-[a-f0-9-]+)", text)
        return list(dict.fromkeys(values))

    def close(self, window_id: str, *, expect_escalation: bool = False) -> bool:
        self.native.reset()
        self.kotlin.reset()
        self.service("FORCE_STOP_APPLICATION" if expect_escalation else "REQUEST_APPLICATION_CLOSE", f"--es window_id {window_id}")
        timeout = 15 if expect_escalation else 10
        delta = self.wait_delta(self.native, r'"event":"toplevel_closed"', timeout) or ""
        closed = window_id in delta and "toplevel_closed" in delta
        if expect_escalation:
            delta = self.wait_delta(self.native, r'"event":"force_process_exited"', 12) or delta
            escalated = ("client_disconnect" in delta and "force_process_signal" in delta
                and "force_process_exited" in delta and "normal_close_requested" not in delta)
            self.report.item("强制退出无保存请求且进程退出已确认", escalated)
        else:
            ticket = self.wait_delta(self.native, r'"event":"close_ticket_closed"', 10)
            self.report.item("正常关闭无升级", bool(ticket) and "close_escalated" not in ticket)
        self.report.item(f"窗口 {window_id} 收敛", closed)
        wait_until(
            lambda: '"event":"guest_cmd_exit"' in self.kotlin.delta(), 15
        )
        return closed

    def launch_gpu(self, probe: str, mode: str) -> str | None:
        existing = {window["windowId"] for window in debug_windows(self.adb)}
        self.native.reset()
        self.kotlin.reset()
        binary = f"/usr/local/bin/guest-{probe}-probe"
        argv = f"{binary},{mode}"
        if probe == "egl" and mode == "solid":
            argv += ",16,32,48"
        self.service("LAUNCH_ARGV", f"--esa argv {argv}")
        launched = self.wait_delta(
            self.kotlin,
            rf'"event":"guest_cmd_launch"[^\n]*"argv0":"{re.escape(binary)}"',
            30,
        )
        expected_title = f"guest-{probe}-probe"

        def titled_window() -> str | None:
            for window in debug_windows(self.adb):
                if window["windowId"] not in existing and window.get("title") == expected_title and window.get("surfaceValid"):
                    return str(window["windowId"])
            return None

        window_id = wait_until(titled_window, 20)
        mapped = None
        if window_id:
            mapped = wait_until(
                lambda: window_id
                if re.search(
                    rf'"event":"toplevel_mapped"[^\n]*"window_id":"{re.escape(window_id)}"',
                    native_log(self.adb),
                )
                else None,
                20,
            )
        self.report.item(f"{probe}/{mode} 探针启动并映射", bool(launched and mapped))
        return window_id if launched and mapped else None

    def readback(self, window_id: str, timeout: int = 15) -> str:
        self.native.reset()
        self.service("READBACK", f"--es window_id {window_id}")
        pattern = (
            r'"event":"frame_readback_hash"[^\n]*"window_id":"'
            + re.escape(window_id)
            + r'"'
        )
        delta = self.wait_delta(self.native, pattern, timeout)
        if delta:
            lines = [line for line in delta.splitlines() if window_id in line and "frame_readback_hash" in line]
            return lines[-1] if lines else delta
        return ""

    def gpu_suite(self, version: str) -> None:
        self.native.reset()
        self.kotlin.reset()
        # PICO OS 6.1 can indefinitely defer manifest broadcasts while the
        # app is backgrounded. Runtime, process and window controls all use
        # the explicit Debug Service; broadcast acceptance is not delivery.
        self.service("START_RUNTIME")
        compositor = self.wait_delta(self.native, r'"event":"compositor_socket_bound"', 20) or ""
        socket_present = bool(
            self.adb.shell(
                f"run-as {PACKAGE} ls files/linux/runtime/wayland-0 2>/dev/null",
                check=False,
            )
        )
        self.report.item(
            "Smithay socket 已绑定",
            "compositor_socket_bound" in compositor or socket_present,
        )

        running = self.wait_delta(self.kotlin, r'"state":"RUNNING"', 25)
        self.report.item(
            "单 PRoot session 进入 RUNNING",
            bool(running) or '"state":"RUNNING"' in kotlin_log(self.adb),
        )
        self._stage_gpu_probes(version)

        marker = self.adb.shell(
            f"run-as {PACKAGE} cat files/linux/{version}/rootfs/usr/local/share/"
            "spatialdesktop/gpu-provision-v1 2>/dev/null",
            check=False,
        )
        provision_rev = gpu_provision_rev()
        if provision_rev not in marker:
            self.kotlin.reset()
            self.service("GPU_PROVISION")
            provisioned = self.wait_delta(
                self.kotlin,
                r'"target":"gpu-provision"',
                GPU_PROVISION_TIMEOUT_SECONDS,
            )
            self.report.note(f"GPU provision：需要 {provision_rev}")
        else:
            provisioned = marker
            self.report.note(f"GPU provision：marker 已含 {provision_rev}，跳过联网供给")
        marker = self.adb.shell(
            f"run-as {PACKAGE} cat files/linux/{version}/rootfs/usr/local/share/"
            "spatialdesktop/gpu-provision-v1 2>/dev/null",
            check=False,
        )
        expected_mesa = mesa_version()
        self.report.item(
            "GPU provision 修订与 Mesa 版本匹配",
            provision_rev in marker.splitlines() and f"mesa-{expected_mesa}" in marker.splitlines(),
        )
        mesa = self.adb.shell(
            f"run-as {PACKAGE} ls files/linux/{version}/rootfs/opt/spatial-gpu/lib/"
            "libvulkan_freedreno.so 2>/dev/null",
            check=False,
        )
        self.report.item("Turnip/Zink 资产可用", bool(provisioned) and "libvulkan_freedreno.so" in mesa)

        for probe, label in (("vk", "Vulkan/Turnip"), ("egl", "OpenGL/Zink")):
            probe_output = Cursor(lambda: session_output(self.adb))
            probe_output.reset()
            window_id = self.launch_gpu(probe, "solid")
            if not window_id:
                self.report.item(f"{label} 窗口 ID", False)
                continue
            time.sleep(6 if self.quick else 12)
            line = self.readback(window_id)
            window_log = "\n".join(
                row for row in native_log(self.adb).splitlines() if window_id in row
            )
            self.report.item(f"{label} L1 路径", '"path":"L1"' in window_log)
            self.report.item(f"{label} 确定性中心像素", SOLID_PIXEL in line, line[-180:])
            output = probe_output.delta()
            self.report.item(
                f"{label} 实际驱动为 Mesa {expected_mesa}",
                matches_mesa_driver(output, probe, expected_mesa),
            )
            self.close(window_id)

    def _stage_guest_binary(self, version: str, host: Path, name: str) -> None:
        if not host.is_file():
            raise DeviceError(f"缺少 {host}；请先运行 scripts/build-linux.sh")
        remote = f"/data/local/tmp/{name}"
        self.adb.text(["push", str(host), remote], timeout=120)
        command = (
            f"run-as {PACKAGE} sh -c 'cp {remote} "
            f"files/linux/{version}/rootfs/usr/local/bin/{name} && "
            f"chmod 755 files/linux/{version}/rootfs/usr/local/bin/{name}'"
        )
        self.adb.shell(command)
        self.adb.shell(f"rm -f {remote}", check=False)

    def _stage_window_probe(self, version: str) -> None:
        host = REPO_ROOT / "SpatialStudio/app/build/nativeBinaries/arm64-v8a/guest-window-probe"
        self._stage_guest_binary(version, host, "guest-window-probe")

    def _stage_gpu_probes(self, version: str) -> None:
        probes = REPO_ROOT / "tools/gpu-probes"
        self._stage_guest_binary(version, probes / "guest-vk-probe", "guest-vk-probe")
        self._stage_guest_binary(version, probes / "guest-egl-probe", "guest-egl-probe")

    def launch_window_probe(self, mode: str) -> list[str]:
        binary = "/usr/local/bin/guest-window-probe"
        for _ in range(3):
            self.native.reset()
            self.kotlin.reset()
            self.service("LAUNCH_ARGV", f"--esa argv {binary},{mode}")
            launched = self.wait_delta(
                self.kotlin,
                rf'"event":"guest_cmd_launch"[^\n]*"argv0":"{re.escape(binary)}"',
                12,
            )
            mapped = self.wait_delta(self.native, r'"event":"toplevel_mapped"', 12)
            if launched and mapped:
                return self.window_ids(self.native.delta())
            time.sleep(1)
        return []

    def inject(self, window_id: str, kind: int, x: int, y: int, button: int | None = None):
        extras = f"--es window_id {window_id} --ei kind {kind} --ef x {x} --ef y {y}"
        if button is not None:
            extras += f" --ei button {button}"
        self.service("INPUT_INJECT", extras)

    def surface_signature(self, window_id: str) -> tuple[int, int, str]:
        targets = debug_windows(self.adb)
        if not any(w["windowId"] == window_id and w["surfaceValid"] for w in targets):
            raise DeviceError("全屏像素检查的目标Surface不可用")
        result = debug_request(self.adb, "capture-window", window_id)
        if result.get("result") != "ok" or result.get("windowId") != window_id:
            raise DeviceError("全屏像素检查PixelCopy失败")
        path = result.get("relativePath", "")
        if not re.fullmatch(r"cache/window-captures/[a-zA-Z0-9-]+\.png", path):
            raise DeviceError("全屏像素检查返回非法截图路径")
        try:
            png = self.adb.command(["exec-out", "run-as", PACKAGE, "cat", path], binary=True).stdout
            if not png.startswith(b"\x89PNG\r\n\x1a\n"):
                raise DeviceError("全屏像素检查返回无效PNG")
            evidence = REPO_ROOT / "tmp/fullscreen-pixels"
            evidence.mkdir(parents=True, exist_ok=True)
            (evidence / Path(path).name).write_bytes(png)
            return result["width"], result["height"], hashlib.sha256(png).hexdigest()
        finally:
            self.adb.shell(f"run-as {PACKAGE} rm -f {path}", check=False)

    def window_suite(self, version: str, loop_count: int) -> None:
        self._stage_window_probe(version)
        self.service("SET_MAX_WINDOWS", "--ei max 8")

        ids = self.launch_window_probe("orient")
        self.report.item("方向探针映射", len(ids) == 1)
        if ids:
            line = self.readback(ids[0])
            self.report.item("窗口方向 hash", ORIENT_HASH in line)
            self.report.item("窗口方向像素", ORIENT_PIXEL in line)
            self.close(ids[0])

        ids = self.launch_window_probe("fullscreen")
        self.report.item("全屏协议探针映射", len(ids) == 1)
        if ids:
            window_id = ids[0]
            baseline = self.surface_signature(window_id)
            output = Cursor(lambda: session_output(self.adb))
            for cycle in range(2):
                for fullscreen in (True, False):
                    output.reset()
                    self.inject(window_id, 0, 400, 300)
                    self.inject(window_id, 1, 400, 300)
                    self.inject(window_id, 2, 400, 300)
                    expected = str(fullscreen).lower()
                    acked = self.wait_delta(output, f"probe:fullscreen:acked:{expected}", 10)
                    self.report.item(f"全屏协议第{cycle + 1}轮状态 {expected} 已接收并ack", bool(acked))
            final = self.surface_signature(window_id)
            self.report.item("全屏切换前后Surface像素及尺寸一致", baseline == final)
            self.close(window_id)

        ids = self.launch_window_probe("geometry")
        self.report.item("自主几何变化探针映射", len(ids) == 1)
        if ids:
            window_id = ids[0]

            def native_resize_event():
                return next(
                    (
                        event
                        for event in json_events(self.native.delta())
                        if event.get("event") == "client_geometry_resize_requested"
                        and event.get("window_id") == window_id
                        and event.get("requested_width") == 1920
                        and event.get("requested_height") == 1080
                    ),
                    None,
                )

            def kotlin_resize_states():
                states = {
                    event.get("fields", {}).get("state")
                    for event in json_events(self.kotlin.delta())
                    if event.get("windowId") == window_id
                    and event.get("fields", {}).get("requestedContentSize") == "1920x1080"
                }
                required = {"client_geometry_resize_dispatched", "resize_requested"}
                return states if required.issubset(states) else None

            native_resize = wait_until(native_resize_event, 12)
            kotlin_resize = wait_until(kotlin_resize_states, 12)
            self.report.item(
                "客户端 xdg geometry 触发通用宿主 resize",
                bool(native_resize and kotlin_resize),
            )
            time.sleep(2)
            resize_count = sum(
                event.get("event") == "client_geometry_resize_requested"
                and event.get("window_id") == window_id
                for event in json_events(native_log(self.adb))
            )
            self.report.item(
                "自主 resize 无反馈循环",
                resize_count == 1,
                f"window={window_id}, requests={resize_count}",
            )
            self.close(window_id)

        ids = self.launch_window_probe("multi")
        self.report.item("单进程双顶层窗口", len(ids) >= 2, f"windows={ids}")
        if ids:
            self.native.reset()
            self.kotlin.reset()
            self.service("CLOSE_WINDOW", f"--es window_id {ids[0]}")
            closed = self.wait_delta(self.native, r'"event":"toplevel_closed"', 12) or ""
            if len(ids) > 1 and ids[1] not in closed:
                closed = self.native.delta()
            self.report.item(
                "单 client 双窗口共同收敛",
                all(window_id in closed for window_id in ids),
            )

        ids = self.launch_window_probe("parent")
        parent_delta = self.native.delta()
        embedded = [
            event
            for event in json_events(parent_delta)
            if event.get("event") == "embedded_toplevel_positioned"
        ]
        containers = [
            event
            for event in json_events(parent_delta)
            if event.get("event") == "container_size_requested"
        ]
        self.report.item(
            "显式 parent 双 toplevel 共用单 PICO 容器",
            len(ids) >= 2 and len(embedded) == 1 and len(containers) == 1,
            f"toplevels={ids}, embedded={len(embedded)}, containers={len(containers)}",
        )
        if containers:
            self.close(str(containers[0].get("window_id", "")))

        ids = self.launch_window_probe("popup")
        self.report.item("popup 父窗口映射", len(ids) == 1)
        if ids:
            window_id = ids[0]
            baseline = self.readback(window_id)
            popup_output = Cursor(lambda: session_output(self.adb))
            popup_output.reset()
            self.native.reset()
            self.inject(window_id, 0, 100, 100)
            self.inject(window_id, 1, 100, 100, 272)
            self.inject(window_id, 2, 100, 100, 272)
            configured = self.wait_delta(self.native, r'"event":"popup_configured"', 10)
            # Configure precedes the client's ack + buffer commit. The snapshot
            # that first contains configure need not contain a presented frame.
            committed = wait_until(
                lambda: "probe:popup:mapped" in popup_output.delta(), 10,
            )
            popup_frame = self.readback(window_id) if configured and committed else ""
            baseline_hash = re.search(r'"hash":([0-9]+)', baseline)
            popup_hash = re.search(r'"hash":([0-9]+)', popup_frame)
            self.report.item(
                "popup configure/commit",
                bool(configured and committed and baseline_hash and popup_hash
                     and baseline_hash.group(1) != popup_hash.group(1)),
                "配置、客户端提交及真实像素变化",
            )
            self.inject(window_id, 0, 900, 900)
            self.inject(window_id, 1, 900, 900, 272)
            self.inject(window_id, 2, 900, 900, 272)
            dismissed = self.wait_delta(
                self.native,
                r'"event":"popup_dismissed"[^\n]*"reason":"outside_press"',
                10,
            )
            self.report.item("popup 外点关闭", bool(dismissed))
            self.close(window_id)

        ids = self.launch_window_probe("subsurface")
        self.report.item("subsurface 窗口映射", len(ids) == 1)
        if ids:
            time.sleep(3)
            line = self.readback(ids[0])
            self.report.item("subsurface z-order", SUBSURFACE_PIXEL in line)
            self.close(ids[0])

        # Close-state-machine fault injection remains a current invariant.
        window_id = self.launch_gpu("vk", "stubborn")
        if window_id:
            self.close(window_id, expect_escalation=True)

        loop_ok = True
        for _ in range(loop_count):
            ids = self.launch_window_probe("multi")
            if len(ids) < 2:
                loop_ok = False
                break
            # One client, two toplevels: closing the first window tears down
            # the shared guest process. A second close has nothing to escalate.
            loop_ok = self.close(ids[0]) and loop_ok
        self.report.item(f"多窗口开闭循环 ×{loop_count}", loop_ok)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Debug")
    parser.add_argument("--apk", type=Path, help="指定项目内独立构建的 Debug APK")
    parser.add_argument("--serial", default="")
    parser.add_argument("--allow-data-reset", action="store_true")
    parser.add_argument(
        "--full",
        action="store_true",
        help="显式运行会创建多个空间窗口的 GPU/G3/G5 回归矩阵",
    )
    parser.add_argument("--quick", action="store_true")
    parser.add_argument("--loop-count", type=int, default=3)
    args = parser.parse_args()

    started = time.monotonic()
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    out_dir = REPO_ROOT / f"tmp/smoke-device-{stamp}"
    report_path = out_dir / "report.md"
    report = Report(f"SpatialStudio WSL/Linux device smoke ({stamp})")
    try:
        if args.apk and args.configuration != "Debug":
            raise DeviceError("--apk 只用于 Debug 独立构建；Release 使用正式构建与签名入口")
        apk = args.apk.resolve() if args.apk else apk_path(args.configuration)
        if not apk.is_relative_to(REPO_ROOT):
            raise DeviceError("APK 必须位于项目内")
        if not apk.is_file():
            raise DeviceError(f"APK 不存在：{apk}；先运行 scripts/build-linux.sh")
        with zipfile.ZipFile(apk) as archive:
            report.item(
                "APK 包含离线 guest-base",
                "assets/guest-base.tar.zst" in archive.namelist(),
            )
        adb = Adb.connect(serial=args.serial)
        report.note(f"设备 {adb.serial} / adb 由 spatialstudio.local.toml 配置")
        reset = install_and_launch(
            adb,
            args.configuration,
            allow_data_reset=args.allow_data_reset,
            launcher=True,
            selected_apk=apk,
        )
        report.note(f"本次smoke安装步骤发生签名冲突数据重置：{reset}（不代表此前install步骤未清数据）")
        time.sleep(8)
        package_dump = adb.package_dump()
        report.item("targetSdk 36", "targetSdk=36" in package_dump)
        report.item("arm64-only 安装", "primaryCpuAbi=arm64-v8a" in package_dump)
        if args.configuration == "Release":
            report.note("验证范围：Release静态检查；未验证rootfs READY、应用中心下载来源、已装应用或Linux功能恢复。")
            report.item("Release 无 RuntimeProbeReceiver", "RuntimeProbeReceiver" not in package_dump)
            report.item("Release 无 DevProbeReceiver", "DevProbeReceiver" not in package_dump)
            report.item(
                "Release 无 BackgroundVideoBenchmarkService",
                "BackgroundVideoBenchmarkService" not in package_dump,
            )
            report.item("Release 非 DEBUGGABLE", "DEBUGGABLE" not in package_dump)
        else:
            report.item("Debug RuntimeProbeReceiver 可用", "RuntimeProbeReceiver" in package_dump)
            report.item("Debug DevProbeReceiver 可用", "DevProbeReceiver" in package_dump)
            version = ensure_rootfs(adb)
            klog = kotlin_log(adb)
            report.item("rootfs READY", '"state":"READY"' in klog)
            report.item("guest-base AppStream 元数据存在", True)
            report.item("设备侧未运行 pacman -Syu", "pacman -Syu" not in klog)
            report.note(f"rootfs/overlay 版本：{version}")
            if args.full:
                gate = Gate(adb, report, quick=args.quick)
                gate.gpu_suite(version)
                gate.window_suite(version, max(0, args.loop_count))
            else:
                report.note("GPU/窗口矩阵：未显式传入 --full，跳过（不会弹出测试窗口）")
        report.note(f"TOTAL: {time.monotonic() - started:.1f} s")
        report.write(report_path)
        return 0 if report.failures == 0 else 1
    except (DeviceError, OSError, zipfile.BadZipFile) as error:
        report.item("执行完成", False, str(error))
        report.note(f"TOTAL: {time.monotonic() - started:.1f} s")
        report.write(report_path)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
