#!/usr/bin/env bash
# Optional local fixtures for the existing Wine patch and Windows application.
set -euo pipefail
cd "$(dirname "$0")/../.."
work=SpatialStudio/runtime-lab/build
src=environment-patches/$(python3 -c 'import json; print(json.load(open("versions/wine-patches.json"))["selectedPatches"][0])')
out="$work/wine-lab"
mkdir -p "$out"/{lib,desktop/bin,desktop/common,wine-package/payload}
cp "$src"/{apply.sh,verify.sh,patch.json} "$out/wine-package/"
cp "$src"/workspace/output/payload/{steps.py,runtime-files.json,launcher.py,wine-runtime.tar.zst} "$out/wine-package/payload/"
cp -a "$work/linux/usr/lib/python3.14" "$out/lib/"
cp -L "$work"/linux/usr/bin/{python3,zstd} "$out/desktop/bin/"
cp -L "$work"/linux/usr/lib/libpython3.14.so.1.0 "$out/desktop/common/"
python3 - "$out" <<'PY'
import json, sys
from pathlib import Path
app = json.loads(Path("AppCenterServer/apps/pvz-fusion/app.json").read_text())
args = app["display"][0]["attributes"]["launch"]["execOverride"]
Path(sys.argv[1], "desktop/game.args").write_text("\n".join(args)+"\n")
PY
cp -L "$work/base/usr/lib/liblz4.so.1" "$work/linux/usr/lib/libuuid.so.1" "$out/desktop/common/"
