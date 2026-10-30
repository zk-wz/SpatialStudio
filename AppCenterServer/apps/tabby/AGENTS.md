# Tabby 启动与用户默认配置

保留官方ARM64程序、JavaScript及原生模块；desktop、命令入口与APK注册表使用同一Wayland/ANGLE参数，沿用上游desktop的no-sandbox。不得修改SSH认证、主机密钥校验或凭据保护，参数和锁定输入见[配方](app.json)与[适配说明](patches/README.md)。

用户已接受默认关闭硬件串口功能：安装包的PostTransaction钩子以普通用户身份，将serial追加到现有config.yaml的pluginBlacklist一次，保留其它配置与黑名单项；安装或升级不得反复覆盖用户之后重新启用的选择。主程序和扫描依赖不打补丁，不伪造设备枚举或系统调用结果；公共运行时故障仍在共享层修复。
