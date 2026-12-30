#!/usr/bin/env bash
# Linux only. Never installs or activates the diagnostic outside the test process.
set -euo pipefail
cd "$(dirname "$0")/../../.."
source native/v4l2-codec/build-libraries.sh
out="$PWD/tmp/v4l2-host"
tests=native/v4l2-codec/tests
cc=(cc -O1 -UNDEBUG -Wall -Wextra -Werror)
build_libraries "$(rustc -vV | awk '/^host: / {print $2}')" "$out" "${cc[@]}"
"${cc[@]}" "$tests/contract_client.c" "$out/libspatial-v4l2.so.1" -Wl,-rpath,'$ORIGIN' -o "$out/contract-test"
"${cc[@]}" "$tests/posix_contract_client.c" -o "$out/posix-contract-test"
"${cc[@]}" "$tests/consumer_preflight.c" -o "$out/consumer-preflight"
python3 "$tests/test_h264_dimensions.py" "$out/libspatial-v4l2.so.1"
python3 "$tests/test_contract.py" "$out/contract-test"
python3 "$tests/test_contract.py" "$out/posix-contract-test" "$out/libspatial-v4l2-posix.so"
SPATIAL_V4L2_DIAGNOSTIC=1 SPATIAL_CODEC_SOCKET=preflight SPATIAL_CODEC_UID="$(id -u)" LD_PRELOAD="$out/libspatial-v4l2-posix.so" "$out/consumer-preflight" host
