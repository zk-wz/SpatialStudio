#!/usr/bin/env python3
"""Copy the prepared test tree to Debug Android or the persistent local guest home."""
from __future__ import annotations

import argparse
import os
from pathlib import Path, PurePosixPath
import shlex
import subprocess
import tarfile
import tempfile
import uuid

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT

DATASET = REPO_ROOT / "SpatialStudioTestCases"
LOCAL_HOME = REPO_ROOT / "tmp/benchmark-emulator/home"
TREE_NAME = "SpatialStudioTestCases"


def entries(root: Path, selection: str) -> list[Path]:
    if root.is_symlink() or not root.is_dir():
        raise ValueError("缺少 SpatialStudioTestCases/；请先运行 ./scripts/init-test-cases.sh。")
    relative = PurePosixPath(selection)
    if relative.is_absolute() or ".." in relative.parts:
        raise ValueError("路径必须位于 SpatialStudioTestCases/ 内。")
    target = root / relative
    for path in [root / PurePosixPath(*relative.parts[:i]) for i in range(1, len(relative.parts) + 1)]:
        if path.is_symlink():
            raise ValueError("测试集只接受普通文件和目录，不接受符号链接。")
    if not target.exists():
        raise ValueError(f"指定测试用例不存在：{selection}")
    paths = ([target] if target != root else []) + (list(target.rglob("*")) if target.is_dir() else [])
    for path in paths:
        if path.is_symlink() or not (path.is_dir() or path.is_file()):
            raise ValueError(f"测试集只接受普通文件和目录：{path.relative_to(root)}")
    return sorted(paths, key=lambda path: path.relative_to(root).as_posix())


def operation_script(home: str, archive: str, stage: str, mode: str, selection: str,
                     paths: list[Path], root: Path) -> str:
    """All destinations use this shell operation, including the local emulator."""
    q = shlex.quote
    base = f"{home}/{TREE_NAME}"
    lines = ["set -eu"]

    def directory(path: str) -> None:
        lines.append(f"if [ -L {q(path)} ] || {{ [ -e {q(path)} ] && [ ! -d {q(path)} ]; }}; then "
                     f"echo '目标目录包含符号链接或类型冲突，停止复制。' >&2; exit 1; fi")
        lines.append(f"mkdir -p -- {q(path)}")

    # Check each parent before mkdir, rm or extraction can follow a link.
    parent = PurePosixPath(home)
    for item in reversed([parent, *parent.parents]):
        if str(item) not in (".", "/"):
            directory(str(item))
    if mode == "all":
        lines.append(f"rm -rf -- {q(base)}")
    directory(base)
    if mode == "replace":
        partial = PurePosixPath(selection)
        for i in range(1, len(partial.parts)):
            directory(f"{base}/{PurePosixPath(*partial.parts[:i])}")
        lines.append(f"rm -rf -- {q(base + '/' + selection)}")
    lines.extend([f"mkdir -- {q(stage)}", f"trap {q('rm -rf -- ' + q(stage))} EXIT",
                  f"tar -xf {q(archive)} -C {q(stage)}"])
    directories: set[str] = set()
    for path in paths:
        rel = path.relative_to(root).as_posix()
        target = f"{base}/{rel}"
        parts = PurePosixPath(rel).parts
        for i in range(1, len(parts) + (1 if path.is_dir() else 0)):
            name = str(PurePosixPath(*parts[:i]))
            if name not in directories:
                directory(f"{base}/{name}")
                directories.add(name)
        if path.is_file():
            copy = f"cp -p -- {q(stage + '/' + rel)} {q(target)}"
            if mode == "diff":
                lines.append(f"if [ ! -e {q(target)} ] && [ ! -L {q(target)} ]; then {copy}; fi")
            else:
                lines.append(copy)
    return "\n".join(lines) + "\n"


def device_script(adb: Adb, script: str, *, binary: bool = False, package: str = PACKAGE):
    command = shlex.join(["run-as", package, "sh", "-c", script])
    result = adb.command(["shell", "-T", command], binary=binary, timeout=300)
    return result.stdout


