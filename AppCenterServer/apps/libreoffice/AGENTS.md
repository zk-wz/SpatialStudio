# LibreOffice 共包启动

三个入口共用libreoffice-fresh，通过lowriter/localc/loimpress传递上游对应参数，选择GTK3/Wayland；包装执行原始`/usr/bin/libreoffice`，保留oosplash初始化及上游退出码处理。不得直接soffice.bin来绕过/proc检查，不替换Glycin沙箱。

当前源码配方只替换同版本上游oosplash的procfs挂载检查；其余启动功能、主程序和资源保持官方包。检查真实文件系统类型，不从受限节点推断挂载，不在PRoot伪造权限；补丁及撤除条件见[启动器补丁](patches/README.md)。

入口、共包卸载边界见[启动说明](launch.md)及[配方](app.json)。
