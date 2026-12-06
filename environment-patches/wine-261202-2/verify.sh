#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == "261202-1" && "$2" == "261202-2" && "$3" == "wine-runtime" ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$1" "$2" "$3"
