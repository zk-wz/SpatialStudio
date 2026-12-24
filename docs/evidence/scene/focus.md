# 模态窗口和附件焦点

[沉浸空间的绘制与层序](README.md)

## Full模态附件本体选中修订

2026-11-18用户报告：Full系统播放器点击选择文件后，播放器本体不能点击选中，只能点击弹出的文件面板。事实来自用户操作反馈；本轮未启动应用、开窗、截图或执行主机/设备测试，不宣称已复现或解决原故障。

源码因果链为MediaPlayerContent的选视频/字幕→FileManagerSubwindow的focusable=true→WorkspaceSpatialPopup映射modal→ShellComponents将整个BODY改VISUAL_ONLY→ModelWindow正文命中谓词关闭。播放器更多使用focusable=false，不触发此链；问题不属于视频解码、文件授权或PRoot。按[正式设计§8](../../design/desktop/shell/attachments.md#components)和[Plan](../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md)，中央BODY新增FOCUS_ONLY保留原真实命中及遮挡裁剪，Host鼠标/空间输入只激活所属family，并用原CONTENT_HOST捕获消费完整手势；Guest截图源窗复用CONTENT_LINUX捕获但不发送Guest事件。更深模态阻挡的截图编辑器/翻译父面板沿同一选择路径；切换、取消和退役配对清理，模态关闭也不把已经按住的选中手势转成正文点击。正文操作、拖缩、就绪、最小化、真实像素、文件路径和权限等检查保持，仅按用户指定范围分离模态正文限制与本体选中。

静态盘点如下，同源不等于每个入口均已有真机故障证据，公共修订的实际效果仍待用户验证。

| 窗口/应用 | 触发入口 | 源码依据与边界 |
|---|---|---|
| SpatialStudio播放器 | 选视频、选字幕 | MediaPlayerContent→FileManagerSubwindow，用户报告选文件故障；两入口共用 |
| 内置文件管理器 | 打开方式、新建文件夹/文件、重命名、删除确认 | FileManagerBody两处FileManagerSubwindow；均focusable=true |
| 共用文件浏览器 | 快捷访问/右键菜单 | FileManagerPanel的FileManagerMenu默认focusable=true；点击外部按原规则关闭菜单，原故障只存在菜单展开期 |
| 截图贴图及截图编辑源窗 | 保存图片 | ScreenshotSavePanel→FileManagerSubwindow；截图编辑覆层占满源窗时，实际命中的是被保存窗阻挡的父附件，同样只选中 |
| 附属/独立翻译 | 源语言、目标语言下拉菜单 | TranslationLanguageDropdown→FileManagerMenu默认focusable=true；普通翻译面板不因此成为模态 |
| 管理首页/应用中心/设置 | 退出Full确认、附加环境能力安装、重下、包锁修复、环境更新/失败恢复、快捷键录制、资源缓存释放确认 | WorkspaceAlertDialog→modal ModelPanel；仅相应对话框展开期间 |

FileTextMenu明确focusable=false，播放器更多也为false，不属于同源模态问题。Linux应用自身打开/保存对话框走Wayland父子和modal协议；native pointer_focus_at可阻止Guest正文操作，但Host的窗口选中仍先于Guest投递，不经上述Host附件关闭BODY命中路径。因此不能据本次源码盘点声称Firefox、LibreOffice等都有同样选中故障；本轮未逐应用运行验证。

工程保持Spatial BOM6.1.9，无项目.pico-env.json，本轮没有查询未对齐的知识图。网页读取失败后一次直接HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[3D基础交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)成功；索引当前标6.2，交互资料仅支持CollisionComponent与InteractableComponent的通用边界，不能证明固定SDK或当前固件的运行效果。本轮未新增SDK接口、依赖、窗口或布局。

最终Debug、窗口模块规格源码编译和模块边界317任务通过，未执行单测；已用install-linux.sh --configuration Debug --no-launch保留数据仅安装成功，未启动应用，Android Release不在范围。用户手测：Full播放器打开选择文件，切去另一窗后点击播放器露出画面，应立即选中并提升播放器及文件面板，文件选择保持；本次点击不播放/暂停、不改变进度，不向正文编辑目标送事件。按住本体移到文件面板再松开不能误选文件；取消/Back后普通正文操作恢复。选字幕、独立贴图保存、文件管理确认和翻译语言菜单作为同源检查，均未标设备Gate通过。

## Full模态附件打开时主窗拖缩静态交付

2026-11-18用户报告附加窗口打开后主窗正文可选中，底部标题和缩放角仍不能操作，无法拖动整窗。源码显示模态同时关闭了外壳命中、标题接近、原生手势准入和管理成员提交。

主窗标题、收起细柄和四角在模态期间复用原命中与捕获，鼠标经过正文到标题的缝隙继续保持接近。已打开的附件沿既有所属窗口锚点随移动或重新定位。正文依旧只选中，底栏动作按钮与被阻挡的附属工具仍受模态约束。管理拖缩复用原候选和提交，只允许保持可见且可交互的手势主窗携带自身的附加模态窗口。其它受影响窗口的模态、独立从属窗口和原事务检查仍然生效。截图源尺寸变化沿原规则结束截图。详见[正式设计](../../design/desktop/shell/attachments.md#components)和[实施Plan](../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md#模态附件打开时移动和缩放主窗)。

Debug、窗口模块规格源码编译及模块边界共317任务通过，244项TODO与差异静态检查通过。Debug已保留数据仅安装，单测和设备运行未执行。待头显手测播放器选文件及字幕时，点击标题选中，按住标题或细柄移动整组，拖角完成一次真实缩放，然后继续使用原文件选择窗。管理成员如有其它受影响的模态窗口，确认原事务仍有约束。截图移动与源尺寸变化依照各自原来的生命周期。

## Full移动主窗时附加窗口的组内层序

2026-11-18用户反馈打开文件选择窗后，拖动主窗经常会遮住选择窗。现场事实来自用户。源码显示正文与附件已共享窗口组排序，附件在正文之上，但组内仅有小于0.4米的固定偏置。实际叶中心分离时，应用和PICO运行时使用的前向样本差可改变两叶相对排序。还有两处静态缺口。缩放灰色预览优先级高于业务附件。SDK附件挂载更新可能晚于显示循环设置的绘制偏置。没有设备同步采样证明三者各自贡献了多少。

沿原ModelWindowLayers按实际叶中心间距分配组内排序余量，并扩大跨窗口组及半槽过渡间隔。灰色预览改到附件下方。晚发生的附件变换发布后重同步同一批真实几何的排序和命中。保留原附件锚点、命中优先级与外部窗口组层序。锁定的PICO SDK 6.1.9公开接口说明距离偏置只影响排序，实际投影依据来自已有固件静态记录。在线中文索引当前为6.2。本轮无SDK升级、私有接口或新输入面。见[SDK接口](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)及[排序推导](../../research/workspace/full-stage-window-stacking.md#默认排序修订)。

头显待验。打开播放器选择文件，保持与正文重叠，拖标题横移并快速转头。选择窗应持续在主窗前方，停止移动后可直接点击文件列表，露出的主窗仍可选中。可在缩放恢复后检查附件仍在正文上方。切换其它窗口时保持所在窗口组的原有外部层序。

Debug、窗口规格源码编译和模块边界317任务通过，244项TODO和差异静态通过，已保留数据仅安装。单测和头显交互未执行。构建时将手势会话的两处旧关节录制调用接到工作区已有的手指伸展值接口，该接线仅做编译核对。

---

[前篇：控件颜色、过渡与排序](visibility.md)
