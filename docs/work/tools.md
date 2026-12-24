# 文件、剪贴板、截图与翻译

[维护事项](README.md) · [清单格式](../progress/todo-format.md)

> 更新：2026-12-10
> 专题状态：进行中

按实际操作查问题：系统授权、路径与复制粘贴属于共享能力；文件管理器的入口审核分别见[文件工具](apps/files.md)。截图编辑与窗口翻译涉及窗口归属、光标和焦点，需结合[输入](input.md)与[窗口](windows.md)的复验范围。

## 目录访问、文件浏览和剪贴板

- [ ] `P6-005` 剪贴板与文件访问
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：文本剪贴板不记录正文；Linux固定入口访问APK实际有权访问的本机目录，系统授权/拒绝/撤销可见，双向读写/复制/重命名/删除、软链接和会话重启通过；不提升Android权限，受限及只读目录保持实际边界。
  - 进展：2026-12-10｜针对 Linux 复制不写系统剪贴板补充 [Guest→Android 复制桥](../plans/input/GUEST-CLIPBOARD-PLAN.md)，保留反向入口、原始格式及敏感源约束，待手测。2026-10-06 的共享目录双向读写、授权、软链接和重启证据保留。文件复制后多窗 ANR 源自焦点回调 coerceToText 无界读 URI，改为仅取内联文字、64 KiB UTF-8 及复制前限长。354 项 JVM、6 项真机 ClipData 契约和 17.8 秒基础 smoke 通过，未清数据；复制后的实体点击、文件管理器佩戴体验、外接卷与 Release 仍待验。
  - 证据：[应用与窗口真机验证](../evidence/README.md)

