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
        # git apply is atomic without --reject. Propagate its status even
        # when the caller runs the series in a shell conditional.
        git -C "$target" apply "$patch" || return 1
        return 0
    fi
    if patch -p1 -d "$target" --dry-run -R -f -s --no-backup-if-mismatch -r /dev/null \
            < "$patch" >/dev/null 2>&1; then
        return 0
    fi
    patch -p1 -d "$target" --dry-run -f -s --no-backup-if-mismatch -r /dev/null < "$patch" || return 1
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
        # An independent patch can be inserted before an already applied
        # suffix. Overlapping patches in that suffix only reverse as a group.
        if ((applied > 0 && applied + 1 < ${#sorted[@]})) &&
            python3 "$series_check" "$target" "${sorted[@]:applied}"; then
            return 0
        fi
        apply_patch_once "$target" "$patch" || return 1
        ((applied += 1))
    done
}
