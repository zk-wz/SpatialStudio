#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == "261112-3" && "$2" == "261202" && "$3" == "wine-runtime" ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$1" "$2" "$3"
