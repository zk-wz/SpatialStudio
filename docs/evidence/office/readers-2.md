# Typora、PDF 与 Zotero 窗口（2）

[办公、文献与桌面工具](README.md)

## Zotero设置窗父关系迟到

2026-10-30，用户报告Zotero经编辑→设置先独立显示（原包记录10.0.6-1，运行资源版本边界见后续更新漂移记录），约几十秒后才合入主窗。最初诊断复用已有Debug原故障日志；用户随后授权修复，本节后续记录实施、供给与原入口复验。设备与上一节相同，应用审核及Android Release范围不变。

| 原故障事件 | UTC时间 | 含义 |
|---|---|---|
| 设置顶层创建 | 04:18:40.329 | 新建xdg_toplevel |
| 独立容器已打开 | 04:18:40.347 | 此时尚无协议父关系 |
| 设置窗映射 | 04:18:40.396 | 已独立呈现 |
| 主窗变为不可见 | 04:19:10.341907～.342 | PICO状态回调触发visibility与suspension更新 |
| 父关系到达/子窗定位 | 04:19:10.344～.345 | 准确父WindowId第一次出现 |
| 父内迁移完成 | 04:19:10.348 | presentation_migrated，embedded=true |
| 独立容器退役 | 04:19:10.3526 | 没有销毁Guest窗口 |
| 原独立Activity销毁 | 04:19:10.6994 | 宿主端点正常退役完成 |

已验证事实：映射至父关系约29.95秒，父关系收到后约4毫秒完成迁移、约8毫秒发出独立容器退役。不能把这30秒描述成宿主合并算法耗时，也不能把该现象归入前节CPU滚动绘制瓶颈。当前共享策略只有精确xdg_toplevel.set_parent才允许父内合成；缺少关系时独立显示符合现有合同，不能用PID、appId、标题、时间或尺寸猜父窗口。

固定官方10.0.6 ARM64包app/omni.ja的utilities_internal.js中，openPreferences已持有mainWindow并调用mainWindow.openDialog，但features只有chrome,titlebar,centerscreen,resizable=yes，未声明dependent。platform.ini将运行时固定为Gecko140.17.0、SourceStamp bd396a1cf6b78bbba84520688be5dc9118e6bf4f。[该提交的nsAppShellService.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/xpfe/appshell/nsAppShellService.cpp)仅当CHROME_DEPENDENT存在时把调用方作为原生父窗口；[AppWindow.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/xpfe/appshell/AppWindow.cpp)再把父widget交给[nsWindow.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/widget/gtk/nsWindow.cpp)，GTK Dialog有父widget时才设置transient_for。因此JavaScript有opener不等于Wayland已声明父关系；这是创建阶段未取得预期归属的明确源码依据。

[GTK3.24.52的Wayland实现](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkwindow-wayland.c)把无transient的dialog登记为orphan，之后收到非dialog窗口的focused configure才调用update_dialogs补父关系；并非在此处存在固定30秒的合并计时器。下载的当前原始源码确有该分支，SHA-256为57510d508c3871ed00d88f21d235640418630444c31a75dbe2e69f804392ec92；同URL的网页解析缓存未包含该分支，结论采用实际HTTPS原始文件及固定版本，不采用过期网页解析内容。

另发现当前共享实现的激活状态合同缺口：new_toplevel给每个窗口初始设置Activated，SeatHandler.focus_changed只同步剪贴板焦点和日志，handle_focus/ensure_keyboard_focus亦未同步设置或清除各顶层的Activated；sync_suspension后续发送configure时保留旧值。上述原故障恰在主窗隐藏、发送suspension配置后约3毫秒出现父关系，符合GTK把旧Activated当作新focused配置后补关系的机制。但本轮未补采原始configure状态或做受控因果干预，这段“为何恰在30秒后触发”的责任链仍标为源码与时序支持的推断，不将它写成已完成真机因果证明。

| 层级 | 当前判断与后续动作 | 依据/边界 |
|---|---|---|
| 宿主限制 | 已有精确父关系迁移能力，不增加猜测合并 | 收到关系后数毫秒完成 |
| PRoot | 没有本故障路径/权限/停点失败依据，不按应用绕过 | 协议父关系最终正常到达 |
| Linux公共环境 | 保留GTK既有语义，不全局把无父dialog强挂到任意窗口 | orphan补关系依赖focused configure |
| 共享平台 | 已实现Activated随真实焦点同步，客户端实际configure通过下述回归 | 原实现固定初始Activated；原现场协议状态未独立取证 |
| 应用自身 | 由持有准确mainWindow的创建者提前声明依附关系 | 原openPreferences没有dependent，不由合成器猜父关系 |

