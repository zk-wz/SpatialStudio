#!/usr/bin/env python3
"""Capture and classify a Linux benchmark validation environment."""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import os
import platform
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any


BASE_RE = re.compile(r"(\d+\.\d+\.\d+)")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--expected-arch", required=True)
    parser.add_argument("--expected-kernel-release", required=True)
    parser.add_argument("--expected-kernel-base")
    parser.add_argument("--expected-page-size", required=True, type=int)
    parser.add_argument("--expected-kernel-config-sha256")
    parser.add_argument("--kernel-config", type=Path)
    parser.add_argument("--rootfs-asset", type=Path)
    parser.add_argument("--expected-rootfs-sha256")
    parser.add_argument("--guest-base-asset", type=Path)
    parser.add_argument("--expected-guest-base-sha256")
    parser.add_argument("--require-exact", action="store_true")
    parser.add_argument("--require-assets-exact", action="store_true")
    parser.add_argument("--output", type=Path)
    return parser.parse_args()


def sha256_stream(path: Path, *, gzip_content: bool = False) -> str:
    digest = hashlib.sha256()
    opener = gzip.open if gzip_content else open
    with opener(path, "rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()


def kernel_base(release: str) -> str | None:
    match = BASE_RE.search(release)
    return match.group(1) if match else None


def find_kernel_config(release: str, override: Path | None) -> Path | None:
    candidates = [override] if override else []
    candidates.extend((Path("/proc/config.gz"), Path(f"/boot/config-{release}")))
    return next((path for path in candidates if path and path.is_file()), None)


def detect_virtualization() -> str:
    try:
        completed = subprocess.run(
            ["systemd-detect-virt"],
            check=False,
            capture_output=True,
            text=True,
        )
        value = completed.stdout.strip()
        if value and value != "none":
            return value
    except FileNotFoundError:
        pass
    proc_version = Path("/proc/version")
    if proc_version.is_file():
        value = proc_version.read_text(encoding="utf-8", errors="replace").lower()
        if "microsoft" in value or "wsl" in value:
            return "wsl"
    return "none-or-unknown"


def asset_record(path: Path | None, expected: str | None) -> dict[str, Any] | None:
    if path is None and expected is None:
        return None
    record: dict[str, Any] = {
        "path": str(path) if path else None,
        "expectedSha256": expected,
        "actualSha256": None,
        "matches": None,
    }
    if path and path.is_file():
        actual = sha256_stream(path)
        record["actualSha256"] = actual
        record["matches"] = actual == expected if expected else None
    return record


def main() -> int:
    args = parse_args()
    release = platform.release()
    actual_arch = platform.machine()
    actual_page_size = os.sysconf("SC_PAGE_SIZE")
    expected_base = args.expected_kernel_base or kernel_base(args.expected_kernel_release)
    actual_base = kernel_base(release)
    config_path = find_kernel_config(release, args.kernel_config)
    config_sha = None
    if config_path:
        config_sha = sha256_stream(
            config_path,
            gzip_content=config_path.suffix == ".gz",
        )

    reasons: list[str] = []
    if actual_arch != args.expected_arch:
        reasons.append(f"arch expected={args.expected_arch} actual={actual_arch}")
    if actual_page_size != args.expected_page_size:
        reasons.append(
            f"page_size expected={args.expected_page_size} actual={actual_page_size}"
        )
    if expected_base is None or actual_base != expected_base:
        reasons.append(f"kernel_base expected={expected_base} actual={actual_base}")
    if (
        args.expected_kernel_config_sha256
        and config_sha
        and config_sha != args.expected_kernel_config_sha256
    ):
        reasons.append(
            "kernel_config_sha256 "
            f"expected={args.expected_kernel_config_sha256} actual={config_sha}"
        )

    release_matches = release == args.expected_kernel_release
    config_matches = bool(
        args.expected_kernel_config_sha256
        and config_sha == args.expected_kernel_config_sha256
    )
    if reasons:
        kernel_status = "KERNEL_MISMATCH"
    elif release_matches and config_matches:
        kernel_status = "KERNEL_EXACT"
    else:
        kernel_status = "KERNEL_VERSION_ONLY"

    rootfs = asset_record(args.rootfs_asset, args.expected_rootfs_sha256)
    guest_base = asset_record(args.guest_base_asset, args.expected_guest_base_sha256)
    asset_errors: list[str] = []
    for label, record in (("rootfs", rootfs), ("guest_base", guest_base)):
        if record and record["matches"] is False:
            asset_errors.append(f"{label} asset SHA-256 mismatch")
    if args.require_assets_exact:
        for label, record in (("rootfs", rootfs), ("guest_base", guest_base)):
            if not record or record["matches"] is not True:
                asset_errors.append(f"{label} asset identity is not exact")

    valid = kernel_status != "KERNEL_MISMATCH" and not asset_errors
    if args.require_exact and kernel_status != "KERNEL_EXACT":
        valid = False
        reasons.append(f"exact kernel required, observed {kernel_status}")

    result = {
        "schemaVersion": 1,
        "capturedUtc": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "kernelStatus": kernel_status,
        "valid": valid,
        "performanceComparable": False,
        "actual": {
            "architecture": actual_arch,
            "kernelRelease": release,
            "kernelBase": actual_base,
            "pageSize": actual_page_size,
            "kernelConfigPath": str(config_path) if config_path else None,
            "kernelConfigSha256": config_sha,
            "virtualization": detect_virtualization(),
            "platform": platform.platform(),
        },
        "expected": {
            "architecture": args.expected_arch,
            "kernelRelease": args.expected_kernel_release,
            "kernelBase": expected_base,
            "pageSize": args.expected_page_size,
            "kernelConfigSha256": args.expected_kernel_config_sha256,
        },
        "assets": {"rootfs": rootfs, "guestBase": guest_base},
        "reasons": reasons + asset_errors,
    }
    rendered = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
    if args.output:
        if not args.output.parent.is_dir():
            print(
                f"ERROR: output parent directory does not exist: {args.output.parent}",
                file=sys.stderr,
            )
            return 2
        args.output.write_text(rendered, encoding="utf-8")
    print(rendered, end="")
    return 0 if valid else 1


if __name__ == "__main__":
    raise SystemExit(main())
