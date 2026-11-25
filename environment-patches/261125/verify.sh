#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 ]]
exec /usr/bin/python -I "$(dirname "$0")/protect.py" verify "$1" "$2" "$3"