修复必须分别验证两件事：共享层激活状态正确，且设置窗在首次映射前声明准确父窗口。只修旧Activated可能消除错误触发而仍保留独立设置窗；只改应用flags则不能替代共享激活合同修复。应采用一个有界Debug设置窗原入口复验，证明没有独立container_opened、首次映射前已有准确父关系，以及正常关闭设置不影响原主窗。本轮实现与复验状态按下述记录更新；仅源码或构建通过不能标解决。

脱敏原时序保留于忽略的诊断目录；固定Gecko三个源码文件均由上述SourceStamp原始链接读取，其SHA-256依次为7c36681dd48d1b3c81e46d8a9c60e69b8cf9e4b6f710c3539a278fd997e59304、0874c9e0e3fcaf266f1a0f06fbc30d0cb20bcdedacb396b37b34bcf8074a5163、3cb28cc448c62d4a738d3395d7248781a60fbafc11389d775d3258e7cb312d93。没有记录设置内容、账号或PDF正文；用户后续自行调整的主窗尺寸保持，不用前节采样尺寸覆盖新的用户状态。

2026-10-30修复首轮复验：Debug已同步真实键盘焦点的Activated，并经签名应用中心安装10.0.6-2；设备文件hash确认omni.ja已含dependent。05:29:26.776 UTC设置顶层仍无父创建，16毫秒后打开独立容器，未出现parent事件；该轮未通过，不标已解决。随后一次-purgecaches诊断同样独立显示，但后续核对发现原生更新器已把程序资源改成10.0.7：application.ini的Version=10.0.7、BuildID=20261029202059，omni.ja=d66db21fe8ea8db70a21540b51fe2a8fbbedf5bb237951aa9a332670f73fd5bb，与官方10.0.7归档一致，而pacman仍记录10.0.6-2；因此安装前hash不能证明这两轮打开设置时仍在运行修补资源，不能把结果作为缓存或dependent补丁失效的证据。后续临时元数据探针在写入前因原文件hash不符拒绝，未改设备资源。当前转为官方10.0.7-1锁定供给，并由Gecko包级策略把程序更新交给应用中心，另使用真实适配构建BuildID使已有10.0.7缓存自然失效。

当前修复实现：共享SeatHandler.focus_changed按回调携带的真实surface解析顶层，设置新焦点Activated并清除其它顶层，只在变化时发configure；初始顶层不伪报Activated，回调内不重取Smithay键盘锁。Zotero10.0.7-1在准确openDialog调用上增加dependent，App BuildID=20261030054256使已有资源缓存自然失效；Gecko原生DisableAppUpdate策略只交接程序更新给签名应用中心，保留同步、扩展及其它保护。版本选择提升为1.0.53，旧发布不覆盖。7497个ZIP成员仅目标JS正文变化，主程序与Gecko二进制保持官方；194项供给检查通过（7项环境跳过），更新策略路径与覆盖/链接边界另4项通过。最终Debug原入口与动态复验见下；软件路径、滚动及完整审核独立维护。

最终Debug原入口复验：已同签覆盖安装并经正常应用中心将Zotero与入口包更新为10.0.7-1/1.0.53-1。首次菜单级自动点击未命中设置，第二次菜单级键盘序列又被PICO失焦销毁popup中断，两次均没有设置顶层创建；改为同一菜单内原子发送Up/Enter后，首个实际设置顶层在06:12:51.141 UTC创建并于同一毫秒收到准确主窗父关系，06:12:51.175首次映射，父声明早于映射34毫秒；独立container_opened为0。Surface像素捕获已确认父内设置常规页，临时截图随即删除；使用设置自身Ctrl+W关闭后，仅设置顶层关闭，主窗及1085×1350尺寸保留。运行前后omni.ja、App BuildID、主ELF和更新策略摘要一致；home与文献数据库inode均保留，未卸载或清数据。随后最终共享动态回归66项全部通过，详见下述记录。

最终交付Debug APK SHA-256=1690fafc0df364aaf9203a0a2f55a90b9b1a95fba2814a6aa6c72e402199578c，清单1.0.53，实际签名供给zotero-parent-20261030-r2；Zotero合集639023268字节、SHA-256=1be3ff24b0d5bcb16bb201e5cc0df75064e9b03587f08272f8c1b4381909b329。完整build-linux Debug Gate及673项JVM通过，24个签名合集校验通过；最终一次共享回归使用`scripts/smoke-device-linux.sh --configuration Debug --apk tmp/zotero-fix/final-debug.apk --skip-install --full --quick --loop-count 1`，261.8秒、66项全部通过。新增三项直接读取客户端xdg configure：双窗初始均未激活；分别点击WinA/WinB后仅该窗Activated，另一窗状态清除。Vulkan/Turnip及OpenGL/Zink实际Mesa26.2.2 L1、确定像素、全屏两次状态切换、方向、自主resize无循环、父内单容器、popup/subsurface和正常/强制关闭均通过；末尾再核对安装APK摘要相同，自建探针窗口剩余0，原Zotero主窗保留。

