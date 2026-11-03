# 真机验证索引

2026-11-03的[Full Stage顶部导航原生组件静态修订](device-validation-phase6.md#full-stage顶部导航原生组件静态修订)：对照SDK TabBar与固件输入分发，修正顶部位置、选中前景及离屏悬停，固定画布避免展开时反复分配显示目标；Debug/模块/规格编译与静态检查通过，已保留数据安装，未启动或测试，黑块/消失及实际动效交用户复验。

2026-11-03的[Full Stage羽化过渡与缩放角接近显示](device-validation-phase6.md#full-stage羽化过渡与缩放角接近显示)：移除左侧操作面板，局部羽化加入双向连续动画，左右缩放角默认隐藏并接入鼠标/授权视线接近判断；Debug、模块、40项JNI及规格编译通过，已保留数据安装且未启动或测试，实际动效、权限和开销交用户手测。

2026-11-03的[Full Stage原生命中平面静态修订](device-validation-phase6.md#full-stage原生命中平面静态修订)：用户要求鼠标悬停就落在A平面，不能在B上点击后改派A。已接入真实Stage碰撞区域差集、停用旧Host代理命中，并移除优先输入改派与聚焦拦截；只向实际命中实体所属UI运输。Debug、规格源码编译、样式/TODO/diff及APK静态检查通过，已保留数据安装；未启动或测试，原生落点、持续出图和开销待用户确认。

2026-11-03的[Full Stage优先点击实际入口静态修订](device-validation-phase6.md#full-stage优先点击实际入口静态修订)：用户确认前版A视觉在前、物理在后仍点到B。已改真实面板/Stage的Initial入口与源局部位置投影，拦截旧来源聚焦及重复指针；保留正确原流，跨附件才路由。本版Debug、规格源码编译和静态检查通过，已保留数据安装；未启动或运行测试，原问题待用户复验。

2026-11-03的[Full Stage优先点击与Host图层静态修订](device-validation-phase6.md#full-stage优先点击与host图层静态修订)：按持久主体优先级捕获完整指针流；公共GPU输出保留当前root、最终Canvas统一羽化/alpha、视频更新通知和附属层序已修订，常驻恢复面板可移动并禁止关闭/最小化。Debug构建、规格源码编译及静态检查通过，已保留数据安装；未启动或运行测试，原故障待用户手动复验。

2026-11-03的[Full Stage八米随帧羽化与Host材质静态修订](device-validation-phase6.md#full-stage八米随帧羽化与host材质静态修订)：最远统一8米，羽化随显示帧请求并保留30帧更新窗口；Host正文/附件改用独立Stage VideoMaterial显示，SDK保留输入，最高主体统一depthTest。Debug/模块/JNI、规格源码编译及静态检查通过，已保留数据安装；没有启动或运行测试，图像、输入、视频与性能待手测。

2026-11-03的[Full Stage轮廓模糊与Host羽化静态修订](device-validation-phase6.md#full-stage轮廓模糊与host羽化静态修订)：单圆已换GPU整组轮廓扩边/模糊，急停移除欠阻尼回拉，Host真实离屏层用SDK6.1.9 internal适配器屏蔽系统额外羽化。Debug/模块/JNI、更新运动/投影规格源码编译及静态检查通过，已保留数据安装，未启动或运行测试；原生停止常数和实际图像/输入/性能仍待确认。

2026-11-03的[Full Stage主体优先级与整组羽化静态修订](device-validation-phase6.md#full-stage主体优先级与整组羽化静态修订)：持久family排序、正文和全部附件共享圆、最小半径及按事件失效已接入，点击拖动柄即激活；首页按水平朝向眼睛高度生成，手势径向采用恢复的固件默认增益。Debug/模块、7项新规格源码编译及样式/Rust格式通过，保留数据安装，未启动或运行测试，实际观感/输入/性能待用户确认。

2026-11-03的[Full Stage球面与视线投影静态修订](device-validation-phase6.md#full-stage鼠标球面与视线投影静态修订)：鼠标固定半径拖动、前方遮挡者羽化识别、圆覆盖及缩放灰底已修订；距离补偿使用固定基准平方根近似，固件最终函数未恢复。Debug/模块及8项新规格源码编译通过并保留数据安装，未启动或运行测试，实际效果待用户确认。

2026-11-03的[Full Stage遮挡与定位静态修订](device-validation-phase6.md#full-stage遮挡卡顿的用户反馈与静态边界)：已实施5Hz后台关系、整窗渐隐/宽软圆、父子同组排除及缓存呈现，拖放11m、首页按头显位姿居前生成。Debug/模块与测试源码编译通过，新增3项规格未执行；最终Debug已保留数据仅安装，未启动或运行测试，实际性能和观感待用户确认。

2026-11-02的[Full Stage惯性与Host缩放适配](device-validation-phase6.md#full-stage拖动随动与缩放透明修订)：保留移动随动并增加停止阻尼，Host按实际像素预算/密度保持空间尺寸与正文状态；首页、内置文件管理器和播放器的显隐、最终尺寸帧及恢复点击定向通过，顶部标签112→160→112、终端两角标启用；17项JVM及Debug/模块/样式检查通过，最终Debug已保留数据安装。用户现已停止动态测试，后续仅静态；最终头显手感及立体命中未验收。

2026-11-02的[沉浸工作区静态构建与仅安装](device-validation-phase6.md#沉浸工作区组件静态构建与仅安装)：确认式Shared/Full切换、统一模型窗口、两下角缩放、局部遮挡与可见片命中、常用Host/附属面板已实现；Debug及模块/样式静态检查通过，最终Debug已保留数据仅安装并核对已安装摘要一致。未启动应用或测试，旧Demo证据不继承本版；受控工作流总Gate因行为证据缺失保持blocked，待用户手测，见[组件说明](immersive-workspace.md)。

2026-11-01的[全沉浸模型Demo结束结论](device-validation-phase6.md#全沉浸模型demo结束与最终结论)：纯DefaultStage直接显示Linux，零源PICO窗口/SurfaceView；两步位置变换修复移动、缩放后的映射，用户确认点击正常。Mousepad及About依附父窗已有实图与拓扑；启动面板由用户打开4个独立模型，各自操作栏/位姿，6项JVM和依赖/构建检查通过。用户明确停止，已关闭实验、保留数据回装普通Debug并清理专用源码/依赖/截图；未再启动或补测。正式切换、IME、业务Augment和完整Gate未证明，见[总结与未来计划](model-window-feasibility.md)。

2026-11-01的[纯Full Stage与Linux画板坐标诊断](device-validation-phase6.md#纯full-stage直接linux输出与画板定位)：原先随移动/缩放偏移，定位为位置原点丢失；保留完整位置并执行Entity逆变换后数学往返0～2.98e-8米，随后实体点击获用户确认。旧源窗口转接探针已终止；最终状态与清理以本页首条记录为准。

2026-11-03的[应用中心安装后排除常规系统升级](device-validation-phase6.md#应用中心安装后排除常规系统升级)：商店成功安装补标准IgnorePkg，常规升级跳过受管应用，仅本次显式目标可更新；保留用户设置并拒绝顺带改变其他排除应用。核心Debug/模块及C静态编译通过并保留数据仅安装，未启动或运行测试，运行仍待用户手测。

2026-11-03的[应用中心USB启动检查与自动恢复](device-validation-phase6.md#应用中心usb访问链路恢复与启动检查)：启动时验证头显实际HTTP/HTTPS、签名目录、版本直链及1字节Range，失败非零；单实例守护已在移除本项目双映射及停止回环转发后自动恢复并复查通过。37项相关主机检查及供给路由通过；未启动应用或执行安装，Thunar原安装交用户确认。

2026-11-01的[应用中心仅保留普通卸载](device-validation-phase6.md#应用中心仅保留普通卸载)：清理/重置的UI、后台、配方和Debug入口已移除；373项相关JVM、213项供给/服务（7跳过）、23项配置及Debug构建通过。最终Debug保留数据安装且摘要一致，真实imv详情只显示一个卸载按钮，没有执行卸载或新建Linux窗口；当前24合集及独立Typora均已公开GitCode，Tabby采用设备已装-5，Blender排除。

2026-11-01的[应用服务空仓启动与错误反馈](device-validation-phase6.md#应用服务空仓启动与错误反馈)：空仓双服务、逐行缺包警告及GitCode按目标下载/原进程补包主机通过；211项相关JVM及Debug构建通过。当前ADB服务不可达，本轮Debug未安装，错误反馈和安装恢复尚无新真机证据。

2026-11-01的[翻译宽度减半与全项目整理](device-validation-phase6.md#翻译最大宽度减半与全项目待上传改动整理)：最大宽度统一900→450dp，保留20°和纯色卸载；全项目162个待整理文件覆盖翻译、文件管理、凭据、最小化及供给。626项JVM/126项Rust主机测试、厂商/脚本检查及Debug构建通过，无动态测试或开窗；主Debug已保留数据安装且摘要一致，原跳动仍开放。

2026-11-01的[结束平面对照并恢复20°](device-validation-phase6.md#平面对照结束与恢复20度折角)：用户确认0°同样左缘跳动，已删除临时配置并恢复主面板/工具栏20°，保留拖拽纯色真实卸载与最终帧恢复。Debug构建/静态检查及保留数据安装完成，已安装摘要一致；未新增或运行测试，临时对照配置/APK已清理，原故障仍开放。

2026-11-01的[翻译0度平面对照](device-validation-phase6.md#翻译0度平面对照)：按用户要求，Debug将主面板与侧栏旋转设为null，侧栏X=W+8dp/Z=0；保留纯色真实卸载、官方Adaptive和有效公式。191项JVM/构建/样式通过，主Debug已保留数据安装且摘要一致，无动态测试或开窗，用户随后确认左缘同样跳动，平面对照已结束。

2026-11-01的[官方Adaptive纯色与UI卸载](device-validation-phase6.md#官方adaptive缩放期纯色与真实ui卸载)：停止未加入代码的限速任务；缩放期真实移除整个正文/编辑器/按钮/角标/hover及工具栏Augment，仅单叶纯色随真实尺寸变化，最终尺寸纯色帧后重建并240ms渐显，再恢复工具栏。191项JVM/构建/样式通过，主Debug已保留数据安装且摘要一致，无动态测试或开窗。横向宽度涉及X/Z中心变化的推断已记录，未宣称SDK根因已证明。

2026-11-01的[翻译恢复官方Adaptive](device-validation-phase6.md#翻译恢复官方adaptive内容尺寸路径)：按用户要求移除setLayout/宽高回写/原生gravity覆盖、尺寸owner及OnPreDraw阻断，内容通过Modifier.size声明状态宽高，仅SDK管理真实窗口。191项JVM/Debug构建/AndroidTest编译及样式通过，主Debug已保留数据安装且摘要一致；未动态测试或开窗，原横向抽动/拉伸待手动确认。

2026-11-01的[翻译瞬间越界与绘制门控](device-validation-phase6.md#翻译瞬间越界的目标布局与绘制门控)：用户补充整个面板会瞬间越过左界再返回；改为目标正文先布局、物理TopLeft取消隐式居中、OnPreDraw确认零原点和目标内容后提交原生尺寸，原生根匹配才允许绘制。199项JVM/构建/样式通过，主Debug安装返回Success，随后ADB离线未核对已安装摘要；无动态测试或开窗，不将应用侧门控冒充空间原子事务。

2026-11-01的[翻译左缘固定与证据边界](device-validation-phase6.md#翻译左缘固定要求与定位证据边界)：用户确认原生尺寸owner版仍抽；当前空间左对齐及左旋转轴均固定。纠正构造器CENTER推断，Augment实际会覆盖为START|TOP；静态证据无法确定实际空间左缘在哪一层移动，未找到公开size/pose原子锁边事务，不继续无依据补偿或重复安装，原故障未解决。

2026-11-01的[翻译原生尺寸统一提交](device-validation-phase6.md#翻译原生窗口尺寸统一提交)：用户确认串行版仍抽；重审同版SDK后，改为原生Window先提交完整像素宽高、Compose消费同目标，属性回调仅归一尺寸以阻止自动测量回写。保留完整UI和有效公式，195项JVM/构建/样式通过，Debug保留数据安装并核对摘要；无动态测试或开窗，实际横向效果待用户手测。

2026-11-01的[文件管理多选取消文案](device-validation-phase6.md#文件管理多选取消文案)：完成改为取消，保持退出并清空选择；Debug编译与静态检查通过，保留数据安装并核对摘要，未动态验证。

2026-11-01的[翻译横向快速缩放串行提交](device-validation-phase6.md#翻译横向快速缩放的串行提交)：用户复报快速横拖仍抽，原生LEFT尝试未解决；本轮保持固定抓取间距公式及完整UI，改为单个在途原生几何/帧回执后处理最新目标，保留最终UP并拒绝较早时间戳旧事件。192项JVM/构建/样式通过，Debug保留数据安装并核对摘要；无动态测试或开窗，PICO空间同步及横向原故障待手测。

2026-11-01的[文件管理多选矢量图标](device-validation-phase6.md#文件管理多选矢量图标修订)：入口改列表勾选线标，行前改圆角方形空框/实心勾选状态；SVG与XML静态检查、Debug构建和保留数据安装完成，未动态验证，观感交用户确认。

2026-11-01的[翻译完整UI实时缩放](device-validation-phase6.md#翻译恢复完整ui实时缩放)：按用户要求移除白屏、正文/工具栏卸载、准备期及松手重建渐显，原编辑器/图片/卡片/按钮/滚动条/角标持续显示，工具栏实时跟随且不逐像素重播显隐；保留有效公式与原生LEFT/竖直居中。189项JVM、构建及样式通过，最终Debug保留数据安装并核对摘要；未动态测试或开窗，交手动确认。

2026-11-01的[翻译左缘横向原点修订](device-validation-phase6.md#翻译左边缘横向缩放原点一致性)：用户确认上版纵向已不抖，横向明确为主体左缘。当前仅将翻译对话窗Android水平重力由CENTER改为物理LEFT，保留竖直位/空间锚点/折角与有效底边公式；190项JVM、构建/样式通过，Debug保留数据安装并核对摘要。无动态测试或开窗，左缘是否稳定交用户手测。

2026-11-01的[翻译纵向停鼠增长修正](device-validation-phase6.md#翻译纵向停鼠持续增高的边缘约束修正)：用户报告仅纵向停鼠后持续增高，静态模型复现两倍Y差将居中顶边移动反复计入；改为事件局部坐标加固定抓取间距，不用rawY/当前root.height。188项JVM通过，旧规则560→640、新规则稳定564及上下多位移已本地验证；Debug保留数据安装并核对摘要，无动态测试或开窗，原故障交用户手动确认。

2026-11-01的[翻译最小绘制与SDK核对](device-validation-phase6.md#翻译白屏最小绘制与sdk缩放方案核对)：拖动白屏收敛为一个叶节点/一次圆角绘制，去除角标/裁切层/内容图层/Compose指针循环，尺寸像素化并每帧只提交最新值。Adaptive内容尺寸路径有SDK依据，但手势为应用实现，rawY稳定性及原生resize同步未证明；撤回Gravity.CENTER证明空间坐标稳定的推断。静态/构建通过、Debug保留数据安装并核对摘要；未动态验证或开窗，抽搐待验。

2026-11-01的[文件管理Delete快捷键](device-validation-phase6.md#文件管理delete删除快捷键)：无修饰Delete复用原删除确认，单项与多项统一，编辑器保留文字删除；静态检查、Debug构建及保留数据安装完成，未执行删除测试，交用户手动确认。

2026-11-01的[文件管理目录切换条目重叠](device-validation-phase6.md#文件管理目录切换条目重叠)：用户确认只有列表叠画，只读主窗快照未捕获，空间FOV未包含目标；按快照所属目录隔离整列表动画并裁剪视口，编译通过、已保留数据安装Debug，未主动切换复验，交手动确认。

2026-11-01的[翻译缩放期工具栏卸载](device-validation-phase6.md#翻译缩放期卸载工具栏与准备门控)：静态确认逐次宽度发布会触发工具栏重定位/箭头/帧等待；现缩放期移除整个工具栏并冻结通知，先确认正文/原生工具栏脱离及白帧后才改变尺寸，最终内容恢复后再建工具栏。186项JVM、构建与样式通过，最终Debug保留数据安装并核对摘要；按用户要求无动态验证/开窗，稳定性待手动确认。

2026-11-01的[文件管理短暂提示与链接自身删除](device-validation-phase6.md#文件管理短暂提示与链接自身删除)：反馈改为1.8秒气泡，删除链接只移除链接本身，导航与子目录保留逻辑链接路径；静态检查与Debug构建通过，保留数据安装并核对摘要，按用户要求未动态验证、未执行用户文件删除，交手动确认。

2026-11-01的[文件管理粘贴定位与软链接](device-validation-phase6.md#文件管理粘贴定位与软链接交接)：普通文件菜单过滤、粘贴高亮与按需滚动、软链接显示和授权内打开已完成静态检查并保留数据安装Debug；按用户要求未启动应用或动态验证，由用户手动确认。

2026-11-01的[翻译拖动期卸载正文](device-validation-phase6.md#翻译拖动期卸载正文与图片清除按钮)：用户复报旧纯白版仍抖，静态确认它仅隐藏绘制且MOVE发布完整状态；新版本拖动时真正卸载正文/原生编辑器/内容动画，只更新子窗内部尺寸，松手重建后渐显；图片清除改圆形深一档灰底。静态检查通过、最终Debug已保留数据安装并核对摘要；按用户要求未动态验证或主动开窗，交手动确认。

2026-11-01的[翻译实时纯色缩放与图片识别交接](device-validation-phase6.md#翻译实时纯色缩放与图片识别交接)：静态检查及Debug构建通过，最终主APK已保留数据安装并核对摘要；按用户要求未动态测试、未主动开窗。纯色实际子窗随拖动缩放/松手渐显，粘贴立即识字、回车翻译、空结果阻止提交及预览清除交手动确认；原生窗固定到松手的旧方案已取消。

2026-11-01的[文件管理交互与GIO缓存](device-validation-phase6.md#文件管理对话框剪贴交互与gio缓存)：精确入口合并、GIO缓存及统一对话框已装Debug；原生查询/默认读回、Ctrl剪贴、半透明、多选退出和位移帧有局部证据。用户明确停止追加动态验证，剩余打开方式、禁用视觉及头显观感交接手动确认，不标整项通过。

2026-11-01的[翻译缩放固定输入平面](device-validation-phase6.md#翻译缩放固定输入平面与松手提交)：该方案随后被用户否决，以下仅为旧版本事实：Debug曾保留数据安装，193项模块JVM、样式及单窗3.693秒专项通过；拖动期间白色目标尺寸预览且原生窗大小不变，松手最后位置一次提交、取消不改尺寸、竖直居中保持。该交互为松手生效，实体鼠标/光学及交互取舍待确认，不声称实时原生缩放已解决。

2026-11-01的[文件管理实时路径与默认关联](device-validation-phase6.md#文件管理器实时路径输入目录读取与默认关联)：标准Foundation路径栏的首次点击、按住期间双向选区/实图、FILE兜底、imv候选、默认置顶与隔离MIME设置读回通过；VS Code文件编辑页和目录Explorer实际打开。515项相关JVM、三项真机检查、样式与固定Debug只读smoke通过，保留用户数据和默认，头显与审核开放。

2026-11-01的[翻译本窗路由、设置、图片及失焦](device-validation-phase6.md#翻译本窗快捷键设置图片粘贴与失焦)：中间版设置2项与指定本窗/图片路径已有证据；后续统一/定向验证的动画和再聚焦仍失败，保留记录。用户随后要求只做静态；最新退出占位/箭头、Alt+2开关及文件输入样式通过本地检查后，已按用户要求保留数据安装Debug并核对摘要，尚未真机复验。

2026-11-01的[文件管理目录菜单、复制冲突与路径编辑](device-validation-phase6.md#文件夹打开方式重名复制与路径编辑)：文件夹打开方式、Copy后缀与编号已补齐；该轮地址栏首击定位、松手后双向选区、长路径与Enter导航通过，拖动期间证明不足已在后续专项补齐，正常入口主窗实图及菜单粘贴通过。321项JVM、模块边界与固定Debug快照只读smoke通过，保留用户数据并清理自有夹具；实体/头显与审核开放。

2026-11-01的[Thunar首选终端关联](device-validation-phase6.md#thunar首选终端关联)：确认内置foot已装但Xfce配置缺失，公共准备补默认关联并保留已有选择；87项Debug单测、Debug构建和模块边界通过，真机原右键菜单打开foot且中文空格目录pwd正确。自有窗口与目录已清理，rootfs/HOME保留，应用整体审核与Release范围不扩展。

2026-10-31的[翻译缩放始终居中](device-validation-phase6.md#翻译面板缩放始终垂直居中)：删除固定顶边状态，SDK CenterLeft锚定源窗竖直中点，工具栏Y=0；最终Debug微移、停住、旧坐标拒绝、放大/缩小/松手及Alt+2同窗复用通过。181项窗口JVM、样式及模块边界通过；实体鼠标/射线及最终光学手感仍按对应范围验收。

2026-10-31的[系统Dock召回路径与权限](device-validation-phase6.md#系统dock召回窗口的实际路径与权限)：当前固件只读确认Dock的startActivityFromRecents及callerTaskId，入口要求signature|privileged|recents授权。实际查询SpatialStudio权限=-1、INTERNET正对照=0，普通APK不能直接接入；未修改产品或系统、未新开窗或重做点击。


2026-10-31的[独立翻译四项快捷键与输入焦点](device-validation-phase6.md#独立翻译窗口四项快捷键与输入焦点)：独立窗补齐共享截图/触摸流程和一次性编辑焦点请求；最终Debug中实际非空选区填入、唤回后直接键入、源窗及独立窗Alt+1～4与四次框选本地OCR通过，同一独立窗口保持。325项JVM、样式和模块边界通过；在线服务及Linux PRIMARY未在本轮重测。

2026-10-31的[分离后再呼出与默认摆放](device-validation-phase6.md#翻译分离后再次呼出与恢复默认摆放)：最终Debug已装，源缓存校验归属；分离后两次Alt+2均复用同一独立窗并精确发出两次同tag显现请求，关闭独立窗后源应用可再次打开侧栏。窗口174项JVM通过；四向定位按用户反馈撤销，恢复系统默认，不使用鼠标不精确推算。

2026-10-31的[翻译分离相对源窗摆放](device-validation-phase6.md#翻译分离窗口相对源窗右侧摆放)：最终Debug已装，采用SDK Placement.right精确源实例/零间距创建，动态初始尺寸、SDK回调归属及关闭源窗后独立翻译继续显示通过；窗口175项JVM通过。朝向仍由系统决定，最终世界坐标/头显重合度未取证，既有再聚焦问题未覆盖。

2026-10-31的[主面板顶部左右按钮](device-validation-phase6.md#翻译主面板顶部左右按钮)：移除按钮专用subwindow，主面板增加32dp顶部留白，左分离/右关闭；最终Debug同窗、正文避让、缩放按钮同步及两键实际触摸通过。首轮后续源窗口重新聚焦超时未闭合，未以定向按钮测试覆盖失败。

2026-10-31的[右上按钮条独立抬高](device-validation-phase6.md#翻译右上按钮条独立抬高与移除透明扩展)：最终Debug已装，主窗移除27dp透明扩展，按钮条独立28×56dp、内叠6dp/上移4dp/前凸4dp，系统偏移及触摸分离通过；右下缩放仍同主窗且稳定，头显层次感待体验。

2026-11-01的[凭据密钥环自动解锁](device-validation-phase6.md#凭据密钥环初始化与自动解锁)：真实Keystore、16项存取/迁移/重启检查及空保险箱准备恢复通过；用户旧凭据已迁移、原保险箱保留，最终Debug已安装。原Zotero复开被同包并行仪器测试中断，按用户要求交手动确认，未降低加密保护。

2026-10-31的[Tabby分层诊断](device-validation-phase6.md#tabby普通启动失败的分层诊断)：定位为共享及APK显式gles参数触发GBM空显示初始化失败；改ANGLE Vulkan后，最终Debug普通入口首帧/Turnip真实加载/原生最小化及恢复输入通过，传输仍L0，包内CLI签名更新待密钥。

2026-10-31的[右下缩放并入翻译主体](device-validation-phase6.md#翻译右下缩放输入并入主体)：最终Debug已装，独立缩放Augment删除；输入/按键/缩放同根、无45×45独立窗、固定主窗左上角的微移/停住/双向缩放及松手不跳位通过。315项JVM、样式0错误/0警告通过，头显最终手感仍开放。

2026-10-31的[翻译右上顶边齐平](device-validation-phase6.md#翻译右上凸出区域顶边齐平)：删除10dp顶部偏移及相接处圆角凹口，最终Debug顶边y=0连续白色、56dp以下透明和按钮/箭头/复用专项通过，未重复缩放矩阵。

2026-10-31的[翻译主体透明扩展与内嵌两键](device-validation-phase6.md#翻译主体扩展透明区与内嵌按键)：最终Debug已安装并保留数据；实际子窗仅多27dp，输入/关闭/分离共用同根、按钮下方透明像素、箭头原偏移、空选区无提示及缩放/复用通过一次专项，315项JVM和样式0错误/0警告通过。头显最终光学与空间命中仍待验。

2026-10-31的[原生最小化转接](device-validation-phase6.md#原生最小化转接系统窗口)：共享标准请求已接到独立Android任务后台入口，GTK及最终普通Tabby按钮隐藏/同身份恢复/输入实图通过；ANGLE后端修复保留配置及GPU渲染，头显体验/其它窗口矩阵及应用审核开放。

2026-10-31的[翻译复用、贴边按键与语言默认](device-validation-phase6.md#翻译快捷键复用贴边按键与语言默认值)：最终Debug已安装并保留数据；当前附属优先、已有独立窗复用及实际调回前台不重建/不改尺寸通过；主体缩放线标、透明固定输入面和竖排贴边按钮已检查。默认方向及20种语言接入，315项JVM通过；最小化状态光学体验、完整语言网络/设置交互仍开放。

2026-10-31的[文件管理图标与前景浮窗](device-validation-phase6.md#文件管理图标与前景操作浮窗)：新建/副本矢量图标、581种后缀及未知留空、约60%叠入内容的前景操作条、紧凑打开方式及14项实际应用图标通过。310项JVM、样式、Debug与5秒只读smoke通过；动画阶段、共用选片与保存取消已复验，自有窗口/夹具清理，最终光学体验和审核开放。

2026-10-31的[缩放反馈与控件修正](device-validation-phase6.md#翻译面板缩放反馈与紧凑控件修正)：拖柄移到手势期间冻结的独立输入窗，主面板不清空UI；微移/停住/双向缩放、系统offset冻结和实际硬件帧提交的单个Debug专项通过。附属按钮24dp/顶边2dp/白底深色，独立窗无额外关闭，左右语言高亮与左上右边距已分开/统一；302项JVM及样式通过。真实头显鼠标/射线和系统hover光学体验仍待复验。

2026-10-31的[紧凑翻译与独立窗口](device-validation-phase6.md#紧凑翻译面板外置按钮与独立窗口)：最终Debug已安装，默认宽高及内容缩至原80%、三服务初始折叠、两个右上独立按钮和工具栏再次点击关闭已接入；草稿分离、源窗关闭后继续输入及独立关闭真机通过，302项JVM与样式检查通过。滚动条溢出态、高亮/光学手感及连续缩放仍待验。

2026-10-31的[翻译面板折角与侧栏跟随](device-validation-phase6.md#翻译面板折角与侧栏跟随)：20°左缘旋转、右缘外8dp侧栏及等同Alt+2的翻译按钮已安装最终Debug；首次点击打开、系统旋转/偏移、一次增宽与关闭复位通过，窗口168项JVM及样式0错误/0警告。连续放大/缩小/停指、头显遮挡与最终光学体验仍开放，不把局部增宽当作原故障已解决。[原样式与服务修订](device-validation-phase6.md#翻译面板样式与缩放修订)的Pot卡片、Enter/Ctrl+Enter、OCR按需请求、Key及DS/Bing/朗读沿用局部证据；完整设置与Google网络仍未闭合。

2026-10-30的[文件管理器指针菜单与多选](device-validation-phase6.md#文件管理器指针菜单与多选)：灰色主窗、指针菜单、直接新建/刷新、底部空白和29项多选通过；副本、拷贝、剪切、冻结确认删除及最终播放器共用面板通过。170项JVM、样式与Debug构建、12项只读smoke通过；按钮锚点、文件窗截图和滚动入口已有实际证据，系统悬停/最终光学观感及管理员审核开放。验证误删一条快捷记录，文件未删，恢复待用户目录信息。

2026-10-31的[截图工具栏与像素提示](device-validation-phase6.md#截图工具栏再次缩小与尺寸提示上移)：工具栏544→492dp、按钮40→36dp、图标22→20dp，尺寸提示与选框上沿间隔4→16dp；167项窗口JVM、Debug构建/模块边界及18项真机专项通过，原生根与选区间隔32px、两排控件实图完整，绘制/撤销/重做和取消正常。保留数据安装，头显最终观感待验。

2026-10-30的[文件管理器桌面交互](device-validation-phase6.md#文件管理器的桌面交互打开方式与快捷访问)：最终600dp宽、同排隐藏开关/导航、常驻滚动条、真实双击/空白清选、原生打开方式与实际选应用通过；快捷访问/隐藏项持久化、播放器选择及600×400 PNG保存通过。471项相关JVM、样式与最终Debug通过，12项只读smoke通过，未运行批量开窗；基础组件不可卸载，头显和审核开放。

2026-10-30的[常规回归取消批量开窗](device-validation-phase6.md#常规回归取消批量图形窗口)：删除图形矩阵/开闭循环及自动安装启动，所有模式只读；11项主机契约、真机旧完整参数12项检查通过、6.8秒。原矩阵按用户要求中止，不宣告完整动态通过，必要专项仍按当前改动最小执行。

2026-10-30的[共享文件管理器](device-validation-phase6.md#共享文件管理组件与默认文件管理器)：469项相关JVM、完整Debug及真机文件操作/默认文本打开、播放器home/共享实际帧与外部字幕、截图取消/保存/替换及小贴图完整子窗通过。1.0.56空白初始化无Thunar、目录默认与GIO实际打开/新建通过，正常数据与原验证安装保留；跨文件系统剪切明确失败保留原件，头显与应用审核开放。

2026-10-30的[Zotero辅助窗口归属复查](device-validation-phase6.md#zotero辅助窗口归属复查)：10.0.7-3/清单1.0.55使用共享Gecko创建上下文，撤销菜单补丁；最终当前Debug原插件/设置首映前25/44毫秒归父，独立容器0、实际像素及关闭保留主窗通过，独立主窗隔离用例通过。签名供给、资源及数据摘要已核对；滚动和完整审核保持开放。

2026-10-30的[Zotero PDF滚动诊断](device-validation-phase6.md#zotero-pdf滚动性能诊断)：两轮同窗Debug采样显示主要预算在应用CPU绘制，像素量降至30.44%时出帧间隔中位80→25ms；PRoot停止与宿主交换未占主要耗时。实际为L0，原尺寸已恢复；软件路径选择与修复未完成，性能/应用审核不变。

2026-10-30的[截图导出与空间另存为](device-validation-phase6.md#截图导出响应与空间另存为)：保存窗复用SDK浮窗机制并高于控制栏，小贴图仍完整960×880；目录/文件名、取消保留稿、确认替换、实际PNG及原窗Surface存活通过。新增初始化闪退已定位修复，270项相关JVM及最终Debug保留数据部署通过；总耗时下降未获证明，原场景与头显观感待验。

2026-10-29的[截图提示与原位文字输入](device-validation-phase6.md#截图提示气泡层级越界与画面内文字输入)：提示与编辑栏同一原生前景层级，左右越界定位、白字像素与点击清理通过；文字在选区落点输入，确认前后字形逐像素重合，工具栏不移位，90°旋转后再编辑及PNG复制通过。270项相关JVM与Debug保留数据部署通过，实体输入和头显最终层距仍待验。

2026-10-29的[截图尺寸提示统一浮层](device-validation-phase6.md#截图尺寸提示覆盖吸附拖拽与编辑)：整窗/局部吸附、拖拽和编辑均显示选区左上方尺寸，原生像素确认黑色alpha179、白字及四个直角；24×24小选区更新、复制像素一致且不含浮层、两根退役通过。268项相关JVM、Debug保留数据部署通过，头显最终观感独立待验。

2026-10-29的[截图浮层固定左端与精确命中](device-validation-phase6.md#截图浮层左端锚定与精确拖拽命中)：左端向选区外突出56dp后向右展开，左右/宽度不受父窗限制；640px父窗的1192px原生浮层与越界按钮通过。蓝边像素、框外拒绝、内部整体移动、边线/角点缩放及双击复制通过，138项窗口JVM与Debug保留数据部署通过；实体手感和光学观感待验。

2026-10-29的[截图灰色提示、双击复制与贴图上限](device-validation-phase6.md#截图模式灰色反馈双击复制与贴图缩放上限)：F1整窗候选变暗，直接双击吸附窗口及标注后双击复制出原亮度PNG；贴图滚轮缩小/恢复且最高100%、水平轴不变和重建恢复通过。262项相关JVM、Debug保留数据部署通过，仅使用自有空白窗/贴图，未重复完整矩阵；实体手感和头显合成待验。

2026-10-29的[主页面截图排除与独立控制浮层](device-validation-phase6.md#主页面排除截图与选区下方独立工具浮层)：默认F1和自定义F2在主页面均不框选；Linux整帧选区下方原生SDK浮层实际位置、源窗无遮挡像素及空播放器文字/撤销重做/Esc清理通过。252项相关JVM、完整Debug管线与保留数据部署通过；本轮未重复完整窗口矩阵，头显层距仍待确认。

2026-10-30的[侧栏单窗口基础重写](device-validation-phase6.md#侧栏单窗口基础重写)、[防反弹与键盘开关](device-validation-phase6.md#侧栏透明底移出防反弹与键盘开关)及[箭头与缩窗帧提交](device-validation-phase6.md#侧栏箭头与缩窗帧提交)：用户再次指出箭头弹大，新版分离箭头显隐，在全透明硬件帧交接下实际缩窗，小帧提交后才显示箭头。150项JVM及最终Debug18项专项通过，8次提交/81样本中箭头仅在小根可见；最终光学观感待确认。键盘Linux8项/Host7项按原版本证据保留，不扩大G0～G6。

2026-10-29的[截图交互与快捷键调整](device-validation-phase6.md#截图选区持续调整精简贴图与快捷键设置)：蓝框八向调整、文字直接拖动/缩放/连续旋转与撤销重做、无工具栏贴图复制及Esc关闭通过；设置实际录入F2、删除、恢复F1/F3/Shift+F3、开关通过，640项JVM与最终63项共享回归通过。Debug保留数据部署，头显手感及QQ原生入口独立待验。

2026-10-29的[最近文件固定宽度卡片](device-validation-phase6.md#首页最近文件固定宽度卡片)：固定500dp、背景和细边框标明点击范围，文件名单行中间省略；124项app JVM、模块边界及Debug保留数据安装通过，三种窗口尺寸实测卡片均1000px，卡片外点击画面/窗口不变。超长名实际观感、引导与Android Release独立保留。

2026-10-29的[主面板边界与搜索右对齐](device-validation-phase6.md#主面板尺寸边界与搜索控件右对齐)：固定240dp搜索框、筛选及刷新整体靠右；780×480～1920×1080dp两列/五列实图及上下界拒绝通过。236项JVM、模块边界及Debug保留数据安装通过，结束恢复880×600dp；头显观感、完整矩阵与Android Release不在通过范围。

2026-10-29首版的[截图编辑与空间贴图](device-validation-phase6.md#原窗截图编辑与独立空间贴图)：复用PhotoEditor与OpenCV，600×400标注复制/共享保存、独立贴图缩放/透明度/重建/源窗关闭保留及GTK图片流读取通过；627项JVM与63项共享回归通过，最终Debug保留数据安装。控件识别覆盖、实体键鼠、头显体验独立待验，不扩展应用审核或Android Release。

2026-10-29的[调用方旧修复审计](device-validation-phase6.md#调用方旧修复审计与切换默认浏览器回归)：Codex/Zotero未保留外部浏览器特判，原载荷摘要一致；Firefox/Chromium默认切换及同实例转交通过，原关联已恢复。Firefox实页通过，Chromium两入口均等待创建密钥环，未改保护或冒记实页通过；账号与原应用登录按钮仍独立待验。

2026-10-29的[已安装筛选与默认上锁开关](device-validation-phase6.md#应用中心已安装筛选与默认上锁开关)：Debug构建、122项app JVM与模块边界通过；实际过滤未安装卡片、切页保留筛选及同款上锁Switch点击保存/恢复通过，数据保留。两个运行窗口未关闭，重启复位、Activity重建及头显观感待验，不扩展G0～G6或Android Release。

2026-10-29的[浏览器统一环境入口](device-validation-phase6.md#第三方应用打开浏览器的统一环境入口)：微信原xdg-open错误保留desktop环境引号；共享目标启动器已保留数据部署，78项rootfs测试、真机原xdg/GIO同参同环境及Firefox公开网页实图通过。原文章菜单仍待用户复验，不扩展登录、媒体、审核或Release结论。

2026-10-29的[应用中心连接恢复](device-validation-phase6.md#应用中心本地服务与设备连接恢复)：目录与文件服务停止、设备reverse为空；恢复并等待合集校验完成后，Debug1.0.51微信785515412字节下载及签名安装完成，数据保留。未修改APK、签名或TLS，微信功能审核与G0～G6不扩展，本轮不含Android Release。

2026-10-29的[普通用户HOME统一](device-validation-phase6.md#普通用户home与账户数据库统一)：安装与会话启动修正alarm及spatialdesktop的passwd HOME，模拟器初始化同步；165项模块及模拟器初始化检查通过。ADB服务不可达，设备升级及实际运行未验证，不扩展任何真机Gate或Release范围。

2026-10-29的[Zotero原登录按钮复验](device-validation-phase6.md#zotero原登录入口的共享总线复验)与[Firefox退出修复](device-validation-phase6.md#firefox认证页关闭后的退出阻塞)：统一公共D-Bus并撤除PRoot假netlink，最终Debug重复Login复用、关窗0.85秒退出释放锁、原按钮重新打开及公开网页实图通过，数据保留。624项JVM、21项netlink断言及最终56项共享回归通过；Cloudflare与账号认证仍未确认，不升级应用审核。

2026-10-29的[Cloudflare具体错误码与对照](device-validation-phase6.md#cloudflare具体错误码与独立资料目录对照)：Firefox原站600010、基础浏览器能力通过；用户更正热点结果为最终通过，但加载和验证等待很长。网络影响仍需区分，原Firefox入口及账号关联待验，10分钟会话上限保持，密钥环按用户要求暂不处理。

2026-10-28的[Zotero网页登录诊断](device-validation-phase6.md#zotero网页登录的cloudflare验证失败)：默认浏览器登录符合官方流程，用户关闭代理后Cloudflare仍失败；同UID基础DNS/TLS连接与Firefox启动参数核对通过，挑战根因未定。已准备无会话Chromium页供手动对照，登录未验证成功。

2026-10-29的[窗口防误触与侧边控件](device-validation-phase6.md#应用窗口防误触与侧边控件)：改为独立圆形Augment、平滑动画及可悬停展开闭锁图标的锁点，管理面板免锁，新增内容悬停禁用和默认上锁；播放器已取得真实原生PC连接。219项JVM及模块边界通过，ADB冷启动修复后已保留数据部署，默认上锁/解锁及11项设备过滤检查通过；眼动/鼠标悬停效果和路径编辑专项待验，历史注入结果与新版范围分开记录。

2026-10-28的[PDF阅读器与Zotero接入](device-validation-phase6.md#pdf阅读器与zotero接入)：Evince48.4、Okular26.08.1、Papers50.3与Zotero10.0.6已签名安装并上架本地应用中心，四款实际中英文阅读与搜索通过；Evince批注另存及Zotero批注对象落盘通过。多文档输入、Papers文件选择器及完整备注保存仍开放，设备后续换包的中断和成绩绑定分别记录，管理员审核保持unverified。

2026-10-28的[播放器路径栏与根目录导航](device-validation-phase6.md#播放器文件选择器的路径栏与根目录导航)：可编辑路径、长路径前省略、主目录及根导航、共享存储别名和跨来源选片已由Debug真机确认；106项媒体/窗口单测及app单测通过，真实解码帧参考匹配。整窗内部alpha断言未过单列待查，不推导完整媒体或头显Gate通过。

2026-10-28的[首页最近文件默认打开路径](device-validation-phase6.md#首页最近文件的默认打开路径)：默认关联未丢，file沙箱下类型查询异常导致xdg-open回退原始Firefox入口；首页改用GIO，Debug实际点击图片由imv显示、原MKV由内置播放器播放约40秒及964次画面更新通过。个人默认配置保留，独立视频截图、第三方xdg-open兼容和完整媒体/头显Gate不在通过范围。

2026-10-28：[系统全功能键盘接入](device-validation-phase6.md#系统全功能键盘接入与静默检查)已安装最终Debug，静默检查与PC键码桥接保留；每个Linux窗口右侧外部Augment圆按钮展开缩点/关闭恢复，无文本焦点可用。194项JVM、32项Android连接、真实触摸/终端收键/模式切换/重建及62/62完整回归通过，数据与full偏好保留；新版空间位置及观感待头显确认，Release不在本轮范围。

2026-10-28的[DeepSeek Harness商店圆角图标](device-validation-phase6.md#deepseek-harness商店圆角图标)：已替换为固定官方Windows圆角版，主机检查及Debug保留数据安装通过，设备与本地APK摘要一致；实际卡片及头显观感待用户切到应用中心后验证，应用审核及Release范围保持。

2026-10-28：[互联系统全功能键盘调研](device-validation-phase6.md#pico互联的系统全功能键盘调研)确认互联20.6.0使用PicoIME1.2.8的私有PC模式：inputType25/26选择Mac/Windows布局，keyCodeCommand返回PC键码；普通UID、targetSdk36的独立Debug探针收到控制键按下/释放，已卸载。未改产品或键盘偏好，展开时像素、完整Linux接入、中文/密码及固件兼容未验，不扩大现有Gate或Release结论。

2026-10-28：[Tabby安装默认配置](device-validation-phase6.md#tabby安装默认配置的真实事务)已由签名修订5和Debug1.0.50真实部署，钩子一次追加serial，非目标配置、官方载荷和数据保留；ARM9项通过，原按钮待用户确认，完整审核不提升。

2026-10-28：[全部列表加入内置终端并安装新Debug](device-validation-phase6.md#全部列表加入内置终端并安装新debug)已完成保留数据覆盖部署；实际全部24项、终端末项及真实窗口画面通过，首页/开发保留，rootfs/home和用户默认配置摘要保持。未运行Android Release或完整GPU/窗口矩阵。

2026-10-27：[全新初始化的默认程序验证](device-validation-phase6.md#全新初始化的默认程序验证)已在独立Debug空白目录完成正式准备；四款签名软件、13项GIO/xdg默认关联和五类实际内容通过，普通构建锁定当前清单及底座。原应用、Tabby和数据保留，验证包已清理；不含Android Release、应用整体审核或完整GPU/媒体Gate。

2026-10-27：[内置播放器Linux文件关联](device-validation-phase6.md#内置播放器的linux文件关联)已通过标准XDG元数据及独立Host启动桥接入，五类GIO关联、Thunar菜单及home/共享真实视频帧通过。最终Debug同签保留rootfs/home和默认关联，350项JVM与37项原生检查通过；完整媒体、头显和Release另验。

2026-10-27：[ChatGPT启动分段诊断](device-validation-phase6.md#chatgpt启动加载耗时分段诊断)确认当前修订3约8秒出窗、23秒挂载主界面；历史约190秒含约145秒后台时间，并有账号请求失败和远端连接超时。清单404及三个GPU子进程初始化失败、真实L0分别记录；仅诊断，未改程序或网络配置，未证明各因素的耗时占比。

2026-10-27：[VS Code SSH扩展签名故障](device-validation-phase6.md#vs-code-remote-ssh扩展签名校验失败)确认为校验器.NET GC初始化失败；单次进程限定256MiB后，三个扩展原签名通过、篡改副本被拒绝，原厂CLI安装成功。普通GUI安装/更新正式适配及实际远端连接仍开放，未换装APK。

2026-10-26：[触控板速度设置](device-validation-phase6.md#蓝牙触控板滚动诊断)已加入输入页按钮并保留数据安装Debug；184项JVM通过，真机默认100%与运行窗口消费一致。外部导航待用户打开，页面按钮、非默认速度及实际滚动距离待验证。

2026-10-26：[应用中心侧栏与瀑布流](device-validation-phase6.md#应用中心侧栏悬停与等宽瀑布流)分类悬停用户已确认；卡片分层悬停与360dp最大宽度自动增列已完成并保留数据安装Debug，105项app测试通过；最终宽屏与卡片动效仍待头显确认，原生TabBar时长保持。

2026-10-26：[共享PNG修复](device-validation-phase6.md#共享png拒绝缓存与元数据支持修复)确认Exif角标为实际拒绝输入；统一解码补齐方向/sRGB元数据后，最终Debug根目录三段额外等待消失、角标正常，33项真机保护/像素检查通过；头显体感及尺寸回流原场景另验。

2026-10-26：[Thunar窗口宽高反复变化](device-validation-phase6.md#thunar窗口宽高反复变化)二次现场复现；提交configure序号修复已装Debug，70项模型、78项Host及自主尺寸/定向缩放通过，原实体场景与操作迟缓待确认。

> 当前目标：PICO Swan B3110、Android 16/API 36、arm64-only，PICO OS 6.2.0。
> 各分册注明实际证据固件、软件版本与范围；当前 Debug 与 Release 验收分开。

2026-10-27的[启动恢复竞态修复](device-validation-phase6.md#启动恢复误清理新建会话)：迟到的恢复会误清新RUNNING会话，现于首次启动前且仅一次处理；90项JVM、最终Debug正常准备/入口、两次回调保持同一PRoot及socket和50项ARM生命周期通过，数据与原应用保留。

2026-10-27的[串口发现取舍分析](device-validation-phase6.md#串口发现功能取舍与适配可行性)：扫描直接用于自动串口发现，本地/SSH间接等待；原版插件管理允许禁用serial，代价是串口功能。按需/tty限定的应用适配及显式平台兼容配置可评估，尚未修改用户配置、包或加入过滤，不将方案分析标为修复。

2026-10-27的[设备枚举调用数量来源](device-validation-phase6.md#设备枚举调用数量来源)：原版新建默认终端先等待全部配置，串口provider启动全设备查询；独立原命令125155次statx涉及11211个目标，调用栈指向路径解析、父设备和uevent读取，共同祖先反复访问解释主要调用量。54万是独立查询停点，单击对应扫描次数仍待关联；原卡顿开放，未改应用或产品代码。

2026-10-27的[PRoot停点成本复核](device-validation-phase6.md#proot高频停点与调度复核)：可见时仍19秒、约54.2万停点，Host/PRoot调度一致，调度与等待候选无净收益已撤回。独立减少statx停点原型19.40→13.37秒、计数与错误相同；尚未产品化，最终正常Debug仍19.94秒，卡顿开放。

2026-10-27的[PRoot逐进程计数与回收优化](device-validation-phase6.md#proot逐进程计数与退出对象回收优化)：补丁11避免无退出时逐事件全表扫描，主机三种模式各50项及最终ARM50项生命周期、完整保护回归通过。并发udev结束后原查询仍22.16秒，官方Tabby摘要不变，卡顿未解决。

2026-10-27的[PRoot目录FD修复](device-validation-phase6.md#proot目录fd单叶项原生打开)：祖先路径重查使合法FD打开失败，最终Debug仅保留错误恢复，59项主机、15项ARM及原Tabby摘要通过；常规快路径无净收益而撤回，原查询仍20.4秒，卡顿未解决。

2026-10-27的[Tabby文件查询三方对照](device-validation-phase6.md#tabby文件查询的原生与最小追踪对照)：相同UID/SELinux/CPU及调度组下，20000次目录组合原生0.049秒、最小ptrace2.611秒、PRoot3.167秒，FD查询主动切换数一致；主要机制开销已确认，无收益路径复制候选撤回，原卡顿未解决，Tabby内容保持官方。

2026-10-27的[PRoot statx修复](device-validation-phase6.md#proot-statx结果保留与重复路径查询修复)：后续契约确认错误结果被改成成功及当前目录空路径缺陷，补丁9保留数据部署，原16项中4项失败变为全通过，Tabby官方程序不变；原设备扫描仍约23.7秒，权限、交互卡顿与完整审核继续开放。

2026-10-26的[合并版Debug覆盖安装](device-validation-phase6.md#合并版debug构建与真机覆盖安装)：SDK6.1.9与客户端清单1.0.46构建及529项JVM/后置检查通过；同签覆盖保留rootfs和home，基础smoke16.0秒通过，设备APK摘要一致。首次引导容器已创建、可见并获焦点，完成标记仍未生成；实际画面、完整流程及头显待体验，本轮未跑Linux/GPU窗口矩阵或Android Release。

2026-10-23的[foot终端限流修复](device-validation-phase6.md#foot终端提交限流导致退出)：一次用户复现定位到合成器主动断连，现已改为合并超额重绘并保留连接；Debug使用匹配供给及原Debug证书覆盖安装，数据保留。65项状态测试、948项JVM、1201次提交/完整回调/末帧像素及30秒终端输出滚动通过；共享回归遇到无Surface、准入残留与关闭收敛问题后中止，未通过且自有状态已清理。P6.3-001保留长时SSH及管理员确认，P6-011跟踪共享回归，本轮不含Android Release。

2026-10-22的[Tabby ARM64安装与SSH自检](device-validation-phase6.md#tabby-arm64安装与ssh自检)：官方1.0.238-1已安装并加入开发分类，Debug客户端1.0.46保留数据部署；签名安装、实际图标/窗口、主机指纹、密钥登录及SSH收发通过，临时资源已清理。图形为L0、可选X11特效受限，GPU、管理员审核及其它功能仍开放，本轮不含Android Release。另见[顶部加号诊断](device-validation-phase6.md#tabby顶部加号与隐藏暂停诊断)：Debug静止画面在撤销隐藏暂停后显示积累操作，正常头显操作的卡顿仍待定位，未修复。

2026-10-17的[Blender参考模型部署](device-validation-phase6.md#blender参考模型素材部署)：3个Khronos CC0简单模型已下载，原始GLB及贴图内嵌的.blend已补充到真机测试目录；开发机保存重开与真机12文件逐项SHA-256一致。保留原有测试集及QQ窗口，不据此授予Blender运行或GPU通过。

2026-10-17的[QQ关闭透明框诊断](device-validation-phase6.md#qq关闭后的透明窗口诊断)：原QQ进程与窗口身份保留，1200×800全帧透明，本次没有容器重建事件；公共模型仅记录buffer存在、缺少移除/解除映射处理。具体NULL提交仍待取证，本轮只分析，P6-003重新开放，未修改或安装产品。

2026-10-17的[原窗截图与PNG剪贴板](device-validation-phase6.md#当前应用原窗框选截图与png剪贴板)：Debug1.0.44保留数据安装，QQ原窗蓝色选区及350×250 PNG通过，另一Linux应用读取全部字节一致，Android图片URI存在；83项JVM、4项有界传输及模块/窗口/JNI检查通过。播放器实图、实体键鼠、QQ聊天框粘贴与原生截图入口分别待验。

2026-10-18的[Blender牛油果GPU诊断](device-validation-phase6.md#blender牛油果点击退出与gpu路径诊断)：5.2.2-1实际使用Adreno840 OpenGL/Zink/Turnip；确定性重放与原生Android GLES PoC表明PRoot不是根因、普通性能不足不能解释固定未退休指纹，平台恢复扩大故障半径。[应用级早停实验失败](device-validation-phase6.md#guest-kgsl应用级早停实验失败)证明Mesa修订18虽在约4秒结束责任launch，实际Blender仍发生context unregister失败和全局GPU恢复；实验代码与设计全部撤销，Blender由1.0.45下架并等待厂商修复。

同日[Blender应用中心下架](device-validation-phase6.md#blender应用中心下架与普通运行路径恢复)：1.0.45与无Blender testing供给通过统一核验和Debug构建；覆盖安装后应用中心状态为1.0.45，完整导出无Blender。验证没有启动Guest图形应用或触发GPU故障路径。

同日[实时采集](device-validation-phase6.md#实时采集定位到未完成提交)完成用户授权的新增一次触发：1962次提交全部关联，最后Vulkan提交29370对应KGSL序号1962，返回成功但GPU进度停在1961约10秒；该批次无外部等待，记录1次绘制及3次计算。仍待定位批次内部指令和责任，未改产品或重开Blender，原故障未修复。

2026-10-17的[QQ截图诊断](device-validation-phase6.md#qq截图快捷键与后端诊断)：用户修正透明窗口可能是QQ退出后残留，截图入口是否触发未确认；正常QQ主面板PixelCopy可见。日志已见关闭后同窗重建及最终强制退出，未证明与快捷键关联；包内截图后端仅为静态线索，保持待定位，未改程序或窗口策略。

2026-10-17的[Typora安装与试用核验](device-validation-phase6.md#typora-arm64安装与试用核验)：官方ARM64 1.14.9-1签名安装、图标及基本编辑保存通过，Debug1.0.43保留数据部署。实际显示未激活和激活窗口，当前图形自动回退L0，GPU与管理员审核未完成；测试窗口与文档已清理，G0～G6原状态保持。

2026-10-16的[LibreOffice恢复弹窗诊断](device-validation-phase6.md#libreoffice恢复弹窗裁切与输入诊断)：实际恢复界面被迟到交互回调恢复旧边界而裁切，精确点击可更新复选框。共享宿主已修复临时尺寸状态，72项窗口单测及Debug构建通过；保留数据安装后扩展尺寸保持，用户确认恢复弹窗点击正常，完整Debug回归62/62通过，原故障已解决；完整办公审核开放。

2026-10-16的[播放器底栏边界裁切](device-validation-phase6.md#播放器底栏继承主窗口小圆角裁切)：Debug1.0.42保留数据部署，底栏自身只定义上方圆角，整体继承主窗口内容边界与小圆角。69项本轮检查、初始/播放/缩小下角透明区及实际视频帧通过；[固定深色浮窗](device-validation-phase6.md#播放器固定深色浮窗与初始控制栏)与前序控制保持，头显、悬停及完整像素Gate开放。

2026-10-16的[应用中心静态清单与按需下载](device-validation-phase6.md#应用中心静态清单与按需下载)：Debug1.0.39将21个官方应用及内置播放器固定编入APK，未知本地入口动态扫描；浏览零服务器请求，离线冷启动与卸载后仍保留条目，点击安装后明确反馈连接失败，恢复后Postman签名重装成功。289项主机检查及模块边界通过，用户数据保留；应用审核、头显及Release范围保持。此前[供给连接恢复](device-validation-phase6.md#postman卸载后的目录与下载连接恢复)仅说明旧版环境故障。

2026-10-15的[Discord表情诊断](device-validation-phase6.md#discord部分表情显示为空框)与[共享Emoji自动供给](device-validation-phase6.md#共享emoji字体自动供给与复验)：缺字来自Linux字体覆盖缺口；固定Noto Color Emoji2.051随APK供给，新环境初始化和已有环境会话启动自动补齐。132项主机检查、Debug保留数据升级及Vesktop1.6.7-2正常入口实际像素通过，原空框恢复彩色表情；未改图形链路及标准字体规则，头显最终合成未验。

2026-10-15的[高级说明页与管理窗口统一滚动条](device-validation-phase6.md#高级说明页与管理窗口统一滚动条)：新增PRoot架构、编号能力/限制、Guest root和联系占位说明；所有管理页面的可滚动区域及顶部横向导航共用位置滑块。Debug1.0.38保留数据部署，99项app JVM、基础smoke与中文页面/网格/分类侧栏的实际滚动淡出通过；最终APK与同轮前版的画面范围分开记录，英文运行、列表/横向溢出及头显体验未验。

2026-10-15的[Linux内容圆角抗锯齿](device-validation-phase6.md#linux内容圆角抗锯齿)：Debug清单1.0.37以最终GPU blit连续覆盖率替换整像素裁切，保留12dp透明frame与8dp半径。实际四角11档alpha、四象限颜色、重复呈现及正常终端resize/recreate通过；未清数据，头显最终观感与Release未验。

2026-10-15的[Linux窗口旋转占位](device-validation-phase6.md#linux窗口旋转占位与首帧切换)：Debug已实现首个空提交后的无文字动画及真实首帧同窗切换，当前共享诊断Debug的自然尺寸、提前退出、重建、父关系迁移及Chromium入口通过；自主resize请求排序已修正。方向与全屏保留前版证据，小几何裁剪仍待核对。占位不缩短应用初始化，不代表完整窗口Gate或头显验收。

2026-10-14的[Chromium普通简介与红字提示](device-validation-phase6.md#chromium普通简介与独立红字提示)：Debug清单1.0.32的简介改为普通浏览器介绍，独立红字使用用户原句，并复用Slack提示组件；目录文本和两款详情的实际窗口像素通过，未清数据或启动Linux应用。

2026-10-14的[搜索单行与播放器文案](device-validation-phase6.md#应用中心搜索单行与播放器文案)：Debug清单1.0.30的搜索占位文字完整一行，播放器卡片及详情改为默认播放工具的用途描述；实际管理窗口像素和目录文本通过，未清数据。

2026-10-14的[应用中心全部列表、滚动条与SVG图标](device-validation-phase6.md#应用中心全部列表滚动条与播放器svg图标)：最终Debug清单1.0.29的全部含18个下载入口及内置播放器，自装程序独立归其他应用；审核后的SVG图标、列表/分类/详情滑块和列表静止淡出取得实际窗口像素证据，未清数据，头显体验待确认。

当前固件下AVF的已验证能力与自定义Linux启动边界见[AVF可行性结论](device-validation-phase6.md#avf可行性结论)。

2026-10-14的[LibreOffice启动修复](device-validation-phase6.md#libreoffice启动链与历史配置复核)已修复Guest绝对软链接核验及启动器proc挂载误判；26.8.0-3签名升级和Debug1.0.30/1.0.32正常三入口通过，图标、模板及代表性保存操作已取证。当前共享隔离解码可用，无需恢复旧全局bwrap绕过；完整办公审核及头显验收仍开放。

2026-10-12的[VS Code视频解码现场监控](device-validation-phase6.md#vs-code-视频解码路径现场监控)确认原厂媒体库映射、当前会话无Host硬解调用及Android codec资源，运行证据指向软件解码；用户报告整体流畅但音画偶发卡顿，具体decoderName、视频独立帧率及卡顿因果未取得，不改变应用审核状态。

|文档|范围|
|---|---|
|[设备权限](device-validation-early.md)|release 应用域的 KGSL、DRM、dma_heap、ptrace、W^X 和独立 PRoot 前置|
|[Phase 1](device-validation-phase1.md)|产品骨架、density、容器生命周期和日志|
|[Phase 2](device-validation-phase2.md)|rootfs、PRoot、会话和基础恢复|
|[Phase 3](device-validation-phase3.md)|wl_shm、真实像素、方向和基本输入|
|[Phase 4](device-validation-phase4.md)|Turnip/Zink L1、L2阻断、呈现信号量复用错误与修复复验及性能限制|
|[Phase 5](device-validation-phase5.md)|多窗口、parent/popup/subsurface、关闭与可见性|
|[Phase 6](device-validation-phase6.md)|管理页中英文/持久偏好与Guest系统语言隔离、英文Search占位验证，官方供给全部与本地其他应用分类、imv中心打开策略与文件选择对话框边界、管理页单击安装/按钮间距Debug验证、显示窗口无法调回视野的头显与系统日志对照、Firefox 157.0-1本地HTTPS安装与用户网页验收、版本配方/imv 5.0.1-3局域网安装与实图、离线终端及预装foot默认尺寸、窗口集成、输入、音频、媒体、本机文件授权/映射、媒体尺寸对照、测试集上传三种复制语义、Writer/Mousepad通用容器恢复及正常/强退交互验证、系统IME编辑/光标桥修复（16项自动检查，用户已确认Writer候选可见，完整矩阵开放）|
|[Phase 6.1](device-validation-phase6.1.md)|固定来源、已安装目录和 PackageService v5|
|[Phase 6.2](device-validation-phase6.2.md)|维护使用权、会话 v7 供给保护和恢复|
|[应用中心](appcenter-direct-links-validation-20261004.md)|appId+version签名单应用完整依赖合集、本地分离服务、十四入口供给及安装管理、启动防重/内置图标、Chromium L0限制|

2026-10-09的[滚轮8单位与原版imv测试](device-validation-phase6.md#鼠标滚轮8单位与原版imv测试)：Debug1.0.15已部署公共连续距离8，原版imv5.0.1-4签名重装及二进制核对通过，无清数据；最终带图启动已请求容器但仍无有效Surface，图片缩放、实体手感及普通滚动未验，保持unverified。

2026-10-08用户换装Release清除旧Linux环境，该Release未接入下载来源；最新设备已换回Debug，基础环境READY，恢复丢失的USB转发后14下载项及Mousepad真实下载安装通过，完整用户数据和应用功能恢复仍未证明；见[换签与来源边界](device-validation-phase6.md#release换签清数据与应用中心空列表)。

2026-10-07～08的[兼容改动复核与暂时回退](device-validation-phase6.md#已测应用兼容改动复核与暂时回退)覆盖已测入口、真实bwrap/原始启动链、PRoot namespace与memfd语义、VS Code5/imv4完整签名升级及文件核验。Debug客户端1.0.7保留数据，受影响新profile为unverified；旧功能证据不授予当前保护恢复配置通过，完整隔离、GPU、头显与Release仍开放。

2026-10-08的[多应用现场与最终复验](device-validation-phase6.md#多应用启动失败的现场区分)：Debug1.0.13及Glycin8正常签名配置下，Thunar出窗并完成目录切换，Firefox显示界面但内容子进程调用99后信号31失败；VS Code原SUID隔离在当前宿主能力下受限。共享XML包含与CSS修复后的Thunar符号图标及目录后退已通过；另有PNG拒绝待定位，共享图像修复不代表全部应用可用。

应用中心只剩Firefox的来源失配、Debug构建准入及完整14入口恢复见[来源恢复](appcenter-source-repair-20261007.md)。

VS Code/imv使用说明清空及Debug客户端1.0.6覆盖安装见[说明清空验证](device-validation-phase6.md#应用使用说明清空)；实际已安装/发现字段为空、APK中英文资源和16.2秒基础smoke通过，无清数据，无Linux测试窗口；本次Release与头显详情待验。

Firefox缺包后被env错误判为已安装、启动失败与卸载7007的通用目录修复见[缺包状态修复](device-validation-phase6.md#firefox-缺包却显示已安装)；Debug 1.0.6一次卸载/重装及一次实际打开通过，无清数据，本次头显与Release待验。

Firefox哔哩哔哩“不支持HTML5”的[媒体信号修复](device-validation-phase6.md#firefox-哔哩哔哩-html5-提示诊断)与[共享内存根因](device-validation-phase6.md#firefox-共享内存崩溃根因与沙箱边界)分别记录：原只读重开被拒导致父/子判据不一致，封印适配及157.0-2签名包、实际文件核验完成；等级6沙箱下的临时因果干预曾播放21.73秒/652帧，不能替代产品结果。此前Debug1.0.13及共享库8正常入口已越过图标断言并出窗，子进程调用99被拒后信号31退出。当前Debug1.0.22按用户接受范围关闭Firefox内部沙箱，网页、H.264实播和正常关闭已通过，实测软解；详见[当前配置验证](device-validation-phase6.md#firefox关闭内部沙箱配置与视频解码验证)。临时USB FIFO已清理，恢复标准开发转发；真实完整隔离、声音/GPU、头显和Release仍未完成。

当前Debug应用中心14入口恢复，已签固定路由并存；旧新发布各12合集接口、19项服务检查与一次imv真实HTTPS下载安装通过，本轮未换装或清数据，见[来源恢复](device-validation-phase6.md#debug应用中心固定发布路由恢复)。后续实验统一Debug，不自动交接Release。

GIMP3.2.6-2当前由管理员确认正常使用，Debug1.0.13共享解析的主机10项、产品传输11项、真实GTK六种调色及实际图标、新建画布和绘画证据见[共享实现](device-validation-phase6.md#公共图像隔离实现与验证)。[新建对话框父子关系](device-validation-phase6.md#gimp-新建图像对话框的迟到父子关系)的共享迁移已部署并生效；2026-10-09确认默认策略漏报已知父关系导致先独立后合并，采用上游配置提前声明；Debug1.0.16首次直接嵌入、无独立容器及一次取消后主窗保持出图通过，I06已解决。[首次窗口尺寸](device-validation-phase6.md#gimp重装后的初始窗口尺寸)系统默认1720×976已生效；重装保留的719×454个人会话已按用户要求只修正尺寸。Debug1.0.14原窗口及该会话副本首启均2150×1266，实际像素、其余配置保留及测试清理通过，I07已解决。

2026-10-09的[应用数据清除与重置](device-validation-phase6.md#应用数据清除与重置)：Debug1.0.15保留数据部署，14入口/12软件审计、8款/10入口固定策略；221项客户端、122项服务器及11项实际Android夹具检查通过。imv取消/过期确认、重置、运行中拒绝、清除卸载/签名重装、普通卸载保留配置/文档及恢复后四象限像素通过；自有窗口和数据已清理，头显操作及Release不在已验证范围。

2026-10-27的[VS Code终端字体修复](device-validation-phase6.md#vs-code-集成终端字体诊断)：旧冻结底座未包含标准规则，安装及已有环境启动现已接入一次性迁移；143项模块测试、最终Debug保留数据安装及34条规则/九组实际等宽/集成终端画面通过。新rootfs安装由单测覆盖，未清数据重装真机；头显及完整应用审核另验。


2026-10-26：[蓝牙触控板滚动诊断](device-validation-phase6.md#蓝牙触控板滚动诊断)进行中，用户确认公共修复起效但明显卡顿；按要求移除监听与逐事件指针日志，保留滚动修复，无监听Debug已保留数据安装，78项窗口模块测试通过，流畅性待用户体验。

2026-11-01的[干净目录系统初始化](device-validation-phase6.md#干净目录系统初始化与只读文件覆盖)：新源码目录自行取得并生成全部初始化资源；修复0555文件覆盖及旧仓库显式降级运行依赖后，独立Debug从ABSENT/IDLE完整到SUCCEEDED/READY/RUNNING，14项文件/包状态检查通过。验证安装已清理，正常应用与个人数据保持，Release及图形应用验收不在范围。

## Gate 状态

通用跨空间拖放已接入；鼠标系统前置实验、主机验证与未证明项见
[Phase 6](device-validation-phase6.md#跨空间拖放系统前置与实现边界)；真实Linux应用数据消费仍待验。

|Gate|已验证|未证明/限制|
|---|---|---|
|G0|独立 PRoot + Arch glibc|当前 ARM 全部异常恢复矩阵|
|G1|独立容器/Surface|最新 Release 与头显目视|
|G2|Wayland/shm 正确出图|L0 只作诊断|
|G3-A/B|Turnip/Zink L1 正确性，OS 6.2 Debug 基线回归|持续性能、Release与头显|
|G4|L2 跨驱动导入受阻|不能宣称零拷贝|
|G5|Debug 多窗口基线；通用正常关闭/模态等待/强退及共享client范围实验|Writer/Mousepad产品保存缺陷未修；系统X无法经finish/Back拦截，Linux重新承载、性能、长稳、Release未证|
|G6|未完成|可选 XWayland 不阻断 Wayland MVP|
|应用中心|OS6.2 Debug：326包/654成员、十下载入口；Firefox 157.0-1签名安装、实际网页像素与管理员确认，客户端verified及本地部署完成；imv 5.0.1-3安装/图片证据按对应发布记录|Firefox保护降级/GPU未核实、Chromium L0/GPU失败/沙箱禁用；完整自动矩阵、故障恢复、头显与APK Release独立待验|

应用可用性确认及实际检查范围见[应用中心验收](appcenter-direct-links-validation-20261004.md)。
Firefox配置、profile证据与清理见[Firefox](device-validation-phase6.md#firefox-供给与验收)。
QQ 3.2.34-53644修订3在Debug客户端1.0.28以获用户接受的QQ专用无沙箱入口完成签名更新和登录窗口出图，原始SUID沙箱秒退已解决，见[QQ](device-validation-phase6.md#qq-linux-安装验证)；审核仍为unverified，登录后功能、GPU/安全及APK Release范围独立记录。

VS Code、Moonlight、Remmina三款签名安装、入口及代表性内容范围见[三款应用](device-validation-phase6.md#vs-codemoonlight-与-remmina-vnc-安装)；clientVersion 1.0.3，仍为unverified。
Remmina 1:1.4.43-3-rdp1、FreeRDP 3.32.1与clientVersion 1.0.6的Debug签名安装、实际RDP/VNC加载、普通窗口像素及图形准备恢复见[Remmina连接诊断](device-validation-phase6.md#remmina-连接-windows-的协议与网络诊断)；头显误连Wi-Fi导致TCP超时，切换正确网络后头显及实际Guest的3389连接与RDP协商通过；Debug现场核验实际Windows画面与native键鼠事件，管理员确认本次头显键鼠可控制Windows；管理员对照确认PICO互联保持连接时RDP键鼠失效，完全断开后恢复；互联窗口消失不等于断联，底层机制与正式审核/性能/Release仍待验。
VS Code当前修订1.140.0-4及clientVersion 1.0.5的Debug签名重装、普通终端CLI和项目树实图见[终端命令入口](device-validation-phase6.md#vs-code-终端命令入口)。用户明确要求的Release构建、独立签名换装及静态smoke通过，换签已清数据并保留home/设置备份；环境恢复、Release来源/CLI与头显未验，见[Release范围](device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。
Moonlight升级前6.1.0-7启动Surface曾有亮暗/近白跳变，通用输出密度修复保留；日志显示共享L1新尺寸缓冲fence未就绪仍上传六次。该路径已修正为无可用旧图时整帧延期并有界重试，单次启动无闪屏不能证明彻底解决，见[当前日志诊断](device-validation-phase6.md#当前设备启动与缩放日志)。
Moonlight硬解：Debug客户端1.0.12、Linux包6.1.0-9已接入共享MediaCodec及私有FFmpeg；AVC/HEVC真实像素、120帧连续输出、flush/EOS和拒绝协议通过，正常入口自检实际HEVC出帧，缺失弹窗消失。管理员确认本次启动无闪屏，缩放及因果未证；AV1/Main10/HDR不开放，串流、头显及Release未验，保持unverified，见[硬解验证](device-validation-phase6.md#moonlight-硬解桥实施与验证)。
Moonlight6.1.0-9/Debug1.0.15的弹窗频闪已复验通过：A840改用已有GPU blit清屏，rev16缩放前后94/94源帧正常，实际验证层错误0，一次完整quick GPU/窗口回归通过；正常原弹窗由管理员确认不再频闪。既有共享修复保留，当前QTI HEVC自检真实出帧，详见[弹窗根因及验证](device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。
Moonlight6.1.0-9/Debug1.0.15的弹窗频闪已复验通过：A840改用已有GPU blit清屏，rev16缩放前后94/94源帧正常，实际验证层错误0，一次完整quick GPU/窗口回归通过；正常原弹窗由管理员确认不再频闪。既有共享修复保留，当前QTI HEVC自检真实出帧，串流未配对，详见[弹窗根因及验证](device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。
C源码部署及GCC/Make真机编译见[开发示例](device-validation-phase6.md#c源码测试项目与工具来源)。

共享空间显示使用同tag复用，89项app/62项window-host单测、13项真机显示专项与16.8秒基础smoke通过；
原窗口/代次/peer保留并获得Android焦点。显示改动完整矩阵55/56，popup configure/commit失败；
头显系统最小化、空间位置、媒体显示及Release未证，见[管理页](device-validation-phase6.md#spatialstudio管理页面)。

设置与应用中心共用左侧130dp紧凑侧栏、通用合并及键盘输入法限制见[紧凑侧栏与联动](device-validation-phase6.md#设置紧凑侧栏与键盘联动)：213项JVM及最终Debug导航/收起/返回保留、普通入口强制系统和非法切换拒绝通过，保留数据且恢复原选择；实体悬停观感待验。

六页固定标题栏、纯黑32sp最高标题、灰色统一正文及输入设置精简见[设置层级与主窗口正文样式](device-validation-phase6.md#设置层级与主窗口正文样式)：最终Debug保留数据安装，211项JVM、32项Android连接、字号短提示及标题像素通过；完整按钮交互和8dp候选间距待头显确认，未执行Release。

内置Fcitx拼音、输入法选择与候选大小见[候选浮层及中英文验证](device-validation-phase6.md#全功能键盘中文候选浮层)：最终Debug保留数据安装，299项JVM、32项Android连接、真实选词/中英文切换及重建保持、普通键盘内置输入与缩放通过；紧凑版相对位置和内容获用户确认，最新8dp间距的遮挡观感与设置交互待验，Release不在本轮范围。

Linux软键盘入口设置的偏好/输入连接分离、19项Android连接检查、实际终端即时策略及Activity重建见[键盘设置](device-validation-phase6.md#linux软键盘入口设置)；Debug基础通过、无清数据，完整矩阵39/46且GPU供给相关7项失败，用户头显已确认图标隐藏且中文候选正常，并测试采纳简短文案及默认隐藏，候选选择/切窗/缩放扩展及Release待验。

规划及完整任务状态在 [路线图](../progress/roadmap.md) 与阶段 TODO。

Chromium哔哩哔哩全屏立即退出的共享合成器原因、通用协议修复、真实网页DOM/播放、1400×900缩放/Activity重建和PixelCopy证据见[网页全屏](device-validation-phase6.md#chromium-网页视频全屏立即退出)。当前Debug客户端1.0.6，同签名覆盖无清数据；头显和Release仍需独立验收。
Release 操作命令与数据影响见 [应用中心验证](appcenter-direct-links-validation-20261004.md)。

窗口应用名称的独立Task、晚到app_id/连续标题、PRoot程序名、自装NoDisplay入口、
重建/resize/restore与终端派生证据见[Phase 6](device-validation-phase6.md#空间窗口应用名称)。
Debug专项18项及完整56项通过；导航栏目视、实际最小化和Release仍未证明。

整体界面大150%/中125%/小100%及保存确认后重启见[Phase 6](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。
首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp及重建当前尺寸见
[尺寸验证](device-validation-phase6.md#按字号放大的首窗上限)。447项JVM、63项window-model、
Debug foot三档与3000×2000 resize/重建/显示/真实像素通过；完整矩阵51/54，EGL中心像素
与关闭收敛三项失败。Debug换签清数据后rootfs/overlay、GPU与GIMP已恢复，旧home/设置
未回写；当前clientVersion1.0.6安装包补查GIMP中档正式启动/150%独立进程外沿宽1099.5/1320dp及欢迎页像素通过，管理员确认当前比例正常；平台头显三档/远近及此策略的Release仍未证明。

复制文件后多窗口无法点击的两次真实ANR及统一剪贴板修复见
[Phase 6](device-validation-phase6.md#文件剪贴板触发的-anr)。主线程coerceToText读URI触发
百MiB分配/阻塞GC；Debug改为inline文字及64KiB UTF-8限制，354项JVM、6项ClipData契约
和基础smoke17.8秒通过。原文件复制后的头显复验待验；完整矩阵仍有UNKNOWN/status0
进程退出/背景service限制，不能把本轮基础通过扩大为完整G3/G5。未清数据，Release未验。

当前配方/版本选择、imv已确认版本的单应用合集安装/缓存循环与Surface像素见
[Phase 6](device-validation-phase6.md#应用版本配方与-imv-供给)。管理员确认imv当前缩放可用，当前十一个下载入口及内置foot由管理员确认；[当前版本验收](appcenter-direct-links-validation-20261004.md#当前应用验收)与自动设备/Release证据分开维护。

- Phase 6官方供给/其他应用分类：范围及命令见[分类验证](device-validation-phase6.md#官方供给与其他应用分类)。

Chromium的官方包、无沙箱入口、共享ANGLE与浏览器窗口GPU边界见[启动与GPU实现](device-validation-phase6.md#chromium-启动配置与-gpu-实现)。用户确认全屏有效；当前 Debug 设备包为 Chromium 153.0.8010.36-1。本地1080p60 H.264 实测使用 FFmpegVideoDecoder，30秒解码约29.1帧每秒、丢102帧，浏览器窗口GPU与标准Linux硬解接口受限，见[本地视频与根因](device-validation-phase6.md#chromium-视频硬解接入条件)。

VS Code当前已接受配置：code1.140.0-6与Debug1.0.14通过应用中心安装、单窗实际项目/源码、CLI及集成终端编译运行，已收录；关闭内部沙箱限定于该配方，宿主隔离能力及Release边界保持，见[当前配置与验证](device-validation-phase6.md#vs-code-关闭内部沙箱配置的部署与验证)。

VS Code客户端1.0.15/code1.140.0-7的精确CLI修复、签名更新及正常输出为空已在Debug验证；两次出窗因采集时无Surface及Host重启未完成画面复验，不再重复开窗，见[额外提示](device-validation-phase6.md#vs-code-正常命令的额外提示)。

当前播放器默认内置、正常入口与原生4K60软硬解对照见[Phase 6播放器验证](device-validation-phase6.md#spatialstudio播放器4k60软硬解对照与默认内置)；GPU输出更新率不等于头显光学帧率。

Host-backed Linux标准硬解候选、固定Chromium构建接口及分步停止线见[标准硬解规划](linux-standard-video-decode-plan.md)；规划与实际实现分别判断。

Linux标准硬解首轮实施的真实Guest设备访问、V4L2初始化拒绝、私有4K帧交付及亮度参考见[Phase 6首轮实施](device-validation-phase6.md#linux标准硬解首轮实施与guest出帧)；物理V4L2设备受限的证据保持。[用户态队列与真实dma-buf消费](device-validation-phase6.md#用户态v4l2队列与真实dma-buf消费)证明Guest GPU出图；新增[普通libc与FFmpeg标准消费](device-validation-phase6.md#普通libc调用与ffmpeg标准后端硬解)证明原版FFmpeg诊断配置下硬解300帧，普通FD GPU检查60秒48.97fps未达4K60；完整设备/stateful、Chromium及编码仍未完成。

[无root条件下的Chromium最小接入关口](device-validation-phase6.md#无root条件下的chromium最小接入关口)记录固定官方包的运行开关、stateful初始化合同及Linux MMAP分支；自编译无窗口检查四项不满足，当前NV12仍受浏览器GL格式条件限制，不要求root或扩大设备权限。

[初始stateful硬解与SharedImage边界](device-validation-phase6.md#初始stateful硬解与sharedimage边界)记录零尺寸/SPS、真实首帧SOURCE_CHANGE、16输入槽及crop真机300帧，原版FFmpeg与实际GPU画面回归；Chromium的SharedImage注册条件不能通过单改RGB格式绕开。

[同FD播放恢复与标准控制查询](device-validation-phase6.md#同fd播放恢复与标准控制查询)记录保留映射、在途停止后关键帧恢复420帧、两段软件参考一致及只读批量控制真机检查；无窗口，不代表完整seek或Chromium可用。

[媒体FD替换与活动会话保留](device-validation-phase6.md#媒体fd替换与活动会话保留)记录dup2/dup3、满额及目标替换主机检查，实际硬解首帧后关闭源FD仍可播放/恢复420帧；只覆盖同进程libc，不代表跨进程或Chromium可用。

[原版Chromium硬解实测与链接边界](device-validation-phase6.md#原版chromium硬解实测与链接边界)记录官方二进制一致、4K60仍用软件解码、DRM/EGL初始化失败及系统FFmpeg不能动态接管；未通过浏览器硬解或GPU Gate。

[Chromium r9正常入口](device-validation-phase6.md#chromium正常入口放大修复与r9交付)记录真实QTI硬解、有界重采样及普通/全屏复验；[最新4K60对照](device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)分别记录计数与CPU，未证明独立显示帧率优势；[商城供给](device-validation-phase6.md#chromium特供版商城供给与硬解完成)维护特供版签名事务与硬解完成范围。

2026-10-11的[Chromium硬解分段诊断与性能修复](device-validation-phase6.md#chromium硬解分段诊断与性能修复)：定位IPC/逐帧分配与软件4K纹理缩放的独立成本，r8有界图像所有权池已编译，同帧PixelCopy PSNR50.37dB；空间隐藏会停止回执，最终对照固定Debug回执节奏；最终软硬解及渲染对照在对应分册维护，未完成浏览器GPU、长稳、头显或Release验收。

- [Chromium B站实际视频播放诊断](device-validation-phase6.md#chromium-b站实际视频播放诊断)：1080P60同片段网页内/全屏对照；全屏CPU纹理放大瓶颈已由r9修复，持续60fps开放。

- [Chromium正常入口放大修复与r9交付](device-validation-phase6.md#chromium正常入口放大修复与r9交付)：原用户配置、正常入口与全屏真实复验，放大回退消除，持续60fps未达。

- [Chromium r9剩余帧率与延迟分析](device-validation-phase6.md#chromium-r9剩余帧率与延迟分析)：平均硬解出帧约60fps，CPU消费和调度尾延迟仍在；脚本回调不是头显FPS，后续优化需贯通PTS。

Chromium剩余60帧差距与实际B站全屏路径的媒体/Viz/Wayland采样见[出帧延迟诊断](device-validation-phase6.md#chromium剩余出帧延迟诊断与r10采样)。

r9 Chromium修订与自编译Host播放器的4K60软硬解对照（不直接套用r13）、计数边界及停止修改范围见[最新复测](device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。

小红书视频及整页点击卡顿为新反馈，已采到浏览器子进程主线程高CPU，具体标签归属及脚本/布局根因未确认；见[待定位范围](device-validation-phase6.md#chromium小红书视频卡顿待定位)。

[Chromium最小硬解r13](device-validation-phase6.md#chromium-最小硬解修订)：只保留Host解码器和必要编译修复，Debug商城与实际QTI/全屏验证完成；附加绘制/动画诊断已清理，首次启动一次断连未定位，回退制品保留。

2026-10-13的[Chromium与VS Code并发启动](device-validation-phase6.md#chromium与vs-code并发启动失效)已从现场确认Android数量清退PRoot，默认上限32；用户接受设备上限256，最终Debug双应用启动、菜单及正常关闭通过，数据保留；共享独立退出检测真机与79项单测通过，默认配置限制、完整恢复及长稳独立维护。

2026-10-13的[Firefox标签崩溃诊断](device-validation-phase6.md#firefox当前标签崩溃与继承过滤冲突)：当前Debug1.0.21与157.0-2仍发生调用99、信号31；同UID三项无窗口对照确认自身允许策略下仍有继承零标记拒绝，安全分流兼容方法待评估。随后按用户接受范围完成[Firefox内部沙箱关闭与解码验证](device-validation-phase6.md#firefox关闭内部沙箱配置与视频解码验证)：Debug1.0.22网页、H.264实际画面和正常关闭通过，FFmpeg RDD的hw=false，实测为软解；封印保持、数据未清，完整审核与头显待验。

用户保留Firefox窗口报告新网页无法联网；[同窗网络诊断](device-validation-phase6.md#firefox现有窗口新网页连接停滞)确认旧进程中Guest HTTPS和Firefox DNS成功，但浏览器新请求停滞。设备后续更新并重启至Debug1.0.25，新Firefox进程成功加载同一HTTPS页面；旧会话进入恢复页面，原故障原因仍待定位。

2026-10-14的[Firefox157.0.1供给与软件版本展示](device-validation-phase6.md#firefox15701供给与软件版本展示)已完成官方源码适配包、签名本地供给及Debug客户端1.0.29部署，18入口的软件版本与精确包版本分别记录。141项服务器、83项目录与99项app单测及16合集核验通过；真机签名升级、实际157.0.1版本、目录展示值、正常入口百度HTTPS实图与正常关闭通过。新版媒体、详情头显目视及完整审核未验。

2026-10-14的[Chromium启动耗时分段诊断](device-validation-phase6.md#chromium启动耗时分段诊断)使用Debug客户端1.0.29和153.0.8010.36-5；音频首次启动前置等常驻命令退出3秒，浏览器命令至首次图像提交约5秒，首次图像到Host首帧约0.19秒。窗口按真实图像提交事件打开，未发现首次开窗定时延迟；Linux默认处理器为Chromium，xdg-open新进程首帧约5.4秒、同窗转交约3.15秒，直接调用对照约2秒；实际网页像素及清理通过。完整冷/热统计、用户原链接和初始化内部归因未验。

- [Electron四款新应用接入与来源边界](device-validation-phase6.md#electron新应用接入)：Postman、Obsidian官方ARM64与Discord/Vesktop、Slack/Slacky社区包已在Debug1.0.25安装；正式商店文案与图标接入、两款社区包共升级和正常入口出图通过，账号与完整功能由用户验收。

2026-10-16的[微信部署验证](device-validation-phase6.md#微信-linux-部署验证)：[Turnip A8xx存回模式默认值遗漏](device-validation-phase6.md#a8xx-gmem存回模式默认值遗漏的因果对照)已转公共Mesa补丁与GPU修订17，最终Debug公共GPU/窗口62项和独立用例72帧通过，用户确认原公众号花屏解决，详见[产品复验](device-validation-phase6.md#公共驱动修复与修订17复验)。[初始字体扩展](device-validation-phase6.md#扩展初始中文与符号字体供给)新增中日韩与扩展符号两款，50项Debug检查及真机自动补齐、联合字形覆盖通过；保留数据覆盖安装，原昵称等待手机登录后视觉复验。主窗另一问题及审核开放，Android Release不在本轮范围。

2026-10-14补充[普通Arch桌面与空间窗口启动时序对照](device-validation-phase6.md#普通arch桌面与空间窗口启动时序对照)：上游Wayland协议、KWin与Sway都在首buffer满足后映射应用内容；SpatialStudio额外串行创建PICO/Android承载与Surface，前次整段约0.18～0.19秒。仅机制对照，无同硬件原生Arch时延或净成本证据；未新增设备实验或实现改动。


2026-10-15的[Codex官方桌面兼容核验](device-validation-phase6.md#codex官方桌面应用兼容核验)：官方ARM64包26.1007.71326修订2已签名供给并部署Debug，按用户接受配置仅关闭本应用图形沙箱，正常登录画面通过。登录未跳转已通过当前用户默认浏览器配置修复并复验；认证服务返回地区不支持，登录、命令隔离及管理员审核开放，未清用户数据。

2026-10-15的[浏览器默认关联](device-validation-phase6.md#浏览器安装后的默认关联与设置页切换)：Chromium7、Firefox4及Debug1.0.35已部署；安装钩子明确桌面用户名，修复同UID误选原始账户。真实签名升级、空配置及已有选择保留通过；Firefox设置页与Chromium原生设默认动作成功，Chromium按钮目视开放，未清用户数据。

- 2026-10-15：[DeepSeek Harness空帧修复](device-validation-phase6.md#空websocket帧发送修复与复验)：修订3及Debug1.0.38完成签名升级，数据保留；两份依赖修复后60秒58次心跳应答、零断开，实际状态区域通过，命令权限及审核仍开放。

- 2026-10-27：[初始默认软件与旧环境补装](device-validation-phase6.md#初始环境默认软件与旧环境补装)：签名离线快照和主机检查通过；真机缺少imv/Mousepad，待用户保存关闭Tabby后部署补装和正常入口验证，未清数据、未安排Release。

- 2026-10-27：[Firefox文件启动与默认媒体关联](device-validation-phase6.md#firefox文件关联入口绕过启动环境)：标准desktop复用既有启动环境，Firefox/imv的JPEG实图及Thunar默认视频真实播放通过；真实签名补装imv、Mousepad；最终Debug空白初始化及实际默认入口另已通过，见上方初始化记录。
