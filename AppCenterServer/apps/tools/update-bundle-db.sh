#!/usr/bin/env bash
set -euo pipefail
repo="/work/$1"
keydir="/work/$2"
fingerprint="$3"
shift 3
packages=()
for name in "$@"; do packages+=("$repo/$name"); done
export GNUPGHOME="$keydir"
trap 'gpgconf --homedir "$keydir" --kill gpg-agent || true' EXIT
repo-add --include-sigs --sign --key "$fingerprint" "$repo/spatial.db.tar.gz" "${packages[@]}"
cp --remove-destination "$repo/spatial.db.tar.gz" "$repo/spatial.db"
cp --remove-destination "$repo/spatial.db.tar.gz.sig" "$repo/spatial.db.sig"
