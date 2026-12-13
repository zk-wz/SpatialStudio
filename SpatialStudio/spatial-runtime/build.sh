#!/usr/bin/env bash
set -eu
src="$(dirname "$0")/src"
zig cc -target aarch64-linux-musl -static -O2 -Wall -Wextra -Werror -fno-stack-protector -fno-builtin -Wl,-z,max-page-size=65536 -Wl,--image-base=0x4000000000 "$src"/{loader,dispatch}.c -o "$1"
