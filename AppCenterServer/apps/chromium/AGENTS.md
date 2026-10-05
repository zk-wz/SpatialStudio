# Chromium 启动适配

原包需要通过本地启动配置选择Wayland/Ozone和ANGLE；PRoot无法提供其namespace沙箱，
因此启动参数需明确处理沙箱。保留原包二进制，不对Chromium源码打patch。

参数及加载方式见 [启动说明](launch.md)，应用入口见 [配方](app.json)。
