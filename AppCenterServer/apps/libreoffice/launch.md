# LibreOffice 启动和共包约束

三个入口共用`libreoffice-fresh`，受控包装选择GTK3/Wayland并执行原始`/usr/bin/libreoffice`。

|入口|包装|上游参数|
|---|---|---|
|Writer|`/usr/local/bin/lowriter`|`--writer`|
|Calc|`/usr/local/bin/localc`|`--calc`|
|Impress|`/usr/local/bin/loimpress`|`--impress`|

初始化、Java环境和退出码重启由原始启动链处理。Android拒绝/proc或namespace访问时保留错误，不直接调用soffice.bin绕过，不替换bubblewrap。只有真实上游入口存在时提供包装。

三个入口共用进程/软件包；卸载任一入口影响整个套件，用户文档保留。包与入口见[配方](app.json)。
