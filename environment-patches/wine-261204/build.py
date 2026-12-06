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
BASE = HERE.parent / "wine-261202-2" / "workspace"


def main():
    meta = json.loads((HERE / "patch.json").read_text())
    workspace = HERE / "workspace"
    runtime = workspace / "runtime"
    payload = workspace / "output" / "payload"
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
    icd_entry = next(entry for entry in files if entry["path"] == "gpu/turnip.json")
    icd_entry["size"] = icd.stat().st_size
    icd_entry["sha256"] = hashlib.sha256(icd.read_bytes()).hexdigest()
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
