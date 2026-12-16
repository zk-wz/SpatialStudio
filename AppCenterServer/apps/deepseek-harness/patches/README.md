# Linux桌面构建补丁

适用于DeepSeek Harness官方commit 2fbf4359b82fb94c03dcce0b831660d87f12ea5c（0.2.1-alpha.3）。来源为[官方打包文档](https://github.com/deepseek-ai/deepseek-harness/blob/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/apps/desktop/packaging/README.md)及同版本构建脚本，远程构建输入固定在[版本锁](../versions/0.2.1.alpha3-1.json)。

上游只将macOS与Windows作为桌面发布目标；Linux解释器和ARM64原生模块已有独立输入锁，但桌面路径解析拒绝Linux，非Windows可执行路径固定为macOS应用包。补丁增加Linux构建目标及正确可执行路径，允许构建工具使用同版x64 Electron执行Node包管理，以目标架构安装生产依赖并生成目标运行时清单。

交叉安装禁止在x64构建机运行ARM64安装脚本，保留锁定的目标原生预构建模块，并将目标原生执行检查延后至真机；源码补丁不伪造保护或应用错误反馈。冻结生产依赖锁由本配方提供，缺失或依赖声明改变时构建拒绝，不能重新解析并静默更新依赖。初次生成所需的锁文件记录完整包integrity，后续构建使用冻结模式。

[修订2版本锁](../versions/0.2.1.alpha3-2.json)维护linux-desktop-runtime-v2.patch及版本化构建脚本。该补丁包含原构建目标适配，并将Linux生产运行时放入resources/dsh真实目录，避免原ASAR虚拟路径启动原生隔离程序时返回ENOTDIR；同版程序在目标设备真实目录下报告fully enforced，因而必须修正应用封装路径，不能关闭命令隔离或修改下层执行语义。Linux账户视图使用官方通用平台值，避免误标为macOS；登录流程另行验证。

修订2构建器只将本地源码产出包的integrity绑定至上游封存包集合，外部依赖记录必须保持不变；冻结安装完成后，检查最终resources/dsh结构并按实际内容登记运行时清单。Electron图形沙箱在当前普通UID运行域无法初始化，依据用户对沙箱参数的默认授权，专属启动器固定--no-sandbox及Wayland图形参数；应用中心与包内desktop统一使用该启动器，其它独立保护保持。

该缺口属于应用构建脚本，不属于宿主、运行时或共享窗口能力；下层不能为macOS资源路径提供Linux语义。官方支持Linux桌面打包后，重新核对目标、原生模块及产物清单，再决定移除补丁；不能只凭版本升级取消校验。check-source.py同时核对版本、沙箱声明和补丁正反向适用性。

## 空WebSocket帧修订

[修订3版本锁](../versions/0.2.1.alpha3-3.json)维护后台ws8.22.0及桌面壳ws8.21.3空帧补丁。固定依赖分别来自生产锁与源码锁，许可MIT；校验远程原始sender.js及依赖版本，修改后以补丁反向适用性和实际编码分支检查确认，不比较本地修改或封装结果的哈希。

[Electron上游缺陷54742](https://github.com/electron/electron/issues/54742)报告44.7.0内嵌Node在39位ARM64地址空间将空Buffer指针传到用户地址范围以外；普通Node同版正常。目标设备已独立复现空缓冲及空心跳EFAULT、普通写入和非空心跳正常。当前依据指向Electron/V8空缓冲表示；不为此修改内核、运行时或全局socket语义。

补丁在捆绑ws的帧编码处将零长度载荷表示为仅帧头，覆盖有无掩码的空消息、Ping、Pong及Close。实际协议字节不变，写入回调仍绑定帧头；保留认证、消息校验、两秒心跳和超时失联检测，不以非空心跳规避其它空帧，也不吞写入错误。桌面壳先将封装器实际读取的源码工作区依赖目录复制为私有文件再打补丁，解除该副本与共享包存储的硬链接，不修改共享包存储；封装后检查app.asar内的实际修订特征。修订3先核验上游运行时，再打固定补丁，并使用上游writeDesktopRuntime重新登记实际最终字节，封装后检查资源结构与实际修订特征。

协议回归分别核对两版各20组掩码、操作码及载荷组合的完整字节；目标设备验证真实空心跳收发及主页面持续连接。上游Electron修复空缓冲地址或ws消除空写入后，重新核对该测试与目标设备行为再移除补丁，不能仅凭升级认定修复。

构建不自动运行协议测试；相关回归只在用户明确授权时执行。

## 0.3.0-rc.2 Linux ARM64

[官方版本](https://github.com/deepseek-ai/deepseek-harness/releases/tag/dsh-v0.3.0-rc.2)已提供 Linux x64 桌面构建和 ARM64 解释器输入。[本版补丁](linux-desktop-rc2.patch)增加 Linux ARM64 构建目标，打包时用同版 x64 Electron 驱动 pnpm 安装 ARM64 生产依赖。桌面主入口和命令行入口都使用 resources/dsh 真实目录。保留上游 Linux 平台标识、桌面关闭行为和更新策略，继续通过应用中心更新。

[版本配方](../versions/0.3.0.rc2-1.json)选择 Electron 44.11.5、Node 24.22.3 和 pnpm 11.28.5。初次使用上游 prepare-dsh.ts 生成生产锁，后续构建从 locks/runtime-pnpm-rc2.yaml 冻结安装，按本地编译的包集合更新本地产物记录。生产锁中 ws 8.23.2 在有掩码和无掩码路径都已只发送空帧头，保留其上游实现。外壳锁中的 ws 8.21.3 仍需原补丁和封装后检查。后续升级须分别核对两份依赖。官方桌面支持 Linux ARM64 后重新核对目标、CLI 路径和跨架构安装。

### 0.3.0.rc2-2

[第二版配方](../versions/0.3.0.rc2-2.json)沿用同一官方提交、运行依赖锁和 ARM64 适配。[完整补丁](linux-desktop-rc2-r2.patch)还将 DevTools 虚拟 CSS 模块名改为相对前端目录的路径，仅在构建读取时解析真实文件，避免将构建机路径写入发行脚本。上游不再输出绝对路径后移除此改动。桌面入口由配方声明 dsh 协议和 URL 参数，使用共享入口生成流程。源码、工具、缓存和输出均按安装包版本隔离。
