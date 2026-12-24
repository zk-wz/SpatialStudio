# WPS Office ARM64

The suite's bundled Qt supports only X11. Preserve the suite's main entry, vendor component commands and file associations in the [recipe](app.json). Manage XWayland as a separate Arch package dependency. On version changes, check vendor scripts, Qt ABI, input and popup ownership against the [launch contract](launch.md). Never apply the suite's loading environment to other programs.
