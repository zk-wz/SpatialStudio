# Chromium 启动配置

配方入口为 `/usr/bin/chromium`，保留已编译包。客户端受管启动配置提供：

|参数|目的|
|---|---|
|`--ozone-platform=wayland`|选择原生Wayland后端|
|`--no-sandbox`、`--disable-gpu-sandbox`|处理PRoot无法提供setuid/user-namespace沙箱的执行边界|
|`--use-gl=angle`、`--use-angle=opengles`|经ANGLE的OpenGLES实现接入受管图形环境|
|`--disable-features=Vulkan`|禁用浏览器自身Vulkan特性|
|`--ignore-gpu-blocklist`|允许受管图形实现被选择|

发行版 `/usr/bin/chromium` 脚本从受管 `/etc/chromium-flags.conf` 读取参数，
客户端不重复追加相同GL参数；直接ELF入口才需要argv注入。
软件版本升级时检查发行版脚本是否仍读取该配置及参数是否仍有效。
安装/卸载保持标准包事务，相关身份及入口在 [app.json](app.json)。
