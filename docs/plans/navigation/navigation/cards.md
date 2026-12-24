# 卡片收纳、球体与细柄

[Full Space 全局导航栏](README.md)

## 固定半径与递减弧段增量

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[组件设计](../../../design/desktop/shell/attachments.md#components)，固定悬浮球牌扇半径，将相邻间距和弧段范围解耦。前几次新增牌大幅扩弧，之后增量递减到固定值。稀疏阶段均分间距，密集后固定已有间距并沿弧加牌。牌扇首尾接近时使用同一弧段滚动查看溢出项。核对半径、增量、密集露出和滚动后的窗口身份，Debug仅安装后交头显手测。

2026-11-21 固定牌扇半径109dp，新增牌的弧段增量从22°依次减到18°、16°、15°、14°。11张进入密集，已有间距固定，后续使用14°。21张时保留首尾间隙，更多牌通过滚动查看。静态投影已核对左上角与首尾间距，Debug打包、规格源码编译、模块边界及静态检查通过，已保留数据仅安装。头显叠放、滚动和点击待手测。

## 逆时针偏角和悬浮球圆心

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[组件设计](../../../design/desktop/shell/attachments.md#components)，将20°偏角改为逆时针，牌扇复用导航球的中心坐标，缩紧牌心间距以减少半径。核对牌心共圆和多牌左上角露出，完成静态检查、Debug打包及仅安装后交头显手测。

2026-11-21 已使用悬浮球中心作为牌扇圆心。牌面中垂线逆时针偏转20°，少量牌的半径约109dp，牌多时按原展开角度继续增大半径。多牌静态投影左上角仍露出。Debug打包、角度规格源码编译、模块边界及样式静态检查通过，已保留数据仅安装，头显观感待手测。

## 20度偏角与最小化测试窗口

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，将逐牌径向偏角改为20°并核对左上角露出。Debug 左侧增加快捷入口，复用桌面调试窗并在创建呈现前写入最小化状态。静态检查、Debug打包及仅安装后，手测连续按键加牌、正文未出窗、牌面恢复与关闭，以及多牌叠放。

2026-11-21 已将牌面径向偏角设为20°，3、10、20张牌的静态投影保留左上角露出。Debug导航左侧的加号每次创建一个初始最小化的桌面Host调试窗，沿正常路径恢复和关闭。Debug打包、规格源码编译、模块边界和静态检查通过，已保留数据仅安装。连续加牌及恢复关闭待头显手测。

## 牌面径向偏角和外伸左上角

用户明确50°是同一张牌的中垂线相对牌心半径的偏角。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，将中心排布与面内偏角分开，在统一叠放次序下露出后牌左上角。侧转围绕牌自身中垂线，绘制、遮挡和命中共用位姿；大牌扇仍通过半径增长容纳所有牌。核对静态外缘和实际位姿规格，Debug仅安装后由用户检查少量和多张牌的左上角、悬停浮起及关闭。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 每张牌的中垂线已按自身所在位置的半径顺时针偏转50°。牌心开角与偏角分开，牌心最多展开72°并随数量增大半径。3张和10张静态草图均逐张露出左上角。Debug打包、角度与遮挡规格源码编译、模块边界和样式静态检查通过，已保留数据仅安装。头显中的牌角与悬停交互待手测。

## 可扩展圆弧和直接关闭

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[组件设计](../../../design/desktop/shell/attachments.md#components)，试用50°的相邻开角，牌数增加后扩大半径并限制总开口角以保持单排。去掉栅格视口的裁切和透明度衰减，牌面继续使用既有独立显示栅格，同时接入同一栅格的原生命中。把图标内边距统一缩小，悬停牌的右上角调用普通窗口关闭入口。完成静态、Debug构建与仅安装后，头显手测少量牌、超出旧八张范围的牌、打开牌面与单独关闭、离开归位及固定标题。[PICO 射线命中检测](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md) · [Compose 手势与事件消费](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures)

2026-11-21 已实现两到三张牌的50°开角。更多牌通过扩大半径和收敛相邻夹角继续展开，移除固定视口及边缘淡出。每牌独立命中，应用图标左上各4dp，悬停关闭按钮复用原生窗口关闭。Debug打包、展开规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。大牌扇外侧命中、悬停和关闭行为待头显手测。

## 扑克牌扇与固定标题

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[组件设计](../../../design/desktop/shell/attachments.md#components)，用同一角度确定牌的圆弧位置与面内转角，使牌扇形成可见夹角，统一静止叠放方向并露出后牌图标。复用独立牌面和原投影命中，将标题显示叶移到牌扇上方并加宽。核对少量卡牌与溢出滚动、悬停层次、固定位置切换长标题及移出隐藏。静态检查、Debug打包及仅安装后交头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [Compose 文本布局](https://developer.android.com/develop/ui/compose/text/configure-layout)

2026-11-21 已按共同支点逐张错开11°，静止时按同一方向叠牌并露出左上角的图标。标题区固定在扇形上方居中，支持两行，横扫只替换文字。静态草图已核对牌扇轮廓和露出区域，Debug打包、扇角规格源码编译、模块边界及静态检查通过，已保留数据仅安装。头显的实际叠放、长标题和滚动效果待用户手测。

## 最小化卡片透明回归

用户手测上一版展开导航后看不到最小化窗口卡片。源码核对发现专用图集遗漏挂载后的可见性发布，整组依赖同一个图集提交和自定义纹理采样，材质另走了场景深度测试路径。按[导航组件设计](../../../design/desktop/shell/attachments.md#components)换回已在用的每牌Host栅格和标准网格。沿用同一份空间位姿、窗口身份和命中，按前牌投影裁剪重叠，保留半透明灰色与真实前后深度。静态检查、Debug打包及仅安装后，头显手测第一张牌、多牌重叠、关闭再打开、横扫、滚动与抽卡恢复。[PICO VideoComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-video-component/index.html)

2026-11-21 已移除专用图集和全组首帧门槛，各牌由公共Host栅格独立提交和显示。重叠裁剪只引用已有帧的前牌，单牌无需等待其他牌，悬停深度和角度沿用空间预览。Debug打包、轮廓投影规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。第一张牌的显示、多牌重叠及抽卡恢复待用户手测。

## 空间深度预览

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳组件](../../../design/desktop/shell/attachments.md#components)，以现有 Host 栅格记录有界牌面图集，各牌使用独立 GPU 显示叶。沿弧位加轻微侧转，将预览上移减半，当前牌和紧邻牌沿真实深度分别浮起。检查单层灰色遮挡、同位姿的投影命中、滚动时图标与窗口身份、快速横扫、退出后回落和浮字位置。完成静态检查、Debug构建和仅安装后交头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)

2026-11-21 已接入独立空间牌面和共享 GPU 图集。当前牌前浮120毫米，紧邻牌前浮48毫米，上移减半。位姿用于牌面、标题和输入投影，横扫从当前深度接续。Debug 打包、深度规格源码编译、模块边界、样式和静态检查通过，已保留数据仅安装。头显的图集采样、实际遮挡与流畅度待用户手测。

## 正面圆弧和三级悬停

按[全局导航栏产品设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳组件设计](../../../design/desktop/shell/attachments.md#components)，先用浅圆弧的中心和法线统一等大牌面的布局和面内旋转，再给命中牌和它的两个紧邻牌设置不同抬升高度。高度从当前呈现值连续重定向，复用灰色裁剪、稳定碰撞及独立标题。核对窗口与局部退出的鼠标样本，牌面退场与整组五秒收起分别处理。静态检查、Debug打包和仅安装后，头显手测多张牌的正面朝向、横扫重定向、移到球/按钮/牌扇外时的回落、静止光标和五秒计时。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [Compose 可中断动画](https://developer.android.com/develop/ui/compose/animation/customize) · [PICO 空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)

2026-11-21 已实现等大正面牌扇、相邻两级抬升及可中断的高度动画。可用的退出射线更新实际牌面位置，缺少位置的鼠标退出清空牌面预览。Debug打包、退出规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。朝向、横扫流畅度、退出回落和五秒收起待头显手测。

## 牌面悬停与浮起标题

按[产品设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳设计](../../../design/desktop/shell/attachments.md#components)，将随动画更新的牌面碰撞改为稳定预览足迹，使用绘制裁剪代替逐帧路径差集，按真实射线处理导航栅格退出。默认牌面向右下倾斜并分层，悬停抬起转平，应用标题复用独立无输入的显示叶并向观看者偏移。鼠标移出整组后五秒收起。构建并仅安装后，手测连续划过多张牌、静止悬停、移开再进入、浮字选牌和五秒计时。[Android 透视变换](https://developer.android.com/reference/android/graphics/Matrix)

2026-11-21 已实现稳定命中、透视叠放与距离牌面8毫米的无输入标题层。预览只在所属卡片变更时重定向动效。Debug打包、退出保留规格源码编译、模块边界、样式和静态检查通过，已保留数据仅安装。连续悬停帧率、标题观感和五秒计时待头显复验。

## 常驻球体与弧形牌扇

按[产品设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)与[外壳设计](../../../design/desktop/shell/attachments.md#components)，球体在开合两态共用绘制、碰撞和拖动，删除独立细柄。将牌面围绕球心排成上方圆弧，复用缩放预览灰色。根据叠放顺序从后牌裁掉被前牌遮住的像素，避免透底亮度随牌数叠加。悬停以原牌姿态轻抬并促使近邻让开。自动收起以整组射线范围判定，控制之间的留白计入停留但不设碰撞。检查明暗背景上的重叠、不同位置悬停、从球跨留白到牌扇及按钮、离开与移回、球体拖动和抽卡恢复。静态检查、Debug打包及仅安装后交头显复验。[Compose 路径差集](https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/PathOperation)

2026-11-21 已用明暗背景的静态设计预览核对弧形、最左牌抬起及单层灰色合成。Debug打包、停留与开合规格源码编译、模块边界及样式静态检查通过，已保留数据仅安装。头显交互和实际合成效果待手测。

## 最小化窗口卡片扇

按[导航栏设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳组件设计](../../../design/desktop/shell/attachments.md#components)，将现有圆形窗口按钮改为上方叠放的卡片扇，左侧保留功能按钮，下方继续挂载公共细柄。复用应用图标解析、窗口注册表和恢复事务。共用卡片绘制与命中几何，接入悬停抬牌、邻牌让位及抽牌淡出完成后的恢复。窗口少时居中，窗口多时保留水平滚动。检查空列表、同应用多窗、外部关闭、鼠标移入和离开、连续选择及减少动态效果。完成静态检查、Debug打包及仅安装后交头显手测。[PICO 空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md) · [PICO 射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)

2026-11-21 已接入三部分布局和牌面命中。抽牌淡出完成后再提交恢复，等待现有窗口事务决定移除或收回卡片。Debug打包、窗口规格源码编译、模块边界、定向样式及静态检查通过，已保留数据仅安装。头显手测覆盖多窗图标、静止悬停、邻牌选中、抽牌后恢复、溢出滚动及左侧设置和常驻显示。

### 收起后找回导航球与灰色卡片

2026-11-21 用户复验确认首次点击能显示卡片，自动收起后找不到球体，并要求卡片复用缩放窗口的半透明灰色。按[导航设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，将开合进度交给Stage帧，分离同一位姿下的球体绘制和碰撞生命周期，卡片与缩放预览共用颜色。静态编译开合循环规格，Debug仅安装后从空牌扇、多牌和恢复一张牌后分别反复开合，观察球体能否重现和再次点击，并对照缩放预览的灰色及透底观感。

用户补充反馈移出后抬牌残留，左侧牌抬起较不明显。窗口级退出同时清理导航栅格的鼠标位置，同包的旧局部命中不能续挂悬停。将抬牌落点对齐到同一高度，命中跟随实际牌面，只在静止光标原接触点保留少量面积用于过渡。手测从最左、中间和最右三处移入，再分别移向左侧按钮和牌扇外空白，检查抬牌、邻牌让位和移出归位。

Debug打包、开合规格源码编译、模块边界、定向样式与静态检查通过，已保留数据仅安装。球体重复开合、牌面配色与各位置悬停待头显复验。

## 共用窗口细柄

2026-11-20 用户指出导航栏细柄较粗。按[导航栏设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)移除导航的Compose细柄及单独的矩形碰撞注册，直接挂载普通窗口的Frame部件。使用公共GPU绘制、反馈、排序及命中生命周期，导航只提供位置和较大的抓取范围。手动对照同距离下导航栏、工作台和普通窗口收起细柄的粗细，检查线上及线外热区拖动、鼠标停留和离开收起。

## 固定细柄与拖拽命中

按[导航栏设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)，移除导航细柄的标题绘制及悬停动画，保留 66 × 5 dp 外观、152 × 36 dp 命中和按压提亮。细柄进入与离开继续驱动全栏自动收起计时。Debug仅安装后，手动从可见细线外、命中区内按住拖动，再检查经过细柄时的外观和离开后的全栏收起。

2026-11-20 Debug打包、模块边界、定向样式和静态检查通过，已保留数据仅安装。头显命中及拖拽待手测。

## 初始实施

按[空间桌面设计§3.2](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)实现。按场景轴放置导航栏，用同一个 ModelWindow 位姿根承载球体、细柄和展开面板。收起球和展开细柄注册为普通窗口 Frame 的拖动目标，共用窗口拖动位置写入、输入捕获及松手/取消。这两个目标按展开状态交接，应用恢复按钮使用原 Host 输入。球按点按与拖动分类，实际起拖消费点击。原浅弧按钮保留，球改为带柔和珠光的 3D 网格及球形碰撞体。[PICO 空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md) · [PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md) · [Full Stage 输入记录](../../../research/input/controls/README.md)

先接入窗口注册表与最小化元数据，再接入管理页设置路由和现有应用目录图标。导航栏按窗口 ID 调用原恢复入口，保留自由窗、管理成员和聚焦任务各自的恢复流程。

交付前执行静态检查、Debug 编译和保留数据仅安装。头显手测从球面不同位置起拖、近手捏住和远距点选的区别、鼠标点击及悬停两者的区别。展开后分别按住按钮区和细柄确认归属，鼠标离开约一秒收起，移回或持续抓住细柄时保持展开。核对球的立体观感、固定场景位置与原窗口恢复。

2026-11-19 用户反馈独立鼠标路径无法复用正常窗口拖动及手势，球体外形不符合要求。已将平面拖动路径替换为窗口 Frame 拖动，补齐整球与细柄的互斥命中及手势点按。展开后维持资源库占位、设置直达管理页与按窗口 ID 恢复。

Debug 构建与模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，鼠标、手势和头显观感待用户手测。

## 离开后收起、常驻开关与标题式拖拽条

用户复验，鼠标移离后长时间未收起。静态确认上一版同时读取导航鼠标状态和栅格悬停，窗口级离开包若缺空间坐标或沿用旧命中可保留两份状态。按[空间桌面设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)将收起计时合并到导航自身的鼠标归属。接入窗口级真实退出、同包去重和按钮接触终态。头显原始事件序列与修订效果待复验。[既有标题输入记录](../../../research/input/controls/details.md#2026-11-15-静止标题悬停展开收起循环)

在设置右侧增加常驻显示圆按钮。下移细柄并保留同一 Frame 拖动目标，复用窗口标题动效和面板样式。授权眼手注视或鼠标命中只展开标题，常驻开关只控制全栏自动收起。验收覆盖移到空白或其他窗口、返回导航、切换常驻开关、按钮区与下方标题之间移动、注视和拖动。

2026-11-19 Debug 构建和模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，原收起问题和新拖拽条待头显复验。

## 标题悬停时固定命中区

用户复验，鼠标停在拖拽条上时标题反复展开收起。源码确认动效进度跨零时，细柄和标题会在两个尺寸的碰撞体之间切换。这个切换可能产生退出事件，撤销标题自己的展开条件。按[空间桌面设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)固定细柄和标题的碰撞尺寸为标题覆盖范围，将现有动效限制在绘制路径。头显原始事件序列仍待复验。[PICO 射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)

2026-11-19 Debug 和模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 和差异静态检查通过。已保留数据仅安装，待头显复验鼠标静止、移离和抓取。

---

[上一节：牌扇悬停、碰撞与反馈](hit-testing.md) · [下一节：导航球、空间切换与恢复](entry.md)
