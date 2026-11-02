# 直链分发工具

- build-release.py 从 apps/client-versions 的指定客户端版本与应用制品生成完整升级仓库、单应用完整依赖tar.gz与应用版本签名直链；--prepare-inputs 只生成上游冻结输入，--baseline 求解或 --from-release 复用完整验签快照。
- repository版本锁的dependencies可扩充官方运行包，固定来源/hash/签名与实际包身份；--prepare-inputs与--from-release并用时保留已有厂商主包，最终发布单独处理显式厂商升级，不改变其它冻结输入。
- 应用下载/源码补丁/编译由 apps/<应用>/build.sh 完成；本目录不维护应用名单或补丁。客户端注册表与发布元数据从同一选择列表生成。
- 快照在 downloads/appcenter/snapshots，对外合集在独立 packages/<release>/，仅包含tar.gz；目录服务 data_dir 只含元数据。发布 ID 和包版本不可覆盖。
- init-local-files.py 根据下载 origin 创建 SAN 证书，--renew 后须重建 Debug；service.py 管理 catalog/files/all，完整本地部署运行catalog/files，独立目录部署使用--role catalog。
- service.py start/restart在主机健康后自动调用device.py，为回环origin恢复真机reverse并从头显验证HTTP/HTTPS健康、已有签名目录/版本直链及可用合集的1字节Range；失败必须非零退出，不能只报告本机ready。独立主机部署显式用--host-only；LAN来源不自动操作设备。
- device.py拒绝模拟器，通过统一ADB只修复本项目端口，不重启全局ADB、不清除其它转发、不启动应用或安装软件；HTTPS使用临时公开CA并清理。服务启动的单实例USB守护在断连后重建链路，失败退避，恢复后重新核对供给；service.py stop收尾守护。Windows到WSL使用全局Zig编译的回环relay，仅回环监听、有界连接，不修改防火墙、目录签名或TLS校验。
- generate-debug-assets.py 仅提供公开信任/配置和 Debug 指定下载域 CA；来源缺失、不匹配及缺包只警告，不阻止Debug构建，实际安装校验不变。禁止私钥入 APK、TrustAll 或关闭 hostname 验证。
- bootstrap-local.py --list列出目标，--package按包名或appId仅下载所选合集，--all显式下载全部；按Git跟踪的bootstrap清单取得并核验所选合集，生成本机信任、开发TLS和只含配置文件origin的本地签名目录；不上传制品、不部署远端服务、不将GitCode链接作为当前客户端链接。支持完整缓存复用和Range续传，下载失败不公开未校验文件。
- upload-gitcode.py 在明确调用时上传已签目录中的指定完整合集，输出附件回执及直链齐备的恢复清单；匿名核验公开附件，相同身份与字节可复用。GitCode 发布命名、凭据、标题说明、引用和清理按[制品管理指南](../../docs/guides/GITCODE.md)执行；上传不改变管理员审核或本地服务来源。
- 共享 spatialdesktop-app-entries 包只安装明确辅助入口的 NoDisplay 覆盖及供给审查/许可，不含脚本；由项目签名。源码重建包同样必须验签，官方依赖保持上游原包。
- 完整扫描 base/overlay/全部依赖 desktop 与软链接；未知可见入口或缺图标阻断发布。输入可以包含未选中的已知应用，供给分类不授予其客户端启动兼容；用户本地应用不受该审查名单过滤。

- local_setup.py准备本机配置与公开信任，service.py start自动初始化本地服务，零包/部分包只逐行警告并列出包名及补下载命令；无应用列表匹配准入。运行中的目录与文件进程自动识别新增签名发布和完整包；地址、端口、来源ID或证书变化仍需重启。

- initial-apps.py为APK构建自动复用本机或下载默认应用合集，生成当前文件清单；不依赖冻结目录、历史产物摘要或已运行服务，包与数据库原签名保持。
