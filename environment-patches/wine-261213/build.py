#!/usr/bin/env python3
"""Package the cumulative Wine runtime with the current installation entry."""
from pathlib import Path
import hashlib
import json
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BASE = HERE.parent / "wine-261204" / "workspace"


def main():
    meta = json.loads((HERE / "patch.json").read_text())
    workspace = HERE / "workspace"
    runtime = workspace / "runtime"
    payload = workspace / "output" / "payload"
    if runtime.exists():
        shutil.rmtree(runtime)
    shutil.copytree(BASE / "runtime", runtime, symlinks=True, dirs_exist_ok=True)
    payload.mkdir(parents=True, exist_ok=True)

    icd = runtime / "gpu" / "turnip.json"
    driver = json.loads(icd.read_text())
    driver["ICD"]["library_path"] = (
        f"/opt/spatial-wine/versions/{meta['version']}/runtime/gpu/libvulkan_freedreno.so"
    )
    icd.write_text(json.dumps(driver, indent=2) + "\n")

    base_payload = BASE / "output" / "payload"
    files = json.loads((base_payload / "runtime-files.json").read_text())
    unix = runtime / "wine/lib/wine/x86_64-unix"
    ntdll, mountmgr = unix / "ntdll.so", unix / "mountmgr.so"
    for module, target in (("ntdll", ntdll), ("mountmgr.sys", mountmgr)):
        subprocess.run(["install", "-s", workspace / "build/dlls" / module / target.name, target], check=True)
    for path in (icd, ntdll, mountmgr):
        entry = next(item for item in files if item["path"] == path.relative_to(runtime).as_posix())
        entry["size"] = path.stat().st_size
        entry["sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()
    (payload / "runtime-files.json").write_text(json.dumps(files, sort_keys=True, separators=(",", ":")) + "\n")
    shutil.copytree(base_payload / "sources", payload / "sources", dirs_exist_ok=True)

    sources = payload / "sources"
    shutil.copy(ROOT / "upstream/patches/wine/0001-virtual-z-root.patch", sources)
    shutil.copy(HERE / "build-unix.sh", sources)
    with (sources / "NOTICE.txt").open("a") as notice:
        notice.write("Wine ntdll.so and mountmgr.so modified by SpatialStudio (2026-12-13), LGPL-2.1-or-later. Source: https://github.com/wine-mirror/wine/tree/wine-11.21 plus 0001-virtual-z-root.patch. See build-unix.sh.\n")
    shutil.copyfile(HERE / "steps.py", payload / "steps.py")
    launcher = ROOT / "SpatialStudio/app/src/main/assets/guest-bin/spatial-wine"
    shutil.copyfile(launcher, payload / "launcher.py")
    subprocess.run(
        ["tar", "--hard-dereference", "--sort=name", "--mtime=@0", "--owner=0", "--group=0",
         "--zstd", "-cf", str(payload / "wine-runtime.tar.zst"), "-C", str(runtime), "."],
        check=True,
    )
    subprocess.run(
        [sys.executable, str(ROOT / "scripts/initial-software/prepare.py"), "--build-only", "--version", meta["id"]],
        check=True, cwd=ROOT,
    )


if __name__ == "__main__":
    main()