本问题标已解决，P6.3-041-I04滚动与软件路径问题仍开放；旧30秒触发链的具体GTK因果仍保留源码与原时序支持的推断边界。共享既有Gate只在本轮覆盖范围回归，不据此扩大G0～G6、完整应用审核、实体手柄或头显最终体验。Android Release不在本轮范围，没有卸载、清理rootfs/home或修改账号保护。

## Zotero辅助窗口归属复查

2026-10-30，用户确认工具→插件仍作为独立空间窗口显示；此前设置入口通过及66项共享回归仅证明对应覆盖，不能当作统一辅助窗口问题已解决。当前先记录用户现场失败，不关闭用户窗口或重复开窗。固定10.0.7资源显示，该菜单调用Zotero.openInViewer，后者统一调用nsIWindowWatcher.openWindow(null, basicViewer.xhtml, null, chrome,dialog=yes,resizable,centerscreen,menubar,scrollbars, arg)，显式没有父窗口；已安装的设置入口dependent补丁不影响此路径。插件管理器并未实现提前准确父声明，不能把该失败归于用户操作或继续标统一归属已解决。

归属边界已由用户确认：主动新建的主窗口保持独立，设置、插件等明确辅助窗口合入准确父窗。共享Host已有显式父关系合成能力；PRoot没有对应失败依据。GTK最小探针能取得dialog角色，但Gecko分派时gtk_get_current_event为空，不能据此还原来源，已停止此路径并移除临时模块；没有用活动窗口、焦点、PID或时序补猜。责任放在仍持有创建上下文的Gecko运行时。

当前实现为apps/tools/gecko/SpatialWindowContext.sys.mjs共享模块，由厂商与源码构建共用的hash锁定集成器加载。仅对同时声明CHROME_OPENAS_CHROME和CHROME_OPENAS_DIALOG的窗口补CHROME_DEPENDENT；已有父对象优先，缺父时只能使用仍在分派的可信chrome事件所属窗口，经docShell.treeOwner取得原生nsIWebBrowserChrome。事件结束即失效，有界弱引用不保存输入正文；dialog=no主窗、原生取消、异常和模态性保持。Zotero10.0.7-3撤销此前菜单补丁，全部业务界面脚本与官方相同，仅公共启动入口与共享模块变化；App BuildID更新使旧缓存自然失效，包级受管更新策略保留。

主机验证已通过13项运行时边界、5项归档集成及全部200项供给检查（7项环境跳过）。隔离profile原型已证明插件/设置在首映前20/16毫秒声明父，第二主窗独立且其辅助窗归第二主窗；原型使用独立临时数据，后续设备宿主变动结束进程，不能替代最终供给正常profile验收。当前生产模块固定SHA-256=3d1bb5a3ebac0db58a8baa8dc62b152e310890f26f4afad478531b491e4f5951；签名发布及最终Debug原入口验证已完成，当前结果见本节末尾。

适用边界：这是可复用的固定Gecko运行时集成，当前由Zotero供给启用，不是自动修复所有工具包。无类型、无显式父且无有效同步事件来源的窗口仍不可推断归属；未声称任意异步窗口或所有Linux应用已解决。接口与固定版本依据见[集成说明](../../../AppCenterServer/apps/zotero/patches/README.md)。

2026-10-30最终生产模块首轮复验失败：冻结Debug d8138087e78d7a6af7b8ba916c3a17cb0a101de60114940f8e8ac5122530004b及签名供给已构建，隔离资源确认使用03f09模块；Tools→Plugins实际创建独立容器，没有父关系事件。未将该包升级原用户环境，未记解决。原型与生产模块的差异集中于事件监听生命周期，正在最小取证，不覆盖已发布版本。

最小生命周期探针已直接确认生产模块失败原因：Gecko依次发installed、主窗create、domwindowopened，然后发生unload closed=false；监听因此在原界面就绪前被删除，后续插件创建contexts=0。修复使用nsIWindowWatcher标准domwindowclosed通知退役监听，不在初始文档unload清理；新增初始导航与实际关窗两项回归，13项运行时边界及200项供给检查通过（7项环境跳过）。固定nsIWindowWatcher.idl明确通知主题为domwindowopened/domwindowclosed。

