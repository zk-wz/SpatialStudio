#!/bin/bash
# Package post-transaction action; never run an application or parse desktop Exec.
set -euo pipefail
desktop=${2:-}
[[ ${1:-} == --user || ${1:-} == --install ]]
[[ $desktop =~ ^[a-zA-Z0-9._-]+\.desktop$ && $desktop != *..* ]]

if [[ $1 == --install ]]; then
    IFS=: read -r user _ uid gid _ home _ < <(/usr/bin/getent passwd spatialdesktop)
    [[ $user == spatialdesktop && $uid == 1000 && $home == /home/spatialdesktop && -d $home ]]
    exec /usr/bin/timeout 30 /usr/bin/runuser -u "$user" -- /usr/bin/env -i HOME="$home" USER="$user" LOGNAME="$user" PATH=/usr/local/bin:/usr/bin:/bin XDG_SESSION_TYPE=wayland /bin/bash "$0" --user "$desktop"
fi

# Explicit XDG defaults must be distinguished from xdg-mime's implicit fallback.
config_home=${XDG_CONFIG_HOME:-$HOME/.config}
data_home=${XDG_DATA_HOME:-$HOME/.local/share}
IFS=: read -ra config_dirs <<< "${XDG_CONFIG_DIRS:-/etc/xdg}"
IFS=: read -ra data_dirs <<< "${XDG_DATA_DIRS:-/usr/local/share:/usr/share}"
current_desktops=${XDG_CURRENT_DESKTOP:-}
IFS=: read -ra desktops <<< "${current_desktops,,}"
mime_files=()
for directory in "$config_home" "${config_dirs[@]}" "$data_home/applications" "${data_dirs[@]/%//applications}"; do
    [[ $directory == /* ]] || continue
    for current in "${desktops[@]}"; do
        [[ -z $current || $current == *[/..]* ]] && continue
        mime_files+=("$directory/$current-mimeapps.list")
    done
    mime_files+=("$directory/mimeapps.list")
done

desktop_file() {
    local id=$1 directory file
    [[ $id =~ ^[a-zA-Z0-9._-]+\.desktop$ && $id != *..* ]] || return 1
    for directory in "$data_home" "${data_dirs[@]}"; do
        file="$directory/applications/$id"
        if [[ -f $file ]]; then
            printf '%s\n' "$file"
            return 0
        fi
    done
    return 1
}

entry_value() {
    LC_ALL=C awk -v wanted="$2" '
        { sub(/\r$/, "") }
        /^\[/ { active = ($0 == "[Desktop Entry]"); next }
        active && index($0, wanted "=") == 1 { print substr($0, length(wanted) + 2); exit }
    ' "$1"
}

supports() {
    local file=$1 mime=$2 try_exec
    [[ $(entry_value "$file" Type) == Application && $(entry_value "$file" Hidden) != true && -n $(entry_value "$file" Exec) ]] || return 1
    try_exec=$(entry_value "$file" TryExec)
    if [[ -n $try_exec ]]; then command -v -- "$try_exec" >/dev/null || return 1; fi
    [[ ";$(entry_value "$file" MimeType);" == *";$mime;"* ]]
}

valid_default() {
    # Added Associations may make a user-created desktop valid without MimeType.
    local file=$1 try_exec
    [[ $(entry_value "$file" Type) == Application && $(entry_value "$file" Hidden) != true && -n $(entry_value "$file" Exec) ]] || return 1
    try_exec=$(entry_value "$file" TryExec)
    if [[ -n $try_exec ]]; then command -v -- "$try_exec" >/dev/null || return 1; fi
}

explicit_default() {
    local mime=$1 file values id candidate
    for file in "${mime_files[@]}"; do
        [[ -f $file ]] || continue
        values=$(LC_ALL=C awk -v wanted="$mime" '
            { sub(/\r$/, "") }
            /^\[/ { active = ($0 == "[Default Applications]"); next }
            active && index($0, wanted "=") == 1 { print substr($0, length(wanted) + 2); exit }
        ' "$file")
        IFS=';' read -ra ids <<< "$values"
        for id in "${ids[@]}"; do
            candidate=$(desktop_file "$id") || continue
            if valid_default "$candidate"; then return 0; fi
        done
    done
    return 1
}

candidate=$(desktop_file "$desktop")
[[ ";$(entry_value "$candidate" Categories);" == *';WebBrowser;'* ]]
supports "$candidate" x-scheme-handler/http
supports "$candidate" x-scheme-handler/https
missing=()
for mime in x-scheme-handler/http x-scheme-handler/https text/html; do
    if ! explicit_default "$mime"; then missing+=("$mime"); fi
done
if (( ${#missing[@]} == 0 )); then
    printf 'browser-defaults: preserved\n'
elif (( ${#missing[@]} == 3 )); then
    /usr/bin/xdg-settings set default-web-browser "$desktop"
    printf 'browser-defaults: initialized\n'
else
    for mime in "${missing[@]}"; do /usr/bin/xdg-mime default "$desktop" "$mime"; done
    printf 'browser-defaults: completed missing associations\n'
fi
