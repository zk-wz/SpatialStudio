# Remmina 远程连接

[微信、通信与远程连接](README.md)

## Remmina 连接 Windows 的协议与网络诊断

2026-10-07，Swan B3110 / Android 16 / API 36 / PICO OS 6.2.0；Debug versionName 1.0、targetSdk 36、clientVersion 1.0.6，rootfs 20260815，Remmina 1:1.4.43-3，FreeRDP 2:3.32.1-1，libvncserver 0.9.15-1。本轮目标是解决本地RDP插件加载失败及“无法准备图形环境”的启动阻塞；成功证据是同一产品Guest内实际加载RDP/VNC、普通launcher启动和窗口像素，不以插件文件存在或编译选项代替运行可用。

上游[Remmina RDP](https://remmina.org/remmina-rdp/)与[Remmina VNC](https://remmina.org/remmina-vnc/)是不同协议；Windows设置的远程桌面提供RDP，VNC需要远端另设服务。[Arch Linux ARM Remmina](https://archlinuxarm.org/packages/aarch64/remmina)把freerdp列为RDP可选依赖，原供给只安装libvncserver，导致rdp插件报libfreerdp-client3.so.3缺失。当前配方把freerdp和libvncserver纳入同一PackageService签名安装事务，应用名为Remmina，简介明确RDP/VNC；管理员确认与真实连接尚未完成，保持unverified。

### 当前供给与真机结果

- 版本锁固定FreeRDP 2:3.32.1-1、fuse3/fuse-common 3.18.3-1、sdl3_ttf 3.2.2-3、libcbor 0.14.0-1、libfido2 1.17.0-1、numactl 2.0.19-1的官方包与原始签名hash、架构/体积/许可证。新来源remmina-rdp-20261007保留原360个非入口包及其签名字节，只新增上述七包；共享入口包2.0.5-5与客户端1.0.6一致。未修改Mesa、GPU补丁、GPU_PROVISION_REV或私有驱动资产。
- 服务端78项测试通过；Debug构建、目录/全工程JVM检查与模块边界通过；14个下载入口的12个完整依赖合集通过整包hash、清单/数据库一致性和内部成员核验。Remmina合集206个包、414个成员、544310677字节，SHA-256为e8652b8a0c8446e4845cc90b51f72baf0c87af10bd03a4b50443091265cf8b67。
- 真机通过实际应用中心下载并安装Remmina与FreeRDP，事务Completed、入口重索引成功；受管来源、实际包版本、共享入口包及图标检查通过。同一单PRoot会话内remmina --full-version列出RDP/RDPF/RDPS，实际Running with libfreerdp 3.32.1，RDP plugin 1.4.43；VNC/VNCI 1.4.43同时保留。其它未供给协议/密钥环插件的缺库提示不作为RDP成功证据，也不声明支持这些能力；H.264 Yes仅为运行库功能声明，未验证实际远程解码。
- 普通产品打开Thunar与Remmina均成功取得实际Surface像素。Thunar为800×646，SHA-256为5be162dbad65a979c56d87d2e5481bc6100cf68ec30847a29a2cb1db157f5375；Remmina为841×559，SHA-256为d83695f2cb28a7d1bf6af0201f54b23984af7740fd97693d25c2fcc1275d75a0。已查看PNG：标题、菜单、控件可见，Remmina快速连接协议显示RDP，没有全黑或错误裁边；PixelCopy只证明Android Surface像素，不代替头显最终合成。
- 本轮同签名Debug覆盖未清app数据/rootfs/home；基础smoke16.3秒通过，检查targetSdk36、arm64-only、Debug入口、rootfs READY和guest-base元数据。没有重跑完整共享窗口/输入/性能矩阵。
- 独立运行既有GPU Gate的gpu_suite：单Smithay/PRoot、供给marker及Mesa版本、Turnip/Zink资产、Vulkan与OpenGL实际Mesa 26.2.2、L1路径、确定性中心像素、正常关闭与窗口收敛全部通过。未运行window_suite，不能把该专项写成完整GPU/窗口矩阵通过；结束后重新普通打开Remmina供管理员检查。

### 图形环境准备故障

故障设备APK提前指向尚未完成发布的应用源，受管来源与私有GPU前缀未就绪；日志为gpu-provision/error、6003、pacman gpu packages failed，阻塞发生在驱动依赖准备阶段。先恢复已发布来源与GPU供给，再完成新来源签名发布、切换服务并安装匹配Debug；最新gpu-provision为ok，普通应用与Remmina已实际出图。该错误由提前切换来源触发，不能写成GPU驱动二进制损坏；固定原有包字节与实际GPU结果限定本轮修复范围。

### 远端限制与复现

2026-10-07 06:54 UTC，只读复查确认当前Windows局域网地址与WSL默认网关均可连接TCP 3389，并返回有效X.224 Connection Confirm和RDP_NEG_RSP，selectedProtocol=0x00000002（PROTOCOL_HYBRID/CredSSP），证明Windows已形成可响应RDP协商的服务。协议字段依据见[微软RDP协商响应](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-rdpbcgr/b2975bdc-6d56-49ee-9c57-f2ff3a0b6817)。原目标地址连接被拒绝，当前Windows地址由配置中的ipconfig只读查询确认；Remmina后续连接须使用当前局域网地址。WSL采用Python socket.create_connection发送RDP协商请求，未发送凭据、未进行认证或建立桌面会话；未读取Windows注册表、服务状态，也未修改配置或重启服务，不能据此确定监听恢复原因。

2026-10-07，头显重新连接ADB后，Remmina session output报ERRCONNECT_CONNECT_FAILED、freerdp_tcp_default_connect及transport_connect；头显shell连接当前Windows TCP 3389超时，实际产品Guest同样在8.02秒超时，而WSL仍收到RDP协商响应。只读网络查询确认头显与Windows当时处于不同网段，Windows RDP TCP入站规则已启用、覆盖全部profile且RemoteIP=Any；管理员确认头显连错Wi-Fi。切换到与Windows相同网络后，头显shell TCP检查返回0，同一产品Guest连接成功并收到RDP_NEG_RSP，selectedProtocol=0x00000002。当前网络建连阻塞已解除；Remmina 1.4.43实际运行FreeRDP 3.32.1及VNC 1.4.43再次核对通过，未改客户端、Windows设置、防火墙或网络转发，未关闭用户窗口、未清除数据；临时Guest检查输出已清理。

2026-10-07 07:18～07:21 UTC，按管理员要求在建立RDP连接时现场核验。实时枚举检测到Remmina连接窗口、有效Surface及visibility=2；临时PixelCopy核对到实际Windows桌面，Surface为1510×1179。为避免保留远程编辑器正文，完整PNG查看后立即删除，仅保留窗口/截图元信息与脱敏输入事件。当前连接记录包含61条native pointer接收样本、48条native key接收样本及68条pointer_button_detail；这些是限速日志样本，不是实体操作总次数。Android pointer_dispatch、中央pointer_button_route及native按钮按下/释放均关联同一稳定WindowId，grabbed_before/after在按下与释放后正常收敛。管理员在本次连接确认头显鼠标与键盘均可控制Windows，实际连接、远程画面及基础远程输入通过。

管理员随后确认前次输入失效的共存条件：头显与Windows仍通过PICO互联保持连接时，Remmina菜单可操作，但鼠标和键盘无法操作RDP内的Windows画面；建立RDP连接后，原有PICO互联窗口全部消失，但互联连接仍保持，只有真正断开PICO互联后RDP键鼠才恢复。该开启/断开对照由管理员确认，Agent本轮已核验可用RDP会话与native输入到达，未独立重跑PICO互联共存矩阵；记录为PICO互联与RDP共存的输入兼容限制，不推断具体输入捕获、重定向或Windows会话机制。当前有效使用配置为先完全断开PICO互联，再建立Remmina RDP连接；不能以互联窗口消失判断已经断联。

本轮未修改Remmina、Windows、焦点策略或产品输入实现；基础远程控制的可用配置由管理员确认，不能写成产品代码修复。07:21 UTC仅停止临时观察进程并清理观察脚本与临时上游源码，未切换Windows会话、断开RDP、关闭用户窗口或清除数据。

2026-10-07按pico-spatial-sdk读取官方中文llms.txt，索引声明PICO OS 6.1语料、SDK升级文档覆盖6.0.0至6.1.9；[窗口生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分可见与获得焦点。官方资料不代替OS6.2目标设备证据；本轮焦点范围以当前窗口快照与实际输入记录为准。PICO互联共存的底层输入阻断机制与Agent独立对照、完整快捷键/中文输入/滚轮矩阵、音频、帧率、H.264解码、持续连接、正式应用审核与Release仍待验，保持unverified。Windows地址与原始状态仅保存在忽略的tmp中；不读取、记录或保存凭据、按键正文与连接profile。

Guest终端运行remmina --full-version检查协议与运行库版本；先完全断开PICO互联；应用中心打开Remmina后，在左上协议选择RDP，再使用远端实际监听地址和端口。启动VNC不能访问仅提供RDP的Windows电脑。原始版本、事务、窗口、像素与smoke证据位于忽略的tmp；临时Guest版本输出和本次设备cache结果已清理，Thunar测试窗按精确ID关闭，未关闭用户窗口。

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签会清除app数据、rootfs和Linux home，安装后需重新准备离线环境。当前本地测试来源与CA仅进入Debug，Release远端供给配置另验；Release smoke只断言非DEBUGGABLE、无probe等静态边界，佩戴头显打开普通应用、选择RDP、连接远端、显示/输入/音频与持续串流仍需用户验收。

---

[前篇：Moonlight 硬解桥与弹窗](streaming.md)
