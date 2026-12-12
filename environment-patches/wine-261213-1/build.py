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
BASE = HERE.parent / "wine-261213" / "workspace"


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
    # Wine re-execs the Unix loader for the parent and its PE children. Both
    # wrappers replace the initial QEMU -E path, so restore the matching client.
    loaders = (unix / "wine", unix / "wine-preloader")
    for loader in loaders:
        loader.write_text(loader.read_text().replace(
            "LD_LIBRARY_PATH=$runtime/x86",
            "LD_LIBRARY_PATH=${PIPEWIRE_CONFIG_DIR:+$PIPEWIRE_CONFIG_DIR/wine/lib:}$runtime/x86",
        ))
    for path in (icd, *loaders):
        entry = next(item for item in files if item["path"] == path.relative_to(runtime).as_posix())
        entry["size"] = path.stat().st_size
        entry["sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()
    (payload / "runtime-files.json").write_text(json.dumps(files, sort_keys=True, separators=(",", ":")) + "\n")
    shutil.copytree(base_payload / "sources", payload / "sources", dirs_exist_ok=True)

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
