# Codex 官方桌面应用

[配方](app.json)保留OpenAI官方ARM64 Deb，真实软件包与desktop身份为chatgpt，桌面界面包含Codex。厂商已有命令链接保持，不执行Deb维护钩子；原生Wayland采用ANGLE/GLES，与当前共享图形运行域匹配。

2026-10-15用户明确接受仅关闭本应用Electron图形沙箱；该参数仅存在于本应用图形启动profile，不注入全局环境或Codex命令配置。Android宿主UID和SELinux边界保持，Codex本地命令保护保持原配置，命令隔离失败仍独立维护；不得扩大为关闭Codex命令保护或自动启用全权限。
