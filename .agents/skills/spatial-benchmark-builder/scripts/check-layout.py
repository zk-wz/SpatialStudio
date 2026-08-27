#!/usr/bin/env python3
"""Validate the deterministic filesystem and registration contract of a benchmark kit."""

from __future__ import annotations

import argparse
import ast
import os
import re
import subprocess
import sys
from pathlib import Path


CATEGORIES = ("compute", "memory", "io", "graphics", "system")
TARGET_RE = re.compile(r"^[a-z0-9][a-z0-9-]*$")
REQUIRED_FILES = (
    "VERSION",
    "README.md",
    "install.sh",
    "run.sh",
    "lib/common.sh",
    "lib/report.py",
)
MUTABLE_DIRS = ("results", "work", ".cache")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kit", type=Path, help="benchmark-kit directory")
    parser.add_argument(
        "--git-tree",
        action="store_true",
        help="also reject mutable runtime directories in the source tree",
    )
    return parser.parse_args()


def read_targets(path: Path, errors: list[str]) -> list[str]:
    targets: list[str] = []
    seen: set[str] = set()
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except OSError as exc:
        errors.append(f"cannot read {path}: {exc}")
        return targets
    for line_number, raw in enumerate(lines, start=1):
        target = raw.strip()
        if not target or target.startswith("#"):
            continue
        if not TARGET_RE.fullmatch(target):
            errors.append(f"{path}:{line_number}: invalid target id {target!r}")
        if target in seen:
            errors.append(f"{path}:{line_number}: duplicate target {target!r}")
        seen.add(target)
        targets.append(target)
    if not targets:
        errors.append(f"{path}: no registered targets")
    return targets


def check_executable(path: Path, errors: list[str]) -> None:
    if not path.is_file():
        errors.append(f"missing executable: {path}")
        return
    if not os.access(path, os.X_OK):
        errors.append(f"not executable: {path}")


def check_sources(kit: Path, errors: list[str]) -> None:
    for path in sorted(kit.rglob("*")):
        try:
            relative = path.relative_to(kit)
        except ValueError:
            errors.append(f"path escaped benchmark kit: {path}")
            continue
        if relative.parts and relative.parts[0] in MUTABLE_DIRS:
            continue
        if path.is_symlink():
            errors.append(f"symlink is not allowed in benchmark kit: {path}")
            continue
        if not path.is_file():
            continue
        if path.suffix == ".sh":
            if not os.access(path, os.X_OK):
                errors.append(f"shell entry is not executable: {path}")
            completed = subprocess.run(
                ["bash", "-n", str(path)],
                check=False,
                capture_output=True,
                text=True,
            )
            if completed.returncode:
                detail = completed.stderr.strip() or "bash -n failed"
                errors.append(f"invalid shell syntax in {path}: {detail}")
        elif path.suffix == ".py":
            try:
                ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
            except (OSError, SyntaxError, UnicodeError) as exc:
                errors.append(f"invalid Python source in {path}: {exc}")


def check_git_tree(kit: Path, errors: list[str]) -> None:
    completed = subprocess.run(
        ["git", "-C", str(kit), "rev-parse", "--show-toplevel"],
        check=False,
        capture_output=True,
        text=True,
    )
    if completed.returncode:
        errors.append(f"--git-tree requires a Git worktree containing {kit}")
        return
    repo_root = Path(completed.stdout.strip()).resolve()
    for name in MUTABLE_DIRS:
        path = kit / name
        relative = path.relative_to(repo_root)
        tracked = subprocess.run(
            ["git", "-C", str(repo_root), "ls-files", "--", str(relative)],
            check=False,
            capture_output=True,
            text=True,
        )
        if tracked.returncode:
            errors.append(f"cannot inspect tracked runtime paths under {path}")
        elif tracked.stdout.strip():
            errors.append(f"runtime content is tracked by Git under: {path}")


def main() -> int:
    args = parse_args()
    kit = args.kit.resolve()
    errors: list[str] = []

    if not kit.is_dir():
        print(f"ERROR: benchmark kit directory does not exist: {kit}", file=sys.stderr)
        return 2

    for relative in REQUIRED_FILES:
        path = kit / relative
        if not path.is_file():
            errors.append(f"missing required file: {path}")

    for relative in ("install.sh", "run.sh", "lib/common.sh"):
        check_executable(kit / relative, errors)

    try:
        version = (kit / "VERSION").read_text(encoding="utf-8").strip()
        if not version or "\n" in version:
            errors.append(f"VERSION must contain one non-empty line: {kit / 'VERSION'}")
    except OSError:
        pass

    total_targets = 0
    for category in CATEGORIES:
        category_dir = kit / category
        if not category_dir.is_dir():
            errors.append(f"missing category directory: {category_dir}")
            continue
        targets_path = category_dir / "targets.txt"
        run_all = category_dir / "run-all.sh"
        if not targets_path.is_file():
            errors.append(f"missing target registry: {targets_path}")
            targets: list[str] = []
        else:
            targets = read_targets(targets_path, errors)
        check_executable(run_all, errors)

        registered = set(targets)
        discovered = {
            child.name
            for child in category_dir.iterdir()
            if child.is_dir() and (child / "run.sh").is_file()
        }
        for target in sorted(registered - discovered):
            errors.append(f"registered target has no run.sh: {category}/{target}")
        for target in sorted(discovered - registered):
            errors.append(f"unregistered target directory: {category}/{target}")
        for target in sorted(registered & discovered):
            check_executable(category_dir / target / "run.sh", errors)
        total_targets += len(registered)

    if args.git_tree:
        check_git_tree(kit, errors)

    check_sources(kit, errors)

    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        print(f"layout validation failed with {len(errors)} error(s)", file=sys.stderr)
        return 1

    print(
        f"layout valid: kit={kit} categories={len(CATEGORIES)} "
        f"targets={total_targets} git_tree={args.git_tree}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
