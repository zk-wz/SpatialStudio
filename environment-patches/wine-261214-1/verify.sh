#!/usr/bin/bash
set -euo pipefail
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$@"
