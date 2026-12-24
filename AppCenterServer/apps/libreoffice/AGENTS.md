# Shared LibreOffice package

All three entries share `libreoffice-fresh`. Pass the corresponding upstream arguments through `lowriter`, `localc` and `loimpress`. Use GTK3/Wayland. The wrapper runs the original `/usr/bin/libreoffice`, preserving oosplash initialization and upstream exit code handling. Never run `soffice.bin` directly to bypass `/proc` checks or replace the Glycin sandbox.

The source recipe replaces only the matching upstream oosplash procfs mount check. Keep all other launch behavior, the main program and resources from the official package. Check the actual filesystem type. Do not infer mount state from restricted nodes or fake permissions in SRT. See the [launcher patch](patches/README.md) for details and removal criteria.

See the [launch notes](launch.md) and [recipe](app.json) for entries and shared uninstall scope.
