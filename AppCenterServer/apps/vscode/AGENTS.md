# VS Code 厂商包封装

- [配方](app.json)保留微软官方 ARM64 Deb payload，转换为签名 pacman 包；不运行 Deb 维护脚本。
- GUI 直接启动 `/usr/share/code/code`，沿用 ChromiumLaunch 的 Wayland/ANGLE 与 no-sandbox 参数；PRoot 下 Electron 沙箱隔离降低。
- [版本锁](versions/1.140.0-2.json)固定官方 URL、SHA-256、Deb 身份、主 ELF 和 Arch 运行依赖；保留上游许可证及用户配置。
