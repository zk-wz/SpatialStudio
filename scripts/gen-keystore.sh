#!/usr/bin/env bash
# Generates the release signing keystore and keystore.properties idempotently.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

keystore_dir="$REPO_ROOT/SpatialStudio/keystore"
keystore_file="$keystore_dir/spatialdesktop.jks"
props_file="$keystore_dir/keystore.properties"

if [[ -f "$keystore_file" && -f "$props_file" ]]; then
    log "keystore already exists: $keystore_file"
    exit 0
fi

mkdir -p "$keystore_dir"
rm -f -- "$keystore_file" "$props_file"
umask 077

if [[ -n "${SD_JAVA_HOME:-}" ]]; then
    keytool_bin="$SD_JAVA_HOME/bin/keytool"
elif [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/keytool" ]]; then
    keytool_bin="$JAVA_HOME/bin/keytool"
else
    require_command keytool
    keytool_bin="$(command -v keytool)"
fi
[[ -x "$keytool_bin" ]] || die "keytool is not executable: $keytool_bin"

key_alias="spatialdesktop"
password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n' | cut -c1-24)"

"$keytool_bin" -genkeypair -v \
    -keystore "$keystore_file" \
    -alias "$key_alias" \
    -keyalg RSA -keysize 2048 \
    -validity 10000 \
    -storepass "$password" \
    -keypass "$password" \
    -dname "CN=SpatialDesktop Dev, OU=Dev, O=SpatialDesktop, L=Local, ST=Local, C=CN"

printf '%s\n' \
    'storeFile=keystore/spatialdesktop.jks' \
    "storePassword=$password" \
    "keyAlias=$key_alias" \
    "keyPassword=$password" > "$props_file"

log "keystore generated: $keystore_file"
log "properties written: $props_file"