修正模块3d1bb5a3ebac0db58a8baa8dc62b152e310890f26f4afad478531b491e4f5951在相同冻结Debug的隔离资源复验通过：插件/设置/第二主窗辅助在首映前30/19/6毫秒声明准确父关系，独立容器均0；第二主窗自身有独立容器，辅助归第二主窗而非第一个。中立辅助窗实际父Surface像素已确认，临时图像立即删除；普通退出后自有诊断窗口0。此模块转入不可变新包10.0.7-3、清单1.0.55及gecko-window-context-20261030-r2，原用户profile最终复验结果见本节末尾。

独立阅读器边界另核对官方10.0.7资源：ReaderWindow使用window.open(reader.xhtml,空名,chrome,resizable)，openMainWindow明确dialog=no；固定SourceStamp的nsWindowWatcher::CalculateChromeFlagsForSystemCaller只在显式dialog或对话框API默认语义下设置OPENAS_DIALOG，普通window.open不会仅因chrome变为辅助窗。源码链接见上述集成说明，取回nsWindowWatcher.cpp SHA-256=bb04061871f9bcdf072579fa1fdf4ef5a4b34e4b9c0247278775f3ab35163656。该核对不替代最终正常入口与头显体验。

最终供给已发布为gecko-window-context-20261030-r2，清单1.0.55、Zotero10.0.7-3与入口包1.0.55-1；24个完整合集、26个入口验签与全部内容校验通过，537个包仅Zotero及入口包变化，rootfs与冻结overlay摘要保持。Zotero合集639024141字节，SHA-256=7c1df66402313e93027cd5b5b9037723a8c406aa9dcc20d7f5bb1a2f6b41571f。正常应用中心refresh/update完成，实际omni.ja=817b09ee35533dbefd0fb563f25ec17be16e2ca4a4c8fbccebd104d89ac7d71a、App BuildID=20261030080328、主ELF与更新策略均和固定供给一致；没有通过调试服务替换原用户程序资源。

本轮构建Debug SHA-256=810fae42d12ed9feba5cad832500b3d356c25f8db4c5e9eda1d481fe2171a725，完整build-linux Gate及682项JVM无失败；其24个DEX和合成器二进制与修正模块隔离用例对应宿主完全相同。设备随后被另一轮Debug换装、原进程结束；最终原菜单验证采用当时实际安装的Debug 3ee244a52d5a97a75b4a0b9ff4660fac6a8602f1376a35f0956d161aabc50527，已冻结副本并核对DEBUGGABLE、清单选择10.0.7-3、合成器SHA-256=59d545f1d3706ab07ec6054baf2a87bf99c63e62fd8860d926183eca817d1ace与已验证版本一致。本轮没有把810f的全部JVM或旧66项矩阵写成对3ee重新执行；最终实际运行结论仅覆盖下述原入口与资源/数据检查。

在正常用户profile经应用中心启动后，原工具→插件实际顶层于09:05:37.982 UTC创建并同毫秒声明准确父关系，09:05:38.007首次映射，提前25毫秒；独立container_opened为0。原编辑→设置实际顶层于09:11:52.015 UTC创建并同毫秒声明父关系，09:11:52.059首次映射，提前44毫秒；独立container_opened为0。两次均捕获父Surface实际像素，分别确认Plugins Manager及设置常规页在原主窗内，临时图像随即在设备和本地删除。两次使用各自Ctrl+W正常关闭，仅对应辅助顶层关闭，原主窗及Surface持续存活，未强制退出用户应用或关闭其它应用窗口。

菜单自动化曾在初始化及popup未就绪时没有创建目标顶层，没有把这些输入未命中记成产品通过或父关系失败；最终用原菜单键盘导航，并在打开编辑菜单后给popup就绪时间，完成实际设置创建。该等待仅在临时验证脚本中，不进入产品父归属逻辑、超时或应用倍率。原主窗从1085px被插件撑宽至1250px，关闭后原生先请求恢复868逻辑宽，最终配置/geometry为927逻辑宽、Host1159px；本轮确认存活与正确归属，不宣称原像素宽度完全恢复，不强行覆盖用户当前尺寸。独立主窗与第二主窗辅助归属仍引用前述同一修正模块的隔离用例，不冒充本次正常profile新建了两个文献主窗。

原菜单验证结束再次核对当前安装APK、程序归档、INI、原ELF与更新策略摘要均相同，home与文献数据库inode保留。GTK临时模块、隔离应用/资源/profile/数据及诊断文件已清理，自有诊断窗口为0；当前真实文献主窗保留。P6.3-041-I05/I06在上述窗口归属范围标已解决；滚动L0/CPU绘制、完整应用与管理员审核、头显体验及任意未声明/异步窗口均未由此判为通过。Android Release不在本轮范围。

---

[前篇：Typora、PDF 与 Zotero 窗口（1）](readers.md) · [后篇：Zotero 登录与浏览器诊断](login.md)
