# Idempotent patch apply for git worktrees and tarball trees.
# Safe to source from host scripts and from the Arch Mesa build container.

apply_patch_once() {
    local target="$1"
    local patch="$2"
    if [[ ! -d "$target" ]]; then
        echo "FATAL: patch target missing: $target" >&2
        return 1
    fi
    if [[ ! -f "$patch" ]]; then
        echo "FATAL: patch missing: $patch" >&2
        return 1
    fi
    if [[ -e "$target/.git" ]]; then
        if git -C "$target" apply --check --reverse "$patch" >/dev/null 2>&1; then
            return 0
        fi
        git -C "$target" apply --check "$patch"
        git -C "$target" apply "$patch"
        return 0
    fi
    if patch -p1 -d "$target" --dry-run -R -f -s --no-backup-if-mismatch -r /dev/null \
            < "$patch" >/dev/null 2>&1; then
        return 0
    fi
    patch -p1 -d "$target" --dry-run -f -s --no-backup-if-mismatch -r /dev/null < "$patch"
    patch -p1 -d "$target" -f -s --no-backup-if-mismatch -r /dev/null < "$patch"
}

apply_patches_dir() {
    local target="$1"
    local dir="$2"
    local patch
    local patches=()
    local sorted=()
    if [[ ! -d "$dir" ]]; then
        echo "FATAL: patch dir missing: $dir" >&2
        return 1
    fi
    for patch in "$dir"/*.patch; do
        [[ -f "$patch" ]] || continue
        patches+=("$patch")
    done
    if (( ${#patches[@]} == 0 )); then
        echo "FATAL: no .patch files in $dir" >&2
        return 1
    fi
    mapfile -t sorted < <(printf '%s\n' "${patches[@]}" | LC_ALL=C sort)
    # Earlier patches may overlap. Find the already-applied prefix in reverse
    # on private copies, then apply only the remaining patches in order.
    local series_check="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/check-patch-series.py"
    local applied
    for ((applied = ${#sorted[@]}; applied > 0; applied--)); do
        if python3 "$series_check" "$target" "${sorted[@]:0:applied}"; then
            break
        fi
    done
    for patch in "${sorted[@]:applied}"; do
        apply_patch_once "$target" "$patch"
    done
}
