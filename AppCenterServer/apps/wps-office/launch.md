# WPS 启动契约

[修订 1](versions/12.1.2.26885-1.json) 至[修订 3](versions/12.1.2.26885-3.json) 均选择金山办公 ARM64 Deb 12.1.2.26885，保留套件主程序，排除随附协作客户端。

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

主入口按 [app.json](app.json) 中的结构化命令调用 /usr/bin/wps。系统 FreeType 和 libm 处理套件私有库与系统依赖的 ABI 冲突。网络监视组件提供受限 UID 下的接口信息，Qt Fcitx 前端经会话总线接入中文输入。宿主还需支持 SRT 当前进程 exe 路径、配置文件提交以及合成器的相对指针协议。保留 XI2。详见[启动证据](../../../docs/evidence/office/wps.md#wps-启动无窗口)、[输入和云文档](../../../docs/evidence/office/wps.md#wps-输入及云文档)。

[弹窗适配](popup.c)在旧修订 1 由 APK 按需提供。[修订 2](versions/12.1.2.26885-2.json)将其编入套件，安装到 `/usr/lib/wps-office/wps-popup.so`。它使用 Kso Qt 5.12.12 的窗口 API、X11 组和实际父链，分别处理临时浮层和分组对话框。升级时复核 Qt 导出符号、窗口标记、字体下拉滚动、菜单、预览关闭和独立文档窗口。上游能正确声明角色和父窗时移除对应适配。详见[真机记录](../../../docs/evidence/office/wps.md#wps-弹出控件和分组对话框)。

修订 2 和 3 的共用脚本在启动 Xwayland 后、执行厂商命令前设置套件私有预加载路径及输入环境。OTA 按包版本给主入口和四个关联入口提供共用网络观察库和输入前端所需的参数。修订 1 继续使用原有 APK 库路径。

## 新建文稿时的模态窗口

工作台 1.3.0 的公开目录已采用[修订 3 合集](../../bootstrap/gitcode-apps-2026-12-26.json)。本地默认清单不决定公开目录的下载版本。确认新目录后，新安装使用修订 3，已安装的旧包仍按原版本启动。

[修订 3](versions/12.1.2.26885-3.json)由[测试清单 1.0.71](../client-versions/1.0.71.json)选择，保留修订 2 的启动命令和文件关联。[映射适配](modal.c)复用原角色和父链处理，按 Kso Qt 5.12.12 的 activeModalWidget 和 isBlockedByModal 查询当前进程的模态阻塞关系。仅推迟已被阻塞的窗口。收到阻塞窗口的撤销映射或销毁请求后重新判断，若等待窗口自身已撤销则不再映射。此机制不自动回答提示，不调整更新偏好，不跨进程推断模态关系。

厂商升级时需重新核对 libQt5WidgetsKso 导出、Qt XCB 插件的映射与撤销入口，以及文稿首次打开、嵌套对话框和提示关闭后的编辑流程。上游解决阻塞窗口的显示顺序后移除此适配。
