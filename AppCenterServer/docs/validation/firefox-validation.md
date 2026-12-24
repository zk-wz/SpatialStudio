# Firefox 当前供给与启动验证

[应用验证](README.md)

2026-10-14，客户端选择[1.0.29](../../apps/client-versions/1.0.29.json)使用Firefox157.0.1-2及firefox-wayland-unsandboxed-v3。软件实际版本为Mozilla157.0.1，-2为项目适配包修订；1.0.29属于SpatialStudio客户端，不能写为Firefox版本。当前应用审核保持unverified。

官方157.0.1源码的完整编译与打包通过，既有共享内存封印补丁在应用前后检查通过；固定157.0-1基包在Firefox程序目录之外与官方157.0.1-1包的成员、内容和链接完全一致。项目包签名通过，包内application.ini为Version=157.0.1，包SHA256为960211e2119679b9d3eb16d7321e55138073c24de104c642a451162b74c323ef。官方源码版本、补丁及构建工具hash由[版本锁](../../apps/firefox/versions/157.0.1-2.json)固定，不覆盖旧制品。Firefox专属五项内部沙箱关闭配置沿用用户已接受范围；Android边界、共享内存封印和接收检查保持。

固定本地来源firefox-157001-20261013-r1包含372包、16完整合集及18下载入口；签名目录、合集hash/成员/gzip CRC和统一DB检查通过，总计9667368947字节，目录SHA256为f0659fe29aa7da9413f6eb5fe27a37156dc56d9ec05e8741b76ed8f7f0abf020。目录和HTTPS文件服务最终均就绪，旧固定路由保留。客户端softwareVersions映射供展示上游软件版本，安装与升级继续校验精确packageVersion。

服务器141项检查通过，Debug客户端1.0.29构建和客户端检查通过；APK内部注册表绑定Firefox157.0.1-2并展示157.0.1。设备同签名覆盖安装成功，应用中心正常签名升级事务Completed、error=null，实际application.ini为Version=157.0.1且pacman记录157.0.1-2；已安装与目录条目均返回softwareVersion=157.0.1。正常应用中心入口启动后，实际Surface可见百度HTTPS页面且点击正常，测试窗口正常关闭；未卸载或清除浏览资料。新版媒体实播、详情头显目视和管理员完整审核未验，旧157.0-2的H.264软解证据不能代替新版实播。无Android Release验证。

