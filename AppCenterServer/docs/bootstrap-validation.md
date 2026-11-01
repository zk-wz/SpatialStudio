# 本地服务空仓启动与GitCode按需恢复验证

验证日期：2026-11-01。源码默认客户端清单为1.0.56，公开GitCode恢复清单为1.0.42；公开批次包含19个合集、21个入口，共12323321542字节。两者独立维护，不通过恢复历史供给自动更新APK条目。

## 本轮主机证据

- 从GitHub重新克隆master，商店及配置相关423个跟踪文件与本机原始版本逐字节一致；本轮修改随后覆盖到独立克隆进行空白运行验证，没有复用本机配置、证书、签名目录或安装包。
- 仅执行service.py start即自动创建本机TOML、RSA-3072目录密钥与开发TLS，空目录和HTTPS文件服务均返回ready=true；启动日志按应用逐行列出19个缺包名及对应--package补下载命令。没有应用编译、Android工具链或全量安装包前置要求。
- 在两个进程保持运行时执行bootstrap-local.py --package imv，仅从公开GitCode下载imv5.0.1-4的491679575字节合集；整体SHA-256为f7bae515f708c36383c6e2597ae8dfaaa62fc4615bb8e1205ee0b14fd43af685，脚本完成完整合集及成员校验，公开包目录只有这一份tar.gz，其余18款保持缺失。
- 未重启两个进程，直接请求新增固定发布的catalog与imv的install接口均返回200；按返回链接以开发CA和正确主机名取得HTTPS Range 206，1024字节与本地已验包一致，Content-Range总大小与ETag匹配签名元数据。新发布及补包无需重启服务。
- 19条GitCode链接匿名单字节Range均返回206且总大小匹配；除imv外没有重新完整下载另外18份远端文件，不把Range检查记作全部远端SHA复验。
- 服务主机测试211项中204项通过、7项因宿主缺少xdg-utils跳过；覆盖空仓、已签空应用列表、逐行警告、部分包、无配置列清单、未知目标、运行中新增签名目录与HTTPS包、坏签名、路径、Range及删除后404。
- package-manager78项和app133项Debug JVM测试、完整Debug构建及模块边界检查通过；覆盖缺包与访问失败分离、无关应用版本漂移不阻断匹配目标、缺包后补充并重试和不提交失败事务。Debug来源缺失或不匹配仅记录构建警告，真正安装仍核验固定版本、底座、签名及合集。

## 复现

从项目根目录、没有本机配置和安装包的新克隆执行；下面下载命令只恢复imv，服务在下载期间保持运行：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/bootstrap-local.py --list
python3 AppCenterServer/scripts/bootstrap-local.py --package imv
python3 AppCenterServer/scripts/service.py status
python3 -m unittest discover -s AppCenterServer/tests
```

需要全部包时显式使用--all；多个目标重复--package，历史清单通过--manifest指定。下载失败不公开未校验文件，补包不会改写已有签名发布；来源、地址或证书改变仍按本地指南处理。

## 边界与清理

本轮没有重新上传GitCode附件或修改公开恢复批次，也没有实现OTA。APK条目保持固定，未来只规划通过OTA更新客户端/商店版本增加条目。公开批次不能自动满足当前客户端的全部包版本和共享入口契约；必须使用匹配供给，不以忽略签名、版本或底座检查解决差异。

当前项目ADB入口报告服务不可达，因此没有安装本轮Debug、运行真机安装/错误提示或采集头显画面，不声称设备Gate通过。Android Release不在本轮范围。独立验证服务、克隆、所选包副本与临时私钥在验证结束后清理；原本机配置和既有供给保留。
