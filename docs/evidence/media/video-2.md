# 标准硬解、队列与缓冲传输（2）

[播放器与视频硬解](README.md)

## 同FD播放恢复与标准控制查询

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下，以固定4K60 H.264素材验证公共适配器；没有root、权限/固件/内核改动、APK换装、Chromium修改或运行，Android Release不在范围内。设备与Host版本、CPU I420→NV12复制及诊断调用边界沿用上一节；本轮不创建视频窗口、不重复性能采样，也不把无窗口解码速度当GPU显示帧率。

按照[Linux stateful Seek合同](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html#seek)，自编译普通libc/V4L2消费者新增--restart：同一FD先播放30秒起120帧，在仍有输入/捕获背压的状态停止OUTPUT及CAPTURE，保留16个输入和6个捕获映射；确认旧队列DQBUF均EAGAIN，重新排队捕获缓冲并恢复两条队列，再从40秒前的关键帧开始解码。消费者没有重开设备、重新分配映射或调用私有解码API；两队列停止后候选关闭旧Host连接，恢复时创建新的真实codec会话。它不证明仅停止OUTPUT而保持CAPTURE、非关键帧恢复、分辨率变化或跨进程generation合同。

候选新增VIDIOC_QUERYCTRL及VIDIOC_G_EXT_CTRLS，为已经实现的V4L2_CID_MIN_BUFFERS_FOR_CAPTURE提供统一只读整数值4；这是适配器固定队列要求，不是虚构Host硬件能力。支持当前值/默认值、用户控制类及单控制NEXT_CTRL枚举；批量读取先检查所有元素，失败不部分修改值，error_idx指出失败项。只读控制S_CTRL/S_EXT_CTRLS/TRY_EXT_CTRLS返回EACCES，未知项返回EINVAL，媒体request返回EACCES，批量上限128。未新增Host profile/level、尺寸范围或QUERY_EXT_CTRL能力声明。语义依据[扩展控制](https://docs.kernel.org/userspace-api/media/v4l/vidioc-g-ext-ctrls.html)与[控制枚举](https://docs.kernel.org/userspace-api/media/v4l/vidioc-queryctrl.html)；控制数组/指针仍属于显式libc诊断边界，不等于内核copy_from_user或全局设备实现。

最终构建一次无窗口复验：第一段120帧，PTS30000000..31983333微秒，未drain；第二段300帧，PTS40000000..44983333微秒，drain=1。两段相邻重复/倒退均0，只有初始SOURCE_CHANGE一次，旧槽清空、第二段无前一30..35秒内容，sameFd=1、retainedMappings=1。真实硬解器两次均c2.qti.avc.decoder.low_latency；第一段墙钟2.357075秒、第二段2.614671秒，不作性能指标。控制查询值4、批量原子拒绝、只读写入拒绝及request拒绝在同一实际消费会话验证。

第一段首帧与既有FFmpeg7.0.2的30秒软件参考一致；第二段首帧与项目Arch工具链FFmpeg n9.0.1的40秒软件参考一致。两张3840×2160 Y平面各8294400像素均逐字节相同，不声明色度/光学画面或新GPU Gate。显式队列主机mock、POSIX混合poll/FD别名/负PTS/续期/fork拒绝/重分配回归通过，新增控制检查覆盖批量错误、只读、默认值、NEXT_CTRL、过大数组及空指针；主机检查不证明硬件。

原始日志、Host事件及两张PGM位于不入库tmp/v4l2-posix/device-stateful-restart-final，软件参考位于tmp/v4l2-posix/reference-40s.pgm；设备临时消费者和库已精确清理，两次Host会话均结束，没有新增测试窗口。命令见[模块指南](../../../native/v4l2-codec/README.md)。完整seek/flush、跨包SPS、运行时格式切换、标准设备/跨进程中介仍未完成，原版Chromium继续受SharedImage/GPU前置条件限制，P6-019保持进行中。

## 媒体FD替换与活动会话保留

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下继续实现公共libc诊断候选；不使用root、不改系统权限/内核/固件、不换装APK、不改或运行Chromium，Android Release不在本轮范围。窗口预算为0，一次最终自编译标准消费者用例，复用4K60固定素材和此前软件参考，不重跑GPU性能或窗口矩阵。

posix_diagnostic.c新增dup2/dup3媒体FD支持：由真实内核执行原子替换，注册表锁与fork_gate保护同进程别名发布；成功后增加源对象引用并移除目标旧引用，旧对象等待最后别名或在途调用完成后停止worker及释放Host连接。失败不修改注册表或目标；媒体→普通、媒体→媒体及普通→媒体均支持，普通FD路径继续实际内核行为。dup2同FD只验证存在、不改变CLOEXEC；dup3同FD/非O_CLOEXEC flag返回EINVAL，非法FD返回EBADF；新增别名需预留128项预算，满时返回EMFILE而保留目标，覆盖既有媒体别名不需要额外槽。dup/F_DUPFD/F_DUPFD_CLOEXEC同步到同一fork门，继承逻辑FD仍拒绝消费。合同核对[Linux v6.12原子FD替换实现](https://github.com/torvalds/linux/blob/v6.12/fs/file.c)；此来源不用于声称目标设备内核版本或raw syscall已被拦截。

主机mock覆盖：普通FD被媒体别名替换、媒体对象被另一媒体替换并释放、普通FD覆盖媒体后不再执行虚拟ioctl、两种CLOEXEC行为、同FD、非法源/flag、128别名满额与既有别名覆盖、失败保留目标、关闭源后继续使用队列。原有混合poll、负PTS、续期、EOS/LAST、fork拒绝及释放/重分配仍通过；这些检查不声明硬件或完整多线程FD竞态覆盖。直接系统调用、SCM_RIGHTS、exec继承和epoll保持原有不支持边界。

最终真机自编译stateful消费者在真实Host首帧到达并配置16个输入/6个捕获映射后，dup2到普通FD，关闭原描述符，再dup3到另一个尚未开codec的媒体对象并关闭中间FD。被覆盖对象释放有独立零调用计时摘要，实际Host解码会话继续；随后通过新FD取得源30秒起120帧，在途停止两队列并保留映射恢复至40秒段，取得300帧及LAST。输出dup2=1、dup3=1、sourceClosed=1、cloexec=1；两段PTS30000000..31983333及40000000..44983333微秒，相邻重复/倒退0，旧槽/旧段帧0、初始SOURCE_CHANGE一次。两次真实c2.qti.avc.decoder.low_latency均hardware=true，分别276/318帧包含预滚及背压，均peer_closed；别名替换没有额外创建硬解会话。

两段3840×2160首帧Y平面各8294400像素，与既有30秒/40秒FFmpeg软件参考逐字节一致。墙钟3.611149及4.029248秒只保存功能样本，不作为GPU帧率或独立性能对照；没有新增GPU窗口、实际Surface或头显证据。源码通过AArch64构建（共享GPU探针头保留原有三处unused警告）、诊断库与主机客户端-Werror、Python/Bash检查及TODO校验。

原始结果位于不入库tmp/v4l2-posix/device-aliases-final，含stateful.log、两张PGM、Host事件及热状态；设备临时消费者、库和产物已精确清理，Host会话均结束。复现入口为[模块指南](../../../native/v4l2-codec/README.md)中的stateful --restart --aliases。本轮补齐同进程FD替换，仍是显式诊断入口；完整标准设备/跨进程中介、动态格式、完整seek与Chromium SharedImage/GPU前置条件继续开放，P6-019与P6.3-010未完成。

---

[前篇：标准硬解、队列与缓冲传输（1）](video.md)
