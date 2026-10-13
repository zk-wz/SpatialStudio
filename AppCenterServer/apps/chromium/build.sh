#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
if [[ "${2:-}" == "--import-runtime" ]]; then
  [[ $# == 3 ]]
  import_script="$(python3 - "$app_dir" "$1" <<'PYIMPORT'
import sys
from pathlib import Path
app = Path(sys.argv[1])
sys.path.insert(0, str(app.parent / "tools"))
from recipes import recipe, inside
_, _, lock = recipe("chromium", sys.argv[2])
print(inside(lock["build"].get("importScript", "import-runtime.py"), app))
PYIMPORT
)"
  exec python3 "$import_script" "$1" --archive "$3"
fi
exec python3 "$app_dir/../tools/build_app.py" chromium "$@"
