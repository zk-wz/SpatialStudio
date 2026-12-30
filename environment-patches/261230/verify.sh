#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == "261222" && "$2" == "261230" && "$3" == "gpu-mesa" ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$1" "$2" "$3"
