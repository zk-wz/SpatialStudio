#!/usr/bin/env bash

SPATIAL_CONFIG_LIB_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
SPATIAL_CONFIG_READER="$SPATIAL_CONFIG_LIB_DIR/project_config.py"

project_config_get() {
    python3 "$SPATIAL_CONFIG_READER" get "$1"
}

project_config_path() {
    python3 "$SPATIAL_CONFIG_READER" path "$1"
}
