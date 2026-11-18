# GIMP 图像加载

GIMP保持上游应用二进制；PNG/SVG使用公共Glycin AndroidIsolated后端，其它格式保留上游loader保护。客户端只准备Wayland和D-Bus会话，不替换bubblewrap、不丢弃namespace或seccomp参数。隔离及接收校验由公共后端承担，父子窗口关系由共享协议与呈现层承担，不添加GIMP名称特判。

入口与供给见[配方](app.json)及[启动说明](launch.md)。

GIMP 的初始尺寸和对话框行为在 `app.json` 的 `guestSetup.gimp` 配置。RootfsManager 对匹配上游默认布局的系统 sessionrc 应用 1720×976 初始尺寸。个人 sessionrc 记录用户尺寸并优先读取。

系统 gimprc 未声明 `dock-window-hint` 时，RootfsManager 写入配方的 `keep-above`，使 GIMP 在对话框显示前声明父窗口。明确的系统和个人配置优先。共享窗口协议处理实际父子关系。
