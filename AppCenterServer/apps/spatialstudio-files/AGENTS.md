# Built-in file manager

The file manager is an APK Host app. Client modules `file-manager` and `spatial-window-host` own the shared components. Declare identity and the `host-files` backend in `builtinApps`. Do not generate a download, pacman package or fake `Exec`.

The client supplies a real Host launch bridge for Linux folder associations. Open file contents with the user's standard default apps. Exclude Thunar from preinstallation but retain optional downloads and existing user installations.
