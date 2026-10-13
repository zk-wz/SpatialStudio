#!/usr/bin/env python3
"""Read-only proof that an overlapping patch series is already applied."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def already_applied(target: Path, patches: list[Path]) -> bool:
    names: set[str] = set()
    for patch in patches:
        for line in patch.read_text().splitlines():
            if not line.startswith(("--- ", "+++ ")):
                continue
            name = line[4:].split("\t", 1)[0]
            if name == "/dev/null":
                continue
            if not name.startswith(("a/", "b/")):
                return False
            name = name[2:]
            path = Path(name)
            if path.is_absolute() or ".." in path.parts:
                return False
            names.add(name)
    scratch_root = Path(__file__).resolve().parents[2] / "tmp"
    scratch_root.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="patch-series-", dir=scratch_root) as scratch:
        scratch_path = Path(scratch)
        for name in names:
            source = target / name
            # Do not copy through a symlink or let patch write through one.
            if any(part.is_symlink() for part in (source, *source.parents)):
                return False
            if not source.exists():
                continue
            if not source.is_file():
                return False
            dest = scratch_path / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, dest)
        for patch in reversed(patches):
            with patch.open("rb") as stream:
                result = subprocess.run(
                    ["patch", "-R", "-p1", "-f", "-s", "--fuzz=0", "--no-backup-if-mismatch",
                     "-r", os.devnull, "-d", str(scratch_path)],
                    stdin=stream, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                    check=False,
                )
            if result.returncode:
                return False
    return True


if __name__ == "__main__":
    try:
        valid = len(sys.argv) > 2 and already_applied(
            Path(sys.argv[1]).resolve(), [Path(p).resolve() for p in sys.argv[2:]],
        )
    except (OSError, UnicodeError):
        valid = False
    sys.exit(0 if valid else 1)
