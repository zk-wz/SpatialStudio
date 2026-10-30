# Tabby desktop 启动与许可

适用官方1.0.238 ARM64 DEB，包SHA-256为a79e381455b8e1d9f4e253aa342323e2eb4d33ea204e7ec2d51dcd9dc7a137d0。上游desktop直接执行`/opt/Tabby/tabby --no-sandbox %U`，本环境不提供X11显示；仅对本入口补充原生Wayland与既有ANGLE/GLES选项，禁用尚不适用的Electron Vulkan后端，不禁用图形加速。

[精确文本补丁](desktop-wayland-license.json)只修改`usr/share/applications/tabby.desktop`，以注释附带[固定上游MIT版权与许可](https://github.com/Eugeny/tabby/blob/v1.0.238/LICENSE)。厂商DEB未单列Tabby项目LICENSE，故随desktop一起分发完整声明；Electron与Chromium原许可保持。补丁记录原文件、结果及唯一文本片段摘要，由公共binary构建器逐项校验，漂移即拒绝。

`/usr/bin/tabby`由版本锁的commandEntries生成，参数与desktop、APK启动配置一致。主ELF与SSH原生模块保持原样；本适配不由窗口/GPU模块按应用名称特判。上游desktop正式采用匹配的Wayland入口及完整许可后重新评估是否删除对应修订，任何制品变化须提升包修订。


## 修订5的安装默认配置

1.0.238-5保留官方程序、JS和原生模块，只新增包内用户默认配置策略及libalpm安装/升级后钩子。普通用户config.yaml的pluginBlacklist追加serial，用于避免默认配置加载自动执行全设备串口发现；本地终端和SSH保留，硬件串口功能默认关闭。

安装动作使用共享user-defaults.py及版本锁中的userDefaults，脚本hash、固定路径、追加列表与运行依赖均入锁。只改目标列表，保留其它YAML字节，不输出配置内容；标记与配置同目录，已有标记时尊重用户重新启用。异常、歧义、别名目标及不安全路径拒绝自动修改，不吞失败。正式验证见[运行核验](../../../docs/tabby-validation.md)。
