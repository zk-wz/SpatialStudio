#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == "261215" && "$2" == "261222" && "$3" == "sudo-policy" ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/steps.py" verify "$1" "$2" "$3"
