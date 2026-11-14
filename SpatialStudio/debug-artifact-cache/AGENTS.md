# 调试成品共享缓存

制品策略：应用制作、上传、下载、缓存、解包和安装不签名、不验签、不比较文件哈希；旧应用包与签名文件兼容读取但不验证，不重传既有GitCode应用。只有通用/Wine补丁下载完成后与APK固定摘要比较；其余资源不设摘要门槛。Android APK签名保持，格式、路径、大小、依赖和版本检查保持。

独立Debug资源包，固定包名com.zkwz.spatialstudio.debugcache；base不含可执行代码、Activity、Service或Provider，公开rootfs、环境补丁及空间场景各占一个无压缩asset split，单个APK保持ZIP32范围。它不运行进程、申请存储授权、联网或操作Guest，不管理用户文件和rootfs安装。

主APK构建只生成小型base；部署入口读取固定成品清单，以全局Android build-tools封装并使用同一标准Debug证书签名splits，检查归档大小/SHA-256、APK签名及完整摘要后统一安装。不下载材料、不使用Release密钥；本机封装缓存位于downloads/debug-artifact-splits。

客户端显式查询固定包名，以PackageManager.getResourcesForApplication取得AssetManager，在调用者自身进程中读取archives/<SHA-256>.artifact，完整校验后导入自身私有缓存；禁止通过组件启动、系统开关、ADB补授权或私有文件跨UID访问实现读取。验证应用清数据或卸载不删除独立安装的资源包；Release不消费此调试资源。
