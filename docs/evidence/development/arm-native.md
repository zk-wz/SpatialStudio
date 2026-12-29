# 三款 ARM64 原生应用的兼容性

[开发工具](README.md) · [文件工具](../../work/apps/files.md) · [开发应用审核](../../work/apps/development.md)

2026-12-29，PICO OS 6.4.0，Android 16，Adreno 840，SpatialStudio 普通 Debug，SRT ARM64。候选目录 1.0.69。下列独立试验从实际安装包解出程序，使用临时 HOME、配置与示例文件，不替换已有安装或改动用户登录态。未发布，不能代替应用中心完整安装及管理员复验。

本机临时仓库按头显实际的 395 条安装记录及现有入口包文件表求解。使用 1.0.69-1 入口策略，三项桌面入口可见；Luciole、Tern 和 oh-my-pi 独立合集分别含 34、9、9 个包。头显缓存里的 systemd-libs 262-1 与已装 systemd 要求不一致，求解拒绝；改取匹配现状的 262.1-1 后通过。只在临时仓库使用可取得的 GVfs 1.62 依赖闭包，部分正式旧快照 URL 已失效，未替换共享版本锁，也未把本机求解写成正式发布证明。

用真实合集验证本地目录：以工作台 1.3.0 的公开响应为基线，原有 23 个入口和 21 项下载记录逐项保留，只加这三项。目录服务实际生成的快照为 477321 字节，26 个入口均能对应到 24 个归档之一。三个新图标解码为 128×128 PNG，三个入口都允许从应用中心打开。独立回环 HTTPS 文件服务先取每包头 4096 字节（206），再取完整包（200），长度和 SHA-256 均与生成时一致。这个试验未替换公共目录或用户的本地服务，也不代表正式下载源已就绪。

## Luciole

[上游源码](https://github.com/noctalia-dev/luciole/tree/d664822f8de220b2b9262e0adf960dabed0460b1) 1.3.0，[app-foundry 原生构建](https://github.com/zk-wz/app-foundry/actions/runs/52566164375)，`luciole` 1.3.0-1，`luciole-wayland-v1`。GitHub ARM64 runner 编译和安装；本地只打包安装树，不再捆绑 Wayland 客户端或使用 AppImage。重新取 Actions 产物需要有仓库读取权限且产物仍在保留期内；同版本的其他构建并非同一输入。

[旧构建](https://github.com/zk-wz/app-foundry/actions/runs/50334922697) 1.2.0 能打印版本，但图形启动失败。动态加载记录显示系统 Mesa 的 libEGL_mesa 需要 wl_fixes_interface，而打包时放进相对库路径的 libwayland-client 没有此符号。仅在旧进程优先使用系统的该库即可出窗并正常退出。不是 CPU 架构不符，也不是单凭 AppImage 格式可以推断的问题。

原生包直接加载系统 libwayland-client.so.0.26.0、libxml2.so.16，实际通过 Turnip 和 KGSL 创建 1350×900 窗口。打开示例目录、预览 Markdown、返回并关闭，进程返回 0。未更换默认文件管理器。

## oh-my-pi

[官方版本](https://github.com/can1357/oh-my-pi/releases/tag/v19.8.16) 19.8.16-1，`oh-my-pi-foot-v1`。使用上游 AArch64 ELF，未重新编译。版本查询成功不代表可用：foot 入口和独立伪终端都在加载内嵌的 scout.md 时退出，返回 1；清空用户配置仍复现，模板内容出现连续零字节。解析器要求[内嵌代理定义](https://github.com/can1357/oh-my-pi/blob/v19.8.16/packages/coding-agent/src/task/agents.ts)包含有效的名称和描述。

[Bun 回收独立程序的源文件页](https://github.com/oven-sh/bun/blob/bun-v1.5.0/src/standalone_graph/StandaloneModuleGraph.rs#L3567-L3606)后仍需从可执行文件重读内容。旧包只给一个子进程停用此提示就能启动。另用两个很小的动态 ELF 分别做 PIE 和固定地址对照：修改一整页中的初始化数据与 BSS 后执行 `MADV_DONTNEED`。旧加载器输出 `73 0 93 0`，丢失了应为 167 的字节。

[恢复文件私有映射](../../design/platform/runtime/execution.md#子进程与加载器)后，两种 ELF 均输出 `73 167 93 0` 并返回 0。原版 oh-my-pi 不加回收开关，在独立伪终端和 foot 中均进入初始设置；实际从 1588×976 调至 1380×852，输入搜索文字能过滤服务商，Esc 进入下一步。未选择账户、调用模型或保存设置。取样后主动停止伪终端，关窗时 foot 记录连接中断，不能作为正常退出码为 0 的证据。

## Tern

[官方 ARM64 发行物](https://github.com/stencil-hq/tern) 1.0.7-1，`tern-wayland-v1`。未重新编译。进程载入 Mesa EGL 和 libvulkan_freedreno，打开 KGSL，并实际提交 dma-buf。关闭首次提示后用正常键盘事件输入测试字样，客户端图像回读确认显示；从 1600×1000 调至 1230×792 后文本仍在，不是只有外框。

独立 socket 下的 `tern ls --json` 成功并列出会话字段。关闭窗口后客户端收到终止信号，另行停止本轮守护进程，返回 0。未在用户环境配置 shell、安装代理或登录，未验收远程服务。

按[上游快捷键](https://github.com/stencil-hq/tern/blob/v1.0.7/docs/src/guide/blocks.md)用 Ctrl+Shift+B 分屏，左侧终端仍在，右侧地址栏能输入头显回环页。提交后网页区明确报缺少 `libWPEWebKit-2.0.so.1` 和 `libwebkit2gtk-4.1.so.0`，本机页面未收到请求。此时主窗口仍更新，取到 115 次 GPU 复制和 2 次整帧上传，不是整个图形栈黑屏。

[上游引擎选择](https://github.com/stencil-hq/tern/blob/v1.0.7/lib/platform/src/webengine/engine.rs#L518-L544)先尝试 WPE 再尝试 WebKitGTK。上游还报告 bubblewrap 不可用，网页进程可能缺少 WebKit 沙箱。未附加引擎、未改保护开关。终端及分屏可用，网页块受限；需先确认进程隔离，再以受支持的引擎复验页面请求、显示和关闭。
