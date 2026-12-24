# Tabby launch and user defaults

Preserve the official ARM64 program, JavaScript and native modules. Use the same Wayland/ANGLE arguments in the desktop entry, command entry and APK registry. Retain the upstream desktop entry's `no-sandbox`. Never change SSH authentication, host key checks or credential protection. See the [recipe](app.json) and [adaptation notes](patches/README.md) for flags and pinned inputs.

The user accepted disabling hardware serial ports by default. The package `PostTransaction` hook runs as the regular user and appends `serial` once to `pluginBlacklist` in the existing `config.yaml`. Preserve other settings and blacklist entries. Installs and upgrades must not override a later decision to re-enable serial ports. Do not patch the main program or scanning dependencies or fake device enumeration or syscall results. Fix shared runtime defects in the shared layer.
