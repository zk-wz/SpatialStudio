# Linux桌面构建补丁

适用于DeepSeek Harness官方commit 2fbf4359b82fb94c03dcce0b831660d87f12ea5c（0.2.1-alpha.3）。来源为[官方打包文档](https://github.com/deepseek-ai/deepseek-harness/blob/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/apps/desktop/packaging/README.md)及同版本构建脚本，补丁和构建输入hash固定在[版本锁](../versions/0.2.1.alpha3-1.json)。

上游只将macOS与Windows作为桌面发布目标；Linux解释器和ARM64原生模块已有独立输入锁，但桌面路径解析拒绝Linux，非Windows可执行路径固定为macOS应用包。补丁增加Linux构建目标及正确可执行路径，允许构建工具使用同版x64 Electron执行Node包管理，以目标架构安装生产依赖并生成目标运行时清单。

交叉安装禁止在x64构建机运行ARM64安装脚本，保留锁定的目标原生预构建模块，并将目标原生执行检查延后至真机；源码补丁不伪造保护或应用错误反馈。冻结生产依赖锁由本配方提供，缺失或hash改变时构建拒绝，不能重新解析并静默更新依赖。初次生成所需的锁文件记录完整包integrity，后续构建使用冻结模式。

[修订2版本锁](../versions/0.2.1.alpha3-2.json)固定linux-desktop-runtime-v2.patch及版本化编译器摘要。该补丁包含原构建目标适配，并将Linux生产运行时放入resources/dsh真实目录，避免原ASAR虚拟路径启动原生隔离程序时返回ENOTDIR；同版程序在目标设备真实目录下报告fully enforced，因而必须修正应用封装路径，不能关闭命令隔离或修改下层执行语义。Linux账户视图使用官方通用平台值，避免误标为macOS；登录流程另行验证。

修订2构建器只将本地源码产出包的integrity绑定至上游封存包集合，外部依赖记录必须保持不变；冻结安装完成后，对最终resources/dsh重新执行上游运行时树校验。Electron图形沙箱在当前普通UID运行域无法初始化，依据用户对沙箱参数的默认授权，专属启动器固定--no-sandbox及Wayland图形参数；应用中心与包内desktop统一使用该启动器，其它独立保护保持。

该缺口属于应用构建脚本，不属于宿主、PRoot或共享窗口能力；下层不能为macOS资源路径提供Linux语义。官方支持Linux桌面打包后，重新核对目标、原生模块及产物清单，再决定移除补丁；不能只凭版本升级取消校验。check-source.py同时核对版本、沙箱声明和补丁正反向适用性。

## 空WebSocket帧修订

[修订3版本锁](../versions/0.2.1.alpha3-3.json)固定后台ws8.22.0及桌面壳ws8.21.3空帧补丁、原文件与结果摘要及构建器。两版sender.js字节一致，固定依赖分别来自生产锁与源码锁，许可MIT；原sender.js的SHA-256为d0791d30c3defd44dcabbddb879a901c757993fea2c00a7ffea01d53b23b4b77，补丁后为f62cb6c4b4ce11660c7c362766d9205dd8106011476a97c9ca0b8d3cfcf7688d；补丁SHA-256为0ce712aca9d12c42514c791aaedb465d8f4b3984f8caac0a3d2af3d5619f2c97。应用前后检查精确版本与摘要，漂移直接拒绝。

[Electron上游缺陷54742](https://github.com/electron/electron/issues/54742)报告44.7.0内嵌Node在39位ARM64地址空间将空Buffer指针传到用户地址范围以外；普通Node同版正常。目标设备已独立复现空缓冲及空心跳EFAULT、普通写入和非空心跳正常。PRoot源码不改写此写入调用，当前依据指向Electron/V8空缓冲表示；不为此修改内核、PRoot或全局socket语义。

补丁在捆绑ws的帧编码处将零长度载荷表示为仅帧头，覆盖有无掩码的空消息、Ping、Pong及Close。实际协议字节不变，写入回调仍绑定帧头；保留认证、消息校验、两秒心跳和超时失联检测，不以非空心跳规避其它空帧，也不吞写入错误。桌面壳先将封装器实际读取的源码工作区依赖目录复制为私有文件再打补丁，解除该副本与共享包存储的硬链接，不修改共享包存储；封装后核对app.asar内的实际文件摘要。修订3先核验上游运行时，再打固定补丁，并使用上游writeDesktopRuntime重新登记实际最终字节，封装后再次完整核验。

协议回归分别核对两版各20组掩码、操作码及载荷组合的完整字节；目标设备验证真实空心跳收发及主页面持续连接。上游Electron修复空缓冲地址或ws消除空写入后，重新核对该测试与目标设备行为再移除补丁，不能仅凭升级认定修复。