def sync(target: str, mode: str, selection: str, *, root: Path = DATASET,
         local_home: Path = LOCAL_HOME, dry_run: bool = False, package: str = PACKAGE,
         adb: Adb | None = None) -> int:
    if package not in (PACKAGE, PACKAGE + ".initialization") or (target == "local" and package != PACKAGE):
        raise ValueError("只允许正式Debug应用或独立初始化验证应用；本地模拟器不接受package覆盖。")
    paths = entries(root, selection)
    home = str(local_home) if target == "local" else ""
    guest_home = "~"
    if target == "local":
        if not local_home.is_dir() or not (local_home.parent / "state.json").is_file():
            raise ValueError("本地模拟器未初始化；先运行 ./scripts/local-emulator-linux.sh import-apk。")
        existing = {p.relative_to(local_home / TREE_NAME).as_posix()
                    for p in (local_home / TREE_NAME).rglob("*")}
    elif not dry_run:
        if adb is None:
            adb = Adb.connect()
        _, guest_home, home = adb.guest_account(package)
        device_script(adb, f"test -d {shlex.quote(home)}", package=package)
        folder = shlex.quote(home + "/" + TREE_NAME)
        output = device_script(adb, f"if [ -d {folder} ]; then "
                               f"cd {folder}; find . -print0; fi", binary=True, package=package)
        existing = {os.fsdecode(name).removeprefix("./") for name in output.split(b"\0") if name}
    else:
        existing = set()
    if mode == "diff":
        paths = [path for path in paths if path.relative_to(root).as_posix() not in existing]
    count = sum(path.is_file() for path in paths)
    print(f"目标：{target}；方式：{mode}；Guest：{guest_home}/{TREE_NAME}/{selection}")
    print(f"待复制 {count} 个文件。" + ("（设备 dry-run 未读取目标，列出本地候选）" if dry_run and target == "device" else ""))
    if dry_run:
        return count
    tmp = REPO_ROOT / "tmp"
    tmp.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="test-case-transfer-", dir=tmp) as temporary:
        work = Path(temporary)
        archive = work / "files.tar"
        with tarfile.open(archive, "w", format=tarfile.GNU_FORMAT) as bundle:
            for path in paths:
                bundle.add(path, arcname=path.relative_to(root).as_posix(), recursive=False)
        if target == "local":
            script = operation_script(home, str(archive), str(work / "stage"), mode, selection, paths, root)
            subprocess.run(["bash", "-c", script], check=True)
        else:
            remote = f"/data/local/tmp/spatial-test-cases-{uuid.uuid4().hex}"
            stage = f"files/.test-case-transfer-{uuid.uuid4().hex}"
            script_path = work / "copy.sh"
            script_path.write_text(operation_script(home, remote + ".tar", stage, mode, selection, paths, root))
            try:
                adb.command(["push", str(archive), remote + ".tar"], timeout=600)
                adb.command(["push", str(script_path), remote + ".sh"])
                device_script(adb, f"sh {shlex.quote(remote + '.sh')}", package=package)
            finally:
                adb.shell(f"rm -f {remote}.tar {remote}.sh", check=False)
    print("复制完成。")
    return count


def main() -> None:
    parser = argparse.ArgumentParser(description="上传测试集；diff 仅比较相对路径名称，不覆盖同名文件、不删除目标独有文件。")
    parser.add_argument("target", choices=["device", "local"], help="Debug 应用或本地模拟器")
    parser.add_argument("action", nargs="?", default="diff", help="all、diff 或测试集内要替换的相对路径")
    parser.add_argument("--dry-run", action="store_true", help="只显示计划，不复制")
    parser.add_argument("--package", choices=(PACKAGE, PACKAGE + ".initialization"), default=PACKAGE,
                        help="device目标的Debug安装标识，默认正常应用")
    args = parser.parse_args()
    action = args.action
    mode = action if action in ("all", "diff") else "replace"
    if action.startswith(TREE_NAME + "/"):
        action = action[len(TREE_NAME) + 1:]
    if mode == "replace" and str(PurePosixPath(action)) == ".":
        parser.error("整体替换请使用 all。")
    try:
        sync(args.target, mode, "." if mode in ("all", "diff") else str(PurePosixPath(action)), dry_run=args.dry_run, package=args.package)
    except (ValueError, DeviceError, OSError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"测试集复制失败：{error}\n")


if __name__ == "__main__":
    main()
