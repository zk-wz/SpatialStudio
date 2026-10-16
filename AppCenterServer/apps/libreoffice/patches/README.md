# 启动器挂载检查

`0001-check-proc-filesystem.patch`适用于LibreOffice26.8.0.3的`desktop/unx/source/start.c`。普通Android应用UID无权访问`/proc/version`，但真实procfs已挂载；原检查把单节点权限拒绝误判为未挂载。PRoot不能授予宿主权限，因此修正承担判断的应用启动器。

补丁改用`statfs("/proc")`及`PROC_SUPER_MAGIC`，保留调用失败、类型不符和退出码1，不伪造文件或吞错误。原启动器的Java环境、单实例转发、信号转发、启动图、pagein和正常/崩溃重启保留。源码、补丁和编译脚本摘要由版本锁固定；仅重编`oosplash`，套件主程序及资源来自验签的官方基准包。

`check-source.py`检查原启动协议与补丁适用性，`test-startup-check.py`编译实际检查函数并覆盖有效挂载、缺失、权限拒绝和错误文件系统四项。`compile.sh`链接冻结ARM64依赖并核对交叉编译器版本；挂载检查改变或上游提供等效修复时重新评估并撤除本地补丁。
