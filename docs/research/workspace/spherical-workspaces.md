# 曲面平铺与焦点工作区可行性

[空间布局与窗口](README.md)

> 2026-11-06的实施前调研，正文源码事实指当时版本，候选参数/算法不是用户指定实现；后续源码与验证分级见[实施映射](../../design/desktop/implementation/README.md)。产品目标见[空间桌面设计](../../design/desktop/experience/README.md)，系统责任见[Spatial Shell架构](../../design/desktop/shell/README.md)；当前窗口管理器按[进展](../../progress/progress.md)暂停，待用户完整调整方案，不据本文继续实施。

## 结论

现有单Stage、稳定WindowId、逻辑/呈现分离可以作为底座，不需要替换PRoot、Smithay或GPU链路。需要新增的是统一工作区编排、离散布局、导航视口、操作外壳策略、呈现驻留及事务式转换，不是三个独立窗口管理器。SDK提供基础实体、位姿、透明度、目标事件及Full Space追踪，没有直接提供本产品要求的无限平铺或焦点任务系统。

[INFERENCE] 建议采用可调双向曲率的有限布局面，而非把所有窗口包在完整正球面上；自由多窗始终保留，曲面平铺与焦点工作区仅有一种处于活动管理状态。保留另一模式的布局记忆不等于保留其管理器、命中或呈现资源。

## 当前源码事实

|范围|现有实现|不能据此承诺的能力|
|---|---|---|
|逻辑真源|`ShellWorkspace`保存窗口/组/目标；`WorkspaceController`持有进程内实例|没有独立行工作区、列、滚动偏移、网格或进程死亡恢复|
|布局|`ShellLayout.arc`按人数×30°并封顶120°；`focus`只有一个primary及辅助窗|ARC不是无限条带，FOCUS不是多窗口焦点区域|
|运动|`ShellSceneController.beforeFrame`统一写显示位姿；`ShellMotion`从当前呈现中断；附件由`ShellAccessoryMotion`接管|不能再让平铺、焦点和附件各自直接写同一root|
|隐藏|`ModelWindow.minimize`释放输入、停用root并通知Guest可见性；Scene仍遍历窗口，tick可早退|隐藏不等于回收所有Surface，也未证明所有Guest确实停止生产|
|销毁|`ModelWindow.close`释放目标并发送surface gone；`ImmersiveScene.remove`还删除Shell关系及附件|不能把关闭路径直接当虚拟化park；底层是否保留内容会话须分别定义|
|尺寸|`previewResize`遵守应用min/max，唯一提交点使用ticket/revision/真实首帧|还需独立产品min/max及网格可行性；不能逐动画帧重配buffer或用视觉scale冒充应用resize|
|组与附件|groupId单值；普通激活与主舞台提升分离；modal阻塞操控，FLEX有独立驱动|转换须原子更新归属及附件，不可绕过modal或覆盖已有会话|
|点阵移动|四条完整矩形边带均注册为MOVE控制；点阵是带内视觉，眼手和鼠标均走既有空间移动分派|本轮静态/几何证据不等于实机pinch成功率，也不覆盖其它窗口遮挡时的物理操作|

主要源码入口为`SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/`下的`ShellWorkspace.kt`、`ShellLayout.kt`、`ShellSceneController.kt`、`ModelWindow.kt`、`ShellInteraction.kt`、`ShellWindowFrame.kt`和`ImmersiveScene.kt`；宿主生命周期位于同模块的`SpatialWindowHost.kt`与`WindowContainerRegistry.kt`。旧五种组布局仍是当前实现；用户决定在新系统完整切换时删除旧实现与入口，不能提前把现有代码描述成新系统。

## 一手资料与适用范围

下列为2026-11-06核对的官方动态文档，不引入niri或Apple实现依赖。PICO语料标注OS6.1，本项目BOM6.1.9/SpatialUI1.2.5；实际设备固件与运行证据仍以真机分册为准。

