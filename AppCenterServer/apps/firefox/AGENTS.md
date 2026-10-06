# Firefox 启动适配

PRoot中的共享内存sealing与内容进程字体访问存在兼容障碍；仅在Firefox的
结构化argv设置MOZ_SHM_NO_SEALS=1和MOZ_DISABLE_CONTENT_SANDBOX=1以适配，
见[配方](app.json)。不修改原包、不扩散到全局guest环境或其它应用。

该配置降低内容进程隔离与共享内存保护，管理员确认该配置下的应用可用性；沙箱安全、GPU和Android Release各自记录。
具体底层原因尚未证明；上游或PRoot修复后必须移除相应变量并重验。
