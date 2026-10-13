# GIMP 图像加载与启动

配方使用`/usr/local/bin/gimp --no-splash`，包装执行包内`/usr/bin/gimp`，选择Wayland并在缺少D-Bus会话时使用dbus-run-session。包内二进制与签名保持。

当前PNG/SVG通过公共Glycin AndroidIsolated后端进入宿主真实隔离进程，使用有界字节与封印FD协议；其它格式保留上游loader及bubblewrap保护。客户端不写入direct-exec替代程序，不按GIMP名称绕过隔离。后端机制与供给边界见[公共后端](../glycin/patches/README.md)。

PRoot路径/身份虚拟化不能提供真正的namespace。输入输出和保护校验失败须保留。窗口关系由共享平台承接真实协议，不根据应用名称推断或添加专属父子关系。入口与事务见[配方](app.json)。

GIMP3.2.6系统gimprc的原厂摘要匹配时，客户端RootfsManager采用上游`(dock-window-hint keep-above)`默认选项，使对话框工厂在显示前声明已知父窗口；GTK的无父对话框焦点补偿不再承担正常新建流程。只原子调整系统默认，个人gimprc优先，定制系统配置保留；浮动工具窗口同属此上游策略。保持应用二进制及保护，共享平台继续处理真实协议与迟到关系，不按应用名称猜测父窗口。
