# 直链分发工具

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

- publish-artifact.py的scenes类别通过--scene-id和--scene-version发布完整原始.bundle，复用分卷、同名不覆盖及匿名完整摘要核验；空间目录由项目scripts/publish-spatial-environments.py在全部场景核验后原子写入versions/spatial-environments.json，不上传固件APK或制作中间材料。

- build-release.py 从 apps/client-versions 的指定客户端版本与应用制品生成完整升级仓库、单应用完整依赖tar.gz与应用版本签名直链；--prepare-inputs 只生成上游冻结输入，--baseline 求解或 --from-release 复用完整验签快照。
- repository版本锁的dependencies可扩充官方运行包，固定来源/hash/签名与实际包身份；--prepare-inputs与--from-release并用时保留已有厂商主包，最终发布单独处理显式厂商升级，不改变其它冻结输入。
- 应用下载/源码补丁/编译由 apps/<应用>/build.sh 完成；本目录不维护应用名单或补丁。客户端注册表与发布元数据从同一选择列表生成。
- 快照在downloads/appcenter/snapshots，成品在独立packages/<release>/，对外只含最终tar.gz或其分卷；目录服务data_dir只含元数据。发布ID和包版本不可覆盖。
- init-local-files.py 根据下载 origin 创建 SAN 证书，--renew 后须重建 Debug；service.py 管理 catalog/files/all，完整本地部署运行catalog/files，独立目录部署使用--role catalog。
- 为头显启动或恢复应用中心使用service.py start。主机健康后由device.py恢复所需USB反向转发，从头显验证HTTP/HTTPS、实际目录、版本直链及可用合集的单字节Range，同时启动断线守护。设备访问失败时退出非零。独立主机部署显式使用--host-only，LAN来源不自动操作设备。
- device.py拒绝模拟器，通过统一ADB只修复本项目端口，不重启全局ADB、不清除其它转发、不启动应用或安装软件；HTTPS使用临时公开CA并清理。服务启动的单实例USB守护在断连后重建链路，失败退避，恢复后重新核对供给；service.py stop收尾守护。Windows到WSL使用全局Zig编译的回环relay，仅回环监听、有界连接，不修改防火墙、目录签名或TLS校验。
- generate-debug-assets.py 仅提供公开信任/配置和 Debug 指定下载域 CA；APK编译不读取catalog.json/catalog.sig或应用包目录，不验签发布目录、不比较发布环境版本或客户端清单，也不依赖服务运行。网络下载与实际安装校验保持。禁止私钥入 APK、TrustAll 或关闭 hostname 验证。
- bootstrap-local.py --list列出目标，--package按包名或appId仅下载所选合集，--all显式下载全部；按Git跟踪的bootstrap清单取得并核验所选合集，生成本机信任、开发TLS和只含配置文件origin的本地签名目录；不上传制品、不部署远端服务、不将GitCode链接作为当前客户端链接。支持完整缓存复用和Range续传，下载失败不公开未校验文件。
- upload-gitcode.py在明确调用时发布指定最终合集；超限成品按完整字节分卷，全部匿名校验后输出包含有序parts和整体大小/SHA-256的附件回执及恢复清单，同身份同字节可复用。发布、凭据、命名和清理按[制品管理](../../docs/guides/GITCODE.md)执行；上传不改变审核或本地服务来源，不把待实现的分卷能力报为已完成。
- 共享 spatialdesktop-app-entries 包只安装明确辅助入口的 NoDisplay 覆盖及供给审查/许可，不含脚本；由项目签名。源码重建包同样必须验签，官方依赖保持上游原包。
- 完整扫描 base/overlay/全部依赖 desktop 与软链接；未知可见入口或缺图标阻断发布。输入可以包含未选中的已知应用，供给分类不授予其客户端启动兼容；用户本地应用不受该审查名单过滤。

- local_setup.py准备本机配置和开发TLS。service.py启动和查询时沿实际下载直链检查本地文件及大小，并报告默认客户端清单的入口版本差异。缺包逐行警告并列出包名及可用的补下载命令。运行中的目录与文件进程自动识别新增目录和完整包。地址、端口、来源ID或证书变化仍需重启。

- initial-apps.py为供给维护复用本机或下载默认应用合集，生成当前文件清单；不依赖冻结目录、历史产物摘要或已运行服务，包与数据库原签名保持。

- rebuild-supply.py从已验签标准包快照按实际环境local DB重新求解，对外只生成client入口的完整合集；内部构建组件不建立下载卡片。发布不将基础镜像/环境版本或客户端清单相等作为准入，本地构造物不与固定hash比较。
- 环境补丁上传入口只处理本机制作完的最终归档或其分卷，核验全部公开字节后将固定直链、大小及各卷/整体SHA-256写入对应配方artifact.json。不得上传补丁复建材料、生成其中间材料GitCode直链或由普通APK构建隐式触发上传；具体制作入口与工具实施状态按[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)维护。

- 用户明确要求完整应用下载摘要：publish-links/上传回执记录最终归档及逐卷SHA-256，append-application不得丢字段，bootstrap-local恢复后比较下载字节；refresh-local-download-hashes仅从所选目录实际本地供给文件补元数据，不改包、不上传或操作设备。客户端从install响应取得预期值，不能固定到APK，不能恢复内部成员摘要或签名检查。
