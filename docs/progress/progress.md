# 当前进展

[文档地图](../README.md) · [范围与验收](roadmap.md) · [计划](../plans/README.md) · [问题与任务](../work/README.md) · [实验记录](../evidence/README.md)

## 当前基线

截至 2027-01-01，[工作台源码](../../versions/manifest.json)为 2.0.0（versionCode 7），Spatial SDK 6.3.4。1.0 已发布；源码和在线目录的版本不代表商店上架状态。操作变化见[更新日志](../guides/CHANGELOG.md)。

- 通用运行环境的[目标版本](../../versions/environment-patches.json)为 `261230`。从 `261222` 升级只需约 8.47 MiB 的 [Mesa 26.3.3 驱动增量](../../environment-patches/261230/README.md)，从 `261215` 升级还会先安装 sudo 补丁。[Wine 扩展](../../versions/wine-patches.json)目标为 `270101`，按需安装。基础 rootfs 保持原版本，不用清空 HOME。
- [Wine 270101](../../environment-patches/wine-270101/README.md) 已发布到 [GitCode](../../environment-patches/wine-270101/artifact.json) 并完成匿名完整回读。入口复用网卡适配，补丁处理接口查询失败并添加字体替代和持久回退。普通及自用 Debug 构建和模块边界检查通过，普通 Debug 保留数据安装后未启动。自用版已通过[网易邮箱大师启动和添加邮箱表单复验](../../AppCenterServer/docs/validation/netease-mailmaster.md#添加邮箱窗口闪退)，登录和收发信尚未验证。[游戏标题栏](../evidence/games/compatibility.md#魔女的夜宴窗口中文字体)待用户复验。
- [分层弹窗黑边](../../AppCenterServer/docs/validation/netease-mailmaster.md#分层窗口边缘黑带)在 APK 内修复。自用 Debug 的原生格式切换、可见区采样及网易邮箱大师两个窗口在共享空间复验通过，用户确认黑边问题已解决。沿用 GitCode 上的 Wine 270101，含修复的 APK 尚未公开发布。
- [Wine 分版更新](../plans/runtime/WINE-PROTON-PLAN.md#wine-分版更新及弹窗)已在本地验证清单隔离，自用 Debug 在共享空间验证了关于页两个更新入口和应用详情页。服务尚未部署，未发布清单或在真机执行新版补丁安装。
- [Wine 261229-1](../../environment-patches/wine-261229-1/README.md)使用 Proton 11.0-3 配套的 ARM64 Wine、FEX、DXVK 和 VKD3D-Proton。本地 Debug 曾在头显验证[应用内升级、原位恢复、两种位宽转译及图形接口调用](../evidence/games/wine.md#proton-arm64-首次初始化)，以及[融合版的画面、点击、音频输出和游戏内退出](../evidence/games/wine.md#融合版首帧)。当时构建选择 [GitCode 成品](../../environment-patches/wine-261229-1/artifact.json)。2027-01-01 在 B3110 的自用 Debug 2.0.0 上保留数据覆盖安装，未启动。当时 Host 和 Guest 均为 261215，尚未创建前缀。之后用户已将自用版更新到 261229-1。首页提示、进程关闭和历史目录清理未单独验收。佩戴听感、关卡和性能未测。
- [2.0.0 独立目录](../plans/distribution/APP-CENTER-OTA-PLAN.md#工作台-200-独立目录)已发布，目标为 `2`，显示版本为 `2.0.0`。新增[网易邮箱大师 5.8.1.1011-1](../plans/distribution/APP-CENTER-OTA-PLAN.md#正式目录-200-增加网易邮箱大师)后回读确认 24 个入口、22 份归档，保留 [Zotero 11.0.1-1](../../AppCenterServer/docs/validation/pdf-readers-validation.md#zotero-11-正式目录)。分发摘要匹配，条件请求返回 304。旧版、默认及自用版目录未变。标准 Debug 构建和模块边界检查通过，头显保留数据安装后确认版本为 2.0.0（7）。未启动，应用内目录刷新待手动确认。
- [1.3.0 目录与应用安装](../plans/distribution/APP-CENTER-OTA-PLAN.md)已在本地完成 Debug 构建。公开目录于 2026-12-26 更新至 WPS 修订 3，12 月 27 日更新至 [ChatGPT 26.1218.51550-1](../plans/distribution/APP-CENTER-OTA-PLAN.md#chatgpt-语音切窗)。目录回读通过，用户已复验 [ChatGPT 语音切窗](../evidence/development/chatgpt.md#语音通话切换窗口)。WPS 弹窗待真机复验。
- [应用中心 OTA](../design/platform/APP-CENTER-OTA.md) 的 1.2.0 目录来自 1.1.2，服务目标为 1.2。已回读 23 个入口、21 个归档，条件请求返回 304。1.1.2 原目录未变。默认、1.0、1.1、1.1.1 目录不提供微信，已安装数据不因目录更新而移除。
- 会话和图形链见[四层架构](../design/ARCHITECTURE.md)。Rust SRT 沿用既有 Linux 环境和主目录。[真机复查](../evidence/runtime/session.md#rust-srt-历史故障复查)覆盖派生、信号、文件身份、会话通信与 Debug 原位升级后的无窗会话；[同机对照](../evidence/runtime/session.md#rust-srt-路径性能对照)显示部分路径操作耗时降低，不代表图形应用或长期稳定性验收。早期 PRoot 数据只用于历史对照。

## 最近结果与下一步

| 主题 | 已有结果 | 下一步核对 |
| --- | --- | --- |
| [Linux 单层窗口](../evidence/baseline/gpu.md#单层窗口合并绘制) | 同机 Debug 完整覆盖的缩放窗口少一次绘制，主机每帧耗时 P50 从 1.610 降到 1.112 毫秒。裁切、子面、重建和缓冲归还已核对。 | 仍是 GPU 复制；受控图像共享不能直接用于普通交换链。系统帧率采集未覆盖动画，不代表游戏或多窗口提速。 |
| [Rust 原生服务与窗口交接](../evidence/runtime/native-handoff.md) | 本地 Debug 保留数据安装。已复验受限下载和关停并发、输入法、图像恢复、共享空间交互和同一客户端逐窗关闭。 | 核对实际帧率。首次编辑就绪的同机对照不能代替 App FPS。 |
| [Release 启动画像与图标转换](../evidence/distribution/build.md#release-启动画像与-arm64-像素转换) | 本地未签名快照验包及 Debug 图片专项通过。 | 在平台签名包上确认 ART 编译和冷启动耗时；DEX 布局改善不等于启动提速。 |
| [ChatGPT 实时语音](../evidence/development/chatgpt.md#跨应用后台流量与通话对照) | 两版复现。终验版 2 持续接收时自用版丢包 12.15%，同一通话内随流量恢复，往返中位数由 81 升到 1656 毫秒。 | 播放无新增欠载。需定位共享链路上的排队位置及可控下载来源。 |
| [WPS Office](../work/apps/office.md#wps-office) | 工作台 1.3.0 目录提供 ARM64 12.1.2.26885-3，保留修订 1 的启动参数。已有输入、云文档、滚轮及主窗内弹出控件的[实际记录](../evidence/office/wps.md)。 | 重装修订 3 后验证新建文稿时的弹窗顺序和点击响应。 |
| [sudo 与文件权限](../evidence/runtime/sudo.md) | 261222 已发布并核对下载；Debug 已验证更新、认证、拒绝、缓存、`sudoedit` 写回等路径。 | 按记录区分隔离实验、升级后的设备结果和未覆盖的正式包，不扩大到全部权限语义。 |
| [微信启动](../evidence/communication/wechat.md) | 针对退出 127 修订 SRT 主程序路径解析；Debug 编译、模块边界和保留数据安装完成。 | 从原快捷入口复验，确认程序能从自身目录找到动态库。 |
| [安装中断](../evidence/distribution/transactions.md) | VS Code 中断留下空记录及截断文件，原修复返回 7007。空记录识别修订已交付 Debug。 | 按原环境复核修复结果，区分目录状态与实际安装。 |
| [空间切换](../plans/desktop/management/handoff.md) | 双向交接保留会话。独立 Debug 在真机复现[多轨标题栏消失](../evidence/pointer/hover.md#无限多轨窗口带回沉浸后的标题栏)，修订后已核对终端往返、三段标题首帧、收起和关闭。共享空间的「窗口管理」已接入[沉浸后台窗口](../plans/desktop/management/handoff.md#从共享窗口管理载入沉浸后台窗口)。 | 手测空选或部分带回后逐窗显示及对话框跟随，核对多窗布局、实体鼠标和播放。 |
| [应用更新提示](../design/platform/APP-CENTER-OTA.md#新增和可更新的应用) | 两种空间共用目录更新结果弹窗和详情入口。 | 核对新增和可更新分组、首次取得目录及卸载重装后的标记刷新。 |

## 怎样继续

按[维护事项](../work/README.md)找负责该现象的专题；单款问题在[应用索引](../work/apps/README.md)按确切版本追踪。新功能按[设计主题](../design/README.md)和[对应计划](../plans/README.md)推进。工程构建、真机交付、功能验收、软件审核和正式发布分开记录。
