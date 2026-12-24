# GIMP image loading

Keep the upstream GIMP binary. Use the shared Glycin AndroidIsolated backend for PNG/SVG and retain upstream loader protection for other formats. The client only prepares Wayland and D-Bus sessions. Never replace bubblewrap or discard namespace or seccomp arguments. The shared backend owns isolation and receive checks. The shared protocol and presentation layers own window parenting. No GIMP name checks.

See the [recipe](app.json) and [launch notes](launch.md) for entries and distribution.

Configure initial size and dialogs in `guestSetup.gimp` in `app.json`. RootfsManager sets 1720x976 in the system `sessionrc` when it matches the upstream default layout. The personal `sessionrc` records user sizes and takes precedence.

If system `gimprc` omits `dock-window-hint`, RootfsManager writes the recipe's `keep-above` so GIMP declares a parent before showing dialogs. Explicit system and personal settings take priority. The shared window protocol manages actual parent-child relationships.
