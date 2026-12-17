#!/usr/bin/env python3
"""Debug PackageService fault Gate for an explicitly selected emulator/device."""

from __future__ import annotations

import argparse
import json
import shlex
from datetime import datetime

from lib.device_common import (
    Adb,
    BASE_PACKAGE,
    DeviceError,
    PACKAGE,
    REPO_ROOT,
    RUNTIME_SERVICE,
    Report,
    ensure_rootfs,
    json_events,
    kotlin_log,
    wait_until,
)


ACTION = f"{BASE_PACKAGE}.action.service.PACKAGE_FAULT_GATE"
EVENT = "package_transaction_probe"


def matching_events(adb: Adb, scenario: str) -> list[dict]:
    return [
        event
        for event in json_events(kotlin_log(adb))
        if event.get("event") == EVENT
        and event.get("fields", {}).get("scenario") == scenario
    ]


def run_scenario(adb: Adb, scenario: str, timeout: int = 90) -> dict:
    known = len(matching_events(adb, scenario))
    adb.start_service(
        RUNTIME_SERVICE,
        ACTION,
        ["--es", "scenario", scenario],
    )
    event = wait_until(
        lambda: (
            events[-1]
            if len(events := matching_events(adb, scenario)) > known
            else None
        ),
        timeout,
        0.5,
    )
    if event is None:
        raise DeviceError(f"{scenario} 在 {timeout} 秒内没有产生新 {EVENT}")
    return event


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="")
    parser.add_argument("--wait-for-device", type=int, default=None)
    args = parser.parse_args()

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    report_path = REPO_ROOT / f"tmp/package-transaction-{stamp}/report.md"
    report = Report(f"SpatialStudio PackageService fault Gate ({stamp})")
    adb: Adb | None = None
    lock_created = False
    lock_path = ""
    try:
        adb = Adb.connect(serial=args.serial, wait_seconds=args.wait_for_device)
        package_dump = adb.package_dump()
        if not adb.service_resolves(RUNTIME_SERVICE) or "DEBUGGABLE" not in package_dump:
            raise DeviceError("当前安装包没有可用的 Debug RuntimeProbeService")
        adb.wake()
        adb.start_app()
        version = ensure_rootfs(adb)
        report.note("目标通过显式 --serial/config 选择；报告不记录设备序列号")
        report.note(f"rootfs/overlay 版本：{version}")

        core = run_scenario(adb, "stale_cancel")
        fields = core.get("fields", {})
        if fields.get("ready") != "true":
            report.item(
                "PackageService 测试前置可用",
                False,
                f"停在 {fields.get('readyStage', 'unknown')}；未执行事务断言",
            )
            report.write(report_path)
            return 1
        report.item("过期 generation/planHash 返回 7003", fields.get("staleCode") == "7003")
        report.item("AwaitingConfirmation 可立即安全取消", fields.get("cancelDeferred") == "false")
        report.item(
            "取消终态按原 tx 保留供重连查询",
            fields.get("terminalPhase") == "Cancelled"
            and fields.get("terminalTxMatches") == "true",
        )

        lock_path = f"files/linux/{version}/rootfs/var/lib/pacman/db.lck"
        exists = adb.shell(
            f"run-as {PACKAGE} sh -c {shlex.quote(f'test -e {lock_path}; echo $?')}",
            check=False,
        ).splitlines()
        if not exists or exists[-1].strip() != "1":
            raise DeviceError("检测到既有 pacman db.lck；为避免破坏外部事务，本 Gate 不删除它")
        adb.shell(
            f"run-as {PACKAGE} sh -c {shlex.quote(f'umask 077; : > {lock_path}')}",
        )
        lock_created = True
        locked = run_scenario(adb, "external_lock")
        lock_fields = locked.get("fields", {})
        report.item("外部 pacman lock 返回 7002", lock_fields.get("staleCode") == "7002")
        report.item("故障探针整体成功", core.get("result") == "ok" and locked.get("result") == "ok")
        report.write(report_path)
        return 0 if report.failures == 0 else 1
    except (DeviceError, OSError, ValueError, json.JSONDecodeError) as error:
        report.item("执行完成", False, str(error))
        report.write(report_path)
        return 1
    finally:
        if adb is not None and lock_created and lock_path:
            adb.shell(
                f"run-as {PACKAGE} sh -c {shlex.quote(f'rm -- {lock_path}')}",
                check=False,
            )


if __name__ == "__main__":
    raise SystemExit(main())
