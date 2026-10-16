# LibreOffice 启动和共包约束

三个入口共用`libreoffice-fresh`，受控包装选择GTK3/Wayland并执行原始`/usr/bin/libreoffice`。

|入口|包装|上游参数|
|---|---|---|
|Writer|`/usr/local/bin/lowriter`|`--writer`|
|Calc|`/usr/local/bin/localc`|`--calc`|
|Impress|`/usr/local/bin/loimpress`|`--impress`|

初始化、Java环境和退出码重启由原始启动链处理。Android拒绝/proc或namespace访问时保留错误，不直接调用soffice.bin绕过，不替换bubblewrap。只有真实上游入口存在时提供包装。

受限的`/proc/version`不能代表procfs未挂载；源码配方对真实`/proc`执行statfs并检查procfs类型，失败仍退出1。只替换oosplash，保留原初始化、单实例、信号和重启语义；详见[补丁及检查](patches/README.md)。

三个入口共用进程/软件包；卸载任一入口影响整个套件，用户文档保留。包与入口见[配方](app.json)。
