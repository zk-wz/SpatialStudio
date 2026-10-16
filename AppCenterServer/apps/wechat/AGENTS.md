# 微信厂商二进制封装

[配方](app.json)与[版本锁](versions/4.1.13.26-2.json)使用官方ARM64 Deb；主程序内置Qt Wayland，启动固定为原生Wayland，不复制QQ的Electron参数或关闭保护选项。

Deb维护钩子创建的命令入口由共享封装工具按锁定主程序hash生成相对软链接；不执行维护钩子，不改厂商payload。内置浏览器为隐藏辅助入口，登录后音视频、GPU及隔离能力须分别核验。
