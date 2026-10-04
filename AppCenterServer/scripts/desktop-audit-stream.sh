#!/usr/bin/env bash
# Only called in the project-local Arch build domain by desktop_policy.py.
set -euo pipefail
exec /usr/bin/zstd -dc -- "/work/$1"
