# LibreOffice 启动和共包约束

三个入口共用 `libreoffice-fresh`：

|入口|受控包装|传给soffice.bin的参数|
|---|---|---|
|Writer|`/usr/local/bin/lowriter`|`--writer`|
|Calc|`/usr/local/bin/localc`|`--calc`|
|Impress|`/usr/local/bin/loimpress`|`--impress`|

包装直接调用 `/usr/lib/libreoffice/program/soffice.bin`，避免oosplash读取受限的
`/proc/version`。启动环境默认 `GDK_BACKEND=wayland`、`SAL_USE_VCLPLUGIN=gtk3`。
首次初始化若返回81，最多再执行一次；其它退出码直接返回，不无限重启。

只在真实soffice.bin存在时提供这些包装。升级时核对后端、包装目标及退出码含义。
三个入口共用进程/软件包；安装按套件处理，卸载任一入口影响全部三个入口，用户文档保留。
具体包目标和入口身份见 [app.json](app.json)。
