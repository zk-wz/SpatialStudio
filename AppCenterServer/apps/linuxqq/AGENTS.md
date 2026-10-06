# QQ 厂商二进制封装

- [应用配方](app.json)保留厂商ARM64程序，启动由既有ChromiumLaunch按Electron标记适配。
- [版本锁](versions/3.2.34-53644.json)固定腾讯Deb与Arch运行依赖；只封装payload，不执行Deb维护钩子，不删除厂商内置库或用户配置。
- 标准包由binary模式生成并签名，QQ源程序不编译、不修改；Electron沙箱限制按当前启动配置记录。
