# Full Space 全局导航栏 Plan

## 设置按空间展示

2026-11-26 按[入口与作用域设计](../design/SPATIAL-DESKTOP.md#entry-points)，共用设置正文根据现有工作区模式状态，仅在 Full 展示「空间交互」和「空间桌面」。复用原设置组件及存储，不改变其它条目、保存校验或窗口结构。静态检查、Debug 构建及仅安装后交用户手测两个空间的功能分类。

定向样式检查、差异检查、模块边界与 Debug 构建通过，保留数据仅安装成功；两个空间的实际显示待用户手测。

## 上缘停指的窗口事件交接

2026-11-22 用户在头显复验，扇形上部分仍反复抬升。静态确认上一版仍用 Window 退出包重新选牌，且抬升时缺空间坐标的退出会直接清除预览。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳组件](../design/SPATIAL-SHELL.md#components)，先处理窗口边界事件的物理移动证据，再用已提交圆角面确认离开；退出不取得新牌，正常移动仍直接使用当前射线。沿现有 Debug 仅安装流程交付，复验上缘停指、轻微越边以及扫到下一张牌。[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO Spatial SDK 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-interactable-component/index.html)

已分开 Window 退出和选牌。抬升中的同屏幕坐标退出可保留当前预览，缺空间坐标也沿用这一归属。同屏幕坐标且无相对位移的换深度包不改选。真正移动仍用当次射线与已提交圆角面比较。差异与 TODO 静态检查、导航规格源码编译、模块边界、Debug 构建通过，已保留数据仅安装。用户随后复验，反馈当前悬停效果已可接受。该反馈覆盖本轮上缘抽搐问题，贴边离开、横扫切换和五秒收起未单独确认。

## Window 鼠标预览与呈现位姿

用户复验静止在牌面上仍反复抬升。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[外壳组件](../design/SPATIAL-SHELL.md#components)，先由 Stage 提交与牌面层序一致的位姿快照，再将鼠标预览迁移到 Window 原始事件入口。使用同一事件的射线处理圆角命中和区域停留，移除局部碰撞退出和按帧到期逻辑。保留点击、恢复、中键关闭及场景遮挡的现有入口。静态核对静止换位、有效越界、邻牌切换和停留状态。Debug 编译及仅安装后，头显手测上缘停指、沿边缘微移、横扫和整组五秒计时。[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO Spatial SDK 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已移除两帧退出确认及局部碰撞叶对鼠标预览的写入。当前射线与 Stage 已提交的位姿共同判定重叠、贴边和区域停留。静态检查、导航规格源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际光标离开后的 Window 包内容、停指与横扫待头显手测。

## 牌扇碰撞与可见层序

用户复验上缘仍反复抬升。静态核对发现牌面每次移动会改变相邻牌面的公共裁剪，交叠处原生碰撞可在整面与若干三角叶之间换位。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，牌扇内部不相互裁剪碰撞。复用当前牌宽高和圆角生成稳定凸形，保留公共场景遮挡。命中牌扇时按可见面顺序解析重叠卡片，统一接回悬停、点击和既有关闭路径。核对凸体轮廓、重叠点、真实移出及原五秒收起。Debug构建后仅安装，静止上缘和点击归属待头显复验。[PICO ShapeResource 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/index.html)

2026-11-21 已停止同组牌面的相互裁剪。无遮挡牌面使用圆角凸形，抬升复用同一碰撞资源。Stage 命中牌扇后按绘制层序和圆角面解析归属，鼠标点击、中键关闭、注视及远端捏合共用解析。Debug打包、圆角规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。原生凸体呈现、上缘停指、移出和重叠点击待头显手测。

## 恢复全牌扇悬停选牌

用户复验发现新增双坐标移动门槛后，整个牌扇都可能无法开始预览。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳设计](../design/SPATIAL-SHELL.md#components)，恢复此前的射线选牌、同位置交接与采样逻辑。上缘4dp余量只用于已选中牌的抬升。核对初次进入、横扫切换、贴边回落和两帧退出，Debug构建后仅安装，头显复验待用户完成。

2026-11-21 已撤回双坐标门槛和配套的采样变更，恢复用户反馈较好的选牌路径。上缘调整仍只作用于已选中卡片的抬升校正。Debug打包、相关规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。全弧段选牌与上缘停指仍待实体鼠标复验。

## 牌扇上缘停指稳定

用户确认上一版离开行为明显改善，仍能在牌扇上缘触发反复弹出。按[产品设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳设计](../design/SPATIAL-SHELL.md#components)，抬升路径对上缘使用更深的牌内落点，新选牌时同时核对屏幕移动与投影移动，避免换位时的小偏移重启预览。当次有效射线越界仍立即回落，旧位置退出沿用两帧确认期限。核对上缘与上角静止、微动及真实越界，Debug打包后仅安装，实体鼠标效果待用户复验。[PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 上缘抬升落点保持至少4dp牌内余量。重新选牌时，屏幕与导航投影均需移动至少半个本坐标单位，微小移动以最后确认位置累计。保持预览和退出仍按当前圆角轮廓判断。Debug打包、上缘及移动规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记原有实色描边。上缘停指和微移待头显复验。

## 退出样本与碰撞叶交接

用户复验鼠标移出很远仍留有预览。上一版在退出坐标与上次屏幕点相同时复用旧射线，且没有后续确认条件。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，优先使用当次有效射线，圆角越界立即回落。仍交原牌或只能复用同点旧射线的退出，用两个呈现帧配对有效的后续牌内样本。核对同刻窗口样本排序、重复退出到期、静止换位确认及离开弧形后的回落。Debug打包仅安装，实际鼠标待头显手测。[Android 悬停退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 已让当次有效射线覆盖旧点。退出等待最多两个呈现帧，重复退出不续期，窗口会继续收到原退出以完成后续进入分发。确认仍在牌内才取消待回落，圆角外的有效位置直接结束预览。Debug打包、相关规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。静止交接、稍微移出和快速远离待实体鼠标复验。

## 以鼠标射线驱动牌面悬停

用户复验仍有静止抬牌循环回落。撤去按前后帧猜测碰撞叶换位的规则。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[组件设计](../design/SPATIAL-SHELL.md#components)，鼠标射线统一投影到导航球坐标平面，已悬停牌按当前圆角位姿延续焦点。逐帧约束抬升路径，真实位移离开圆角即回落，动画导致的同位置重入不重复选牌。点击继续用原生牌面命中。核对静止退出与重入、快速划过相邻牌、刚越界及窗口退出，Debug构建仅安装，实际鼠标待头显手测。[PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已接入独立的导航鼠标射线采样。原窗口屏幕三维坐标用于同一根坐标投影，碰撞深度变化不改变投影点。逐帧约束原牌轮廓，并保留回落开始时的实际校正量。同位置的重入不能重新抬牌，实际新位置按当前圆角处理。Debug打包、相关规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。样式检查仍标记原实色牌边，实体鼠标停指和贴边移出待真机复验。

## 抬牌期间的静止鼠标焦点

用户复验发现静止光标下抬牌会反复启动和回落。上一版先清理悬停才检查窗口退出的位置，抬升中的原生碰撞叶换位因此触发回落。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，用进入时的实际眼位保证整段抬升保住初始落点，再以实际已提交位姿、同一指针和当前圆角交点识别换位。核对抬升中静止退出、抬升结束后的退出和贴边真实位移。Debug打包仅安装，真机实体鼠标手测待完成。[PICO 位姿组件](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已用鼠标进入时的实际眼位修正抬牌。只有本帧或上一帧提交过原牌位姿变化、指针屏幕点保持不动且射线仍命中原牌当前圆角，才保留换位前的悬停。真移出仍触发115毫秒回落。Debug打包、悬停规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。连续停指、边缘移出与密集牌换位待头显手测。

## 鼠标刚离开牌面时回落

用户复验观察到光标明显移出后，原牌预览仍保留。源码核对发现窗口退出附带的原位置可以进入静止交接分支，保留原牌。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，把窗口退出直接用于结束单牌预览，同时保留连续采样和局部重复包的去重。鼠标沿实际圆角判定，正常横扫继续使用原悬停切换，离开后牌面立即开始短程回落。核对旧坐标退出、圆角外紧邻位置、静止抬牌与整组停留。Debug打包后仅安装，实体鼠标复验待用户完成。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO 空间指针](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/index.html)

2026-11-21 已移除旧位置退出留住预览的路径。鼠标移动使用当前圆角命中，实际退出撤掉标题和预览，回落采用115毫秒。窗口位置去重和整组停留分开。Debug打包、退出规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。实体鼠标贴边退出、停指稳定和整组收起待头显手测。

## 牌面按压反馈

用户观察到按住牌面时整张变黑。牌面的通用点击默认会沿PicoTheme绘制覆盖点击矩形的按压底色，位置在灰色背景之后、图标之前。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，保留原点击交互状态，将牌面按压反馈限制在原实色描边，并用Host栅格的既有刷新入口更新。静态核对按下、释放和取消，Debug打包仅安装，按住及松手抽牌效果待头显手测。[PICO 默认按压反馈](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-pico-indication/index.html)

2026-11-21 已去掉整面按压底色，由原点击的按压状态提亮1dp实色边线，在按压、释放或取消时经原栅格刷新。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。样式检查仍标记实色描边。真机配色和点击效果待头显手测。

## 240度牌扇与满额插牌反馈

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，牌心基础角步长采用15°，保留15°的累计稀疏增量，使十五段共240°。单张牌逆时针偏4°。候补顺序继续来自原最小化队列，导航展开且满额时，新入队触发一张共用牌面在末端滑入淡出。反馈与窗口身份和命中分离。重新打开导航时已有可见牌随全组展开，候补继续排队。静态核对角度、候补兼容与反馈的资源交接，Debug打包仅安装，实际插牌反馈和240°扇形的观感待头显手测。[Compose 数值动画](https://developer.android.com/develop/ui/compose/animation/value-based)

2026-11-21 已设十六张可见上限和4°单牌偏角。满额时共用无输入牌面播放300毫秒插牌反馈，减少动态效果时使用120毫秒淡入淡出。参考眼位的静态投影显示十六张的左上角采样点和图标中心均露出。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查标记共用的实色牌边。实际牌扇和满额反馈待头显手测。

## 八张牌上限与入场动画

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，以首尾牌心角度计算显示上限。现有布局在这一区间使用14°基础间距和15°累计增量，八张为113°，九张为127°。保留最小化顺序，限制可见牌和对应栅格为队首八张，去掉滚动换牌。导航展开中进入可见集的新牌在真实首帧提交后滑入并淡入，现有牌按自身身份连续更新槽位。保留抽牌离场流程。静态核对角度、候补顺序与首帧门控，Debug打包仅安装，实际入场、释放卡位和快速连续最小化待头显手测。[Compose 数值动画](https://developer.android.com/develop/ui/compose/animation/value-based) · [PICO 位姿 API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 已按队首八张显示，候补只在获得空位时挂载。接入220毫秒滑入淡入和原有牌沿弧让位，减少动态效果时使用90毫秒淡入。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记既有实色牌边。快速最小化、卡位补入及动画流畅度待头显手测。

## 牌面偏角从左向右渐小

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，在当前可见牌序上均匀分配面内逆时针偏角。初值从左端20°减到右端10°，单张牌保持20°。复用同一卡牌位姿驱动纹理、轮廓投影和交互命中。核对单张和多张牌的径向偏角与图标露出，Debug打包后仅安装。右端观感与悬停待头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 已接入渐小偏角。按静止参考眼位投影，2、3、6、11、21张牌的左上角采样点和图标中心均露出。Debug打包、规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。牌扇观感、悬停和真实命中待头显手测。

## 柔和牌边和鼠标中键关闭

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，把描边调到更接近灰底的实色灰。窗口鼠标通道按实际牌面命中接管中键接触，在同一牌内释放时复用原窗口关闭。核对中键点击、拖出取消、左键恢复与连续关闭。静态检查和Debug打包后仅安装交头显手测。[Android 鼠标按钮](https://developer.android.com/reference/android/view/MotionEvent#BUTTON_TERTIARY)

2026-11-21 已调浅1dp实色灰边。鼠标中键在同一牌面完成按下和释放时发送一次窗口关闭请求。Debug打包、规格源码编译、模块边界、差异格式和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记用户要求的自定义描边。实际配色和中键交互待头显手测。

## 实色牌边与重叠呈现

用户复验在抬牌卡顿时看见较大的透明区域，并要求实色牌边。源码找到后牌裁剪比前牌轮廓额外外扩，位姿每帧提交时后牌的裁剪由另一栅格延后提交。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)与[组件设计](../design/SPATIAL-SHELL.md#components)，移除动态裁剪和外扩间隙，通过统一牌面层序绘制完整灰底与实色深灰细边。提高灰底不透明度，减弱重叠的透色差。核对绘制刷新入口、重叠、快速悬停和抽牌。Debug打包后仅安装交头显手测。[Compose 描边](https://developer.android.com/reference/kotlin/androidx/compose/foundation/package-summary) · [PICO 空间 UI 层序](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)

2026-11-21 已使用1dp不透明深灰描边和96%不透明灰底。抬牌与抽牌沿既有层序移动完整纹理，删除逐帧剪裁、外扩透明边及其测试。Debug打包、规格源码编译、模块边界及TODO静态检查通过，已保留数据仅安装。SpatialUI样式器的默认自定义描边规则报告了本次用户要求的实色牌边。实际颜色、抬牌和抽牌观感待头显手测。

## 静止光标下稳定展开预览

用户复验悬停抬牌反复开始和回落。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，修正牌面向前和上移的终点以覆盖初始光标位置。窗口退出使用原牌的实际圆角和同一位置判定是否只发生视图命中交接，鼠标有实际移动时按当前牌面处理，整组五秒收起计时独立维持。核对贴边静止、快速横扫、小幅移出、无坐标退出及五秒计时。Debug仅安装后交用户头显手测。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 已加入静止鼠标落点约束。牌面抬起的终点按当前落点修正，命中叶交接只在位置不变且原牌圆角仍被命中时保留预览。移出牌面立即回落，窗口真实退出和整组五秒计时继续独立。Debug打包、运动与退出规格源码编译、模块边界和静态检查通过，已保留数据仅安装。贴边静止、快速横扫和移出待头显手测。

## 灰色牌面与两层离开范围

用户复验指出牌面透底过重，远离时预览仍保留。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，提高单层牌面不透明度，按当前圆角牌面处理鼠标悬停。窗口退出样本结束原预览，整组留白和外围由独立停留状态维护。核对离开单牌、穿过留白、离开整组等候五秒、重入取消计时及重叠材质。Debug打包后仅安装交头显复验。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 牌面灰底改为90%不透明。鼠标按当前圆角牌面命中，退出事件清理原悬停。整组区域单独保留留白和外围缓冲，有新坐标的窗口退出按当前点判断，旧坐标或无坐标的窗口退出结束停留。外侧离开触发五秒收起，移回取消。Debug打包、退场规格源码编译、模块边界和静态检查通过，已保留数据仅安装，头显手测待完成。

## 固定半径与递减弧段增量

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[组件设计](../design/SPATIAL-SHELL.md#components)，固定悬浮球牌扇半径，将相邻间距和弧段范围解耦。前几次新增牌大幅扩弧，之后增量递减到固定值。稀疏阶段均分间距，密集后固定已有间距并沿弧加牌。牌扇首尾接近时使用同一弧段滚动查看溢出项。核对半径、增量、密集露出和滚动后的窗口身份，Debug仅安装后交头显手测。

2026-11-21 固定牌扇半径109dp，新增牌的弧段增量从22°依次减到18°、16°、15°、14°。11张进入密集，已有间距固定，后续使用14°。21张时保留首尾间隙，更多牌通过滚动查看。静态投影已核对左上角与首尾间距，Debug打包、规格源码编译、模块边界及静态检查通过，已保留数据仅安装。头显叠放、滚动和点击待手测。

## 逆时针偏角和悬浮球圆心

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[组件设计](../design/SPATIAL-SHELL.md#components)，将20°偏角改为逆时针，牌扇复用导航球的中心坐标，缩紧牌心间距以减少半径。核对牌心共圆和多牌左上角露出，完成静态检查、Debug打包及仅安装后交头显手测。

2026-11-21 已使用悬浮球中心作为牌扇圆心。牌面中垂线逆时针偏转20°，少量牌的半径约109dp，牌多时按原展开角度继续增大半径。多牌静态投影左上角仍露出。Debug打包、角度规格源码编译、模块边界及样式静态检查通过，已保留数据仅安装，头显观感待手测。

## 20度偏角与最小化测试窗口

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，将逐牌径向偏角改为20°并核对左上角露出。Debug 左侧增加快捷入口，复用桌面调试窗并在创建呈现前写入最小化状态。静态检查、Debug打包及仅安装后，手测连续按键加牌、正文未出窗、牌面恢复与关闭，以及多牌叠放。

2026-11-21 已将牌面径向偏角设为20°，3、10、20张牌的静态投影保留左上角露出。Debug导航左侧的加号每次创建一个初始最小化的桌面Host调试窗，沿正常路径恢复和关闭。Debug打包、规格源码编译、模块边界和静态检查通过，已保留数据仅安装。连续加牌及恢复关闭待头显手测。

## 牌面径向偏角和外伸左上角

用户明确50°是同一张牌的中垂线相对牌心半径的偏角。按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，将中心排布与面内偏角分开，在统一叠放次序下露出后牌左上角。侧转围绕牌自身中垂线，绘制、遮挡和命中共用位姿；大牌扇仍通过半径增长容纳所有牌。核对静态外缘和实际位姿规格，Debug仅安装后由用户检查少量和多张牌的左上角、悬停浮起及关闭。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 每张牌的中垂线已按自身所在位置的半径顺时针偏转50°。牌心开角与偏角分开，牌心最多展开72°并随数量增大半径。3张和10张静态草图均逐张露出左上角。Debug打包、角度与遮挡规格源码编译、模块边界和样式静态检查通过，已保留数据仅安装。头显中的牌角与悬停交互待手测。

## 可扩展圆弧和直接关闭

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[组件设计](../design/SPATIAL-SHELL.md#components)，试用50°的相邻开角，牌数增加后扩大半径并限制总开口角以保持单排。去掉栅格视口的裁切和透明度衰减，牌面继续使用既有独立显示栅格，同时接入同一栅格的原生命中。把图标内边距统一缩小，悬停牌的右上角调用普通窗口关闭入口。完成静态、Debug构建与仅安装后，头显手测少量牌、超出旧八张范围的牌、打开牌面与单独关闭、离开归位及固定标题。[PICO 射线命中检测](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md) · [Compose 手势与事件消费](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures)

2026-11-21 已实现两到三张牌的50°开角。更多牌通过扩大半径和收敛相邻夹角继续展开，移除固定视口及边缘淡出。每牌独立命中，应用图标左上各4dp，悬停关闭按钮复用原生窗口关闭。Debug打包、展开规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。大牌扇外侧命中、悬停和关闭行为待头显手测。

## 扑克牌扇与固定标题

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[组件设计](../design/SPATIAL-SHELL.md#components)，用同一角度确定牌的圆弧位置与面内转角，使牌扇形成可见夹角，统一静止叠放方向并露出后牌图标。复用独立牌面和原投影命中，将标题显示叶移到牌扇上方并加宽。核对少量卡牌与溢出滚动、悬停层次、固定位置切换长标题及移出隐藏。静态检查、Debug打包及仅安装后交头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [Compose 文本布局](https://developer.android.com/develop/ui/compose/text/configure-layout)

2026-11-21 已按共同支点逐张错开11°，静止时按同一方向叠牌并露出左上角的图标。标题区固定在扇形上方居中，支持两行，横扫只替换文字。静态草图已核对牌扇轮廓和露出区域，Debug打包、扇角规格源码编译、模块边界及静态检查通过，已保留数据仅安装。头显的实际叠放、长标题和滚动效果待用户手测。

## 最小化卡片透明回归

用户手测上一版展开导航后看不到最小化窗口卡片。源码核对发现专用图集遗漏挂载后的可见性发布，整组依赖同一个图集提交和自定义纹理采样，材质另走了场景深度测试路径。按[导航组件设计](../design/SPATIAL-SHELL.md#components)换回已在用的每牌Host栅格和标准网格。沿用同一份空间位姿、窗口身份和命中，按前牌投影裁剪重叠，保留半透明灰色与真实前后深度。静态检查、Debug打包及仅安装后，头显手测第一张牌、多牌重叠、关闭再打开、横扫、滚动与抽卡恢复。[PICO VideoComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-video-component/index.html)

2026-11-21 已移除专用图集和全组首帧门槛，各牌由公共Host栅格独立提交和显示。重叠裁剪只引用已有帧的前牌，单牌无需等待其他牌，悬停深度和角度沿用空间预览。Debug打包、轮廓投影规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。第一张牌的显示、多牌重叠及抽卡恢复待用户手测。

## 空间深度预览

按[导航交互](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳组件](../design/SPATIAL-SHELL.md#components)，以现有 Host 栅格记录有界牌面图集，各牌使用独立 GPU 显示叶。沿弧位加轻微侧转，将预览上移减半，当前牌和紧邻牌沿真实深度分别浮起。检查单层灰色遮挡、同位姿的投影命中、滚动时图标与窗口身份、快速横扫、退出后回落和浮字位置。完成静态检查、Debug构建和仅安装后交头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)

2026-11-21 已接入独立空间牌面和共享 GPU 图集。当前牌前浮120毫米，紧邻牌前浮48毫米，上移减半。位姿用于牌面、标题和输入投影，横扫从当前深度接续。Debug 打包、深度规格源码编译、模块边界、样式和静态检查通过，已保留数据仅安装。头显的图集采样、实际遮挡与流畅度待用户手测。

## 正面圆弧和三级悬停

按[全局导航栏产品设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳组件设计](../design/SPATIAL-SHELL.md#components)，先用浅圆弧的中心和法线统一等大牌面的布局和面内旋转，再给命中牌和它的两个紧邻牌设置不同抬升高度。高度从当前呈现值连续重定向，复用灰色裁剪、稳定碰撞及独立标题。核对窗口与局部退出的鼠标样本，牌面退场与整组五秒收起分别处理。静态检查、Debug打包和仅安装后，头显手测多张牌的正面朝向、横扫重定向、移到球/按钮/牌扇外时的回落、静止光标和五秒计时。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [Compose 可中断动画](https://developer.android.com/develop/ui/compose/animation/customize) · [PICO 空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)

2026-11-21 已实现等大正面牌扇、相邻两级抬升及可中断的高度动画。可用的退出射线更新实际牌面位置，缺少位置的鼠标退出清空牌面预览。Debug打包、退出规格源码编译、模块边界、样式及静态检查通过，已保留数据仅安装。朝向、横扫流畅度、退出回落和五秒收起待头显手测。

## 牌面悬停与浮起标题

按[产品设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳设计](../design/SPATIAL-SHELL.md#components)，将随动画更新的牌面碰撞改为稳定预览足迹，使用绘制裁剪代替逐帧路径差集，按真实射线处理导航栅格退出。默认牌面向右下倾斜并分层，悬停抬起转平，应用标题复用独立无输入的显示叶并向观看者偏移。鼠标移出整组后五秒收起。构建并仅安装后，手测连续划过多张牌、静止悬停、移开再进入、浮字选牌和五秒计时。[Android 透视变换](https://developer.android.com/reference/android/graphics/Matrix)

2026-11-21 已实现稳定命中、透视叠放与距离牌面8毫米的无输入标题层。预览只在所属卡片变更时重定向动效。Debug打包、退出保留规格源码编译、模块边界、样式和静态检查通过，已保留数据仅安装。连续悬停帧率、标题观感和五秒计时待头显复验。

## 常驻球体与弧形牌扇

按[产品设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)与[外壳设计](../design/SPATIAL-SHELL.md#components)，球体在开合两态共用绘制、碰撞和拖动，删除独立细柄。将牌面围绕球心排成上方圆弧，复用缩放预览灰色。根据叠放顺序从后牌裁掉被前牌遮住的像素，避免透底亮度随牌数叠加。悬停以原牌姿态轻抬并促使近邻让开。自动收起以整组射线范围判定，控制之间的留白计入停留但不设碰撞。检查明暗背景上的重叠、不同位置悬停、从球跨留白到牌扇及按钮、离开与移回、球体拖动和抽卡恢复。静态检查、Debug打包及仅安装后交头显复验。[Compose 路径差集](https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/PathOperation)

2026-11-21 已用明暗背景的静态设计预览核对弧形、最左牌抬起及单层灰色合成。Debug打包、停留与开合规格源码编译、模块边界及样式静态检查通过，已保留数据仅安装。头显交互和实际合成效果待手测。

## 最小化窗口卡片扇

按[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[外壳组件设计](../design/SPATIAL-SHELL.md#components)，将现有圆形窗口按钮改为上方叠放的卡片扇，左侧保留功能按钮，下方继续挂载公共细柄。复用应用图标解析、窗口注册表和恢复事务。共用卡片绘制与命中几何，接入悬停抬牌、邻牌让位及抽牌淡出完成后的恢复。窗口少时居中，窗口多时保留水平滚动。检查空列表、同应用多窗、外部关闭、鼠标移入和离开、连续选择及减少动态效果。完成静态检查、Debug打包及仅安装后交头显手测。[PICO 空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md) · [PICO 射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)

2026-11-21 已接入三部分布局和牌面命中。抽牌淡出完成后再提交恢复，等待现有窗口事务决定移除或收回卡片。Debug打包、窗口规格源码编译、模块边界、定向样式及静态检查通过，已保留数据仅安装。头显手测覆盖多窗图标、静止悬停、邻牌选中、抽牌后恢复、溢出滚动及左侧设置和常驻显示。

### 收起后找回导航球与灰色卡片

2026-11-21 用户复验确认首次点击能显示卡片，自动收起后找不到球体，并要求卡片复用缩放窗口的半透明灰色。按[导航设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)和[组件设计](../design/SPATIAL-SHELL.md#components)，将开合进度交给Stage帧，分离同一位姿下的球体绘制和碰撞生命周期，卡片与缩放预览共用颜色。静态编译开合循环规格，Debug仅安装后从空牌扇、多牌和恢复一张牌后分别反复开合，观察球体能否重现和再次点击，并对照缩放预览的灰色及透底观感。

用户补充反馈移出后抬牌残留，左侧牌抬起较不明显。窗口级退出同时清理导航栅格的鼠标位置，同包的旧局部命中不能续挂悬停。将抬牌落点对齐到同一高度，命中跟随实际牌面，只在静止光标原接触点保留少量面积用于过渡。手测从最左、中间和最右三处移入，再分别移向左侧按钮和牌扇外空白，检查抬牌、邻牌让位和移出归位。

Debug打包、开合规格源码编译、模块边界、定向样式与静态检查通过，已保留数据仅安装。球体重复开合、牌面配色与各位置悬停待头显复验。

## 共用窗口细柄

2026-11-20 用户指出导航栏细柄较粗。按[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)移除导航的Compose细柄及单独的矩形碰撞注册，直接挂载普通窗口的Frame部件。使用公共GPU绘制、反馈、排序及命中生命周期，导航只提供位置和较大的抓取范围。手动对照同距离下导航栏、工作台和普通窗口收起细柄的粗细，检查线上及线外热区拖动、鼠标停留和离开收起。

## 固定细柄与拖拽命中

按[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，移除导航细柄的标题绘制及悬停动画，保留 66 × 5 dp 外观、152 × 36 dp 命中和按压提亮。细柄进入与离开继续驱动全栏自动收起计时。Debug仅安装后，手动从可见细线外、命中区内按住拖动，再检查经过细柄时的外观和离开后的全栏收起。

2026-11-20 Debug打包、模块边界、定向样式和静态检查通过，已保留数据仅安装。头显命中及拖拽待手测。

## 初始实施

按[空间桌面设计§3.2](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)实现。按场景轴放置导航栏，用同一个 ModelWindow 位姿根承载球体、细柄和展开面板。收起球和展开细柄注册为普通窗口 Frame 的拖动目标，共用窗口拖动位置写入、输入捕获及松手/取消。这两个目标按展开状态交接，应用恢复按钮使用原 Host 输入。球按点按与拖动分类，实际起拖消费点击。原浅弧按钮保留，球改为带柔和珠光的 3D 网格及球形碰撞体。[PICO 空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md) · [PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md) · [Full Stage 输入记录](../research/full-stage-control-input-coverage.md)

先接入窗口注册表与最小化元数据，再接入管理页设置路由和现有应用目录图标。导航栏按窗口 ID 调用原恢复入口，保留自由窗、管理成员和聚焦任务各自的恢复流程。

交付前执行静态检查、Debug 编译和保留数据仅安装。头显手测从球面不同位置起拖、近手捏住和远距点选的区别、鼠标点击及悬停两者的区别。展开后分别按住按钮区和细柄确认归属，鼠标离开约一秒收起，移回或持续抓住细柄时保持展开。核对球的立体观感、固定场景位置与原窗口恢复。

2026-11-19 用户反馈独立鼠标路径无法复用正常窗口拖动及手势，球体外形不符合要求。已将平面拖动路径替换为窗口 Frame 拖动，补齐整球与细柄的互斥命中及手势点按。展开后维持资源库占位、设置直达管理页与按窗口 ID 恢复。

Debug 构建与模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，鼠标、手势和头显观感待用户手测。

## 离开后收起、常驻开关与标题式拖拽条

用户复验，鼠标移离后长时间未收起。静态确认上一版同时读取导航鼠标状态和栅格悬停，窗口级离开包若缺空间坐标或沿用旧命中可保留两份状态。按[空间桌面设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)将收起计时合并到导航自身的鼠标归属。接入窗口级真实退出、同包去重和按钮接触终态。头显原始事件序列与修订效果待复验。[既有标题输入记录](../research/full-stage-control-input-coverage.md#2026-11-15-静止标题悬停展开收起循环)

在设置右侧增加常驻显示圆按钮。下移细柄并保留同一 Frame 拖动目标，复用窗口标题动效和面板样式。授权眼手注视或鼠标命中只展开标题，常驻开关只控制全栏自动收起。验收覆盖移到空白或其他窗口、返回导航、切换常驻开关、按钮区与下方标题之间移动、注视和拖动。

2026-11-19 Debug 构建和模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，原收起问题和新拖拽条待头显复验。

## 标题悬停时固定命中区

用户复验，鼠标停在拖拽条上时标题反复展开收起。源码确认动效进度跨零时，细柄和标题会在两个尺寸的碰撞体之间切换。这个切换可能产生退出事件，撤销标题自己的展开条件。按[空间桌面设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)固定细柄和标题的碰撞尺寸为标题覆盖范围，将现有动效限制在绘制路径。头显原始事件序列仍待复验。[PICO 射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)

2026-11-19 Debug 和模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 和差异静态检查通过。已保留数据仅安装，待头显复验鼠标静止、移离和抓取。

## 参考豆包重做收起球体

按[空间桌面设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)与[豆包制品分析](../research/DOUBAO-FLOATING-ORB.md)实现。先确认网格、材质和动画的职责，再设计原创轮廓和蓝青光带。使用公开 SDK 的网格与无光照材质，原创 UV 颜色和透明度在创建时生成，空闲时只更新显示叶的位姿及光带亮度。沿用原 Stage 帧时钟、三维命中、抓取和展开状态。Debug 静态构建和仅安装后，检查亮暗背景中的光带与立体感、侧视轮廓、静止定位和抓取时停动画。

2026-11-19 已完成原创微扁球体、UV 光带和低幅形变。Debug 构建和模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，头显观感与动效待手测。

## 半透明球壳与前后流光

按[空间桌面设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)替换收起球体的外观。在[制品分析](../research/DOUBAO-FLOATING-ORB.md)基础上独立绘制烟蓝球壳、青白前弧与蓝紫后弧。三个表面共用旋转对称网格，依次绘制后弧、半透明球壳和前弧以形成层次，光弧在弧面内往复。继续使用 Stage 帧时间与现有导航栏开合进度，抓取暂停空闲动画，减少动态效果下仅淡入淡出。沿用原球形碰撞与拖拽。静态检查、Debug 构建及仅安装后，交用户检查背景透出、侧视轮廓、光弧流动、抓取暂停和点击展开。[PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)

2026-11-19 已完成球壳、前后光弧与收展动效。Debug 构建及模块边界共 315 项任务通过，样式零错误零警告，244 项 TODO 与差异静态检查通过。已保留数据仅安装，头显画面与交互待手测。

## 亮环与交互流光

按[空间桌面设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)增强当前球体。参考用户提供的 Siri 图中的宽幅流光和中心叠色，调整现有两条球面光带，并在球心处用独立的透明描边视觉叶显示连续光圈。描边按当前观察方向贴合球体投影，Stage 锚点与球形命中仍由原窗口 Frame 持有。鼠标复用导航原生射线和窗口离开包，注视复用现有授权射线，按下与拖动复用现有捕获状态。用 Stage 帧时钟驱动光带相位和进入、移出、按压反馈。静态检查、Debug 构建及仅安装后，交用户检查亮暗背景和侧视轮廓、悬停进出、按下拖动与点击展开。

2026-11-19 已加宽前后光带并调整相位、转角及亮度，加入按透视轮廓定位的光圈及悬停和按压反馈。Debug 和模块边界共 315 项任务通过，导航样式、244 项 TODO 与差异静态检查通过。已保留数据仅安装，头显显示与操作待手测。[PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md) · [PICO 射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)
