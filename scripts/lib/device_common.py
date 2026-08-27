#!/usr/bin/env python3
"""WSL/Linux device automation shared by install, smoke and media gates."""

from __future__ import annotations

import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable, Sequence


REPO_ROOT = Path(__file__).resolve().parents[2]
STUDIO_ROOT = REPO_ROOT / "SpatialStudio"
PACKAGE = "com.zkwz.spatialstudio"
RUNTIME_RECEIVER = f"{PACKAGE}/.supervisor.RuntimeProbeReceiver"
DEV_RECEIVER = f"{PACKAGE}/.windowhost.DevProbeReceiver"


class DeviceError(RuntimeError):
    pass


def _project_adb() -> Path | None:
    candidates = (
        REPO_ROOT / "tools/android-sdk/platform-tools/adb",
        REPO_ROOT / "tools/android-sdk-linux/platform-tools/adb",
    )
    for candidate in candidates:
        if candidate.is_file() and os.access(candidate, os.X_OK):
            return candidate
    found = shutil.which("adb")
    return Path(found) if found else None


def _tcp_listening(port: int) -> bool:
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=0.4):
            return True
    except OSError:
        return False


def ensure_adb_bridge(port: int) -> None:
    """Start the Windows USB bridge from WSL only when no ADB server exists.

    The command surface remains Linux.  This executable is only a transport
    daemon for USB devices that WSL does not own; no PowerShell/cmd process is
    involved.  A directly attached WSL USB device can instead use Linux adb.
    """
    if _tcp_listening(port):
        return
    if port != 5037:
        return
    bridge = Path("/mnt/c/Tools/platform-tools/adb.exe")
    if not bridge.is_file():
        return
    result = subprocess.run(
        [str(bridge), "start-server"], text=True, capture_output=True, timeout=15
    )
    if result.returncode != 0:
        raise DeviceError(
            "无法从 WSL 启动 Windows ADB USB 传输桥："
            + (result.stderr.strip() or result.stdout.strip())
        )


@dataclass(frozen=True)
class Transport:
    port: int
    serial: str


