# GIMP 图像加载与启动

配方使用 `/usr/local/bin/gimp --no-splash`。受控入口启动实际 `/usr/bin/gimp`，
共享GTK包装提供Wayland、D-Bus会话及兼容路径。

Glycin使用绝对路径调用 `/usr/bin/bwrap`，仅修改PATH不能解决PRoot的unshare限制。
客户端运行环境以受管shim处理该调用，shim只允许指定Glycin加载器执行，
不能扩展为任意进程的sandbox绕过入口；包升级后须恢复受管shim并复验图像加载。
GIMP安装包保持上游二进制与签名，适配位于本地运行环境。

启动身份、参数和包事务见 [app.json](app.json)。
