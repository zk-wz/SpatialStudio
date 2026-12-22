# WPS 启动契约

[版本锁](versions/12.1.2.26885-1.json)选择金山办公 ARM64 Deb 12.1.2.26885，保留套件主程序，排除随附协作客户端。

## 包内入口

[包装步骤](../tools/build_vendor.py)保留厂商命令和参数，安装在 /usr/lib/wps-office 下。[共享启动器](../tools/xwayland-launch.py)按需启动套件私有的 rootless X11 显示，复用桌面运行会话，通过 XAUTHORITY 指定本地连接凭据，关闭 X11 TCP。卫星和 Xwayland 随同一包事务安装，独立维护版本。

| desktopId | 上游命令 | 用途 |
|---|---|---|
| wps-office-prometheus.desktop | /usr/bin/wps %F | 唯一应用中心入口 |
| wps-office-wps.desktop | /usr/bin/wps %U | 文字文档和厂商 URI |
| wps-office-et.desktop | /usr/bin/et %F | 表格 |
| wps-office-wpp.desktop | /usr/bin/wpp %F | 演示 |
| wps-office-pdf.desktop | /usr/bin/wpspdf %F | PDF |

其余四项由包内 desktop 保留文件及协议能力，按本地应用处理。共享策略只收录主入口为官方供给。默认关联由 XDG 和用户选择决定。普通卸载使用配方指定的包服务事务。

## 客户端配合

主入口按 [app.json](app.json) 中的结构化命令调用 /usr/bin/wps。系统 FreeType 和 libm 处理套件私有库与系统依赖的 ABI 冲突。网络监视组件提供受限 UID 下的接口信息，Qt Fcitx 前端经会话总线接入中文输入。宿主还需支持 SRT 当前进程 exe 路径、配置文件提交以及合成器的相对指针协议。保留 XI2。详见[启动证据](../../../docs/research/device-validation-phase6.md#wps-启动无窗口)、[输入和云文档](../../../docs/research/device-validation-phase6.md#wps-输入及云文档)。

[弹窗适配](popup.c)由配套 APK 编译并在请求时提供。它使用 Kso Qt 5.12.12 的窗口 API、X11 组和实际父链，分别处理临时浮层和分组对话框。升级时复核 Qt 导出符号、窗口标记、字体下拉滚动、菜单、预览关闭和独立文档窗口。上游能正确声明角色和父窗时移除对应适配。详见[真机记录](../../../docs/research/device-validation-phase6.md#wps-弹出控件和分组对话框)。

Guest 合集提供套件程序、入口脚本和依赖。配套 APK 在启动时准备输入前端和预加载库。从终端直接执行厂商命令时不会自动获得主入口的启动环境。
