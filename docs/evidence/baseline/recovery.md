# 维护准入、供给保护与退出恢复验证

[早期实机基线](README.md)

> 当前会话控制协议 v7，GPU_PROVISION_REV rev-8；真实 ARM 完整异常矩阵仍开放。

## 当前契约与已验证范围

RootfsManager 使用权覆盖整个会话、扫描、准备/启动和供给操作；独占安装/恢复被占用时
立即拒绝，不排队为迟到重装。维护状态为实时类型化快照，检查只观察进程存活，不停止、
重发命令或写成功 marker。未知存活保留句柄和资格，确认退出后才释放。

普通应用进程登记只消费当前 session 已登记 LaunchId 的 Started/Exit：正 PID、匹配 PID、
重复幂等、终态不可复活。数据快照复制 argv；不能从 PID 注册表推导所有后代及窗口归属。
正常关闭仅发 xdg close 意图，允许保存/拒绝。会话停止有确认、Host 窗口和 native 未映射
角色观察、停止许可到 Shutdown 的屏障；取消或恢复失败不能静默丢失阻断。

供给使用 `protect_on_disconnect=true`，Started.pid 是私有 subreaper 监管者。
只有有效 `tree_exited=true` 证明整个子树退出；Host 超时/取消、部分写失败、EOF 不等于
writer 已退出。保护期间未知状态不强杀、不补写成功 marker、不自动放行第二 writer。
Guest 控制 EOF 排空受保护子树，全部后代退出才结束异常会话；完整字段见
[控制协议 v7](../../../protocol/control-schema/v1.md)。

这些互斥、重复/迟到消息、停止许可/恢复失败、子树保护和监管者退出行为已有主机状态机、
真实生产者 socket 与宿主 PRoot/clone 回归。它们不代替 ARM JNI/PRoot 故障注入。

## ARM 正常供给

OS 6.2.0 Debug 已执行受控 GPG 命令、包服务 agent 复用与 GPU 准备，rev-8 marker 成功。
GPG 通过固定 `gpg-agent --daemon <结构化命令>` 管理生命周期，保留原命令失败码；
活跃 PackageService 按完整 argv 匹配，不能以 argv0 相同冒认其它供给。
ELF staging 使用同目录临时文件/fsync/rename，不截断运行中的 inode。
同一固定项目 file 仓库覆盖 PackageService/GPU，运行中的包服务拒绝直接换源。
证据见 [应用中心验证](../../research/delivery/appcenter-direct-links-validation-20261004.md)。

## 未证明与下一步

ARM 原始 keyring 再升级、失联/实际 socket 写失败/Host 取消、异常监管者和后代排空矩阵
尚未闭合。真实应用未保存内容、拒绝关窗、未知 writer 恢复、home 保留与重建持久化待验。
正常停止测试不能证明 Android 强停写事务安全。设置数据持久化已有单测，产品目视与
最新 APK 的完整空间交互、Release 仍须验收。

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

