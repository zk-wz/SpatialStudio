#!/usr/bin/bash
set -euo pipefail
[[ $# == 3 && "$1" == 261102-1 && "$2" == 261103 && "$3" == upgrade-exclusions ]]
exec /usr/bin/python -I "$(dirname "$0")/payload/protect.py" verify