- [ ] `P6.1-029` 共用文件浏览与内置文件管理器
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6.1-028
  - 验收：截图保存与播放器选片/字幕调用同一浅色文件组件及依附原窗的SDK空间子窗，独立文件管理器复用相同组件；路径、隐藏文件、类型筛选、创建/复制/移动/重命名/删除确认及默认打开有Debug实际证据，保留数据并说明边界。
  - 进展：2026-11-01｜文件交互与对话框修订已保留数据安装Debug，局部证据保留；用户要求停止追加动态检查，剩余由用户手动确认。
    2026-11-18｜路径栏在本地编辑模式下聚焦即建立连接。Debug 已保留数据仅安装，原操作待复验。见[交付记录](../evidence/input/focus.md#原生窗口与-linux-窗口之间的输入交接)。
    2026-11-18｜修订路径栏候选光标发布。Debug 已保留数据仅安装，显示和选词待手测。见[交付记录](../evidence/input/focus.md#文件管理器路径栏候选未显示)。
  - 证据：[组件接口](../research/apps/shared-file-manager.md)；[最终Debug验证](../evidence/tools/file-2.md#文件管理器指针菜单与多选)

## 截图、编辑与贴图

- [ ] `P6-021` 当前窗口截图编辑、图片剪贴板与空间贴图
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-005
  - 验收：完成当前窗框选/编辑/剪贴板、贴图和可配快捷键；空间保存可选路径文件名且高于控制栏，取消保留稿；最终Debug真机与头显体验通过。
  - 进展：2026-11-18｜用户复验拖框后 F3 仍需补点，贴图偏后。已修订截图原生键盘和贴图接缝，Debug 与静态通过并仅安装，原操作待复验。见[Full Plan](../plans/navigation/FULL-SCREENSHOT-PLAN.md)。
  - 证据：[框选后F3与接缝](../evidence/tools/pin.md#full框选后f3与贴图接缝修订)、[截图关闭恢复焦点](../evidence/tools/pin.md#full关闭截图后恢复源窗焦点)、[全局F3修订](../evidence/tools/pin.md#full空白点击后f3与截图稿全局路由修订)、[框选后本体选中](../evidence/tools/pin.md#full截图框选后本体选中修订)、[普通新窗朝向](../evidence/tools/pin.md#full右侧截图贴图普通新窗朝向修订)、[右侧位置交付](../evidence/tools/pin.md#full截图贴图源窗右侧初始位置静态交付)、[置顶与提示修订](../evidence/tools/pin.md#full贴图默认置顶与复制提示修订)、[Full静态交付](../evidence/tools/pin.md#full截图与独立贴图静态交付)、[截图编辑与空间贴图](../evidence/tools/screenshot.md#原窗截图编辑与独立空间贴图)、[主页面排除与独立浮层](../evidence/tools/screenshot.md#主页面排除截图与选区下方独立工具浮层)、[灰色反馈与快速复制](../evidence/tools/screenshot-2.md#截图模式灰色反馈双击复制与贴图缩放上限)、[浮层定位与命中](../evidence/tools/screenshot-2.md#截图浮层左端锚定与精确拖拽命中)、[尺寸浮层](../evidence/tools/screenshot-2.md#截图尺寸提示覆盖吸附拖拽与编辑)、[提示与原位输入](../evidence/tools/screenshot-2.md#截图提示气泡层级越界与画面内文字输入)、[空间保存与启动回归](../evidence/tools/screenshot-3.md#截图导出响应与空间另存为)、[共享保存组件](../evidence/tools/file.md#共享文件管理组件与默认文件管理器)、[工具栏尺寸](../evidence/tools/screenshot-3.md#截图工具栏适度缩小)、[缩小与提示上移](../evidence/tools/screenshot-3.md#截图工具栏再次缩小与尺寸提示上移)

## 界面语言与附属翻译面板

- [ ] `P6-015` 管理页多语言与Guest跟随系统语言
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：首页/应用中心/窗口管理/下载更新/设置提供中文与英文资源和可扩展翻译入口；设置语言持久保存并即时切换，可恢复跟随系统，所有zh脚本/地区缺省中文，其余英文；Linux GUI/终端独立使用系统语言，UTF-8与子进程继承可观测；主机、Debug及头显/Release范围分别闭合。
  - 进展：2026-10-07｜语言偏好、Android资源与目录翻译已接入；英文搜索占位缩短为Search。主机、附着Compose实际导航/页面/中英切换/偏好重启与Guest系统中文隔离通过，最终Debug基础smoke17.4秒通过，无清数据。系统实际切为英文/繁体、应用自身语言包、头显排版与Release开放；临时语言验证入口已删除。
  - 证据：[语言验证](../evidence/home/manage-2.md#管理页语言与guest系统语言)

- [ ] `P6-034` 内置全局翻译与窗口附属面板
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-021
  - 验收：四组可配置快捷键、仅内容窗的右侧紧凑/垂直居中连续拖拽面板、折角与不遮挡的右缘开关按钮、默认折叠卡片/右侧滚动条/圆角高亮、主面板顶部留白内左分离/右关闭且无按钮专用subwindow及主体无透明扩展、主体内缩放绘制/命中/输入且无独立缩放子窗、以源窗竖直中点上下对称稳定缩放、分离使用系统默认摆放、源应用再次快捷键只复用自己的附属面板或新建自身附属面板、不搜索或修改独立窗及独立会话存活、Alt+2未开则开/已开则关，Alt+1/3/4复用保留尺寸与居中、退出后原生子窗实际脱离才恢复箭头且不需额外点击、朗读/复制、Enter提交/Ctrl+Enter换行、当前选区与框选OCR/按需展开翻译、自动及20种语言、可配置默认方向（缺省中英互译）、三服务选择、Key只做最大输入限制/脱敏安全保存、仅翻译鉴权、设置独立风格锚定下拉并高亮当前值、点外关闭、首帧后滑入及卡片/结果/预览收展动画、图片显式粘贴立即识字/Enter才翻译、识别中及空结果不翻译、空结果显示“未识别到文字”、预览可清除、缩放期真实卸载正文/编辑器/顶部按键/角标/hover及工具栏、单叶纯色面板随真实尺寸变化、最终尺寸帧后重建渐显并恢复工具栏、主窗点击/原生Window失焦取消光标与待请求及取消/销毁隔离在最终Debug真机通过。
  - 进展：2026-12-10｜修正服务卡片内外重复收展和沉浸空间画面提交，改用独立管理样式的语言下拉。Debug、模块边界与样式检查通过，保留数据安装；[点击停顿](../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md#翻译服务卡片收展响应)和选择操作待复验。2026-11-01 最大宽度从 900 改为 450dp，拖动、保存与 SDK 约束统一，保留默认 320dp、高度边界、20° 折角、缩放期卸载与最终帧恢复及 Adaptive。626 项 JVM、Debug 和模块边界通过，保留数据安装且摘要一致；当时未开窗。用户对照确认 0° 同样跳动，原故障未解决。
  - 证据：[宽度减半及全项目整理](../evidence/translation/geometry.md#翻译最大宽度减半与全项目待上传改动整理)；[结束对照并恢复20°](../evidence/translation/geometry.md#平面对照结束与恢复20度折角)；[0度平面对照](../evidence/translation/geometry.md#翻译0度平面对照)；[官方Adaptive纯色与UI卸载](../evidence/translation/geometry.md#官方adaptive缩放期纯色与真实ui卸载)；[官方Adaptive内容尺寸](../evidence/translation/geometry.md#翻译恢复官方adaptive内容尺寸路径)；[目标布局与绘制门控](../evidence/translation/geometry.md#翻译瞬间越界的目标布局与绘制门控)；[左缘固定与证据边界](../evidence/translation/geometry.md#翻译左缘固定要求与定位证据边界)；[原生尺寸统一提交](../evidence/translation/geometry.md#翻译原生窗口尺寸统一提交)；[横向快速缩放串行提交](../evidence/translation/geometry.md#翻译横向快速缩放的串行提交)；[恢复完整UI实时缩放](../evidence/translation/zoom.md#翻译恢复完整ui实时缩放)；[横向左缘原点修订](../evidence/translation/zoom.md#翻译左边缘横向缩放原点一致性)；[纵向停鼠反馈修正](../evidence/translation/zoom.md#翻译纵向停鼠持续增高的边缘约束修正)；[固定输入平面与松手提交（已被用户否决）](../evidence/translation/zoom.md#翻译缩放固定输入平面与松手提交)；[始终垂直居中](../evidence/translation/translation.md#翻译面板缩放始终垂直居中)；[独立窗快捷键与光标](../evidence/translation/translation.md#独立翻译窗口四项快捷键与输入焦点)；[再次呼出与默认摆放](../evidence/translation/translation.md#翻译分离后再次呼出与恢复默认摆放)；[分离初始摆放](../evidence/translation/translation.md#翻译分离窗口相对源窗右侧摆放)；[顶部左右按钮及聚焦失败](../evidence/translation/translation.md#翻译主面板顶部左右按钮)；[独立按钮条与移除扩展](../evidence/translation/translation.md#翻译右上按钮条独立抬高与移除透明扩展)；[主体内缩放](../evidence/translation/translation-2.md#翻译右下缩放输入并入主体)；[顶边齐平](../evidence/translation/translation-2.md#翻译右上凸出区域顶边齐平)；[主体透明扩展与内嵌按键](../evidence/translation/buttons.md#翻译主体扩展透明区与内嵌按键)；[复用/按键/语言](../evidence/translation/buttons.md#翻译快捷键复用贴边按键与语言默认值)；[缩放反馈与控件修正](../evidence/translation/buttons.md#翻译面板缩放反馈与紧凑控件修正)；[紧凑与独立窗口](../evidence/translation/buttons.md#紧凑翻译面板外置按钮与独立窗口)；[折角与侧栏验证](../evidence/translation/buttons.md#翻译面板折角与侧栏跟随)；[原样式与服务验证](../evidence/translation/buttons.md#翻译面板样式与缩放修订)；[实现边界](../research/apps/translation.md)
