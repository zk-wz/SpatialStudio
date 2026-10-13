# Firefox 启动

[配方](app.json)直接执行Firefox，不设置MOZ_DISABLE_CONTENT_SANDBOX或MOZ_SHM_NO_SEALS，不注入允许Utility外音频解码的偏好。默认保护保持；共享内存源码适配只允许使用真实内核能力，并按[补丁说明](patches/README.md)保持失败关闭与接收检查，底层不兼容保留错误。

PRoot负责正确投递带编号的seccomp SIGSYS并恢复已吞掉陷阱的信号状态，namespace调用须保留真实失败和原始clone标志。进程启用了seccomp或网页能解码，均不能单独证明真实内核namespace隔离；当前新配置可用性、安全、GPU及Release分别确认。
