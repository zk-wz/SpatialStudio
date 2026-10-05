# LibreOffice 套件与启动适配

Writer、Calc、Impress共用一个安装包，卸载任一入口会移除整个套件。
启动需要绕过oosplash的受限系统读取、选择GTK3/Wayland，并有限处理首次启动的退出码81。

包装行为和共包约束见 [启动说明](launch.md)，各入口及包事务见 [配方](app.json)。
