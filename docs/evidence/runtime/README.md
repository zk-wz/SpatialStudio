# Linux 会话、账户与文件系统

[验证索引](../README.md)

## [跨应用打开链接和文件](desktop-launch.md)

个人与系统关联的差异、私有库对照、无窗口调用和实际浏览器画面。

## [独立运行时与桌面应用对照](comparison.md)

- [独立运行时首轮对照](comparison.md#独立运行时首轮对照)
- [静态 Linux 用例](comparison.md#静态-linux-用例)
- [动态 Linux 用例](comparison.md#动态-linux-用例)
- [独立运行时应用对照](comparison.md#独立运行时应用对照)
- [独立运行时桌面兼容复验](comparison.md#独立运行时桌面兼容复验)
- [独立运行时 Wine 与应用操作复验](comparison.md#独立运行时-wine-与应用操作复验)
- [Spatial Runtime 路径与硬链接](comparison.md#spatial-runtime-路径与硬链接)
- [Spatial Runtime 完整系统启动](comparison.md#spatial-runtime-完整系统启动)

## [首装、身份与共享内存](session.md)

- [Spatial Runtime 首装与账户切换](session.md#spatial-runtime-首装与账户切换)
- [Spatial Runtime 系统回退和 Wine](session.md#spatial-runtime-系统回退和-wine)
- [Spatial Runtime 会话退出与性能复核](session.md#spatial-runtime-会话退出与性能复核)
- [Spatial Runtime 完整桌面与认证](session.md#spatial-runtime-完整桌面与认证)
- [Spatial Runtime 共享内存](session.md#spatial-runtime-共享内存)
- [Spatial Runtime 独立构建](session.md#spatial-runtime-独立构建)
- [Spatial Runtime 共享段回收](session.md#spatial-runtime-共享段回收)
- [Spatial Runtime 受限打开](session.md#spatial-runtime-受限打开)
- [Rust SRT 真机复核](session.md#rust-srt-真机复核)
- [Rust SRT 历史故障复查](session.md#rust-srt-历史故障复查)
- [Rust SRT 路径性能对照](session.md#rust-srt-路径性能对照)

## [Rust 迁移后的运行时与窗口交接](native-handoff.md)

- [会话与包管理](native-handoff.md#会话与包管理)
- [两版 Rust SRT 同机对照](native-handoff.md#两版-rust-srt-同机对照)
- [输入法、媒体与图像](native-handoff.md#输入法媒体与图像)
- [窗口、输入与 GPU](native-handoff.md#窗口输入与-gpu)
- [小文件解包对照](native-handoff.md#小文件解包对照)

## [硬链接、并发、信号与退出](filesystem.md)

- [Spatial Runtime 硬链接并发](filesystem.md#spatial-runtime-硬链接并发)
- [Spatial Runtime 硬链接中断恢复](filesystem.md#spatial-runtime-硬链接中断恢复)
- [Spatial Runtime 首次转换](filesystem.md#spatial-runtime-首次转换)
- [Spatial Runtime 删除与覆盖](filesystem.md#spatial-runtime-删除与覆盖)
- [Spatial Runtime 持续运行](filesystem.md#spatial-runtime-持续运行)
- [Spatial Runtime 消息队列与初始信号](filesystem.md#spatial-runtime-消息队列与初始信号)
- [Spatial Runtime 会话信号量](filesystem.md#spatial-runtime-会话信号量)
- [Spatial Runtime 跨挂载名称操作](filesystem.md#spatial-runtime-跨挂载名称操作)
- [Spatial Runtime 线程身份](filesystem.md#spatial-runtime-线程身份)
- [Spatial Runtime 标准流与会话回收](filesystem.md#spatial-runtime-标准流与会话回收)

## [sudo 认证、权限与缓存](sudo.md)

- [Pacman 完成事务后丢失会话](sudo.md#pacman-完成事务后丢失会话)
- [Pacman 的受限下载](sudo.md#pacman-的受限下载)
- [sudo 旧时间戳目录与终端缓存](sudo.md#sudo-旧时间戳目录与终端缓存)
- [sudo 文件权限与重复认证复验](sudo.md#sudo-文件权限与重复认证复验)
- [原生 sudo 升级后功能复核](sudo.md#原生-sudo-升级后功能复核)
- [原生 sudo 交互认证](sudo.md#原生-sudo-交互认证)
- [原生 sudo 在认证前退出](sudo.md#原生-sudo-在认证前退出)

## [用户身份与凭据密钥环](identity.md)

- [Zotero密钥环解锁提示识别](identity.md#zotero密钥环解锁提示识别)
- [凭据密钥环初始化与自动解锁](identity.md#凭据密钥环初始化与自动解锁)
- [普通用户HOME与账户数据库统一](identity.md#普通用户home与账户数据库统一)
- [Guest 用户身份重构](identity.md#guest-用户身份重构)

## [启动恢复、会话保留与虚拟化边界](recovery.md)

- [启动恢复误清理新建会话](recovery.md#启动恢复误清理新建会话)
- [AVF可行性结论](recovery.md#avf可行性结论)
