# QQ 厂商二进制封装

[配方](app.json)及[版本锁](versions/3.2.34-53644.json)固定腾讯ARM64 payload与官方运行依赖；不执行Deb维护钩子、不修改ELF或用户配置。

共享Electron配置仅选择Wayland/ANGLE，不关闭沙箱、不忽略GPU黑名单。保留二进制不等于保留全部安全行为；实际隔离失败须报告，新启动配置需重新确认。
