# DeepSeek Harness桌面端适配记录

[应用验证](README.md)

## 0.3.0-rc.2 修订 2

2026-12-16，使用[客户端 1.0.67](../../apps/client-versions/1.0.67.json)和[安装包 0.3.0.rc2-2](../../apps/deepseek-harness/versions/0.3.0.rc2-2.json)。上游版本沿用 [dsh-v0.3.0-rc.2](https://github.com/deepseek-ai/deepseek-harness/releases/tag/dsh-v0.3.0-rc.2)。本轮通过配方目录的 `./build.sh 0.3.0.rc2-2` 完成构建。上游构建门禁 8 项通过。工作区按版本隔离，保留上游生产依赖登记，含上游随附的其他平台预编译资源。DevTools 改用相对路径生成 CSS 模块名，构建产物中未再找到先前的本机路径。桌面入口声明 dsh 协议和 URL 参数，详情页映射到上游版本。

按[单包发布流程](../local-testing.md)重新审查 82 个桌面入口。共享入口包 1.0.67-1 的审查记录已指向 `deepseek-harness-0.3.0.rc2-2-aarch64.pkg.tar.xz`。Debug APK 模块边界检查和构建通过，保留数据覆盖安装，未自动启动。仅 DeepSeek Harness 使用 USB，其他应用沿用公开供给。未执行 Guest 安装和运行验证，审核保持 unverified。需手动确认安装后的版本、发送消息、重启续写、关闭与重新打开以及命令权限。

本地供给 `deepseek-030-rc2-r2-20261216` 只包含一个应用。最终合集 `deepseek-harness-0.3.0.rc2-2-3c1b08fe8c71b2e3-aarch64.tar.gz` 共 859782580 字节，包含 147 个包。头显读取目录、版本直链及单字节 HTTPS Range 均通过。该检查未下载完整合集。

[GitCode 批次 apps-2026-12-16](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-12-16) 仅发布同一合集。单文件上传连接中断后，使用 `--selected-only --package deepseek-harness --resume --part-bytes 64000000` 发布 14 卷，各卷匿名单字节 Range 和响应总长度检查通过。整体和分卷下载摘要随[独立恢复清单](../../bootstrap/gitcode-apps-2026-12-16.json)提供，另存[附件回执](../../bootstrap/gitcode-apps-2026-12-16-assets.json)。此批次完成后已上架工作台 1.1 的 OTA 目录，默认目录保持不变。

## 0.3.0-rc.2 本地候选

2026-12-16，基于[官方发布](https://github.com/deepseek-ai/deepseek-harness/releases/tag/dsh-v0.3.0-rc.2)的 [3c8592f](https://github.com/deepseek-ai/deepseek-harness/commit/3c8592f5417a5cb74e52832ac656260f3a3b58ee) 构建 [0.3.0.rc2-1](../../apps/deepseek-harness/versions/0.3.0.rc2-1.json)。Linux ARM64 目标、真实资源路径和两份 ws 的处理见[补丁说明](../../apps/deepseek-harness/patches/README.md#030-rc2-linux-arm64)。上游 build:official 的 8 项制品构建检查通过。运行时版本、平台、架构及外壳空帧补丁已在打包阶段核对。未执行 ARM64 运行测试，覆盖更新、主界面、发送和续写、关闭后重新显示、命令隔离待用户复验。旧版结论不自动沿用。

本地 USB 供给 deepseek-030-rc2-20261216 已部署，完整合集 859781827 字节、147 个包。头显目录、版本直链及单字节 HTTPS Range 通过，device_ready=true。已覆盖安装配套 Debug APK，未启动或执行 Guest 包事务。

仅对本地 Debug 使用工作目录中的 1.0.66.json 选择清单，编译参数为 `-PappCenterSelection=AppCenterServer/apps/deepseek-harness/workspace/0.3.0.rc2-1/1.0.66.json`。该清单仅替换 deepseek-harness 版本。公开目录与既有安装包保持原样。

## 0.2.1-alpha.3 适配

2026-10-15 部署修订3、Debug客户端1.0.38及deepseek-harness-20261015-r3供给，主页面反复重连已复验解决；命令执行权限问题与应用审核仍独立开放，见[空帧修复](#修订3空帧发送修复)。

2026-10-15，按用户要求基于[DeepSeek官方源码](https://github.com/deepseek-ai/deepseek-harness)适配Linux ARM64，未使用第三方客户端。固定版本0.2.1-alpha.3、tag dsh-v0.2.1-alpha.3、commit 2fbf4359b82fb94c03dcce0b831660d87f12ea5c；[源码归档](https://codeload.github.com/deepseek-ai/deepseek-harness/tar.gz/2fbf4359b82fb94c03dcce0b831660d87f12ea5c)为34264811字节，SHA-256为d49ceb4ad0dcc52993ab3edddff37922326c84049c568c95b814ed6e4545a13b。根项目许可MIT，原生系统模块BSD-3-Clause，第三方许可保留。

[官方打包文档](https://github.com/deepseek-ai/deepseek-harness/blob/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/apps/desktop/packaging/README.md)仅提供macOS和Windows桌面目标；当前制品是固定官方源码的Linux适配。应用名称为DeepSeek Harness，使用说明留空，审核保持unverified，个人数据清理策略未声明。Linux无官方桌面更新源，本制品通过应用中心统一包事务更新。

[修订2版本锁](../../apps/deepseek-harness/versions/0.2.1.alpha3-2.json)固定源码、补丁、工具和依赖摘要，[补丁记录](../../apps/deepseek-harness/patches/README.md)说明Linux目标、真实运行时路径及平台标记。Electron44.7.0、内嵌Node24.21.0、pnpm11.28.5固定；源码桌面、Host及Web的7项构建检查全部通过，最终resources/dsh通过上游运行时树校验。跨架构构建不伪造目标原生执行结果。

样式构建包含源码路径摘要，因此宿主编译通过既有PRoot将项目映射至固定/work，保留真实宿主UID；临时目录缩短以满足Unix套接字路径上限。生产依赖使用冻结锁，仅将本地编译包integrity绑定至本次上游封存包集合，外部依赖记录保持不变。

标准包deepseek-harness-0.2.1.alpha3-2-aarch64.pkg.tar.xz为281218532字节，SHA-256为07fff0df0383c34429face33c8779485facf45d126e750ea529e48ccec8f8702。最终完整合集deepseek-harness-0.2.1.alpha3-2-b00bc3dbeafc4c6b-aarch64.tar.gz为789681705字节，SHA-256为330d94cfe9270eae6b1d1997313036832cf42162bc5f03c4316b9609414466ea，包含146包和294成员。

统一供给deepseek-harness-20261015-r2包含376个固定包、21个下载入口和19个完整合集；全部签名、成员、递归依赖、共同数据库与基线核验通过，总制品12323321553字节。公开目录SHA-256为cb8cba882a84aba8058ab4f9bf1191bff0e426ef89564d3f40e8dd5b753ca5e6。32个固定发布路由保留，目录与文件服务健康；文件进程只重启一次，等待其完整校验后就绪。

目标设备固件20261013025840、API36、arm64-v8a，Debug1.0.37同签名覆盖安装且dataReset=false，rootfs20260815及Linux home保留。99项app与84项目录测试、模块边界检查和Debug构建通过；应用中心实际执行修订1到修订2的签名更新，安装结果返回name=DeepSeek Harness、version=0.2.1.alpha3-2、softwareVersion=0.2.1-alpha.3，全部列表22项正常。图标沿用固定官方来源的512×512资源。

原沙箱开启入口与标准4755辅助权限对照均未创建窗口；普通Guest看到辅助文件uid1000，不能提供其要求的真实root归属，对照结束恢复0755。用户命名空间检查返回EINVAL，不能仅据此推断所有内核隔离能力缺失。用户已明确授权现有及未来应用在有沙箱开关、且开启沙箱无法正常使用时采用该应用的关闭参数，无需逐款再次询问。

修订2的专属启动器固定--no-sandbox、原生Wayland与ANGLE GLES参数，应用中心、包内desktop及声明的dsh协议入口统一使用/usr/bin/deepseek-harness；设备实际文件核验通过。该参数关闭Electron图形沙箱，不改变其它独立保护或网页默认浏览器。源码中的窗口安全声明不能当作实际图形沙箱仍开启的证据。

最终Debug正常应用中心入口实际显示750×958中文欢迎页，标题为DeepSeek Harness；添加API Key进入真实配置页，空输入时保存按钮禁用，返回登录入口可见。欢迎页截图SHA-256为4c0d01cd5fd86683b87493777b0d991df8bdb063d4e21b9764f4a996b00ee4c4，配置页为7da1d1b44da3c2675196dff487a30a69e61df4b14e7da55d6715ccd355c2d49a。未输入或读取账号凭据，登录、模型请求及完整智能体工作流未验证。

正常Guest uid1000下，修订2内嵌Node、Koffi与node-pty模块加载通过。同版原生文件锁在修订1已通过，本轮未重复锁操作。原ASAR虚拟路径导致原生程序执行ENOTDIR，修订2将完整运行时放到resources/dsh真实目录后，官方模块默认路径的功能探测返回full；原路径错误已解决。

功能探测不能替代实际受保护命令：按上游sandbox-local/profiles.ts的只读及工作区写入配置分别执行/usr/bin/sh，均返回125及landlock-run: exec failed: Permission denied；相同普通UID下不经该启动器的shell返回0。受保护命令未开始执行，不能把未生成文件当作写入边界通过。具体拒绝位置仍待定位，不能认定内核缺少Landlock，也未关闭命令保护。源码显示PRoot加载器来自APK原生库目录，其与Guest授权路径的关系是待核实方向，尚无调用跟踪证明具体被拒绝文件。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不将执行拒绝认定为缺少Landlock | 功能探测成功，受保护执行失败 |
| PRoot | 待查：核对受保护执行与加载器路径语义 | 加载器来自APK目录，拒绝位置未追踪 |
| Linux公共环境 | 不改：普通shell及解释器基线正常 | 同UID普通命令返回0，Python运算通过 |
| 共享平台 | 不改：显示和配置入口已经通过 | 最终正常入口有实际画面及交互 |
| 应用自身 | 不改：保留原生执行的真实失败反馈 | 两种上游隔离配置均返回权限错误 |

捆绑Python3.12.14、NumPy2.3.5及Pandas3.0.1实际启动、导入和小规模数值运算通过；未据此宣称所有Python插件或Office工作流已验证。未提供Linux全局dsh命令注册或个人资料清理能力。

诊断中两次误用am start-foreground-service启动普通RuntimeProbeService，触发Android的ForegroundServiceDidNotStartInTimeException并使宿主退出；这是调用错误，改用既有普通startservice后参数检查及最终验证正常，无需修改产品服务。独立参数检查窗口与最终验证窗口均已关闭，自有临时文件及目录已精确清理，未清用户profile。原图形隔离能力仍受限，受保护命令权限错误待定位，审核保持开放；GPU完整矩阵、头显目视及Android Release不在本轮范围。

## 主页面本地连接反复重连

2026-10-15，用户报告修订2主页面左下角在已连接与重新连接之间循环。固定源码中ui-settings-general/SettingsRoot.tsx读取本地Connection状态，connection.ts在当前传输结束后自动重连；该指示器不直接表示模型API或账号服务状态。原后台进程两次采样保持存活；后续同版后台30秒观察记录30次WebSocket异常关闭，关闭码均为1006、无关闭原因，成对发生在约2000毫秒的节拍。

后台仅附加短时错误与生命周期观察，不读取消息、URL、认证头或用户内容。6秒观察中，6次关闭均先有底层套接字EFAULT，未见WebSocket协议错误或应用主动terminate调用；故障不是后台反复重启，也不是两次心跳未应答后的主动超时清理。此时观测到的pong计数为0，单凭这一点不能认定浏览器不支持心跳。

[固定源码的心跳实现](https://github.com/deepseek-ai/deepseek-harness/blob/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/packages/api/gateway/src/stream-server.ts)每2000毫秒调用不带数据的socket.ping()。捆绑ws的Sender.frame对该帧生成帧头与空数据两段，sendFrame以cork/write/write/uncork写入。同一普通Guest、同一Electron内嵌Node24.21.0、独立127.0.0.1连接的最小对照结果如下，全部仅发送自有测试字节。

| 对照 | 结果 |
|---|---|
| 单次写入2字节 | 对端收到2字节 |
| 合并写入2字节与1字节 | 对端收到3字节 |
| 合并写入2字节与空Buffer | EFAULT，Node错误字段syscall=write |
| 同版ws发送空载荷Ping | 服务端底层套接字EFAULT，syscall=write |
| 同版ws发送1字节Ping | 收到Pong |

已确认的故障链是空载荷心跳触发空缓冲写入兼容错误，底层套接字关闭使前端自动重连，下一个两秒心跳再次触发。普通写入与非空心跳正常，问题可脱离账户、模型请求和主界面复现。这里的write是Node错误对象字段，尚未追踪实际内核调用；结合同版Electron上游报告，修订3在捆绑ws中修复该空帧发送路径；不认定PRoot缺陷或内核能力缺失。原图形沙箱配置与命令隔离保持，修订3的实际复验见下节。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留内核的真实地址检查 | 普通写入成功，空缓冲错误与上游报告一致 |
| PRoot | 不改：不改写透传的写入调用 | 上游原生Linux有同版失败报告 |
| Linux公共环境 | 不改：不重设默认浏览器或账号配置 | 自有本地连接即可独立复现 |
| 共享平台 | 不改：不以窗口生命周期掩盖连接错误 | 后台稳定存活期间连接成对关闭 |
| 应用自身 | 修复：两份捆绑依赖的空帧仅写帧头 | 协议字节保持，空帧收发及主页面复验通过 |

本轮原先复用用户窗口；采样期间发生一次APK覆盖更新，系统退出原宿主，故原观察中断。该更新发生在用户报告之后，不能解释原故障；更新后从正常应用中心入口补充一次取证。补取错误调用字段时，诊断包装中的变量引用错误另导致一次后台退出；这是诊断脚本错误，不属于原始连接故障。随后结束该诊断，正常入口恢复并确认新后台运行，未改变安装包、启动参数、用户设置或清理个人资料。临时观察方法及监听器已恢复或随目标退出消失，检查器端口已关闭，自有测试进程和设备临时目录已清理。未采集用户画面或网络正文；本轮未构建安装APK，未执行Android Release、完整GPU矩阵或模型任务。

## 修订3空帧发送修复

修订3维持官方0.2.1-alpha.3来源和原启动参数，在后台ws8.22.0及桌面壳ws8.21.3的帧编码处省略零长度载荷写入，仍发送完整帧头。两版原sender.js字节相同，固定补丁后SHA-256均为f62cb6c4b4ce11660c7c362766d9205dd8106011476a97c9ca0b8d3cfcf7688d；空消息、Ping、Pong及Close的协议字节和回调保留，两秒心跳、超时失联检测、认证和内容校验均保持。来源、摘要与移除条件见[补丁记录](../../apps/deepseek-harness/patches/README.md#空websocket帧修订)。

[Electron同版缺陷报告](https://github.com/electron/electron/issues/54742)在原生ARM64 Linux重现相同空Buffer写入EFAULT，并报告V8空缓冲指针落在用户地址范围外；普通同版Node不受影响。本地空缓冲、空心跳与普通数据的对照一致，因此在捆绑依赖处修正等价的空帧写入，不调整内核地址检查或PRoot写入语义。目标内核配置不可读，未把具体地址位数当作本机独立验证事实。

桌面壳封装器读取源码工作区的虚拟依赖目录；先将该目录内容复制为独立文件，再修补该副本，解除与共享包缓存的硬链接。封装后从app.asar提取sender.js核对最终摘要；旧构建的依赖摘要保持不变。后台运行时先核验原资源树，打补丁后用上游writeDesktopRuntime重新登记最终字节，封装完成再次完整验证，未跳过完整性检查。

修订3完整源码的7项构建检查、两版各20组协议字节检查及31项配方检查通过。Debug客户端1.0.38构建、99项app与84项目录单测及模块边界检查通过；构建显式选择冻结基线downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db，与签名供给及现有设备环境一致，没有使用其它本机缓存替换基线。

标准包deepseek-harness-0.2.1.alpha3-3-aarch64.pkg.tar.xz为281219404字节，SHA-256为86d1b1646734c1097d7f7338e6969c9839fda3146bff6e3aa06dbb6408f230eb；公开完整合集deepseek-harness-0.2.1.alpha3-3-0fbcd2dfd087c143-aarch64.tar.gz为789682208字节，SHA-256为2653cf880a99d54fc05d4ff6f8161e9dc71e4a22d949c17af8110d93fd03cfa5，含146包和294成员。deepseek-harness-20261015-r3统一发布376包、21下载入口和19完整合集，共12323321542字节，全部签名、成员及共同数据库核验通过；公开目录SHA-256为19474e0cbde1bb9a81f710ae6d1f408ccd7588e8ed29c17c72b30a220ff2851b。共享入口审查包同步为1.0.38-1，避免同版本内容或签名冲突。

最终Debug同签名覆盖安装dataReset=false；应用中心真实执行修订2至修订3升级，结果Completed、reindexFailed=false，实际本地包数据库确认deepseek-harness-0.2.1.alpha3-3及入口包1.0.38-1。设备完整接收789682208字节签名合集；未清rootfs、Linux home、账号或工作区配置。设备app.asar摘要ec60c58603eca3f48eeb6e680242d831fdec58aaf19d69a3cc94a760426e5949与封装结果一致，后台sender.js摘要与固定补丁一致，实际启动器保留--no-sandbox。

从正常应用中心入口打开原工作区，仅创建一个应用窗口。只读观察60秒，后台PID保持不变，2条连接存活，收到58次Pong，关闭0次、底层错误0次；观察只计数生命周期与控制帧，不读取网络正文。独立同运行时双向空Ping/Pong各成功一次，双方各收到两条空消息，空Close正常完成；关闭事件均为1005（未携带状态码的正常空Close），无1006或EFAULT。原故障已在最终已安装版本复验解决。

设备恢复前台后取得1600×1025有效Surface，实际左下角账户入口区域无重连提示；上游在稳定连接时将连接指示设为undefined，因此不会常驻显示成功文字。PixelCopy原图摘要为c1609d32c932a401f18efebccfc4fd441053eaec39ef8a3a397b6a7cce928d87，只核对左下角区域；原图及含账号行的临时区域图已经删除，仅保留尺寸和摘要，不保存用户消息或账号画面。图形沙箱配置保持，命令权限问题、模型任务、管理员审核、完整GPU矩阵、头显目视及Android Release不在此次解决范围。

观察器监听器及全局状态已撤销，检查器端口已关闭，自有测试进程和设备临时目录已清理，当前用户应用窗口保持打开。未读取凭据或网络正文；主机临时诊断脚本已清理，配方保留固定空帧回归检查。

目录服务保留容量已由32扩展至64，20项服务主机测试覆盖容量边界、固定路由保留、别名及坏签名拒绝；现有32批次已逐份验签，新增修订3后实际加载33批次。原修订2固定目录仍返回200及原SHA-256，修订3固定目录返回200及19474e0cbde1bb9a81f710ae6d1f408ccd7588e8ed29c17c72b30a220ff2851b，未知发布404。未删除或覆盖历史发布；应用下载入口容量保持32。

## 主窗口关闭后恢复

2026-12-16，PICO B3110，系统 6.3.2，SpatialStudio Debug，本地 DeepSeek Harness 0.2.1.alpha3-3。用户反馈点击关闭后空白窗口持续存在。只读查看进程和现有事件。13:38:24.947 主窗记录 container_lost 和 normal_close_requested，未见该窗口的 toplevel_closed。13:38:25.674 渲染时无 Surface，13:38:25.718 同一窗口重新附着并记录 container_recovered 和 toplevel_remapped，随后有 frame_presented。DeepSeek 进程仍在。空白来自用户观察，未读取画面，单次渲染失败不足以判定后续像素内容。

官方 0.2.1-alpha.3 的 apps/desktop/src/main.ts 主窗普通关闭路径调用 preventDefault 和 hide，托盘只在 Windows 初始化。SpatialWindowHost.onLinuxContainerDestroyed 发送普通关闭请求，700 毫秒后仍待恢复且未关闭就重建容器。两条路径与现场一致，未直接追踪 Electron 事件。保留现场，未重试、退出或覆盖安装。

同日按[窗口生命周期](../../../docs/design/desktop/experience/continuity.md#12-窗口生命周期与常见异常)调整公共窗口管理。Smithay 区分顶层缓冲区撤下与角色销毁，取消映射记录 toplevel_unmapped，Shared 与 Full 撤下旧呈现，应用重新提交内容时再显示。旧现场缺少映射事件，尚不能确认该次 hide 是否撤下缓冲区。待用户复验关闭后是否仍出现空白、再次打开能否显示及正常退出。未修改应用关闭逻辑。

用户随后确认原版本关闭后恢复空白的问题已经解决。未对 0.3.0-rc.2 重新验证该操作。

