# LibreOffice 共包启动

三个入口共用libreoffice-fresh，通过lowriter/localc/loimpress传递上游对应参数，选择GTK3/Wayland；包装执行原始`/usr/bin/libreoffice`，保留oosplash初始化及上游退出码处理。不得直接soffice.bin来绕过/proc检查，不替换Glycin沙箱。

入口、共包卸载边界见[启动说明](launch.md)及[配方](app.json)。
