# 调试成品共享缓存

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

独立Debug资源包，固定包名com.zkwz.spatialstudio.debugcache；base不含可执行代码、Activity、Service或Provider，公开rootfs、环境补丁及空间场景各占一个无压缩asset split，单个APK保持ZIP32范围。它不运行进程、申请存储授权、联网或操作Guest，不管理用户文件和rootfs安装。

主APK构建只生成小型base；部署入口读取固定成品清单，以全局Android build-tools封装并使用同一标准Debug证书签名splits，检查归档大小/SHA-256、APK签名及完整摘要后统一安装。不下载材料、不使用Release密钥；本机封装缓存位于downloads/debug-artifact-splits。

客户端显式查询固定包名，以PackageManager.getResourcesForApplication取得AssetManager，在调用者自身进程中读取archives/<SHA-256>.artifact，完整校验后导入自身私有缓存；禁止通过组件启动、系统开关、ADB补授权或私有文件跨UID访问实现读取。验证应用清数据或卸载不删除独立安装的资源包；Release不消费此调试资源。
