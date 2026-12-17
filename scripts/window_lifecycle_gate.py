#!/usr/bin/env python3
"""Shared Space Debug 开关窗实测。循环期间复用同一会话，不重装、不重启应用。"""

import argparse
from contextlib import contextmanager

from lib.device_common import Adb, BASE_PACKAGE, DeviceError, PACKAGE, RUNTIME_RECEIVER, RUNTIME_SERVICE, wait_until
from lib.window_debug import debug_request, debug_windows


def service(adb, action, *args):
    adb.start_service(RUNTIME_SERVICE, f"{BASE_PACKAGE}.action.service.{action}", args)


@contextmanager
def runtime(adb):
    def state():
        return debug_request(adb, "environment_preparation_state")["sessionState"]

    started = state() == "STOPPED"
    if started:
        service(adb, "START_RUNTIME")
    if not wait_until(lambda: state() == "RUNNING", 25):
        raise DeviceError("Linux 会话未就绪")
    try:
        yield
    finally:
        if started and not debug_windows(adb):
            service(adb, "STOP_RUNTIME")


@contextmanager
def probe_windows(adb, probe):
    shm = probe == "shm"
    app_id = f"{BASE_PACKAGE}.testclient" if shm else "spatialdesktop.gpuprobe"
    count = 2 if probe == "dual" else 1
    before = {w["windowId"] for w in debug_windows(adb)}
    if shm:
        service(adb, "LAUNCH_SHM_PROBE", "--es", "mode", "checker")
    else:
        kind, mode = ("vk", "dual") if probe == "dual" else (probe, "solid")
        adb.broadcast(RUNTIME_RECEIVER, f"{BASE_PACKAGE}.action.GPU_PROBE", f"--es probe {kind} --es mode {mode}")

    def opened():
        new = [w for w in debug_windows(adb) if w["windowId"] not in before and w["appId"] == app_id]
        if len(new) > count or len({w["peerPid"] for w in new}) > 1:
            raise DeviceError(f"多个新 {probe} 探针，无法识别归属")
        return new if len(new) == count else None

    windows = wait_until(opened, 25, interval=0.3)
    if not windows:
        raise DeviceError(f"{probe} 未映射 {count} 个窗口")
    ids = [w["windowId"] for w in windows]
    pid = int(windows[0]["peerPid"])

    def ready():
        return {w["windowId"] for w in debug_windows(adb) if w["surfaceValid"] and w["contentReady"]}

    try:
        if pid <= 0 or not wait_until(lambda: ready().issuperset(ids), 15, interval=0.3):
            raise DeviceError(f"{probe} 客户端或首帧未就绪")
        yield ids
    finally:
        for wid in ids:
            service(adb, "REQUEST_APPLICATION_CLOSE", "--es", "window_id", wid)

        def closed():
            return not any(w["windowId"] in ids for w in debug_windows(adb)) and not adb.shell(
                f"if test -d /proc/{pid}; then echo alive; fi")

        if not wait_until(closed, 15, interval=0.3):
            raise DeviceError(f"{probe} 窗口或客户进程仍在运行：{ids}, pid={pid}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="")
    parser.add_argument("--probe", choices=("shm", "vk", "dual", "egl"), default="shm")
    parser.add_argument("--cycles", type=int, default=1)
    args = parser.parse_args()
    if args.cycles < 1:
        parser.error("--cycles 至少为 1")
    adb = Adb.connect(serial=args.serial)
    if "DEBUGGABLE" not in adb.package_dump():
        raise DeviceError("需要已安装的 Debug APK")
    adb.start_app()
    with runtime(adb):
        pid = int(adb.shell(f"pidof {PACKAGE}"))

        def descriptors():
            return len(adb.shell(f"run-as {PACKAGE} ls /proc/{pid}/fd").splitlines())

        print(f"{args.probe} pid={pid} 初始 fd={descriptors()}", flush=True)
        for cycle in range(1, args.cycles + 1):
            with probe_windows(adb, args.probe) as ids:
                print(f"{cycle}/{args.cycles} 首帧：{', '.join(ids)}", flush=True)
            print(f"窗口和进程均已退出，fd={descriptors()}", flush=True)


if __name__ == "__main__":
    try:
        main()
    except DeviceError as exc:
        raise SystemExit(str(exc)) from exc