class Adb:
    def __init__(self, executable: Path, transport: Transport):
        self.executable = executable
        self.port = transport.port
        self.serial = transport.serial

    @classmethod
    def connect(
        cls,
        *,
        serial: str = "",
        port: int = 0,
        wait_seconds: int = 30,
    ) -> "Adb":
        executable = _project_adb()
        if executable is None:
            raise DeviceError("找不到 Linux adb；请先运行 scripts/bootstrap-linux.sh")
        if port:
            ensure_adb_bridge(port)
            ports = (port,)
        else:
            ensure_adb_bridge(5037)
            # Do not ask adb to probe an unused port: adb would start an empty
            # Linux server there.  5038 is considered only when PICO Connect
            # already exposes a daemon on it.
            listening = tuple(candidate for candidate in (5037, 5038) if _tcp_listening(candidate))
            ports = listening or (5037,)
        deadline = time.monotonic() + wait_seconds
        while True:
            transports: list[Transport] = []
            for candidate in ports:
                try:
                    result = subprocess.run(
                        [str(executable), "-P", str(candidate), "devices"],
                        text=True,
                        capture_output=True,
                        timeout=5,
                    )
                except subprocess.TimeoutExpired:
                    continue
                for line in result.stdout.splitlines():
                    match = re.match(r"^(\S+)\s+device$", line.strip())
                    if match and (not serial or match.group(1) == serial):
                        transports.append(Transport(candidate, match.group(1)))
            unique = {(item.port, item.serial): item for item in transports}
            transports = list(unique.values())
            if len(transports) == 1:
                return cls(executable, transports[0])
            if len(transports) > 1:
                detail = ", ".join(f"{x.serial}@{x.port}" for x in transports)
                raise DeviceError(f"发现多个 ADB 传输：{detail}；请指定 --serial/--adb-server-port")
            if time.monotonic() >= deadline:
                raise DeviceError(f"{wait_seconds} 秒内没有发现 ADB 设备")
            time.sleep(2)

    def command(
        self,
        args: Sequence[str],
        *,
        check: bool = True,
        timeout: int | float | None = 60,
        binary: bool = False,
    ) -> subprocess.CompletedProcess[Any]:
        command = [
            str(self.executable),
            "-P",
            str(self.port),
            "-s",
            self.serial,
            *map(str, args),
        ]
        result = subprocess.run(
            command,
            capture_output=True,
            text=not binary,
            timeout=timeout,
        )
        if check and result.returncode != 0:
            stdout = result.stdout if isinstance(result.stdout, str) else ""
            stderr = result.stderr if isinstance(result.stderr, str) else ""
            raise DeviceError(
                f"ADB 命令失败 ({result.returncode}): {' '.join(map(str, args))}\n"
                f"{stdout.strip()}\n{stderr.strip()}".strip()
            )
        return result

    def text(
        self,
        args: Sequence[str],
        *,
        check: bool = True,
        timeout: int | float | None = 60,
    ) -> str:
        result = self.command(args, check=check, timeout=timeout)
        return ((result.stdout or "") + (result.stderr or "")).strip()

    def shell(self, command: str, *, check: bool = True, timeout: int = 60) -> str:
        return self.text(["shell", command], check=check, timeout=timeout)

    def broadcast(self, receiver: str, action: str, extras: str = "") -> str:
        suffix = f" {extras.strip()}" if extras.strip() else ""
        return self.shell(f"am broadcast -n {receiver} -a {action}{suffix}")

    def wake(self) -> None:
        self.shell("input keyevent 224", check=False)
        self.shell("wm dismiss-keyguard", check=False)

    def package_dump(self) -> str:
        return self.shell(f"dumpsys package {PACKAGE}")

    def install_apk(self, apk: Path, *, allow_data_reset: bool) -> bool:
        if not apk.is_file():
            raise DeviceError(f"APK 不存在：{apk}")
        result = self.command(["install", "-r", str(apk)], check=False, timeout=180)
        output = ((result.stdout or "") + (result.stderr or "")).strip()
        if result.returncode == 0 and "Success" in output:
            return False
        conflict = re.search(
            r"INSTALL_FAILED_UPDATE_INCOMPATIBLE|"
            r"INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES|"
            r"INSTALL_FAILED_INCONSISTENT_CERTIFICATES",
            output,
        )
        if not conflict:
            raise DeviceError(f"安装失败，现有应用数据已保留：{output}")
        if not allow_data_reset:
            raise DeviceError(
                "Debug/Release 签名冲突；应用数据、rootfs 和 Linux home 已保留。"
                "确认允许清除后增加 --allow-data-reset。"
            )
        self.text(["uninstall", PACKAGE], timeout=90)
        second = self.command(["install", str(apk)], check=False, timeout=180)
        second_output = ((second.stdout or "") + (second.stderr or "")).strip()
        if second.returncode != 0 or "Success" not in second_output:
            raise DeviceError(f"卸载后的干净安装仍失败：{second_output}")
        return True

    def start_app(self) -> None:
        self.shell(f"am start -n {PACKAGE}/.platform.LaunchActivity")

    def launch_app(self) -> None:
        self.shell(f"am force-stop {PACKAGE}", check=False)
        self.shell(f"monkey -p {PACKAGE} -c android.intent.category.LAUNCHER 1")

    def pull_private(self, remote: str, local: Path) -> None:
        result = self.command(
            ["exec-out", "run-as", PACKAGE, "cat", remote],
            binary=True,
            timeout=120,
        )
        local.write_bytes(result.stdout)


def apk_path(configuration: str) -> Path:
    variant = configuration.lower()
    return STUDIO_ROOT / f"app/build/outputs/apk/{variant}/app-{variant}.apk"


def require_release_keystore() -> None:
    props = STUDIO_ROOT / "keystore/keystore.properties"
    if not props.is_file():
        raise DeviceError(
            "缺少 SpatialStudio/keystore/keystore.properties；Release 安装禁止退回 debug 签名"
        )


def install_and_launch(
    adb: Adb, configuration: str, *, allow_data_reset: bool, launcher: bool = False
) -> bool:
    if configuration == "Release":
        require_release_keystore()
    reset = adb.install_apk(apk_path(configuration), allow_data_reset=allow_data_reset)
    if launcher:
        adb.launch_app()
    else:
        adb.start_app()
    return reset


def rotating_log(adb: Adb, prefix: str, oldest: int = 4) -> str:
    names = " ".join(
        f"files/logs/{prefix}-{index}.jsonl" for index in range(oldest, -1, -1)
    )
    return adb.shell(
        f"run-as {PACKAGE} sh -c 'cat {names} 2>/dev/null'", check=False, timeout=90
    )


def kotlin_log(adb: Adb) -> str:
    return rotating_log(adb, "events", 4)


def native_log(adb: Adb) -> str:
    return rotating_log(adb, "events-native", 6)


def session_output(adb: Adb) -> str:
    return adb.shell(
        f"run-as {PACKAGE} cat files/linux/runtime/session-output/session-output.log 2>/dev/null",
        check=False,
    )


