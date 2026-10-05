#!/usr/bin/env bash
set -euo pipefail
repo="/work/$1"
keydir="/work/$2"
fingerprint="$3"
shift 3
project_packages=(spatialdesktop-app-entries "$@")
export GNUPGHOME="$keydir"
trap 'gpgconf --homedir "$keydir" --kill gpg-agent || true' EXIT
# --include-sigs 把原 ARM 包的分离签名嵌入数据库，数据库独立由项目签名。
for package in "$repo"/*.pkg.tar.xz; do
    owner=upstream
    name="$(bsdtar -xOf "$package" .PKGINFO | sed -n 's/^pkgname = //p')"
    for expected in "${project_packages[@]}"; do
        [[ "$name" != "$expected" ]] || owner=project
    done
    if [[ "$owner" == project ]]; then
        gpg --homedir "$keydir" --batch --verify "$package.sig" "$package"
    else
        gpg --homedir /etc/pacman.d/gnupg --batch --verify "$package.sig" "$package"
    fi
done
repo-add --include-sigs --sign --key "$fingerprint" "$repo/spatial.db.tar.gz" "$repo"/*.pkg.tar.xz
