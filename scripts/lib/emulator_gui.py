#!/usr/bin/env python3
"""Select the local GUI backend without overriding an explicit X Server."""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path
from typing import Mapping

if __package__:
    from .project_config import ConfigError, ProjectConfig, load_config
else:
    from project_config import ConfigError, ProjectConfig, load_config


def parent_wayland_socket(environ: Mapping[str, str]) -> Path | None:
    display = environ.get("WAYLAND_DISPLAY", "")
    if not display or any(char in display for char in "\x00\n\r"):
        return None
    path = Path(display)
    if not path.is_absolute():
        runtime = environ.get("XDG_RUNTIME_DIR", "")
        if not runtime or not Path(runtime).is_absolute():
            return None
        path = Path(runtime) / path
    try:
        # WSLg commonly exposes its socket through a symlink. Bind the resolved
        # parent so the target also exists inside Weston's mount namespace.
        path = path.resolve(strict=True)
        return path if path.is_socket() else None
    except (OSError, RuntimeError, ValueError):
        return None


def select_backend(config: ProjectConfig, environ: Mapping[str, str]) -> str:
    xserver = config.data.get("windows", {}).get("xserver", {})
    if xserver.get("display", "inherit") == "inherit" and parent_wayland_socket(environ):
        return "wayland"
    return "x11"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("backend", "socket"))
    args = parser.parse_args()
    try:
        if args.action == "backend":
            print(select_backend(load_config(), os.environ))
        else:
            path = parent_wayland_socket(os.environ)
            if path is None:
                print("当前 WAYLAND_DISPLAY 没有可用的宿主 Wayland socket。", file=sys.stderr)
                return 69
            print(path)
    except ConfigError as error:
        print(error, file=sys.stderr)
        return 78
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
