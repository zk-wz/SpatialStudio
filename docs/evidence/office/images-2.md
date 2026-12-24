# GIMP、PNG 与文件浏览（2）

[办公、文献与桌面工具](README.md)

## GIMP 新建图像对话框的迟到父子关系

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0，GIMP3.2.6-2、GTK3.24.52。本项只处理文件→新建的父子呈现；其它GIMP功能沿用管理员已确认范围，不新增图标或性能问题。本轮使用Debug，Android Release不在范围。

共享层仍支持迟到的真实父关系。窗口模型分开保存协议parent_id与实际presentation_parent_id，以presentation_revision处理迁移；目标根合成帧成功后退役旧显示端点，不关闭Guest对象或启动窗口丢失恢复。2026-10-08的63项模型、64项Host窗口JVM及单轮设父/换父/清父、resize/recreate实际像素通过；GIMP新建表单迁入主窗及一次取消后主窗保持出图也通过。这证明收到父关系后的迁移有效，不能证明对话框从未独立显示。固定[Wayland协议](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)允许映射后修改父关系，共享支持不能撤回。

本次核对设备libspatial_native.so与既有Debug构建摘要一致，已包含presentation_migrated实现；正常应用中心入口启动GIMP一次，按实际截图操作文件→新建，产生一个新建对话框。03:05:03.389 UTC创建，03:05:03.472独立容器打开，03:05:03.516映射；03:05:10.972才收到准确window_parent，03:05:10.975嵌入迁移完成，03:05:10.977旧容器退役。约7.5秒内合成器仍处理475帧，最大单帧27.846毫秒、相邻帧日志最大间隔111毫秒，没有render_failed；不是合成线程整体阻塞。2150×1266主Surface实际截图确认表单最终合入，实时Surface列表无独立新建对话框。原始证据在tmp/gimp-parent-regression/native-version.json、collect-created-dialog.txt指向的20261009-120507-428156-collect及20261009-120501-981898-capture。

第二个原因是应用未在显示前声明已知关系。[GIMP3.2.6对话框工厂](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/widgets/gimpdialogfactory.c)持有调用方传入的父窗口，但Linux分支只有dock_window_hint为KEEP_ABOVE时才设置transient_for；[配置默认值](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/config/gimpguiconfig.c)是UTILITY。当前个人及系统gimprc均无显式覆盖，因此走漏报已知父关系的默认路径；新建构造函数本身未提前显示顶层。[GTK3.24.52 Wayland实现](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkwindow-wayland.c)先把无父GtkDialog登记为orphan，收到非对话框窗口的focused configure后才补其父关系，因此等待长度取决于实际焦点事件，而非固定超时。以上固定版本上游源码访问日期2026-10-09。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：支持真实父子合成及独立端点退役 | 关系收到后5毫秒内完成嵌入及退役 |
| PRoot | 不改：未涉及调用、权限或路径失败 | 实际父关系正常通过Wayland到达 |
| Linux公共环境 | 不改：保留GTK的无父对话框焦点补偿 | GIMP持有准确父窗口却未提前声明 |
| 共享平台 | 不改：保留已生效的迟到父关系迁移 | 本次部署摘要及迁移时序均确认有效 |
| 应用自身 | 修复：采用上游窗口策略使已知父关系提前声明 | 保持在上方策略调用transient_for |

客户端RootfsManager对固定原厂系统etc/gimp/3.0/gimprc采用上游(dock-window-hint keep-above)默认选项，在GUI准备和会话启动持有本树使用权时原子发布。原包配置37763字节，SHA-256为e199a8c38fa877e6a0bea9e46d61ac8032740c287d7bbfc7cd8ea2bb7d217232；只采用完全匹配的普通文件，读取上限64KiB。定制系统配置和全部个人gimprc/sessionrc保持，个人偏好仍优先；既有系统sessionrc的首次尺寸配置独立保留。此选项也作用于GIMP浮动工具窗口的上层策略，不改变其它应用、隔离或PRoot，不用标题、PID、应用名称或等待时间猜测父关系，应用二进制保持上游。

最终Debug客户端清单1.0.16、APK SHA-256为079e0c284c266cfd80c1561fe3ad210ed324e3ae53f2fc046fc38bbd41d47867，设备已安装制品摘要完全一致。同签名覆盖安装未清数据；rootfs-manager的42项测试通过，包含定制系统及个人配置保留。本项交付沿用已安装APK与已签分发来源匹配的guest-base摘要9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db，目录来源vscode-cli-clean-r7-20261008；底座、注册表、目录及合集匹配校验全部保留，未把尚无匹配供给的新生成底座混入此包，开发目录原生成文件完整保留。系统gimprc采用后摘要c36c6c9be20583299603b0e9540f6e6a9aa069cb5f146d83d5902d45c9672491，当前个人配置无窗口策略覆盖，原尺寸2150×1266保持。

通过正常应用中心入口启动、按实际截图点击文件→新建，唯一新建对话框03:27:03.701747 UTC声明准确父WindowId，03:27:03.747首次映射，父声明提前约45毫秒；全程没有该子WindowId的container_opened，未经过独立显示或迟到迁移。主Surface的2150×1266实际截图已查看，表单直接显示在主窗中，实时Surface列表只有GIMP主窗及其它会话窗口。一次点击取消后03:27:59.503 Guest正常销毁子窗，主Surface继续有效并恢复编辑界面，实际截图已查看；随后正常关闭本轮自有GIMP，未关闭其它会话的Chromium窗口。本轮一次最小复现、一次有效新建复验；复验启动曾被同摘要APK再次覆盖安装中断，只恢复启动补齐操作，没有重复新建或全套矩阵。

最终证据为tmp/gimp-parent-regression/final-result.json、build-result.json、installed-apk.json、default-adoption.json、final-dialog.png、final-cancel.png及20261009-122813-134019-collect。原故障在上述固定版本及默认配置下通过，I06标已解决，不补记整个应用审核或无关Gate通过。用户以后显式改回其它窗口策略时其个人配置仍优先；共享迟到关系支持保持。PixelCopy只证明实际Android Surface，不能证明PICO最终光学合成。

---

[前篇：GIMP、PNG 与文件浏览（1）](images.md) · [后篇：Typora、PDF 与 Zotero 窗口（1）](readers.md)
