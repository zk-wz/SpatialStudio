#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == "261230" && "$2" == "270101" && "$3" == "desktop-fonts" ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$1" "$2" "$3"
