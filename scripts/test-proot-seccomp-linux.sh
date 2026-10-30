#!/usr/bin/env bash
# Exercise the patched tracer against real kernel SIGSYS delivery, without GUI.
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$SCRIPT_LIB_DIR/bootstrap-linux-common.sh"
require_command gcc
require_command make
suite_selection=all
if (( $# )); then
    [[ $# == 2 && "$1" == --suite ]] || die "usage: $0 [--suite signal|namespace|netlink|memfd|statx|dirfd|lifecycle|host|policy|outer-policy]"
    suite_selection="$2"
    case "$suite_selection" in signal|namespace|netlink|memfd|statx|dirfd|lifecycle|host|policy|outer-policy) ;; *) die "unknown suite: $suite_selection" ;; esac
fi

case_dir="$REPO_ROOT/tmp/proot-seccomp-test"
[[ ! -e "$case_dir" ]] || die "test directory already exists: tmp/proot-seccomp-test"
mkdir -p "$case_dir/source"
trap 'rm -rf -- "$case_dir"' EXIT
ulimit -c 0
git -C "$REPO_ROOT/upstream/proot" archive HEAD | tar -x -C "$case_dir/source"
apply_patches_dir "$case_dir/source" "$REPO_ROOT/upstream/patches/proot"
apply_patches_dir "$case_dir/source" "$REPO_ROOT/upstream/patches/proot"
talloc_include="$REPO_ROOT/upstream/talloc-2.4.3"
talloc_lib="$TOOLS_DIR/host-proot/usr/lib/spatialdesktop"
talloc_link='-l:libtalloc.so.2'
[[ -f "$talloc_lib/libtalloc.so.2" ]] || die "host PRoot talloc runtime missing; run the host bootstrap first"
make -C "$case_dir/source/src" -j"$(nproc)" CC=gcc LD=gcc GIT=true "CPPFLAGS=-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE -DSYS_SECCOMP=SYS_SECCOMP -I. -I$case_dir/source/src -I$talloc_include" CFLAGS='-O2 -DNDEBUG -Wall -Wextra' "LDFLAGS=-L$talloc_lib -Wl,-rpath,$talloc_lib -Wl,--no-as-needed $talloc_link" "LOADER_LDFLAGS=$HOST_PROOT_LOADER_LDFLAGS" proot > "$case_dir/build.log" 2>&1 || { cat "$case_dir/build.log"; exit 1; }
gcc -O2 -Wall -Wextra -pthread "$REPO_ROOT/scripts/tests/proot-seccomp-signal.c" -o "$case_dir/signal-test"
gcc -O2 -Wall -Wextra "$REPO_ROOT/scripts/tests/proot-namespace-results.c" -o "$case_dir/namespace-test"
gcc -O2 -Wall -Wextra "$REPO_ROOT/scripts/tests/proot-memfd-results.c" -o "$case_dir/memfd-test"
gcc -O2 -Wall -Wextra -pthread "$REPO_ROOT/scripts/tests/proot-seccomp-policy.c" -o "$case_dir/policy-test"
gcc -O2 -Wall -Wextra "$REPO_ROOT/scripts/tests/proot-statx-results.c" -o "$case_dir/statx-test"
gcc -O2 -Wall -Wextra "$REPO_ROOT/scripts/tests/proot-dirfd-leaf.c" -o "$case_dir/dirfd-test"
gcc -O2 -Wall -Wextra "$REPO_ROOT/scripts/tests/proot-netlink-results.c" -o "$case_dir/netlink-test"
if [[ "$suite_selection" == all || "$suite_selection" == netlink ]]; then
    for mode in native accelerated ptrace; do
        for denial in socket send; do
            command=("$case_dir/netlink-test" "$denial")
            [[ "$mode" == native ]] || command=("$case_dir/source/src/proot" -0 -r / -w "$REPO_ROOT" "${command[@]}")
            output="$case_dir/$mode-netlink-$denial.log"
            if [[ "$mode" == ptrace ]]; then
                PROOT_NO_SECCOMP=1 timeout 20 "$case_dir/netlink-test" --install "$denial" "${command[@]}" > "$output" 2>&1
            else
                timeout 20 "$case_dir/netlink-test" --install "$denial" "${command[@]}" > "$output" 2>&1
            fi
            cat "$output"
            grep -E '^PROOT_NETLINK_RESULTS_COMPLETE checks=[0-9]+ failed=0$' "$output" > /dev/null
            log "PRoot regression OK: $mode/netlink-$denial"
        done
    done
fi
if [[ "$suite_selection" == all || "$suite_selection" == lifecycle ]]; then
    gcc -O2 -Wall -Wextra -pthread "$REPO_ROOT/scripts/tests/proot-tracee-lifecycle.c" -o "$case_dir/lifecycle-test"
    for mode in native accelerated ptrace; do
        command=("$case_dir/lifecycle-test")
        [[ "$mode" == native ]] || command=("$case_dir/source/src/proot" -0 -r / -w "$REPO_ROOT" "${command[@]}")
        output="$case_dir/$mode-lifecycle.log"
        command_status=0
        if [[ "$mode" == ptrace ]]; then
            PROOT_NO_SECCOMP=1 timeout 30 "${command[@]}" > "$output" 2>&1 || command_status=$?
        else
            timeout 30 "${command[@]}" > "$output" 2>&1 || command_status=$?
        fi
        cat "$output"
        (( command_status == 0 )) || die "PRoot lifecycle regression failed: $mode ($command_status)"
        grep -E '^PROOT_TRACEE_LIFECYCLE_COMPLETE checks=[0-9]+ failed=0$' "$output" > /dev/null
        log "PRoot regression OK: $mode/lifecycle"
    done
fi

for mode in native accelerated ptrace; do
    for suite in signal namespace memfd statx; do
        [[ "$suite_selection" == all || "$suite_selection" == "$suite" ]] || continue
        command=("$case_dir/$suite-test")
        if [[ "$mode" != native ]]; then
            if [[ "$suite" == signal ]]; then
                if [[ "$mode" == ptrace ]]; then
                    command+=(--expect-filter-refusal)
                else
                    command+=(--root-avoider)
                fi
            elif [[ "$suite" == namespace ]]; then
                if [[ "$mode" == ptrace ]]; then
                    command+=(--without-filters)
                else
                    command+=(--zero-data-guest)
                fi
            fi
            if [[ "$suite" == statx ]]; then
                [[ "$mode" != ptrace ]] || command+=(--without-filters)
                command=("$case_dir/source/src/proot" --link2symlink -0 -r / -w "$REPO_ROOT" "${command[@]}")
            else
                command=("$case_dir/source/src/proot" -0 -r / -w "$REPO_ROOT" "${command[@]}")
            fi
        fi
        output="$case_dir/$mode-$suite.log"
        command_status=0
        if [[ "$mode" == ptrace ]]; then
            PROOT_NO_SECCOMP=1 timeout 20 "${command[@]}" > "$output" 2>&1 || command_status=$?
        else
            timeout 20 "${command[@]}" > "$output" 2>&1 || command_status=$?
        fi
        cat "$output"
        (( command_status == 0 )) || die "PRoot regression failed: $mode/$suite ($command_status)"
        # PRoot's exit status may come from a forked child; require the parent marker.
        marker=PROOT_SECCOMP_SIGNAL_COMPLETE
        [[ "$suite" != namespace ]] || marker=PROOT_NAMESPACE_RESULTS_COMPLETE
        [[ "$suite" != memfd ]] || marker=PROOT_MEMFD_RESULTS_COMPLETE
        if [[ "$suite" == statx ]]; then
            grep -E '^PROOT_STATX_RESULTS_COMPLETE checks=[0-9]+ failed=0$' "$output" > /dev/null
        else
            grep -Fx "$marker failed=0" "$output" > /dev/null
        fi
        log "PRoot regression OK: $mode/$suite"
    done
done

if [[ "$suite_selection" == all || "$suite_selection" == dirfd ]]; then
    for mode in native accelerated root ptrace; do
        command=("$case_dir/dirfd-test")
        if [[ "$mode" != native ]]; then
            [[ "$mode" != ptrace ]] || command+=(--without-filters)
            identity=(1000:1000)
            [[ "$mode" != root ]] || identity=(0:0)
            [[ "$mode" != root ]] || command+=(--root-path)
            command=("$case_dir/source/src/proot" --link2symlink -i "${identity[@]}" -r / -w "$REPO_ROOT" "${command[@]}")
        fi
        output="$case_dir/$mode-dirfd.log"
        command_status=0
        if [[ "$mode" == ptrace ]]; then
            PROOT_NO_SECCOMP=1 timeout 20 "${command[@]}" > "$output" 2>&1 || command_status=$?
        else
            timeout 20 "${command[@]}" > "$output" 2>&1 || command_status=$?
        fi
        cat "$output"
        (( command_status == 0 )) || die "PRoot dirfd regression failed: $mode ($command_status)"
        grep -E '^PROOT_DIRFD_LEAF_COMPLETE checks=[0-9]+ failed=0$' "$output" > /dev/null
        log "PRoot regression OK: $mode/dirfd"
    done
    mkdir -p "$case_dir/binding/base" "$case_dir/binding/replacement"
    printf 'a' > "$case_dir/binding/base/leaf"
    printf 'replacement-data' > "$case_dir/binding/replacement/leaf"
    for bound in file directory; do
        source="$case_dir/binding/replacement/leaf"
        target="$case_dir/binding/base/leaf"
        if [[ "$bound" == directory ]]; then
            source="$case_dir/binding/replacement"
            target="$case_dir/binding/base"
        fi
        output="$case_dir/binding-$bound.log"
        command_status=0
        timeout 20 "$case_dir/source/src/proot" --link2symlink -i 1000:1000 -r / -b "$source:$target" -w "$REPO_ROOT" "$case_dir/dirfd-test" --bound-leaf "$case_dir/binding/base" 16 > "$output" 2>&1 || command_status=$?
        cat "$output"
        (( command_status == 0 )) || die "PRoot dirfd binding failed: $bound ($command_status)"
        grep -Fx 'PROOT_DIRFD_LEAF_COMPLETE checks=1 failed=0' "$output" > /dev/null
    done
fi

if [[ "$suite_selection" == all || "$suite_selection" == host ]]; then
output="$case_dir/inherited-host-policy.log"
timeout 20 "$case_dir/signal-test" --install-host-policy "$case_dir/source/src/proot" -0 -r / -w "$REPO_ROOT" "$case_dir/signal-test" --inherited-host-policy > "$output" 2>&1
cat "$output"
grep -Fx 'PROOT_SECCOMP_SIGNAL_COMPLETE failed=0' "$output" > /dev/null
log "PRoot regression OK: inherited host policy"
fi

if [[ "$suite_selection" == all || "$suite_selection" == policy || "$suite_selection" == outer-policy ]]; then
for mode in native accelerated; do
    [[ "$suite_selection" != outer-policy ]] || continue
    command=("$case_dir/policy-test")
    if [[ "$mode" == accelerated ]]; then
        command=("$case_dir/source/src/proot" --sysvipc -0 -r / -w "$REPO_ROOT" "${command[@]}")
    fi
    output="$case_dir/$mode-policy.log"
    timeout 30 "${command[@]}" > "$output" 2>&1
    cat "$output"
    grep -Fx 'PROOT_SECCOMP_POLICY_COMPLETE failed=0' "$output" > /dev/null
    log "PRoot regression OK: $mode/policy"
done
output="$case_dir/outer-trap-policy.log"
timeout 30 "$case_dir/policy-test" --install-outer-trap "$case_dir/source/src/proot" --sysvipc -0 -r / -w "$REPO_ROOT" "$case_dir/policy-test" --expect-outer-trap > "$output" 2>&1
cat "$output"
grep -Fx 'PROOT_SECCOMP_OUTER_TRAP_COMPLETE failed=0' "$output" > /dev/null
log "PRoot regression OK: inherited TRAP precedes guest ERRNO"
fi

if [[ "$suite_selection" == all || "$suite_selection" == statx ]]; then
    output="$case_dir/outer-trap-statx.log"
    command_status=0
    timeout 30 "$case_dir/statx-test" --outer-statx-trap "$case_dir/source/src/proot" --link2symlink -0 -r / -w "$REPO_ROOT" "$case_dir/statx-test" --compatibility > "$output" 2>&1 || command_status=$?
    cat "$output"
    (( command_status == 0 )) || die "PRoot regression failed: outer-trap/statx ($command_status)"
    grep -E '^PROOT_STATX_RESULTS_COMPLETE checks=[0-9]+ failed=0$' "$output" > /dev/null
    log "PRoot regression OK: outer-trap/statx"
fi
