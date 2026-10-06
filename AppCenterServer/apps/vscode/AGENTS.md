# VS Code 厂商包封装

- [配方](app.json)保留微软官方 ARM64 Deb payload，转换为签名 pacman 包；不运行 Deb 维护脚本。
- GUI 直接启动 `/usr/share/code/code`，沿用 ChromiumLaunch 的 Wayland/ANGLE 与 no-sandbox 参数；PRoot 下 Electron 沙箱隔离降低。
- [版本锁](versions/1.140.0-4.json)固定官方 URL、SHA-256、Deb 身份、主 ELF 和 Arch 运行依赖；保留上游许可证及用户配置。
- Deb的postinst创建命令入口，但不适用于Arch。构建时按commandEntries校验原厂CLI脚本并补入`/usr/bin/code`，由pacman管理安装、升级和卸载，不运行Deb维护脚本。
- CLI包装转发原始argv，仅在用户未指定同名选项时补入与ChromiumLaunch一致的Wayland/ANGLE及沙箱参数；终端中的`code .`也需要此适配。保留原厂脚本及Electron文件，维护参数时核对共同启动契约。
