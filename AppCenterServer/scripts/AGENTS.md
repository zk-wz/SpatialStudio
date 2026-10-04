# 直链分发工具

- build-mousepad.py在独立Arch构建域从固定基线重新求完整升级并验证上游包；显式 --with-chromium 加入浏览器，--with-note-apps 读取 APK candidate-apps.json 的九入口及固定版本，任一漂移停止；publish-links.py离线生成完整依赖ZIP和schema v2签名直链目录。
- 原始快照在downloads/appcenter/snapshots；本地ZIP在独立packages目录；服务data_dir只含元数据。
- init-local-files.py生成本地测试TLS证书；service.py分别管理catalog/files/all进程，生产仅启动catalog。
- device.py仅通过统一ADB配置建立真机两个reverse端口，拒绝模拟器。
- generate-debug-assets.py只生成公开信任/配置和Debug回环域CA，不把私钥或开发者凭据放入APK。

- 构建器从 APK 注册表生成无脚本 spatialdesktop-app-entries 共享包并独立签名；仅用 NoDisplay 隐藏明确辅助入口，不修改上游包。--from-release 只复用签名/成员哈希/应用身份/当前 base-overlay 全部一致的完整快照。

- 发布前完整审查固定 rootfs/overlay 和所有依赖包 desktop，解析应用目录软链接；未知可见 ID 或主入口缺 APK 图标直接失败。审查清单写入签名共享入口包，不能把该清单用于过滤用户自行安装的未知应用。desktop-audit-stream.sh 仅在项目 Arch 域有界流式解压既有资产。
