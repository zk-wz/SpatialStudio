# GIMP 图像加载

GIMP保持上游应用二进制；PNG/SVG使用公共Glycin AndroidIsolated后端，其它格式保留上游loader保护。客户端只准备Wayland和D-Bus会话，不替换bubblewrap、不丢弃namespace或seccomp参数。隔离及接收校验由公共后端承担，父子窗口关系由共享协议与呈现层承担，不添加GIMP名称特判。

入口与供给见[配方](app.json)及[启动说明](launch.md)。

没有个人sessionrc的新配置首次单窗口尺寸由客户端RootfsManager采用GIMP上游系统sessionrc配置，只有原厂默认配置被调整；个人会话文件仍优先并记忆用户调整。卸载重装保留HOME和旧尺寸，排查时应核对实际个人配置；用户要求调整已有尺寸时保留其余设置并验证启动效果。此项是默认布局配置，不是PRoot兼容绕过或Host按应用名强制resize。

GIMP3.2.6系统gimprc的原厂摘要匹配时，客户端RootfsManager采用上游`(dock-window-hint keep-above)`默认选项，使对话框工厂在显示前声明已知父窗口；GTK的无父对话框焦点补偿不再承担正常新建流程。只原子调整系统默认，个人gimprc优先，定制系统配置保留；浮动工具窗口同属此上游策略。保持应用二进制及保护，共享平台继续处理真实协议与迟到关系，不按应用名称猜测父窗口。