|来源|核对事实|适用边界|
|---|---|---|
|[Mac台前调度](https://support.apple.com/zh-cn/guide/mac-help/mchl534ba392/mac)|控制中心/系统设置开启整体模式；局部拖放形成或移除群组；群组可同时包含多个App窗口|官方产品名为台前调度/Stage Manager，是窗口组织功能；不能据此宣称Apple采用本项目拟议内部架构|
|[niri官方仓库](https://github.com/niri-wm/niri)|列组成向右无限条带，工作区垂直动态组织|借鉴组织行为；不替换合成器、不移植代码、不外推为空间手势|
|[niri布局](https://niri-wm.github.io/niri/Configuration%3A-Layout.html#center-focused-column)|`never`是默认，离屏列滚至视口边；`always`总居中；`on-overflow`在新旧焦点列不能同时容纳时居中|niri并非任何焦点变化都强制居中；XR须另定舒适视口与输入意图|
|[niri手势](https://niri-wm.github.io/niri/Gestures.html)|触控板三指横向移动视图、纵向切工作区，四指纵向总览；鼠标有显式Mod操作；拖放有边缘驻留导航|PICO是否分发这些手势须真机核对，不能直接把Linux合成器的输入所有权复制到Android应用|
|[niri工作区](https://niri-wm.github.io/niri/Workspaces.html)|上下切换、重排，序号是当前位置而非稳定身份；末尾保留空工作区|本项目须自有稳定身份，不能拿显示索引保存关系|
|[niri浮动窗口](https://niri-wm.github.io/niri/Floating-Windows.html)|浮动不随平铺滚动，有明确切换命令；固定窗/对话框可自动浮动，浮动层始终在平铺之上|仅借鉴自由/管理窗口分工，不复制其层序；本项目保留原置顶、距离及模态规则|
|[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)|公开语料标PICO OS6.1，并要求设备行为另核实|语料版本不是设备固件证明|
|[空间容器与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)|Stage是Full Space场地，同一应用可有一个Stage；其它应用进入后台|自由/管理共存限本应用同一Stage，不是接管其它Android应用；不引入大Volumetric或源PICO窗口|
|[自定义空间交互事件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_自定义空间交互事件.md)|SpatialPointerInfo有targetedEntity、pressed、view-local三维位置|能实现应用内明确目标交互，不证明任意位置全局pinch的独占仲裁|
|[6.1.9 HandTrackingProvider](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-provider/index.html)|RequiredFullSpace，双手关节追踪须管理DataProvider生命周期|手数据不等于系统手势优先级；不承诺Shared或后台全局手势|
|[Apple空间布局](https://developer.apple.com/design/human-interface-guidelines/spatial-layout)|重要内容位于视野中央；避免内容绑定头部；优先间接手势、留足目标间距，避免窗口过多|人体工学参考，不复制visionOS的API、点数、Digital Crown或权限；PICO舒适角域需真机确定|
|[Apple运动设计](https://developer.apple.com/design/human-interface-guidelines/motion#visionOS)|保留静止参考系，避免周边强运动和整个虚拟世界旋转，允许取消、减少不必要动画|小范围移动内容而不转环境；具体速度/距离仍须目标头显验收|
|[Kurtenbach与Buxton，CHI1993](https://www.billbuxton.com/MMExpert.html)|径向方向选择和取消可减少熟练后的菜单寻找成本|笔/鼠标实验不证明PICO手势误触率；导航盘按用户决定暂缓，不进入本轮实施依赖|

已核对的知识图谱6.1语料包含HandTrackingProvider、SpatialPointerInfo与TransformComponent原始文档；图谱推断节点不作独立证据。未发现可直接承担无限工作区或系统级pinch仲裁的公开窗口管理API，不代表否定所有固件私有能力。

## 产品与架构推导

### 系统命名与入口

[INFERENCE] Spatial Shell仍是整个应用窗口壳，新增子系统称工作区编排/Workspace Orchestration，用户入口称工作区布局/Workspace Layout；三个状态建议为自由多窗/Freeform、曲面平铺/Curved Tiling、焦点工作区/Focus Workspace。名称是本项目建议，不是PICO或Apple官方类型。

全局入口与窗口入口不是互斥方案：前者选整体模式，后者表达整理当前窗口的意图。单窗操作可以建立含原窗的新工作区，但窗口本身不改变为容器身份。若操作会从当前另一管理模式切换，必须明确影响全部管理窗口，不能以局部按钮静默切换全局。

### 焦点与XR视口

[INFERENCE] 区分正文输入焦点、显式导航目标、目光hover和工作视口。固定工作参考点下建立逻辑舒适视口，不把相机全部渲染FOV等同可舒适阅读区域。头转/hover不滚动；普通正文点击只给输入焦点；上一窗/下一窗、选工作区或明确找回窗口才触发最小必要滚动。默认保证目标完整进入舒适区，不默认每次都强制居中，另有明确居中命令。

显式导航可以采样一次当前朝向确定舒适区，动画期间锁定该次目标，不持续追头；这只改变导航目标，不偷偷移动工作参考点。拖动、正文按下、模态或尺寸事务未完成时应拒绝/延迟会影响其几何的导航；不可让按钮在捏合中逃离。超宽窗无法完整容纳时须使用明确适配操作或拒绝，不默默缩小正文。外围预览只负责带回窗口，不直接转发正文点击；不可见目标不命中。

### 曲率与朝向

球面有限、闭合且有极区退化，把无限条带对360°取模会让不同窗落到同一方向；纬度越高同纬圆周越短，固定经度间隔不能保证平面窗不相交。无限必须属于逻辑坐标，实际映射有限前向视口，不做背后包围和极区挂窗。

[INFERENCE] 曲面只决定窗口中心，平面窗朝向独立朝固定阅读参考点求解，并保留稳定向上方向；不弯曲内容像素。独立横/纵曲率不应被表述成精确正球面。对非球面，表面法线与指向阅读中心通常不同，不能同时承诺严格切面和全部窗口正对同一点；本产品优先后者。可选位置面须校验正向单调、局部间距和法线；水平更包围、纵向更平缓是候选默认值，不是已验证参数。

中心间距还须纳入平面四角、管理态外壳和真实附件的三维占用包络；不能只按正文宽度或中心弧长防穿模。过渡路径也要验证包络，必要时局部退让/淡变，不旋转整个环境。自由窗可以依用户放置与管理区域重叠，不因管理布局自计算就擅自搬动自由窗。

### 转换约束

[INFERENCE] 自动转换应指用户选择目标模式后系统计算迁移，不是根据目光、头动或短时重叠猜测模式。管理尺寸不能覆盖自由偏好尺寸；退出时使用自由尺寸记忆和一次性有间距的展开目标，保留相对顺序，不把所有窗叠在旧锚点。状态快照不持有活跃Surface/Entity，布局记忆可保留而旧驱动必须退役。

整数尺寸、原有自由尺寸、原有世界位姿和任意数量窗口同时完整可见不能无条件兼得。建议退出自由只展开当前工作集，后台窗保持普通最小化；全量摊开是明确动作而非默认。平铺工作区与焦点任务优先保留已有对应，否则由相对顺序生成转换预览；容量或应用约束不可满足时保留源状态并解释，不伪造成功。

## 本轮定向核查与未证明范围

点阵已接入四条完整MOVE边带，无需新逻辑。基于上一轮实际编译的生产几何导出，将四方向、三个滑动位置、每边12个点阵光晕的16个边界顶点映射到真实边带矩形，共144个点位置、2304个边界样本，全部在移动命中区域内；源码分派确认这些MOVE控制同时覆盖眼手和鼠标移动。此检查不启动设备、不证明物理捏合识别或复杂遮挡。

候选舒适视口最小滚动规则通过4097个区间样例，其中425个已完整可见目标保持不动；候选几何比较也确认非球面法线不能直接替代阅读朝向。两者仅验证提案数学性质，没有新运行实现，不是新布局功能测试。临时结果放在Git忽略的`tmp/workspace-research-20261106/`，生产几何来自`tmp/shell-visual-20261106/production-visual-geometry.json`。

设备本轮休眠，未唤醒、未启动或重新安装应用。没有修改运行代码；本轮不构建APK、不执行设备测试。大量窗口内存、Guest节流、Surface park/reattach、头动、实体手势、组交换与连续滚动预算仍未证明；无限仅指逻辑结构不设固定数量上限，不代表无限进程或GPU资源。真机Gate须在方案确认后针对最终Debug实现建立，不借用旧有限组证据或本轮数学检查冒充通过。

