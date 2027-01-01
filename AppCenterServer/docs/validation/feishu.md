# 飞书 Linux ARM64

[安装计划](../../../docs/plans/distribution/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md#飞书-arm64-供给) · [配方](../../apps/feishu/app.json) · [版本锁](../../apps/feishu/versions/8.4.23.json)

## 工作台 2.0.0 正式目录

2027-01-02，使用[客户端选择 1.0.80](../../apps/client-versions/1.0.80.json)及本地已验证的修订 4 成品，干跑确认仅一项。向 [GitCode](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2027-01-02) 上传 1,051,811,837 字节，已保存[回执](../../bootstrap/gitcode-apps-2027-01-02-assets.json)及[恢复清单](../../bootstrap/gitcode-apps-2027-01-02.json)。匿名单字节范围请求返回 206，长度与归档一致。沿用配方审核状态。

在工作台 2.0.0 正式目录的微信入口后加入飞书，显示版本 2.0.1。原 24 个入口、22 个归档的内容和顺序均保留。上传、匿名回读均为 200，目标为 `2`，共 25 个入口、23 个归档。修订 `d22343008fd6f0b1d8b2a8c32a263a8c8cb4c25cca4842f5708fabe9d6447299` 与完整候选一致。ETag 和 Content-Digest 匹配，条件读取首次 TLS 连接失败，重试返回 304。默认、1.0.0、1.1、1.3.0 和 2.0.0-debug 使用各自发布前 ETag 均返回 304。

## 来源与适配

2027-01-01，从[飞书官方下载接口](https://www.feishu.cn/api/downloads)的 Linux_deb_arm 取得 399,773,076 字节的[稳定版 Deb](https://sf3-cn.feishucdn.com/obj/ee-appcenter/d83d6d7c/Feishu-linux_arm64-8.4.23.deb)。原包身份为 bytedance-feishu-stable 8.4.23-0 arm64，主程序是 AArch64 ELF，图形库含原生 Wayland 后端。原包所带 libbyteview-record.so 是 x86-64，主程序与同目录动态库没有直接声明该依赖，动态加载和会议录制仍待真机确认。程序与图标版权归原权利人。

不执行厂商安装脚本。保留原始主程序、动态库和设置运行库路径的启动脚本。以同路径的包内命令替换原绝对软链接，通过共享参数机制为此应用指定 Wayland、ANGLE GLES 和禁用 Vulkan。受普通用户会话的 Chromium 沙箱限制，按项目授权只对飞书使用 --no-sandbox，降低飞书内部进程隔离。桌面沿用 %U、message/rfc822 和 feishu、feishu-open、lark、x-feishu 四个协议，使用[包内原始图标](../../apps/feishu/patches/README.md)。不设置默认处理程序。

## 制包与发布

使用[独立选择 1.0.77](../../apps/client-versions/1.0.77.json)，在 1.0.75 的 32 个候选位置中以飞书替换未在调试目录上架的 Luciole。默认选择与已发清单保持原样。基于 20260815 根文件系统与 261230 环境，使用网易邮箱大师制包时保留的冻结仓库。通过 85 项桌面入口审查。共享入口 1.0.77-1 将 bytedance-feishu.desktop 识别为飞书主入口，包内 Exec、图标和关联与预期一致。完整合集包含 146 个包及 spatial.db，共 1,051,809,477 字节。

[GitCode 批次](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2027-01-01-3)只上传飞书 8.4.23-1。已确认匿名 Range 可达，保留[附件回执](../../bootstrap/gitcode-apps-2027-01-01-3-assets.json)与[恢复清单](../../bootstrap/gitcode-apps-2027-01-01-3.json)。未执行头显完整下载或安装。

在原有 25 个入口和 23 个合集上仅添加飞书，目标及目录显示版本为 2.0.0-debug。上传与匿名读取均为 HTTP 200，修订 850d4f1913ef6950242a994cf1aef78884c4a49915db3023161c1d77c1f658eb。响应与候选内容一致，ETag 和 Content-Digest 匹配，条件请求返回 304。默认、1.0.0、1.1、2.0.0 目录保持原样。未构建 APK，未运行飞书。安装、登录、消息、会议、文档与链接打开待用户验证，保持 unverified。

## 启动时 CPU 采样崩溃

2027-01-01，Android 16，固件 20261230164124，自用版 com.zkwz.spatialstudio.personal 2.0.0-debug。以下时间为北京时间。已安装的 8.4.23-1 在 20:49 两次启动均未出图。20:57 进程外定位捕获到 DetectThread 收到 SIGSEGV，类型为 SEGV_MAPERR，访问地址为 0xc0。libc.so.6 文件偏移 0x58784 处从空基址加 0xc0 读取，返回地址位于 __isoc99_fscanf，调用方为 libframe.so 文件偏移 0x9cef300。

在自用版应用身份下访问 /proc/stat 被拒绝。SRT 沿用宿主的 /proc。核对 ARM64 指令后确认，飞书以只读方式调用 fopen64，未检查返回值就交给 __isoc99_fscanf 读取四个 CPU 计数，随后无条件调用 fclose。采样代码本身已有读取不足四项的失败处理。[包内适配](../../apps/feishu/patches/README.md#启动时的-cpu-采样)让这次失败能返回调用方，不改变系统访问策略。

21:03 通过自用版普通用户会话加载[修订 2](../../apps/feishu/versions/8.4.23-2.json)的适配库，仍在首帧前收到信号 11。主程序以 RTLD_LAZY 和 RTLD_DEEPBIND 加载 libframe.so，优先使用其依赖提供的标准库符号。[修订 3](../../apps/feishu/versions/8.4.23-3.json)仅在加载该文件时移除 RTLD_DEEPBIND。

21:06:09.706 通过 RuntimeProbeService 的 LAUNCH_ARGV 在同一自用版会话启动一个飞书窗口。复用已安装的厂商文件，采用修订 3 的启动命令与适配库，仅将库路径指向会话内的临时副本。21:06:11.418 收到首个 L0 内容帧，effect_only 为 false，上传 10,410,840 字节。关闭前记录到 402 个内容帧，未再出现信号 11。已关闭测试窗口、结束该次飞书进程并清理临时副本。

这次复验覆盖启动到出图。头显保留 8.4.23-1，未通过应用中心安装或升级至修订 3，未登录。登录、消息、会议、录制、文档、链接及完整安装后的启动待验证。

## 本地修订 3 合集

使用[独立选择 1.0.79](../../apps/client-versions/1.0.79.json)和[修订 3 版本锁](../../apps/feishu/versions/8.4.23-3.json)，沿用 20260815 根文件系统和 261230 环境。启动脚本语法检查通过。主包包含可执行的 /usr/bin/bytedance-feishu-stable 与 /usr/lib/feishu/command-preload.so。适配库为 AArch64，动态依赖为 libc.so.6。制包时通过 85 项桌面入口审查。

本地批次 `feishu-8-4-23-r3-270101` 的最终文件为 `feishu-8.4.23-3-bf8c956fb25de84c-aarch64.tar.gz`，共 1,051,811,608 字节。回读确认有 146 个包和 spatial.db，含飞书 8.4.23-3 和共享入口 1.0.79-1。共享策略将 bytedance-feishu.desktop 归为飞书主入口，桌面命令保留 %U、原图标、邮件类型和四个协议。仅生成本地合集与元数据，未变更 GitCode、OTA 或自用版下载源，保持 unverified。

## 自用版安装与启动

2027-01-01，21:25 的两次启动仍使用旧包并报 4008，随后检查确认已安装 8.4.23-1，缺少修订 3 的适配库。按用户要求为自用版单独启用飞书 USB 供给。使用 1.0.79 选择、独立开发证书和上述本地批次，保留其它应用已确认的公开目录。设备端目录、版本直链和 HTTPS Range 访问通过。自用版 Debug 构建及 checkModuleBoundaries 通过，21:32 保留数据覆盖安装 com.zkwz.spatialstudio.personal 2.0.0-debug。APK 中仅 feishu 选择本地下载。

真机应用中心显示 26 个可下载入口，飞书为 8.4.23-3。提交事务前，应用中心和包管理数据库均已无旧版飞书记录，本轮未执行卸载。通过 StoreController 安装完成，未发生移除或索引失败，已安装列表与下载列表版本一致。核对实际包记录为飞书 8.4.23-3 与共享入口 1.0.79-1。旧版直接升级路径仍待验证。

21:34:52.556 通过应用中心的 StoreController.open 打开已安装入口，21:34:53.667 创建窗口。进程实际加载 /usr/lib/feishu/command-preload.so。启动器等待进程退出三秒后记录 Command:TimedOut，窗口已出图且进程仍运行。读取该窗口 1645×938 的实际画面确认扫码登录页正常，未再出现信号 11 或错误 4008。已关闭本轮窗口与测试进程，删除含登录码的临时截图，保留已安装包和本地供给。未登录，未验证登录后功能，未上传 GitCode 或修改远程 OTA。

## 图片预览进程

2027-01-01，自用版 2.0.0-debug，已安装 8.4.23-3。用户双击聊天图片后，22:26:40 至 22:26:58 出现五个媒体进程的启动记录，未观察到相应的新预览窗口。日志中的两行共享内存配置读取信息在对照组也出现，无法据此断定退出原因。未取得这些点击对应的完整进程参数或退出栈。

在同一头显的隔离配置中使用厂商程序和自带图标，按媒体类型与类别启动。Guest 提供 WAYLAND_DISPLAY，未设置 DISPLAY。缺省调用 xcb_connect 失败，随后退出，状态为 34。只加入 Wayland 参数后观察到 wl_display_connect 成功。单独运行缺少父进程的 Mojo 邀请，随后在 mojo_connection.cc 路径触发信号 5。借用后台进程的共享内存参数也会触发访问模式不匹配，两种异常都不能归因于实际聊天预览。

在隔离实例中通过测试工具将一次后台子进程启动替换为媒体启动，保留进程通信通道，不传入后台专用的共享内存参数。使用[修订 4](../../apps/feishu/versions/8.4.23-4.json)制包阶段生成的实际库，缺省启动自动增加一个显示参数并成功连接 Wayland。显式指定 X11 时仍尝试 X11。两种情况最终都退出，状态为 34。该对照只验证传参和连接，后台协议无法代替真实看图请求。未截取或转发聊天图片，已移除隔离配置和临时观察工具。

自用版 Debug APK 构建和 checkModuleBoundaries 通过。回读 APK 确认仅飞书选择本地批次 feishu-8-4-23-r4-270101，候选版本 8.4.23-4。为保留已登录的运行会话，未覆盖安装 APK 或替换已安装的飞书。仍需在更新后从应用中心确认版本，双击聊天图片，检查独立窗口的首个内容帧、显示的图片和关闭后主窗口。保持 unverified。

[独立本地选择 1.0.80](../../apps/client-versions/1.0.80.json)的共享入口审查通过 85 项。最终合集 `feishu-8.4.23-4-fe31499270144179-aarch64.tar.gz` 共 1,051,811,837 字节，含 146 个包，回读确认飞书 8.4.23-4 和共享入口 1.0.80-1，主入口指向本次包。自用版 APK 中的选择与此一致。头显分别回读到旧批次的 8.4.23-3 和新批次的 8.4.23-4，新批次的目录、版本直链和 HTTPS 单字节 Range 检查通过。未通过设备完整下载，未改 GitCode 和远程 OTA。

## 从修订 3 覆盖更新

2027-01-01，用户确认覆盖。23:27 在自用版保留数据安装 APK 后，本地目录已返回 8.4.23-4，设备仍安装 8.4.23-3。首次 app_center_update 在下载前遭到拒绝。调试入口复制了安装动作，但 StoreController 重新读取生效列表时已安装项仍为打开。按[调试维护约定](../../../docs/engineering/app/STORE.md#debug-供给与入口)，显式更新在同一目录快照中匹配官方下载项和已安装项的身份，复用首次安装的能力检查、包计划与提交流程。首次安装的动作检查保持不变。

更新后的自用版 Debug 构建和 checkModuleBoundaries 通过。23:30 保留数据覆盖安装 APK，头显实际下载并解包本地合集。计划升级两项，新增和移除均为零。23:31 事务 Completed，reindexFailed 为 false。包数据库记录 feishu-8.4.23-4 和 spatialdesktop-app-entries-1.0.80-1，应用中心可下载与已安装条目均为 8.4.23-4，可以打开。未启动飞书，登录状态和双击聊天图片的实际出图仍待验证。
