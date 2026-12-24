# Tabby desktop 启动与许可

适用官方1.0.238 ARM64 DEB，包SHA-256为a79e381455b8e1d9f4e253aa342323e2eb4d33ea204e7ec2d51dcd9dc7a137d0。上游desktop直接执行`/opt/Tabby/tabby --no-sandbox %U`，本环境不提供X11显示。APK普通入口及共享默认已采用ANGLE Vulkan，直接使用Turnip/KGSL；关闭的是Chromium独立的原生Vulkan/Skia功能，不禁用图形加速。[修订 7](../versions/1.0.238-7.json) 的 desktop 和 CLI 均使用 Wayland 与 ANGLE Vulkan，保留 tabby 协议与 URL 参数。

[精确文本补丁](desktop-wayland-vulkan-license.json)只修改`usr/share/applications/tabby.desktop`，以注释附带[固定上游MIT版权与许可](https://github.com/Eugeny/tabby/blob/v1.0.238/LICENSE)。厂商DEB未单列Tabby项目LICENSE，故随desktop一起分发完整声明；Electron与Chromium原许可保持。补丁记录原文件、结果及唯一文本片段摘要，由公共binary构建器逐项校验，漂移即拒绝。

`/usr/bin/tabby`由版本锁的commandEntries生成，参数与desktop、APK启动配置一致。主ELF与SSH原生模块保持原样；本适配不由窗口/GPU模块按应用名称特判。上游desktop正式采用匹配的Wayland入口及完整许可后重新评估是否删除对应修订，任何制品变化须提升包修订。


## 修订5的安装默认配置

1.0.238-5保留官方程序、JS和原生模块，只新增包内用户默认配置策略及libalpm安装/升级后钩子。普通用户config.yaml的pluginBlacklist追加serial，用于避免默认配置加载自动执行全设备串口发现；本地终端和SSH保留，硬件串口功能默认关闭。

安装动作使用共享user-defaults.py及版本锁中的userDefaults，固定路径、追加列表由版本锁声明，脚本随项目维护。只改目标列表，保留其它YAML字节，不输出配置内容；标记与配置同目录，已有标记时尊重用户重新启用。异常、歧义、别名目标及不安全路径拒绝自动修改，不吞失败。正式验证见[运行核验](../../../docs/validation/tabby/README.md)。

## 修订6的图形启动配置

1.0.238-6将desktop与命令入口的ANGLE后端改为Vulkan，当前APK在既有tabby-wayland-unsandboxed-v1的Wayland/既定沙箱范围内修正后端参数。Chromium150的Wayland GBM构建会向ANGLE指定GBM空显示，OpenGLES后端在无DRM render node的KGSL环境初始化失败；ANGLE Vulkan直接使用真实Turnip ICD。只修改启动元数据，官方主ELF、JS、原生模块、用户配置与修订5的一次性serial策略保持；旧修订及其补丁字节保留，不覆盖已签制品。窗口传输路径与应用审核按实际结果独立记录。
