#!/usr/bin/env python3
"""Audit non-launcher PICO Activity consumers of the shared window frame contract."""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path


ACTIVITY_PATTERN = re.compile(r"targetActivity\s*=\s*(\w+)::class\.java")
REQUIRED_FIELDS = {
    "BUNDLE_KEY_TRANSPARENT_EDGE_PX": "transparentEdgePx",
    "BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX": "contentCornerRadiusPx",
}


def audit(repo: Path) -> list[str]:
    source_dir = (
        repo
        / "SpatialStudio/spatial-window-host/src/main/kotlin"
        / "com/zkwz/spatialstudio/windowhost"
    )
    registrar = source_dir / "ContainerRegistrar.kt"
    if not registrar.is_file():
        return [f"missing registrar: {registrar}"]

    activities = sorted(set(ACTIVITY_PATTERN.findall(registrar.read_text(encoding="utf-8"))))
    if not activities:
        return [f"no targetActivity declarations found in {registrar}"]

    errors: list[str] = []
    for activity in activities:
        source = source_dir / f"{activity}.kt"
        if not source.is_file():
            errors.append(f"{activity}: source not found at {source}")
            continue
        text = source.read_text(encoding="utf-8")
        for key, local_name in REQUIRED_FIELDS.items():
            if key not in text:
                errors.append(f"{activity}: does not read {key}")
                continue
            # A declaration/read alone is not consumption. Requiring another
            # occurrence catches the Bundle-wired-but-unused class of bug.
            if text.count(local_name) < 2:
                errors.append(
                    f"{activity}: {local_name} is read but has no observable consumer"
                )
    return errors


def main() -> int:
    default_repo = Path(__file__).resolve().parents[4]
    parser = argparse.ArgumentParser(
        description="Check shared transparent-edge and content-corner consumers."
    )
    parser.add_argument("--repo", type=Path, default=default_repo)
    args = parser.parse_args()

    repo = args.repo.resolve()
    errors = audit(repo)
    if errors:
        for error in errors:
            print(f"FAIL: {error}")
        return 1
    print("PASS: every registered non-launcher Activity consumes the window frame contract")
    return 0


if __name__ == "__main__":
    sys.exit(main())
