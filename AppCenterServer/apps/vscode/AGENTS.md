# VS Code 厂商包封装

[配方](app.json)保留微软ARM64主程序和许可证，不运行Deb维护脚本。[修订8](versions/1.140.0-8.json)维护pacman管理的`/usr/bin/code`，检查CLI脚本的唯一修订特征并保留argv，不比较本地修改后脚本的固定哈希。

当前宿主不能提供Electron原SUID/user namespace隔离；用户已明确接受关闭Electron内部沙箱。GUI结构化入口与包内CLI均传`--no-sandbox`，保持Wayland/ANGLE参数一致；不追加GPU沙箱选项或忽略GPU黑名单，不扩散到其他应用。

[CLI文本补丁](patches/README.md)只将WSL判断改用真实uname信息并补齐三项Chromium参数识别；主ELF和用户配置不改，不伪造/proc版本、跳过root检查或屏蔽未知参数及真实错误。

扩展安装和更新的 GC 参数只作用于原厂校验器子进程，见[辅助程序封装说明](patches/README.md#扩展签名工具)。保留原工具及失败结果，不向 VS Code、终端或 Guest 全局注入该变量。
