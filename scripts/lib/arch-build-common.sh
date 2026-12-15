#!/usr/bin/env bash
# Fixed ARM cross-build inputs; package transactions never provision this sysroot.
: "${REPO:?Set REPO before sourcing arch-build-common.sh}"
BUILD_ROOT="$REPO/upstream/build/arch"
SYSROOT="$REPO/tools/arch-arm-sysroot"
