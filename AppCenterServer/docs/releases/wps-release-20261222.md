# WPS Office ARM64 适配记录

[制品与发布核对](README.md)

2026-12-22，WPS Office 12.1.2.26885-1，Arch Linux ARM AArch64，SpatialStudio Debug 1.1.2。[客户端清单 1.0.69](../../apps/client-versions/1.0.69.json) 使用 `wps-office-prometheus.desktop` 作为套件主入口。

## 安装包改动

[厂商包构建器](../../apps/tools/build_vendor.py)按[版本锁](../../apps/wps-office/versions/12.1.2.26885-1.json)解包 ARM64 Deb，保留 WPS 主程序，排除随附的协作客户端，字体配置软链接改为相对路径。原有的 wps、wpp、et、wpspdf 和 misc 脚本移到 `/usr/lib/wps-office/`。原命令路径保留，参数原样传给厂商脚本，五个 desktop 的文件和 URI 占位符见[入口表](../../apps/wps-office/launch.md#包内入口)。

厂商 Qt 5.12.12 Kso 只有 xcb 平台插件。[启动器](../../apps/tools/xwayland-launch.py)首次调用时预建 Unix 监听套接字，启动 xwayland-satellite 0.8.3 和 Xwayland 26.1.0。后续入口复用同一显示。两个依赖保持独立 Arch 包，在安装 WPS 时一起安装。

## 客户端和运行时改动

| 现象 | 修改 | 真机结果 |
|---|---|---|
| 打开后找不到套件动态库 | SRT 将当前进程数字 PID 和 self 的 exe 链接统一解析到 Guest 程序 | [从 office6 加载配置库](../../../docs/evidence/office/wps.md#wps-启动无窗口) |
| 字体库冲突，首帧后枚举网络接口崩溃 | [主入口](../../apps/wps-office/app.json)预加载系统 FreeType、libm 和网络观察库 | 主窗口持续运行 |
| 只能输入英文 | [Qt 输入前端](../../../native/crates/guest-ime)将 Fcitx 输入上下文接入 GUI 会话总线 | [拼音选词和中文落字通过](../../../docs/evidence/office/wps.md#wps-输入及云文档)，原记录对应当时发布的 Python 前端 |
| 配置提交失败，重启后登录状态丢失 | SRT 在不支持匿名文件提交的挂载上返回 EOPNOTSUPP，Qt 改用具名临时文件 | 配置写入成功，覆盖安装后保留登录状态，云端 XLSX 和 PPTX 可打开 |
| 指针移动后首格滚轮无效 | Smithay 在同一表面内同帧发送相对位移和绝对位置，保留 XI2 | [连续翻页、反向滚动和模拟双指滚动通过](../../../docs/evidence/office/wps.md#wps-滚轮与图片预览) |
| 下拉列表、右键工具栏和预览成为独立窗口 | [窗口适配库](../../apps/wps-office/popup.c)按 Qt 角色和 X11 分组区分浮层与对话框，沿编辑器父链定位主窗，约束过大的列表 | [字体、字号、菜单和图片预览均在主窗内显示](../../../docs/evidence/office/wps.md#wps-弹出控件和分组对话框) |

## 制品与验证

本地发布 ID 为 `wps-office-26885-r1-20261222`。归档 `wps-office-12.1.2.26885-1-79d2acd5abd5e11f-aarch64.tar.gz` 共 1,324,999,986 字节，包含 170 个包、spatial.db 和 bundle.json。共享入口包为 spatialdesktop-app-entries 1.0.69-1。

归档内主包、依赖、桌面入口和共享策略已核对。配套 Debug 构建和模块边界检查通过。文件管理器直接冷启动各组件、四类文件保存重开及普通卸载尚未逐项复验。两个模态窗口重叠时的点击目标仍待定位。

工作台 1.1.2 的 [OTA 目录](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.1.2) 保留原 22 个入口和 20 个合集，追加 WPS 主入口及合集，合计 23 个入口、21 个合集。显示版本仍为 1.1.2，发布批次为 `apps-2026-12-22`。上传和匿名回读均为 200，分发目标、目录内容、修订值、ETag 和 Content-Digest 核对通过，条件请求返回 304。未修改默认目录和其他版本的快照，未从公网完整下载安装或启动应用。

