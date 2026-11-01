# Read committed build configuration without evaluating it as shell code.
build_input() {
    python3 - "$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)/versions/manifest.json" "$1" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as stream:
    value = json.load(stream)
for key in sys.argv[2].split("."):
    value = value[key]
if isinstance(value, list):
    for item in value:
        print(item)
elif isinstance(value, (str, int)):
    print(value)
else:
    raise ValueError("build input must be a scalar or list")
PY
}
