#!/usr/bin/env python3
"""WSL/Linux device automation shared by install, smoke and media gates."""

from __future__ import annotations

import hashlib
import json
import os
import re
import shlex
import subprocess
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable, Sequence

from .project_config import CONFIG_ENV, DEFAULT_CONFIG, EXAMPLE_CONFIG, ConfigError, load_config


REPO_ROOT = Path(__file__).resolve().parents[2]
STUDIO_ROOT = REPO_ROOT / "SpatialStudio"
# Only the installed application ID changes. Classes, actions and Guest IDs keep their namespace.
BASE_PACKAGE = "com.zkwz.spatialstudio"
PACKAGE = f"{BASE_PACKAGE}.debug"
RUNTIME_RECEIVER = f"{PACKAGE}/{BASE_PACKAGE}.supervisor.RuntimeProbeReceiver"
DEV_RECEIVER = f"{PACKAGE}/{BASE_PACKAGE}.windowhost.DevProbeReceiver"
RUNTIME_SERVICE = f"{PACKAGE}/{BASE_PACKAGE}.supervisor.RuntimeProbeService"


def package_name(configuration: str) -> str:
    return BASE_PACKAGE if configuration == "Release" else PACKAGE


class DeviceError(RuntimeError):
    pass


def _project_adb() -> Path | None:
    wrapper = REPO_ROOT / "scripts/adb-linux.sh"
    if wrapper.is_file() and os.access(wrapper, os.X_OK):
        return wrapper
    return None


@dataclass(frozen=True)
class Transport:
    serial: str


class Adb:
    def __init__(self, executable: Path, transport: Transport):
        self.executable = executable
        self.serial = transport.serial

    @classmethod
    def connect(
        cls,
        *,
        serial: str = "",
        wait_seconds: int | None = None,
    ) -> "Adb":
        executable = _project_adb()
        if executable is None:
            raise DeviceError("找不到 scripts/adb-linux.sh")
        try:
            config = load_config(None if os.environ.get(CONFIG_ENV) or DEFAULT_CONFIG.exists() else EXAMPLE_CONFIG)
        except ConfigError as error:
            raise DeviceError(str(error)) from error
        if not serial:
            serial = config.default_serial
        if wait_seconds is None:
            wait_seconds = int(config.get("timeouts.device_wait_seconds"))
        if wait_seconds < 1:
            raise DeviceError("设备等待时间必须是正整数")
        deadline = time.monotonic() + wait_seconds
        while True:
            transports: list[Transport] = []
            try:
                result = subprocess.run(
                    [str(executable), "devices"],
                    text=True,
                    capture_output=True,
                    timeout=15,
                )
            except subprocess.TimeoutExpired:
                result = None
            if result is not None:
                if result.returncode != 0:
                    detail = result.stderr.strip() or result.stdout.strip()
                    raise DeviceError(detail or "ADB 包装器执行失败")
                for line in result.stdout.splitlines():
                    match = re.match(r"^(\S+)\s+device$", line.strip())
                    if match and (not serial or match.group(1) == serial):
                        transports.append(Transport(match.group(1)))
            unique = {item.serial: item for item in transports}
            transports = list(unique.values())
            if len(transports) == 1:
                return cls(executable, transports[0])
            if len(transports) > 1:
                detail = ", ".join(x.serial for x in transports)
                raise DeviceError(f"发现多个 ADB 传输：{detail}；请设置 config 的 device.serial 或指定 --serial")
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

    def guest_account(self, package: str = PACKAGE) -> tuple[str, str, str]:
        """Account name, Guest HOME and its app-private path, all from UID 1000 passwd."""
        state = json.loads(self.text(["shell", "run-as", package, "cat", "files/linux/rootfs-state.json"]))
        root = f"files/linux/{state['rootfsVersion']}/rootfs"
        rows = [line.split(":") for line in self.text(["shell", "run-as", package, "cat", root + "/etc/passwd"]).splitlines()]
        accounts = [row for row in rows if len(row) == 7 and row[2] == "1000"]
        if len(accounts) != 1:
            raise DeviceError("无法取得唯一 UID 1000 用户")
        name, _, _, _, _, home, _ = accounts[0]
        private = "files/linux/home" if home == "/home" else ("files/linux/home/" + home.removeprefix("/home/") if home.startswith("/home/") else root + home)
        return name, home, private

    def shell(self, command: str, *, check: bool = True, timeout: int = 60) -> str:
        return self.text(["shell", command], check=check, timeout=timeout)

    def broadcast(self, receiver: str, action: str, extras: str = "") -> str:
        suffix = f" {extras.strip()}" if extras.strip() else ""
        return self.shell(f"am broadcast -n {receiver} -a {action}{suffix}")

    def start_service(
        self,
        service: str,
        action: str,
        extras: Sequence[str] = (),
    ) -> str:
        command = shlex.join(
            ["am", "startservice", "-n", service, "-a", action, *extras]
        )
        return self.shell(command)

    def service_resolves(self, service: str) -> bool:
        output = self.shell(
            shlex.join(
                [
                    "cmd",
                    "package",
                    "query-services",
                    "--brief",
                    "--components",
                    "-n",
                    service,
                ]
            ),
            check=False,
        )
        return service in output.splitlines()

    def wake(self) -> None:
        self.shell("input keyevent 224", check=False)
        self.shell("wm dismiss-keyguard", check=False)

    def package_dump(self, package: str = PACKAGE) -> str:
        return self.shell(f"dumpsys package {package}")

    def install_debug(self, *, rebuild: bool) -> None:
        """Device gates install the SBK export, never reset an existing environment."""
        if rebuild and subprocess.run([REPO_ROOT / "sbk", "debug"]).returncode:
            raise DeviceError("Debug 构建失败；未安装旧 APK")
        self.install_apk(apk_path("Debug"), allow_data_reset=False)

    def install_apk(self, apk: Path, *, allow_data_reset: bool, package: str | None = PACKAGE) -> bool:
        if not apk.is_file():
            raise DeviceError(f"APK 不存在：{apk}")
        # Let Android reject a stale APK for a different package before it can replace anything.
        target = ["--pkg", package] if package else []
        result = self.command(["install", "-r", *target, str(apk)], check=False, timeout=180)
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
        if not allow_data_reset or not package:
            raise DeviceError("同包名签名冲突；已保留原应用、rootfs 和 Linux home。请使用相同签名的 APK。")
        self.text(["uninstall", package], timeout=90)
        second = self.command(["install", *target, str(apk)], check=False, timeout=180)
        second_output = ((second.stdout or "") + (second.stderr or "")).strip()
        if second.returncode != 0 or "Success" not in second_output:
            raise DeviceError(f"卸载后的干净安装仍失败：{second_output}")
        return True

    def start_app(self, package: str = PACKAGE) -> None:
        self.shell(f"am start -n {package}/{BASE_PACKAGE}.platform.LaunchActivity")

    def launch_app(self) -> None:
        self.shell(f"am force-stop {PACKAGE}", check=False)
        # Swan's spatial launcher may accept a monkey LAUNCHER event without
        # actually resuming our Activity. The subsequent Debug service start
        # is then rejected as a background UID on Android 16. Use the explicit
        # component shared by the normal install path so the Gate has a real
        # foreground application before it starts runtime services.
        self.start_app()

    def pull_private(self, remote: str, local: Path, *, package: str = PACKAGE) -> None:
        result = self.command(
            ["exec-out", "run-as", package, "cat", remote],
            binary=True,
            timeout=120,
        )
        local.write_bytes(result.stdout)


