#!/usr/bin/env bash
set -euo pipefail
gpg --homedir /etc/pacman.d/gnupg --batch --verify "/work/$2" "/work/$1"
