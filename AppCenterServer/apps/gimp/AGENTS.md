# GIMP 图像加载适配

GIMP使用的Glycin图像加载器调用bubblewrap创建隔离环境，而PRoot无法执行所需unshare。
因此需要受控加载器兼容和启动环境，不修改GIMP本体源码。

兼容边界见 [启动说明](launch.md)，实际启动argv见 [配方](app.json)。
