# 原生实现与跨层交接

[实施计划](README.md) · [跨层交接与回收](../../design/ARCHITECTURE.md#跨层交接与回收) · [何时应移除一层](../../../PHILOSOPHY.md#ask-what-can-disappear)

## 会话和安装

沿用[运行时](../../design/platform/runtime/README.md)和[控制协议](../../../protocol/control-schema/v1.md)的单实例约束。先收敛 Guest 内存访问、信号配置与派生、文件后备映射和 IPC 锁，再让停止程序的期限由会话事件循环推进。Rust 共用消息定义，Host 与 Guest 保留各自的传输责任。用并发注册、子进程、受限下载、组长先退出、超长帧及版本错误区分误放行、超时和真实退出。对照 [Linux flock](https://man7.org/linux/man-pages/man2/flock.2.html)、[clone](https://man7.org/linux/man-pages/man2/clone.2.html) 和 [Rust 指针对齐](https://doc.rust-lang.org/reference/behavior-considered-undefined.html#places-based-on-misaligned-pointers)。

流式解包按任务复用内存，区分在途进度和最终统计；用大文件、权限、硬链接、取消和转码尾部写入结果核实，不能改变基础镜像、安装目录或用户数据。按相同输入比较分配和耗时。

## 图形和输入

从[关闭与拆除](../../engineering/wayland/WINDOWS.md#正常关闭与最终拆除)追踪至实际端点和渲染器，分别验证拒绝后提交、未挂接撤销、隐藏尺寸答复、迟到的销毁与共享客户端。JNI 缩短临界区和重复投递，不改变事件顺序。使用真实 release 回收探针缓冲。用 [Vulkan fence 查询语义](https://docs.vulkan.org/refpages/latest/refpages/source/vkGetFenceStatus.html)与 [EGL 同步文件描述符所有权](https://registry.khronos.org/EGL/extensions/ANDROID/EGL_ANDROID_native_fence_sync.txt)核对失败路径；Rust 控制 Vulkan 复制的资源持有与退役。比较实际上传字节、重试和帧时间，不用孤立 API 耗时代表帧率。

在现有隔离进程按需输出封面，保持剪贴板图片的原尺寸和读取权限。用长宽比、透明像素、无文字图片和重复内容验证解码次数和输出。Glycin 代理按原上限写入封印文件，区分内容拒绝、预算和传输失败。照片环境生成不改。

按[图像操作与边界](../../design/platform/IMAGE-DECODE-REUSE.md#操作与边界)，在相同 ARM64 设备上比较预乘和还原，分别覆盖不透明、透明边缘和半透明图片。按通道穷举颜色和透明度组合，并对照原有 PNG 与 SVG 缩放、封面和剪贴板路径。像素内核的节省单独记录，不外推首帧或整幅解码速度。

## Guest 服务与交付

按[包协议](../../../protocol/package-schema/v5.md)将自有请求、事务、恢复与分页改由 Rust 负责，保留原生 libalpm 和库回调。用临时库、已有请求样本和真实事务核对锁、取消、中断、无变更及受保护文件，不在用户数据库做升级实验。按[输入法设计](../../design/input/UNIFIED-INPUT-METHOD.md)替换两个桥接程序，核对两条总线、焦点代际和提交顺序。媒体和托盘分别检查所有者切换、撤销、控制与图标。诊断编码路径保留原消费者 ABI，用真实消费者核对格式协商和缓冲所有权。

逐项移除被替代实现及其生成入口，联动更新编译输入、快照和最终验包。先验证模块契约，再做 Debug 组合构建、保留数据安装和真机定向验收。设备验证只使用自有测试资源，设备不可用或能力受限时分开记录，不能用宿主结果替代。

## 验收记录

2026-12-30，已完成上述自有实现的迁移、Debug 组合构建和真机保留数据安装。[分项实测](../../evidence/runtime/native-handoff.md)区分产品包、独立 SRT 实验包与 Linux 隔离测试。首次编辑和小文件解包有同输入对照；SRT 路径数据存在同期内核波动，GPU 仅确认原有快速路径和逐窗退出，不能据此推断整机提速。V4L2 仍为诊断入口。
