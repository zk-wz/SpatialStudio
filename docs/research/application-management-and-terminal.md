# 应用目录、包管理与终端设计

> 当前功能方案；执行任务见 [客户端路线图](../progress/roadmap.md) 和
> [服务器设计](../../AppCenterServer/docs/plan.md)。

## 来源与身份

内置 foot 是 APK 离线应用，不能作为商店下载项或被商店卸载。
可安装范围只来自可信项目发布目录；已安装 desktop 和用户手动入口可离线列举。
AppStream 只作说明元数据，不决定安装权限；未配置项目目录时在线安装关闭。
APK 启动兼容表本身不代表任何包版本已审核，候选只有明确版本的完整验收后才提升。
AUR/yay 为高级终端路径，不能混入正式供给或忽略外部包数据库变化。

appId、desktopId、packageName、LaunchId、WindowId 分开。一个包可有多个 desktop，
一个启动可有多个窗口；包所有权用于卸载，不把删除启动入口等同于删除包。
启动在同一刷新快照内核对精确已安装 desktop，不能用别名或发现项 argv 兜底。

## 下载与包事务

服务只发签名目录/版本/runtime/profile/HTTPS URL/size/hash，不发命令或脚本。
Host 验签后直接下载完整依赖 ZIP、Range 续传、校验缓存并有界展开。
Guest PackageService 使用固定 file 仓库和 libalpm，与真实基线一起完整求解、验签提交；
不从镜像补缺，不做 partial upgrade，不关闭签名。目录签名不替代包/DB 的 OpenPGP。

Host 与 guest 经 app 私有 Unix socket 使用 [PackageService v5](../../protocol/package-schema/v5.md)，
校验 peer UID、帧/JSON 字节、request/tx/generation/planHash 和完整分页。
准备与确认分离，提交未知只查询原 tx；锁、签名、空间和恢复错误结构化上报。
当前完整 ZIP 在准备前预取；精细进度/取消、空间准入和写入中断恢复仍待验。

## 启动与关闭

启动命令、参数、环境和 wrapper 随 APK 发布的版本化 profile 固定。
服务器只声明受支持 profile ID，APK 核对 app/desktop/package/version/runtime/backend。
未知 profile 拒绝，不能接受远端 Exec/env/shell。
已安装 `.desktop` 按 [Desktop Entry 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)
结构化解析 argv，Terminal=true 使用 foot 受控参数，不交给 sh -c。

单 guest session 承载多应用，统一 launcher 管理音频/环境前置，实际 toplevel 进入共同窗口模型。
正常关闭发送客户端 close 意图，允许保存/拒绝；强停、卸载和清 home 为不同操作。
维护使用权和包事务保护覆盖准备到结果收尾，未知 writer 不自动强杀。

## 上游依据与验证

[pacman](https://man.archlinux.org/man/pacman.8.en)、
[pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en)、
[libalpm callbacks](https://man.archlinux.org/man/libalpm_cb.3.en) 约束事务与签名，
[foot](https://codeberg.org/dnkl/foot) 提供原生 Wayland 终端。
当前候选与设备结果见 [应用中心验证](appcenter-direct-links-validation-20261004.md)；
它只证明安装管理，不证明编辑保存、头显、完整故障和 Release。
