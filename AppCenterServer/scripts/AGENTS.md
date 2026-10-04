# 直链分发工具

- build-mousepad.py在独立Arch构建域从固定基线重新求完整升级并验证上游包；显式 --with-chromium 加入浏览器，--with-note-apps 读取 APK candidate-apps.json 的九入口及固定版本，任一漂移停止；publish-links.py离线生成完整依赖ZIP和schema v2签名直链目录。
- 原始快照在downloads/appcenter/snapshots；本地ZIP在独立packages目录；服务data_dir只含元数据。
- init-local-files.py生成本地测试TLS证书；service.py分别管理catalog/files/all进程，生产仅启动catalog。
- device.py仅通过统一ADB配置建立真机两个reverse端口，拒绝模拟器。
- generate-debug-assets.py只生成公开信任/配置和Debug回环域CA，不把私钥或开发者凭据放入APK。
