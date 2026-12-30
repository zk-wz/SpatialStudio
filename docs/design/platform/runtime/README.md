# Linux 运行底座（Spatial Runtime）

[运行环境、应用与交付](../README.md)

[四层架构](../../ARCHITECTURE.md)中的 Linux 运行底座（Spatial Runtime，SRT）处理 ARM64 程序装载、系统调用、身份与文件系统；同层的空间能力底座（PICO Spatial SDK）负责容器和空间输入。两者不以对方的临时对象代替会话、进程或窗口身份。

## [运行边界、进程与兼容实验](execution.md)

- [入口和边界](execution.md#入口和边界)
- [Windows 应用与 Proton](execution.md#windows-应用与-proton)
- [并发执行](execution.md#并发执行)
- [运行与退出](execution.md#运行与退出)
- [运行时的所有权与交接](execution.md#运行时的所有权与交接)
- [验收](execution.md#验收)
- [当前实现](execution.md#当前实现)
- [内存策略查询](execution.md#内存策略查询)
- [应用兼容对照](execution.md#应用兼容对照)
- [子进程与加载器](execution.md#子进程与加载器)
- [图形实验](execution.md#图形实验)
- [本地通信路径](execution.md#本地通信路径)
- [信号处理期间的文件访问](execution.md#信号处理期间的文件访问)

## [产品路线、文件系统与用户身份](identity.md)

- [产品路线](identity.md#产品路线)
- [文件系统语义](identity.md#文件系统语义)
- [已安装的硬链接](identity.md#已安装的硬链接)
- [临时文件发布](identity.md#临时文件发布)
- [持久主目录硬链接](identity.md#持久主目录硬链接)
- [会话身份](identity.md#会话身份)
- [启动与会话](identity.md#启动与会话)
- [受管文件身份与原生 sudo](identity.md#受管文件身份与原生-sudo)
- [终端文件身份和重复认证](identity.md#终端文件身份和重复认证)
- [本地通信身份](identity.md#本地通信身份)
- [审计设备](identity.md#审计设备)

## [会话回收、进程间通信与环境更新](lifetime.md)

- [程序执行结果](lifetime.md#程序执行结果)
- [会话收尾](lifetime.md#会话收尾)
- [会话共享内存](lifetime.md#会话共享内存)
- [受限路径打开](lifetime.md#受限路径打开)
- [硬链接并发](lifetime.md#硬链接并发)
- [硬链接中断恢复](lifetime.md#硬链接中断恢复)
- [持续运行](lifetime.md#持续运行)
- [会话消息队列](lifetime.md#会话消息队列)
- [初始信号掩码](lifetime.md#初始信号掩码)
- [会话信号量](lifetime.md#会话信号量)
- [跨挂载名称操作](lifetime.md#跨挂载名称操作)
- [线程身份](lifetime.md#线程身份)
- [标准流与会话记录](lifetime.md#标准流与会话记录)
- [调度栈使用](lifetime.md#调度栈使用)
- [通用环境升级与可选 Wine](lifetime.md#通用环境升级与可选 Wine)
- [Shared Space 环境传输与恢复](lifetime.md#shared-space-环境传输与恢复)
