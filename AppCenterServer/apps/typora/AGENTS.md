# Typora distribution

Preserve the official ARM64 Deb's program, resources, scripts, desktop entry and license in full. Do not alter trial, activation or licensing logic. See the [license review](../../docs/validation/typora-validation.md) for Linux repackaging exceptions and trial limits.

Reuse shared Wayland/ANGLE launch settings. Under existing user authorization, disable only the internal sandbox unavailable on this host. Keep the flag in [this app's recipe](app.json), never shared defaults.
