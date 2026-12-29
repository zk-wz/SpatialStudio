#!/usr/bin/env bash
# Meson install already ran on the ARM64 runner. Package the two installed
# trees as-is, excluding the local source staging repository.
set -euo pipefail
cd "$(dirname "$0")"
python3 - "$1" <<'PY'
import json
import sys
from pathlib import Path
version = sys.argv[1]
lock = json.loads(Path('versions', version + '.json').read_text())
work = Path('workspace', version)
(work / 'toolchain.json').write_text(json.dumps(lock['build']['foundry']) + '\n')
PY
