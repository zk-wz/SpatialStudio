#!/usr/bin/env python3
"""Validated reader for the repository-local SpatialStudio configuration."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import shutil
import subprocess
import tomllib
from dataclasses import dataclass
from pathlib import Path
from typing import Any, NoReturn


REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CONFIG = REPO_ROOT / "spatialstudio.local.toml"
EXAMPLE_CONFIG = REPO_ROOT / "spatialstudio.local.example.toml"
CONFIG_ENV = "SPATIALSTUDIO_CONFIG_PATH"


class ConfigError(RuntimeError):
    """The local config is missing, malformed, or violates the schema."""


def _fail(message: str) -> NoReturn:
    raise ConfigError(message)


def _lookup(data: dict[str, Any], dotted_key: str) -> Any:
    current: Any = data
    for part in dotted_key.split("."):
        if not isinstance(current, dict) or part not in current:
            _fail(f"配置缺少字段：{dotted_key}")
        current = current[part]
    return current


def _require_type(data: dict[str, Any], key: str, expected: type) -> Any:
    value = _lookup(data, key)
    if type(value) is not expected:
        _fail(f"配置字段 {key} 必须是 {expected.__name__}")
    return value


def _require_text(data: dict[str, Any], key: str, *, allow_empty: bool = False) -> str:
    value = _require_type(data, key, str)
    if not allow_empty and not value:
        _fail(f"配置字段 {key} 不能为空")
    if "\x00" in value or "\n" in value or "\r" in value:
        _fail(f"配置字段 {key} 不能包含 NUL 或换行")
    return value


def _require_positive_int(data: dict[str, Any], key: str, *, maximum: int) -> int:
    value = _require_type(data, key, int)
    if value < 1 or value > maximum:
        _fail(f"配置字段 {key} 必须在 1..{maximum} 范围内")
    return value


def _resolve_path(value: str) -> Path:
    path = Path(value).expanduser()
    if not path.is_absolute():
        path = REPO_ROOT / path
    return path.resolve(strict=False)


@dataclass(frozen=True)
class ProjectConfig:
    path: Path
    data: dict[str, Any]

    def get(self, dotted_key: str) -> Any:
        return _lookup(self.data, dotted_key)

    def path_value(self, dotted_key: str) -> Path:
        return _resolve_path(_require_text(self.data, dotted_key))

    @property
    def default_serial(self) -> str:
        return _require_text(self.data, "device.serial", allow_empty=True)


def config_path(explicit: str | Path | None = None) -> Path:
    if explicit is not None:
        return Path(explicit).expanduser().resolve(strict=False)
    override = os.environ.get(CONFIG_ENV, "")
    if override:
        return Path(override).expanduser().resolve(strict=False)
    return DEFAULT_CONFIG


def load_config(explicit: str | Path | None = None) -> ProjectConfig:
    path = config_path(explicit)
    if not path.is_file():
        _fail(
            f"本机配置不存在：{path}\n"
            f"请先执行：cp {EXAMPLE_CONFIG.name} {DEFAULT_CONFIG.name}，然后编辑本机配置。"
        )
    try:
        with path.open("rb") as stream:
            data = tomllib.load(stream)
    except (OSError, tomllib.TOMLDecodeError) as error:
        _fail(f"无法读取本机配置 {path}：{error}")
    if not isinstance(data, dict):
        _fail("本机配置根节点必须是 TOML table")
    validate_data(data)
    return ProjectConfig(path=path, data=data)


def validate_data(data: dict[str, Any]) -> None:
    if _require_type(data, "schema_version", int) != 1:
        _fail("仅支持 schema_version = 1")

    if "toolchain" in data:
        keys = {"android_sdk", "android_ndk", "java_home", "gradle_user_home"}
        if not isinstance(data["toolchain"], dict) or set(data["toolchain"]) - keys:
            _fail("toolchain 仅支持 android_sdk/android_ndk/java_home/gradle_user_home")
        for key in data["toolchain"]:
            _require_text(data, "toolchain." + key)

    serial = _require_text(data, "device.serial", allow_empty=True)
    if serial and re.search(r"\s", serial):
        _fail("device.serial 不能包含空白字符")
    mode = _require_text(data, "adb.mode")
    if mode not in {"local", "windows"}:
        _fail("adb.mode 只能是 local 或 windows")
    _require_text(data, "adb.linux_executable")
    _require_positive_int(data, "adb.server_port", maximum=65535)
    for obsolete in ("windows_auto_start", "windows_restart_if_unreachable"):
        if obsolete in data["adb"]:
            _fail(f"配置项 adb.{obsolete} 已删除，请从本机配置移除")
    if mode == "windows":
        host = _require_text(data, "adb.server_host")
        if re.search(r"\s", host):
            _fail("adb.server_host 不能包含空白字符")
        _require_text(data, "adb.windows_executable")
    windows = data.get("windows")
    if windows is not None:
        if not isinstance(windows, dict) or set(windows) - {"xserver", "network"}:
            _fail("windows 仅支持 xserver/network table")
        if "xserver" in windows:
            _require_type(data, "windows.xserver.auto_start", bool)
            _require_text(data, "windows.xserver.executable")
            arguments = _require_type(data, "windows.xserver.arguments", list)
            for index, argument in enumerate(arguments):
                if type(argument) is not str or "\x00" in argument or "\n" in argument or "\r" in argument:
                    _fail(f"windows.xserver.arguments[{index}] 必须是无换行字符串")
            _require_text(data, "windows.xserver.display")
            _require_positive_int(data, "windows.xserver.startup_wait_seconds", maximum=120)
        if "network" in windows:
            for key in ("ipconfig_executable", "netsh_executable"):
                _require_text(data, "windows.network." + key)
            if "loopback_relay_executable" in windows["network"]:
                relay = _require_text(data, "windows.network.loopback_relay_executable")
                if not _resolve_path(relay).is_relative_to(REPO_ROOT):
                    _fail("windows.network.loopback_relay_executable 必须位于项目内")
                control = _require_type(data, "windows.network.loopback_relay_control_port", int)
                if control < 0 or control > 65535:
                    _fail("windows.network.loopback_relay_control_port 必须为 0..65535，0表示自动端口")
    if "local_emulator" in data:
        _fail("配置项 local_emulator 已删除；import-apk 默认使用标准 Debug APK")
    if "appcenter" in data:
        _require_text(data, "appcenter.listen_host")
        packages = data["appcenter"].get("debug_packages", [])
        if not isinstance(packages, list) or any(not isinstance(package, str) for package in packages):
            _fail("appcenter.debug_packages 必须为包名字符串数组")
        _require_positive_int(data, "appcenter.port", maximum=65535)
        for key in ("device_base_url", "data_dir", "release_id"):
            _require_text(data, "appcenter." + key)
        from urllib.parse import urlsplit
        url = urlsplit(data["appcenter"]["device_base_url"])
        if url.scheme != "https" and not (url.scheme == "http" and url.hostname == "127.0.0.1"):
            _fail("appcenter URL 必须为 HTTPS 或显式Debug回环HTTP")
        if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
            _fail("appcenter URL 不支持用户信息/路径/查询")
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", data["appcenter"]["release_id"]):
            _fail("appcenter.release_id 不安全")
        for key in ("data_dir",):
            if not _resolve_path(data["appcenter"][key]).is_relative_to(REPO_ROOT):
                _fail("appcenter 路径必须留在仓库内")
    if "appcenter_build" in data:
        for key in ("source_release",):
            if not _resolve_path(_require_text(data, "appcenter_build." + key)).is_relative_to(REPO_ROOT):
                _fail("appcenter_build路径必须留在仓库内")
    if "appcenter_ota" in data:
        from urllib.parse import urlsplit
        url = urlsplit(_require_text(data, "appcenter_ota.device_base_url"))
        if url.scheme != "https" or not url.hostname or url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
            _fail("appcenter_ota.device_base_url 必须为 HTTPS origin")
    if "gitcode" in data:
        if not isinstance(data["gitcode"], dict) or set(data["gitcode"]) != {"owner", "repo", "token_file"}:
            _fail("gitcode 仅支持 owner/repo/token_file")
        for key in ("owner", "repo"):
            if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,99}", _require_text(data, "gitcode." + key)):
                _fail("gitcode." + key + " 不合法")
        if not _resolve_path(_require_text(data, "gitcode.token_file")).is_relative_to(REPO_ROOT):
            _fail("gitcode.token_file 必须位于项目内")
        if not _resolve_path(data["gitcode"]["token_file"]).is_relative_to(REPO_ROOT / ".secrets"):
            _fail("gitcode.token_file 必须位于项目 .secrets 持久目录，禁止放入tmp")
    if "appcenter_files" in data:
        for key in ("listen_host", "device_base_url", "data_dir", "tls_certificate", "tls_private_key"):
            _require_text(data, "appcenter_files." + key)
        _require_positive_int(data, "appcenter_files.port", maximum=65535)
        from urllib.parse import urlsplit
        url = urlsplit(data["appcenter_files"]["device_base_url"])
        if url.scheme != "https" or not url.hostname or url.username or url.password or url.query or url.fragment or url.path:
            _fail("appcenter_files URL 必须为无用户信息/路径/查询的 HTTPS origin")
        for key in ("data_dir", "tls_certificate", "tls_private_key"):
            if not _resolve_path(data["appcenter_files"][key]).is_relative_to(REPO_ROOT):
                _fail("appcenter_files 路径必须留在仓库内")
        if not _resolve_path(data["appcenter_files"]["tls_private_key"]).is_relative_to(REPO_ROOT / ".secrets"):
            _fail("appcenter_files.tls_private_key 必须位于项目 .secrets 持久目录，禁止放入tmp")
        if "appcenter" in data:
            catalog = _resolve_path(data["appcenter"]["data_dir"])
            packages = _resolve_path(data["appcenter_files"]["data_dir"])
            if catalog.is_relative_to(packages) or packages.is_relative_to(catalog):
                _fail("目录服务和本地安装包目录必须分离")
            if data["appcenter_files"]["port"] == data["appcenter"]["port"]:
                _fail("目录与本地文件服务必须使用不同端口")
    _require_positive_int(data, "timeouts.device_wait_seconds", maximum=3600)
    _require_positive_int(data, "timeouts.guest_launch_seconds", maximum=3600)
    _require_positive_int(data, "timeouts.media_open_seconds", maximum=3600)


def toolchain_values(config: ProjectConfig | None) -> tuple[Path, Path, Path, Path]:
    """Resolve host installations without installing or copying toolchains."""
    settings = config.data.get("toolchain", {}) if config else {}

    def configured(key: str, *variables: str) -> Path | None:
        value = settings.get(key)
        if not value:
            value = next((os.environ[name] for name in variables if os.environ.get(name)), None)
        return _resolve_path(value) if value else None

    sdk = configured("android_sdk", "ANDROID_HOME", "ANDROID_SDK_ROOT")
    if sdk is None:
        if shutil.which("android"):
            try:
                result = subprocess.run(
                    ["android", "info", "sdk"], check=True, capture_output=True,
                    text=True, timeout=15,
                )
            except (OSError, subprocess.SubprocessError) as error:
                _fail(f"Android CLI 无法解析全局 SDK：{error}；请配置 toolchain.android_sdk")
            sdk = _resolve_path(result.stdout.strip())
        else:
            sdk = Path.home() / "Android/Sdk"
    if not sdk.is_dir():
        _fail(f"Android SDK 不存在：{sdk}；请配置 toolchain.android_sdk")

    ndk = configured("android_ndk", "ANDROID_NDK_HOME", "ANDROID_NDK_ROOT")
    if ndk is None:
        candidates = [
            path for path in (sdk / "ndk").glob("*")
            if re.fullmatch(r"\d+(?:\.\d+)*", path.name)
            and (path / "source.properties").is_file()
        ]
        if not candidates:
            _fail(f"全局 SDK 未安装 NDK：{sdk}/ndk；请配置 toolchain.android_ndk")
        pinned = json.loads((REPO_ROOT / "versions/manifest.json").read_text())["android"]["ndk"]
        ndk = max(candidates, key=lambda path: (path.name == pinned, tuple(map(int, path.name.split(".")))))
    if not (ndk / "source.properties").is_file():
        _fail(f"Android NDK 缺少 source.properties：{ndk}")

    java = configured("java_home", "JAVA_HOME")
    if java is None:
        javac = shutil.which("javac")
        if not javac:
            _fail("全局 JDK 缺少 javac；请配置 toolchain.java_home")
        java = Path(javac).resolve().parents[1]
    if not all((java / "bin" / tool).is_file() for tool in ("java", "javac")):
        _fail(f"JDK 缺少 java/javac：{java}")
    gradle = configured("gradle_user_home", "GRADLE_USER_HOME") or Path.home() / ".gradle"
    return sdk, ndk, java, gradle


def _format_scalar(value: Any) -> str:
    if type(value) is bool:
        return "true" if value else "false"
    if type(value) in {str, int}:
        return str(value)
    _fail("get 只支持 string/int/bool 字段")


def _print_adb_values(config: ProjectConfig) -> None:
    adb = config.data["adb"]
    windows_executable = (
        str(_resolve_path(adb["windows_executable"]))
        if "windows_executable" in adb
        else ""
    )
    values = (
        config.get("adb.mode"),
        str(config.path_value("adb.linux_executable")),
        adb.get("server_host", ""),
        config.get("adb.server_port"),
        windows_executable,
    )
    for value in values:
        print(_format_scalar(value))


def _print_xserver_values(config: ProjectConfig) -> None:
    if "xserver" not in config.data.get("windows", {}):
        for value in (False, "", "inherit", 5):
            print(_format_scalar(value))
        return
    values = (
        config.get("windows.xserver.auto_start"),
        str(config.path_value("windows.xserver.executable")),
        config.get("windows.xserver.display"),
        config.get("windows.xserver.startup_wait_seconds"),
    )
    for value in values:
        print(_format_scalar(value))
    for argument in config.get("windows.xserver.arguments"):
        print(argument)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", help="显式选择本机 TOML；主要供测试和迁移使用")
    subparsers = parser.add_subparsers(dest="command", required=True)
    subparsers.add_parser("validate", help="校验本机配置")
    get_parser = subparsers.add_parser("get", help="读取一个 scalar 字段")
    get_parser.add_argument("key")
    path_parser = subparsers.add_parser("path", help="读取并解析一个路径字段")
    path_parser.add_argument("key")
    subparsers.add_parser("show", help="输出规范化 JSON（不含额外隐式值）")
    subparsers.add_parser("adb-values", help=argparse.SUPPRESS)
    subparsers.add_parser("xserver-values", help=argparse.SUPPRESS)
    subparsers.add_parser("toolchain-values", help="解析全局 Android/JDK/Gradle 路径；本机配置可选")
    args = parser.parse_args(argv)
    try:
        if args.command == "toolchain-values":
            path = config_path(args.config)
            config = load_config(path) if path.is_file() else None
            if not path.is_file() and (args.config or os.environ.get(CONFIG_ENV)):
                config = load_config(path)
            for value in toolchain_values(config):
                print(value)
            return 0
        config = load_config(args.config)
        if args.command == "validate":
            print(f"CONFIG OK: {config.path}")
        elif args.command == "get":
            print(_format_scalar(config.get(args.key)))
        elif args.command == "path":
            print(config.path_value(args.key))
        elif args.command == "show":
            print(json.dumps(config.data, ensure_ascii=False, indent=2, sort_keys=True))
        elif args.command == "adb-values":
            _print_adb_values(config)
        elif args.command == "xserver-values":
            _print_xserver_values(config)
        return 0
    except ConfigError as error:
        print(f"配置错误：{error}", file=sys.stderr)
        return 78


if __name__ == "__main__":
    raise SystemExit(main())
