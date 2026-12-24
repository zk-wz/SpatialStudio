# 牌扇悬停、碰撞与反馈

[Full Space 全局导航栏](README.md)

## 上缘停指的窗口事件交接

2026-11-22 用户在头显复验，扇形上部分仍反复抬升。静态确认上一版仍用 Window 退出包重新选牌，且抬升时缺空间坐标的退出会直接清除预览。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳组件](../../../design/desktop/shell/attachments.md#components)，先处理窗口边界事件的物理移动证据，再用已提交圆角面确认离开；退出不取得新牌，正常移动仍直接使用当前射线。沿现有 Debug 仅安装流程交付，复验上缘停指、轻微越边以及扫到下一张牌。[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO Spatial SDK 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-interactable-component/index.html)

已分开 Window 退出和选牌。抬升中的同屏幕坐标退出可保留当前预览，缺空间坐标也沿用这一归属。同屏幕坐标且无相对位移的换深度包不改选。真正移动仍用当次射线与已提交圆角面比较。差异与 TODO 静态检查、导航规格源码编译、模块边界、Debug 构建通过，已保留数据仅安装。用户随后复验，反馈当前悬停效果已可接受。该反馈覆盖本轮上缘抽搐问题，贴边离开、横扫切换和五秒收起未单独确认。

## Window 鼠标预览与呈现位姿

用户复验静止在牌面上仍反复抬升。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[外壳组件](../../../design/desktop/shell/attachments.md#components)，先由 Stage 提交与牌面层序一致的位姿快照，再将鼠标预览迁移到 Window 原始事件入口。使用同一事件的射线处理圆角命中和区域停留，移除局部碰撞退出和按帧到期逻辑。保留点击、恢复、中键关闭及场景遮挡的现有入口。静态核对静止换位、有效越界、邻牌切换和停留状态。Debug 编译及仅安装后，头显手测上缘停指、沿边缘微移、横扫和整组五秒计时。[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO Spatial SDK 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已移除两帧退出确认及局部碰撞叶对鼠标预览的写入。当前射线与 Stage 已提交的位姿共同判定重叠、贴边和区域停留。静态检查、导航规格源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际光标离开后的 Window 包内容、停指与横扫待头显手测。

## 牌扇碰撞与可见层序

用户复验上缘仍反复抬升。静态核对发现牌面每次移动会改变相邻牌面的公共裁剪，交叠处原生碰撞可在整面与若干三角叶之间换位。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，牌扇内部不相互裁剪碰撞。复用当前牌宽高和圆角生成稳定凸形，保留公共场景遮挡。命中牌扇时按可见面顺序解析重叠卡片，统一接回悬停、点击和既有关闭路径。核对凸体轮廓、重叠点、真实移出及原五秒收起。Debug构建后仅安装，静止上缘和点击归属待头显复验。[PICO ShapeResource 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/index.html)

2026-11-21 已停止同组牌面的相互裁剪。无遮挡牌面使用圆角凸形，抬升复用同一碰撞资源。Stage 命中牌扇后按绘制层序和圆角面解析归属，鼠标点击、中键关闭、注视及远端捏合共用解析。Debug打包、圆角规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。原生凸体呈现、上缘停指、移出和重叠点击待头显手测。

## 恢复全牌扇悬停选牌

用户复验发现新增双坐标移动门槛后，整个牌扇都可能无法开始预览。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳设计](../../../design/desktop/shell/attachments.md#components)，恢复此前的射线选牌、同位置交接与采样逻辑。上缘4dp余量只用于已选中牌的抬升。核对初次进入、横扫切换、贴边回落和两帧退出，Debug构建后仅安装，头显复验待用户完成。

2026-11-21 已撤回双坐标门槛和配套的采样变更，恢复用户反馈较好的选牌路径。上缘调整仍只作用于已选中卡片的抬升校正。Debug打包、相关规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。全弧段选牌与上缘停指仍待实体鼠标复验。

## 牌扇上缘停指稳定

用户确认上一版离开行为明显改善，仍能在牌扇上缘触发反复弹出。按[产品设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[外壳设计](../../../design/desktop/shell/attachments.md#components)，抬升路径对上缘使用更深的牌内落点，新选牌时同时核对屏幕移动与投影移动，避免换位时的小偏移重启预览。当次有效射线越界仍立即回落，旧位置退出沿用两帧确认期限。核对上缘与上角静止、微动及真实越界，Debug打包后仅安装，实体鼠标效果待用户复验。[PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 上缘抬升落点保持至少4dp牌内余量。重新选牌时，屏幕与导航投影均需移动至少半个本坐标单位，微小移动以最后确认位置累计。保持预览和退出仍按当前圆角轮廓判断。Debug打包、上缘及移动规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记原有实色描边。上缘停指和微移待头显复验。

## 退出样本与碰撞叶交接

用户复验鼠标移出很远仍留有预览。上一版在退出坐标与上次屏幕点相同时复用旧射线，且没有后续确认条件。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，优先使用当次有效射线，圆角越界立即回落。仍交原牌或只能复用同点旧射线的退出，用两个呈现帧配对有效的后续牌内样本。核对同刻窗口样本排序、重复退出到期、静止换位确认及离开弧形后的回落。Debug打包仅安装，实际鼠标待头显手测。[Android 悬停退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 已让当次有效射线覆盖旧点。退出等待最多两个呈现帧，重复退出不续期，窗口会继续收到原退出以完成后续进入分发。确认仍在牌内才取消待回落，圆角外的有效位置直接结束预览。Debug打包、相关规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。静止交接、稍微移出和快速远离待实体鼠标复验。

## 以鼠标射线驱动牌面悬停

用户复验仍有静止抬牌循环回落。撤去按前后帧猜测碰撞叶换位的规则。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)及[组件设计](../../../design/desktop/shell/attachments.md#components)，鼠标射线统一投影到导航球坐标平面，已悬停牌按当前圆角位姿延续焦点。逐帧约束抬升路径，真实位移离开圆角即回落，动画导致的同位置重入不重复选牌。点击继续用原生牌面命中。核对静止退出与重入、快速划过相邻牌、刚越界及窗口退出，Debug构建仅安装，实际鼠标待头显手测。[PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已接入独立的导航鼠标射线采样。原窗口屏幕三维坐标用于同一根坐标投影，碰撞深度变化不改变投影点。逐帧约束原牌轮廓，并保留回落开始时的实际校正量。同位置的重入不能重新抬牌，实际新位置按当前圆角处理。Debug打包、相关规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。样式检查仍标记原实色牌边，实体鼠标停指和贴边移出待真机复验。

## 抬牌期间的静止鼠标焦点

用户复验发现静止光标下抬牌会反复启动和回落。上一版先清理悬停才检查窗口退出的位置，抬升中的原生碰撞叶换位因此触发回落。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，用进入时的实际眼位保证整段抬升保住初始落点，再以实际已提交位姿、同一指针和当前圆角交点识别换位。核对抬升中静止退出、抬升结束后的退出和贴边真实位移。Debug打包仅安装，真机实体鼠标手测待完成。[PICO 位姿组件](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html) · [PICO 指针坐标](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/position3-d.html)

2026-11-21 已用鼠标进入时的实际眼位修正抬牌。只有本帧或上一帧提交过原牌位姿变化、指针屏幕点保持不动且射线仍命中原牌当前圆角，才保留换位前的悬停。真移出仍触发115毫秒回落。Debug打包、悬停规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。连续停指、边缘移出与密集牌换位待头显手测。

## 鼠标刚离开牌面时回落

用户复验观察到光标明显移出后，原牌预览仍保留。源码核对发现窗口退出附带的原位置可以进入静止交接分支，保留原牌。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，把窗口退出直接用于结束单牌预览，同时保留连续采样和局部重复包的去重。鼠标沿实际圆角判定，正常横扫继续使用原悬停切换，离开后牌面立即开始短程回落。核对旧坐标退出、圆角外紧邻位置、静止抬牌与整组停留。Debug打包后仅安装，实体鼠标复验待用户完成。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT) · [PICO 空间指针](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/index.html)

2026-11-21 已移除旧位置退出留住预览的路径。鼠标移动使用当前圆角命中，实际退出撤掉标题和预览，回落采用115毫秒。窗口位置去重和整组停留分开。Debug打包、退出规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。实体鼠标贴边退出、停指稳定和整组收起待头显手测。

## 牌面按压反馈

用户观察到按住牌面时整张变黑。牌面的通用点击默认会沿PicoTheme绘制覆盖点击矩形的按压底色，位置在灰色背景之后、图标之前。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，保留原点击交互状态，将牌面按压反馈限制在原实色描边，并用Host栅格的既有刷新入口更新。静态核对按下、释放和取消，Debug打包仅安装，按住及松手抽牌效果待头显手测。[PICO 默认按压反馈](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-pico-indication/index.html)

2026-11-21 已去掉整面按压底色，由原点击的按压状态提亮1dp实色边线，在按压、释放或取消时经原栅格刷新。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。样式检查仍标记实色描边。真机配色和点击效果待头显手测。

## 240度牌扇与满额插牌反馈

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，牌心基础角步长采用15°，保留15°的累计稀疏增量，使十五段共240°。单张牌逆时针偏4°。候补顺序继续来自原最小化队列，导航展开且满额时，新入队触发一张共用牌面在末端滑入淡出。反馈与窗口身份和命中分离。重新打开导航时已有可见牌随全组展开，候补继续排队。静态核对角度、候补兼容与反馈的资源交接，Debug打包仅安装，实际插牌反馈和240°扇形的观感待头显手测。[Compose 数值动画](https://developer.android.com/develop/ui/compose/animation/value-based)

2026-11-21 已设十六张可见上限和4°单牌偏角。满额时共用无输入牌面播放300毫秒插牌反馈，减少动态效果时使用120毫秒淡入淡出。参考眼位的静态投影显示十六张的左上角采样点和图标中心均露出。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查标记共用的实色牌边。实际牌扇和满额反馈待头显手测。

## 八张牌上限与入场动画

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，以首尾牌心角度计算显示上限。现有布局在这一区间使用14°基础间距和15°累计增量，八张为113°，九张为127°。保留最小化顺序，限制可见牌和对应栅格为队首八张，去掉滚动换牌。导航展开中进入可见集的新牌在真实首帧提交后滑入并淡入，现有牌按自身身份连续更新槽位。保留抽牌离场流程。静态核对角度、候补顺序与首帧门控，Debug打包仅安装，实际入场、释放卡位和快速连续最小化待头显手测。[Compose 数值动画](https://developer.android.com/develop/ui/compose/animation/value-based) · [PICO 位姿 API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 已按队首八张显示，候补只在获得空位时挂载。接入220毫秒滑入淡入和原有牌沿弧让位，减少动态效果时使用90毫秒淡入。Debug打包、规格源码编译、模块边界和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记既有实色牌边。快速最小化、卡位补入及动画流畅度待头显手测。

## 牌面偏角从左向右渐小

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，在当前可见牌序上均匀分配面内逆时针偏角。初值从左端20°减到右端10°，单张牌保持20°。复用同一卡牌位姿驱动纹理、轮廓投影和交互命中。核对单张和多张牌的径向偏角与图标露出，Debug打包后仅安装。右端观感与悬停待头显手测。[PICO TransformComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)

2026-11-21 已接入渐小偏角。按静止参考眼位投影，2、3、6、11、21张牌的左上角采样点和图标中心均露出。Debug打包、规格源码编译、模块边界、定向样式和TODO检查通过，已保留数据仅安装。牌扇观感、悬停和真实命中待头显手测。

## 柔和牌边和鼠标中键关闭

按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，把描边调到更接近灰底的实色灰。窗口鼠标通道按实际牌面命中接管中键接触，在同一牌内释放时复用原窗口关闭。核对中键点击、拖出取消、左键恢复与连续关闭。静态检查和Debug打包后仅安装交头显手测。[Android 鼠标按钮](https://developer.android.com/reference/android/view/MotionEvent#BUTTON_TERTIARY)

2026-11-21 已调浅1dp实色灰边。鼠标中键在同一牌面完成按下和释放时发送一次窗口关闭请求。Debug打包、规格源码编译、模块边界、差异格式和TODO检查通过，已保留数据仅安装。SpatialUI样式检查仍标记用户要求的自定义描边。实际配色和中键交互待头显手测。

## 实色牌边与重叠呈现

用户复验在抬牌卡顿时看见较大的透明区域，并要求实色牌边。源码找到后牌裁剪比前牌轮廓额外外扩，位姿每帧提交时后牌的裁剪由另一栅格延后提交。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)与[组件设计](../../../design/desktop/shell/attachments.md#components)，移除动态裁剪和外扩间隙，通过统一牌面层序绘制完整灰底与实色深灰细边。提高灰底不透明度，减弱重叠的透色差。核对绘制刷新入口、重叠、快速悬停和抽牌。Debug打包后仅安装交头显手测。[Compose 描边](https://developer.android.com/reference/kotlin/androidx/compose/foundation/package-summary) · [PICO 空间 UI 层序](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)

2026-11-21 已使用1dp不透明深灰描边和96%不透明灰底。抬牌与抽牌沿既有层序移动完整纹理，删除逐帧剪裁、外扩透明边及其测试。Debug打包、规格源码编译、模块边界及TODO静态检查通过，已保留数据仅安装。SpatialUI样式器的默认自定义描边规则报告了本次用户要求的实色牌边。实际颜色、抬牌和抽牌观感待头显手测。

## 静止光标下稳定展开预览

用户复验悬停抬牌反复开始和回落。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，修正牌面向前和上移的终点以覆盖初始光标位置。窗口退出使用原牌的实际圆角和同一位置判定是否只发生视图命中交接，鼠标有实际移动时按当前牌面处理，整组五秒收起计时独立维持。核对贴边静止、快速横扫、小幅移出、无坐标退出及五秒计时。Debug仅安装后交用户头显手测。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 已加入静止鼠标落点约束。牌面抬起的终点按当前落点修正，命中叶交接只在位置不变且原牌圆角仍被命中时保留预览。移出牌面立即回落，窗口真实退出和整组五秒计时继续独立。Debug打包、运动与退出规格源码编译、模块边界和静态检查通过，已保留数据仅安装。贴边静止、快速横扫和移出待头显手测。

## 灰色牌面与两层离开范围

用户复验指出牌面透底过重，远离时预览仍保留。按[导航交互](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)和[组件设计](../../../design/desktop/shell/attachments.md#components)，提高单层牌面不透明度，按当前圆角牌面处理鼠标悬停。窗口退出样本结束原预览，整组留白和外围由独立停留状态维护。核对离开单牌、穿过留白、离开整组等候五秒、重入取消计时及重叠材质。Debug打包后仅安装交头显复验。[Android 鼠标退出](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)

2026-11-21 牌面灰底改为90%不透明。鼠标按当前圆角牌面命中，退出事件清理原悬停。整组区域单独保留留白和外围缓冲，有新坐标的窗口退出按当前点判断，旧坐标或无坐标的窗口退出结束停留。外侧离开触发五秒收起，移回取消。Debug打包、退场规格源码编译、模块边界和静态检查通过，已保留数据仅安装，头显手测待完成。

---

[上一节：环境、模型与独立设置窗](environment.md) · [下一节：卡片收纳、球体与细柄](cards.md)
