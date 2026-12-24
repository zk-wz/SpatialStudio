# QQ vendor binary packaging

The [recipe](app.json) and [version lock](versions/3.2.34-53644.json) pin Tencent's ARM64 payload and official runtime dependencies. Do not run Deb maintainer hooks or modify ELF files or user settings.

The shared Electron configuration selects only Wayland/ANGLE. It neither disables sandboxing nor ignores the GPU blocklist. Keeping binaries unchanged does not guarantee all security behavior. Report actual isolation failures and reconfirm new launch configurations.