def apk_path(configuration: str) -> Path:
    variant = configuration.lower()
    exported = REPO_ROOT / "tmp/sbk/app-debug.apk"
    if variant == "debug" and exported.is_file():
        return exported
    return STUDIO_ROOT / f"app/build/outputs/apk/{variant}/app-{variant}.apk"


def require_release_keystore() -> None:
    props = STUDIO_ROOT / "keystore/keystore.properties"
    if not props.is_file():
        raise DeviceError(
            "缺少 SpatialStudio/keystore/keystore.properties；Release 安装禁止退回 debug 签名"
        )


def rotating_log(adb: Adb, prefix: str, oldest: int = 4, *, package: str = PACKAGE) -> str:
    names = " ".join(
        f"files/logs/{prefix}-{index}.jsonl" for index in range(oldest, -1, -1)
    )
    return adb.shell(
        f"run-as {package} sh -c 'cat {names} 2>/dev/null'", check=False, timeout=90
    )


def kotlin_log(adb: Adb, *, package: str = PACKAGE) -> str:
    return rotating_log(adb, "events", 4, package=package)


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
            RUNTIME_RECEIVER, "com.zkwz.spatialstudio.action.INSTALL_ROOTFS", "--es account Testfixture"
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
        f"-x files/linux/{version}/rootfs/usr/local/bin/yay -a "
        f"-f files/linux/{version}/rootfs/usr/share/swcatalog/xml/extra.xml.gz "
        f"&& echo READY'",
        check=False,
    )
    if "READY" not in overlay:
        raise DeviceError(
            "rootfs 已 READY，但 guest-base 的 foot/yay/AppStream overlay 不完整"
        )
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
        with candidate.open("rb") as source:
            return hashlib.file_digest(source, "sha256").hexdigest() == sha256

    if valid(path):
        return path
    part = path.with_suffix(path.suffix + ".part")
    part.unlink(missing_ok=True)
    try:
        with urllib.request.urlopen(url, timeout=120) as response, part.open("wb") as dest:
            if gitiles_base64:
                import base64

                base64.decode(response, dest)
            else:
                import shutil

                shutil.copyfileobj(response, dest)
        if not valid(part):
            raise DeviceError(f"测试流长度或 SHA-256 不符：{path.name}")
        part.replace(path)
    finally:
        part.unlink(missing_ok=True)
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
