#!/usr/bin/env bash
set -euo pipefail
solve="/work/$1"
shift
pacman --config "$solve/pacman.conf" --root "$solve" --dbpath "$solve/var/lib/pacman" \
    --noconfirm -Sup --needed --print-format '%n' "$@" > "$solve/solution.txt"
