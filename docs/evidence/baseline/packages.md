# 固定来源、目录与包事务验证

[早期实机基线](README.md)

> 当前实现：签名 schema v3 目录及应用版本直链、PackageService v5、会话 IPC v7。
> 真机正常事务证据为 PICO Swan / OS 6.2.0 / Debug；应用完整审核尚未结束。

## 来源与列举

正式可安装范围由项目目录决定；默认缺目录时关闭在线安装，已安装 desktop 和内置终端
仍可列举/启动。APK 本地 manifest 提供启动兼容策略，不自动授予“已验证”状态。
具体包/version/profile/runtime 受签名目录约束，详见
[应用中心验证](../../research/delivery/appcenter-direct-links-validation-20261004.md)。

当前签名发布`note-imv-direct-packages-20261006`与匹配Debug APK已装真机，imv安装、
离线卸载/刷新及缓存重装通过；其余六个主包与LibreOffice三入口保持，未重复完整功能矩阵。
实际30个desktopId供给审查、16个覆盖隐藏，11项图标实际绘制通过。未知用户入口、
本地图标与同ID覆盖能力保持，具体验证范围见应用中心验证。基础Debug smoke16.4秒通过，
无清数据。Chromium L0/GPU失败及Release保持开放。
目录进程仅发元数据，Host按应用ID+版本取得直链并直连HTTPS标准包，由libalpm完整升级加目标安装同一事务；
内置终端不可商店下载安装/卸载，来源不可用不回退镜像。

## 已实现并有主机回归的协议边界

- v5 列表、计划、详情分页校验 generation/epoch/tx/planHash/游标及总数；整批完整后发布。
- 帧严格 UTF-8/LF/字节上限，JSON 单根/深度/整数及字段类型有界，拒绝未知/重复字段。
- 请求/响应/event 校验 id、v、tx；坏输入不销毁已有事务，服务 formatter 不发截断 JSON。
- 分页/RPC/事件总预算共享单调截止点，进展不续期；Android socket 连接/读取预算有专门验证。
- 外部数据库重载、文件 framing、local desc 完整性、ALPM 锁和 stale plan 拒绝有回归。
- tx 为随机稳定身份；未知提交结果只读查询原 tx，不自动重发、不手删 db.lck。
- StoreTransactions 持任务所有权：双确认只提交一次，取消/迟到回调不覆盖终态，提交后索引失败
  只重试收尾；Activity 切页不取消 Application 任务。
- 已安装启动器在同一快照锁内按精确 desktop 身份解析，拒绝别名兜底/歧义与陈旧卡片。

完整字段、限制及错误码以 [PackageService v5](../../../protocol/package-schema/v5.md) 为准。
保留这些拒绝/安全点测试；它们验证当前协议，不是安装来源方案的替代入口。

## 真机范围与未证明

实际 7002 外部锁、7003 过期 generation/planHash、AwaitingConfirmation 安全取消和
原 tx 终态查询已通过。OS 6.2.0 的 G3/G5 完整 Debug 基线已验证；最新 APK 只运行相关
基础 smoke，不继承完整矩阵。

真实下载断线/取消、低空间、提交中失联、长事务/Activity 重建、恢复持久化和多 release
切版矩阵待完成。候选的编辑保存、最终空间体验、stable/GitCode 和 Release 尚未证明。

```bash
python3 AppCenterServer/scripts/device.py
python3 scripts/appcenter_device_gate.py --mode install
scripts/test-package-transactions-linux.sh
# cycle 会实际卸载/缓存重装候选，应先关闭应用窗口：
python3 scripts/appcenter_device_gate.py --mode cycle
```

## 复验与 Release

Debug 真机入口：

```bash
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
```

Release 未对当前 APK 验收，由用户准备正式 `SpatialStudio/keystore/keystore.properties` 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。

## 应用中心来源失配恢复

2026-10-07，OS6.2/Android16，Debug客户端1.0.5。未发布的remmina供给草稿被编入APK，
签名目录请求失败，待安装列表为空，仅保留已装Firefox。使用已发布的vscode-cli-20261007及匹配清单，
同签名覆盖恢复全部14入口，imv实际安装Completed且列表刷新成功；未清应用数据、rootfs或home。
Debug构建新增已发布目录验签与完整身份/版本/profile/基线准入；76项主机检查、catalog单测和构建通过。
最终smoke、APK hash、复现及Release用户命令见[来源恢复记录](../../research/delivery/appcenter-source-repair-20261007.md)。
Release未验，本地Debug来源与开发CA不进入Release；头显列表和点击目视待用户复核。