def json_events(text: str) -> list[dict[str, Any]]:
    events: list[dict[str, Any]] = []
    for line in text.splitlines():
        try:
            value = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(value, dict):
            events.append(value)
    return events


def wait_until(predicate, timeout: float, interval: float = 1.0):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        value = predicate()
        if value:
            return value
        time.sleep(interval)
    return None


def wait_log(adb: Adb, pattern: str, timeout: float, *, native: bool = False) -> str | None:
    regex = re.compile(pattern)
    getter = native_log if native else kotlin_log

    def poll() -> str | None:
        text = getter(adb)
        return text if regex.search(text) else None

    return wait_until(poll, timeout)


def last_event(
    adb: Adb,
    event_name: str,
    *,
    fields: dict[str, str] | None = None,
    native: bool = False,
) -> dict[str, Any] | None:
    getter = native_log if native else kotlin_log
    matches: list[dict[str, Any]] = []
    for event in json_events(getter(adb)):
        if event.get("event") != event_name:
            continue
        event_fields = event.get("fields", {})
        if fields and any(str(event_fields.get(k, "")) != str(v) for k, v in fields.items()):
            continue
        matches.append(event)
    return matches[-1] if matches else None


def wait_event(
    adb: Adb,
    event_name: str,
    *,
    fields: dict[str, str] | None = None,
    timeout: float = 20,
    native: bool = False,
) -> dict[str, Any] | None:
    return wait_until(
        lambda: last_event(adb, event_name, fields=fields, native=native), timeout
    )


def ensure_rootfs(adb: Adb, timeout: int = 300) -> str:
    if not re.search(r'"rootfs_state"[^\n]*"state":"READY"', kotlin_log(adb)):
        adb.broadcast(
            RUNTIME_RECEIVER, "com.zkwz.spatialstudio.action.INSTALL_ROOTFS"
        )
    if not wait_log(adb, r'"rootfs_state"[^\n]*"state":"READY"', timeout):
        raise DeviceError("rootfs 未在时限内进入 READY")
    listing = adb.shell(f"run-as {PACKAGE} ls files/linux", check=False)
    versions = re.findall(r"^20\d{6}$", listing, re.MULTILINE)
    if not versions:
        raise DeviceError("rootfs 版本目录不存在")
    version = versions[-1]
    overlay = adb.shell(
        f"run-as {PACKAGE} sh -c '"
        f"test -x files/linux/{version}/rootfs/usr/bin/foot -a "
        f"-x files/linux/{version}/rootfs/usr/local/bin/yay && echo READY'",
        check=False,
    )
    if "READY" not in overlay:
        raise DeviceError("rootfs 已 READY，但 guest-base 的 foot/yay overlay 不完整")
    return version


def ensure_download(
    path: Path,
    url: str,
    sha256: str,
    *,
    size: int | None = None,
    gitiles_base64: bool = False,
) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)

    def valid(candidate: Path) -> bool:
        if not candidate.is_file():
            return False
        if size is not None and candidate.stat().st_size != size:
            return False
        return hashlib.sha256(candidate.read_bytes()).hexdigest() == sha256

    if valid(path):
        return path
    part = path.with_suffix(path.suffix + ".part")
    part.unlink(missing_ok=True)
    with urllib.request.urlopen(url, timeout=120) as response:
        payload = response.read()
    if gitiles_base64:
        import base64

        payload = base64.b64decode(payload)
    part.write_bytes(payload)
    if not valid(part):
        actual = hashlib.sha256(part.read_bytes()).hexdigest()
        actual_size = part.stat().st_size
        part.unlink(missing_ok=True)
        raise DeviceError(
            f"下载校验失败：{path.name} bytes={actual_size} sha256={actual}"
        )
    part.replace(path)
    return path


class Report:
    def __init__(self, title: str):
        self.lines = [f"# {title}", ""]
        self.failures = 0

    def item(self, name: str, passed: bool, detail: str = "") -> bool:
        status = "PASS" if passed else "FAIL"
        suffix = f" — {detail}" if detail else ""
        self.lines.append(f"- {name} [{status}]{suffix}")
        if not passed:
            self.failures += 1
        return passed

    def note(self, value: str) -> None:
        self.lines.append(f"- {value}")

    def write(self, path: Path) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        text = "\n".join(self.lines) + "\n"
        path.write_text(text, encoding="utf-8")
        print(text, end="")
        print(f"report: {path}")


def percentile(values: Iterable[float], fraction: float) -> float:
    ordered = sorted(values)
    if not ordered:
        return 0.0
    index = int((len(ordered) - 1) * fraction)
    return ordered[index]
