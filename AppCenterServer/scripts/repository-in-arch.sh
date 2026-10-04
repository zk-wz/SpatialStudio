#!/usr/bin/env bash
set -euo pipefail
repo="/work/$1"
keydir="/work/$2"
fingerprint="$3"
export GNUPGHOME="$keydir"
trap 'gpgconf --homedir "$keydir" --kill gpg-agent || true' EXIT
# --include-sigs 把原 ARM 包的分离签名嵌入数据库，数据库独立由项目签名。
for package in "$repo"/*.pkg.tar.xz; do
    case "$(basename "$package")" in
        spatialdesktop-app-entries-*.pkg.tar.xz)
            gpg --homedir "$keydir" --batch --verify "$package.sig" "$package" ;;
        *) gpg --homedir /etc/pacman.d/gnupg --batch --verify "$package.sig" "$package" ;;
    esac
done
repo-add --include-sigs --sign --key "$fingerprint" "$repo/spatial.db.tar.gz" "$repo"/*.pkg.tar.xz
