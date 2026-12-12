# Full Space 全局导航栏 Plan

## 展开导航与窗口重叠时的鼠标命中

2026-12-12 用户报告展开导航时鼠标落入后方窗口。导航在显示层序中按空间位置排序，跨窗口碰撞裁剪仍可能使用焦点优先级；圆角面板和稀疏按钮的真实轮廓也未用于裁掉其遮挡的窗口命中。导航与其他显示组使用已发布的显示层序，在公共碰撞裁剪中投影真实命中轮廓。保留原捕获、牌扇内部顺序和普通业务窗之间的规则。Debug 仅安装，手测导航两侧及操作面与业务窗的重叠区域、按钮间隙和收起后的输入。[全局导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏) · [PICO 6.2.8 绘制排序](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html) · [PICO 6.2.8 Scene 射线](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-scene/index.html)

## 环境物体与小组件目录

2026-12-10 按[环境窗口设计](../design/SPATIAL-DESKTOP.md#模型放置)恢复原模型库的格式筛选、复制、读取、目录删除及状态发布，迁移到当前 Stage 唯一放置路径；环境卡片在场景区下增加环境物体及小组件，内置项使用独立三维资产渲染预览图，导入项沿原格式标记，保留教学练习入口、导航栏、存档及透视窗口。180°按钮修正文案。六张480×270 WebP：五种模型按 APK 原 Bundle 顶点、索引、场景层级、材质色及纹理离线渲染，透明材质使用缩略图用近似光照；空间音响按源码的12圈、32柱及晶体几何、默认蓝紫渐变渲染代表性音频画面，统一背景，不采集头显画面。导入项复用原环境窗口右侧摆放及最长边0.6米初始比例。差异、宿主规格源码编译、模块边界、Debug 组装（320项任务）通过，定向样式0错误（原宿主collectAsState提示1项），历史TODO文件已有5处字段格式问题本轮不改；保留数据仅安装成功。未启动或执行运行测试，待用户手测预览、放置、单文件导入、目录删除与旧存档恢复。

## 右侧页签记忆与圆桌图标

2026-12-10 按用户反馈及[全局导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，保留 Stage 持有的选中页签，移除展开时的重置；初次创建仍为快捷启动，手动收起和自动收起后恢复所选页，新手引导的独立应用页展示保持不变。按[空间物品入口设计](../design/SPATIAL-SHELL-OBJECTS.md)同步修改圆桌 SVG 源图及 APK 矢量资源，保留桌布配色及点击放置行为，不改模型与存档。更新原页签规格。差异检查、宿主规格源码编译、模块边界及 Debug 组装（320项任务）通过，保留数据仅安装成功。TODO 检查报告历史阶段文件已有5处字段格式问题，本轮不改；未启动或执行运行测试，待用户手测两页往返、自动收起和圆桌图标。

## 导航栏收尾清理

按用户要求整理导航栏及共用通知材质提交。核对球体、左侧工具栏、透明牌扇、右侧应用区、通知、应用启动与排序的生产/消费入口及双语资源，删除旧通用圆按钮已无调用的选中样式分支，调试按钮明确为独立入口；删除永远位于最上层的候补反馈牌无效遮挡读取，移除已由唯一应用实现提供的快捷区空实现及无用导入。保留当前有效的Debug按钮、圆角碰撞、业务校验、来源与持久化、首帧、遮挡和反馈路径。导航8项双语字符串和4项专用图标均有现行调用，退役符号全局搜索无引用；定向样式0错误0警告、244项TODO、差异、Debug/应用与窗口规格源码编译/模块边界（320项任务）通过。仅整理提交，不将工作区中的其他在制首次引导、窗口退出代码一并部署，不启动应用或运行测试。

## 透明牌扇与层内遮挡

按用户要求及[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，最小化牌和候补反馈牌复用快捷区半透明玻璃材质。共享导航已提交位姿与实际顺序，投影上层圆角轮廓到下层本地平面，按头部观察范围合并，现有Host最终GPU遮挡合成增加硬裁除区，不改普通窗口深度或业务绘制。保留原牌面抽离、悬停、关闭、候补及碰撞顺序；裁除不跟随透明度变浅，确保覆盖区域不再绘制下牌像素。核对[Android GPU 合成 DST_OUT](https://developer.android.com/reference/android/graphics/BlendMode#DST_OUT)与[PICO VideoMaterial 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-video-material/index.html)，保留全局窗口深度关闭与独立网格。单目共享纹理采用保守眼间范围，不承诺设备逐眼精确遮挡或性能，交用户手测单牌、密集牌、抬牌与抽离、候补、头部偏移下是否泄露下牌边缘。无新业务校验。新增层序裁除和眼间范围覆盖几何规格；Debug/规格源码编译/模块边界（318项任务）、定向样式0错误0警告、244项TODO及差异检查通过，保留数据仅安装。未启动或运行测试，真实双眼边缘、动态遮挡提交时序及性能仍待用户复验。

## 左侧玻璃胶囊工具栏

按用户接受的[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，左侧6项改为固定64×310dp玻璃胶囊，底板沿原导航根后退2.5cm，三个功能组以间距和分隔线表达；Debug按钮保留上方独立区域。统一槽位几何用于绘制、碰撞、鼠标/注视和外侧提示锚点，复用公共图标交互反馈、常驻蓝色状态及错峰展开/收起；保留原业务入口和导航整组拖动/避让、停留收起、减少动效，未新增业务校验。补充槽位、分隔空隙和提示位置规格，更新右侧快捷区加入后的整组停留范围规格；Debug/规格源码编译/模块边界（320项任务）、定向样式0错误0警告、244项TODO及差异检查通过，保留数据仅安装。未启动或执行测试，实际玻璃轮廓、功能标签、悬停/按压、常驻与导航拖动及牌扇避让待用户手测。

## 快捷区玻璃边缘与图文联动

按用户复验修订[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，提高玻璃底板的基底不透明度至约19%～26%，增加固定磨砂颗粒和柔和斜向反光、双层明暗圆角玻璃边沿；共享着色器其他档默认关闭光学增强，不改变其他面板。应用图标从40dp改为32dp，名称与图标由同一稳定槽位命中和点击交互源驱动悬停/按压/释放动画，名称独立轻微放大上移；保留实际2.5cm层距、滚动、拖拽和减少动态效果。无新业务校验。静态模拟检查深/浅背景边缘、图标尺寸与名称对比；该模拟不是头显画面。Debug/规格源码编译/模块边界（320项任务）、定向样式0错误0警告、244项TODO和差异检查通过，保留数据仅安装；未启动或执行测试，实际玻璃 shader 运行、空间反光观感和图文动效待用户手测。

## 快捷区近透明玻璃

按用户反馈普通磨砂面板过于不透明，修订[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[统一材质](../guides/SPATIAL-PANEL-STYLE.md)。只为快捷区底板增加公共着色器的近透明玻璃色档，顶部/中部/底部不透明度14.1%/6.3%/9.4%，不更改其他面板；名称恢复带深色阴影的白字适应透出的不同场景。保留真实2.5cm层距、图标悬停与按压动画、输入和排序，未添加场景采样或新校验。Debug/模块边界（316项任务）、定向样式0错误0警告、244项TODO和差异检查通过，保留数据仅安装；未启动或执行测试，实际透色、磨砂观感和文字可读性待头显手测。

## 快捷区磨砂玻璃与图标动效

按用户复验修订及[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，取消单线框，将共享磨砂底板和图标内容拆成同导航族的前后两个实际空间栅格，底板后移2.5cm且没有输入碰撞，原前景负责滚动、点击、拖拽、名称和排序；共用展开淡入及层序，玻璃不随列表滚动。复用公共悬停/按压绘制反馈，图标单独放大/上浮，弹性回落、按下收缩，名称和网格命中不移位；增加图标周围间距以避免放大裁切。保持减少动效设置、无区域标题、不新增校验。定向样式0错误0警告、244项TODO、差异静态、前后深度规格及既有规格源码编译、模块边界和 Debug 构建（320项任务）通过，保留数据仅安装；未启动或运行测试，实际磨砂层次、悬停及按压反馈和滚动/拖拽待头显复验。

## 快捷应用区透明线框

按用户明确修订及[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，右侧移除面板底色和区域标题，改为一条1dp圆角细白线，框内直接三列显示图标和名称，无已安装应用时仅显示线框；名称用带轻微阴影的白字，保持透明背景上的可读性。保持原视口、排序、滚动、启动和输入命中，不改校验；取消图标卡片的底色式悬停及按压反馈，拖拽浮起保留。定向样式0错误0警告、244项TODO、差异静态检查及 Debug/模块边界（316项任务）通过，保留数据仅安装。未启动或运行测试，实际透明线框、名称可读性和原交互待头显手测。

## 右侧已安装应用快捷区与空牌扇

按[全局导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)及[导航呈现合同](../design/SPATIAL-SHELL.md)，先接入同导航族独立右侧栅格、圆角碰撞和停留范围，再复用应用中心目录、图标、打开流程及反馈；持久化 desktopId 顺序，接入有界懒加载网格、长按拖拽和边缘滚动；最后添加无最小化窗口的无碰撞提示及中英文资源。核对 [Compose 拖动](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/drag-composables)、[懒加载网格](https://developer.android.com/develop/ui/compose/lists)和[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)。静态检查、Debug 构建和仅安装后交用户手测打开、排序、边缘滚动、新装/卸载、重启记忆与空牌扇转换，不新增业务校验。 实施完成：新增排序与目录来源规格，Debug/规格源码编译/模块边界（320项任务）、定向样式0错误0警告、244项TODO与差异检查通过；已保留数据以 --no-launch 安装。未启动、执行单元测试或动态验证，实际空间画面和交互待用户手测。PICO 中文 llms.txt 本轮不可达，Stage 6.1.9 页面可读取，未更换窗口模型或 SDK。

## 采用正式应用中心并退役性能对照

用户手测反馈整体较流畅，明确采用完整正式版本并移除临时对照。删除调试入口、档位控制、组件投影、资源、对应规格及两列调试命中额外入口，保留正常应用中心及左侧分类。按[应用中心设计](../design/SPATIAL-DESKTOP.md#full-app-center)，列表版本文字占一行，超长末尾省略，详情继续显示完整。Shared 已共用后台尺寸采样、图标缓存、懒组合及状态精简，本轮进一步收敛为单一卡片原生悬停，不创建嵌套图标动画；Full 独有缩小尺寸、离屏栅格优化不改变 Shared 的系统窗口规格。差异检查、定向样式（0错误/0警告）、规格源码编译、模块边界及Debug构建（320项任务）通过，APK核对无临时档位符号和资源，已保留数据仅安装。用户认可上版整体流畅；本轮版本排版和Shared实际反馈待用户手测。


## 应用中心逐层性能对照

用户要求通过导航调试入口逐步添加元素，重点检验独立左侧分类附件。按[应用中心设计](../design/SPATIAL-DESKTOP.md#full-app-center)，使用同一个正式应用中心的 WindowId/Host 栅格及八档渐进组件投影，不同时弹出多窗口，最后两档只改变分类附件。Debug 负责档位循环，Release 恒为正式呈现；原业务控制器、图标、文字、卡片、搜索与分类实现保持，共用同一目录与几何尺寸。手动验收：每档从列表顶部开始，先拖动窗体再滚动，记录首次明显下降的档位，尤其对比7/8档。达到第8档后按钮在7/8间往返，普通入口恢复正式显示，重新进入诊断从1开始。差异、定向样式（0错误/0警告）、档位规格源码编译、模块边界、Debug构建（320项任务）通过，已保留数据仅安装，未启动或执行性能测试。


## 应用中心等比紧凑尺寸与稳定帧提交

用户复验仍明显卡顿，并要求应用中心等比缩小到环境窗效果。源码核对默认环境840×560dp、2.5m；应用中心880×600dp、普通1.75m，原宽视角比例约1.50。按[产品设计](../design/SPATIAL-DESKTOP.md#full-app-center)，内容和物理目标统一 2/3 缩放，约587×400dp（原逻辑880×600dp）及最小520×320dp，保持搜索、两列、分类及详情；标准2.0密度下正文1760×1200变为1174×800，像素面积理论减少约55.5%。按[呈现设计](../design/SPATIAL-SHELL.md)，稳定 Host 帧只更新实际像素就绪/统计和必要首帧交接，避免逐帧重复发布相同几何、Bundle与布局完成。保留GPU绘制/真实帧/ticket和输入检查；只读旧版本Android gfxinfo显示695帧、0个普通UI Janky帧，未覆盖Stage离屏纹理实际提交；无本次问题帧链时序，不断言实测瓶颈或改善幅度。差异检查、尺寸规格源码编译、模块边界、Debug 构建（318项任务）通过，已保留数据仅安装。未运行应用或测试，交用户手测尺寸、文字、分类、连续滚动及最小化恢复。


## 应用中心视口加载与图标开销

用户报告独立应用中心卡顿，询问是否一次加载所有卡片。静态核对网格已经是 `LazyVerticalStaggeredGrid`，可见网格懒组合、相邻预取；目录数据共30个APK图标，源PNG含128/256/512/1024像素，其中列表图标显示64dp，原内置图标直接 `painterResource`，本地图标已后台解码但缺显示尺寸缓存分档。原卡片对 Full 栅格同时保留原生组/图标hover及自绘反馈。既有日志未提供本次帧时序证据，不能据静态结构判定卡顿的实测主因。按[应用中心设计](../design/SPATIAL-DESKTOP.md#full-app-center)与[Android位图采样](https://developer.android.com/topic/performance/graphics/load-bitmap)复用现有图标解码器，有界后台按显示尺寸加载、按源和尺寸缓存；Full 卡片复用单一真实点击和自绘反馈，Shared保持原反馈。列表不重复构建详情索引，不订阅无关事务，动作状态集中收集后按卡片传入。静态源图统计30个PNG全部按ARGB8888原尺寸为29.81 MiB，若按128px列表尺寸全部采样则1.88 MiB；仅为图标理论像素体积，并非一次全部驻留或真机性能测量。差异、定向样式（0错误/0警告）、图标尺寸规格源码编译、模块边界、Debug构建（318项任务）通过，已保留数据仅安装。没有Agent动态测试，待用户对比首次打开及长距离滚动；仍卡顿需实际帧链性能数据。

## 两种空间的应用中心样式与冷滚动

按[应用中心设计](../design/SPATIAL-DESKTOP.md#full-app-center)及[目录检查入口](../design/APP-CENTER-OTA.md#1-用户入口与结果)，恢复历史原生刷新箭头并在点击时旋转，保留现有冷却与结果流程；两种空间共用绿色线条圆勾、分类和版本标签。目录列表只在快照变化时重新合并排序；缩小搜索候选、规避缓存命中后启动无效的图标任务，并让解码后的位图提前准备绘制，去除滚动条每帧的临时列表。依据[Android Compose 滚动与重组建议](https://developer.android.com/develop/ui/compose/performance/bestpractices)和[Bitmap.prepareToDraw](https://developer.android.com/reference/android/graphics/Bitmap#prepareToDraw())；不将静态减少的工作量当作卡顿根因。验证首次进入「全部」后的上下滚动、筛选结果及图标稳定性；如仍卡顿，采样原路径区分主线程、RenderThread 和 Full 栅格提交。


## 最小化对称后倾与反向恢复

用户反馈普通 Full 窗口最小化向左倒并消失，指定向后对称倾倒。按[全局导航设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)与[呈现合同](../design/SPATIAL-SHELL.md)，核对旧公共退场将场景局部位移固定为(-0.16,-0.04,-0.05)m；显式收纳改为窗口自身下边缘支点、后倾与原透明度调度，反向恢复共用同一目标派生。普通布局隐藏仍沿原轨迹；中途恢复和关闭不保存临时倾角，减少动态效果保持。增加局部下缘、旋转任意朝向和左右对称的纯几何规格；复用已锁 SDK 的 Quat/Vector3 与原调度器（公开中文 Quat 参考页本轮不可达）。差异、规格源码编译、模块边界、Debug 构建（318项任务）通过，已保留数据仅安装，未执行动态测试，待用户手测后倾、反向恢复和连续最小化的位置记忆。


## 环境窗口最小化恢复后滚动失效

用户反馈环境面板最小化一次、重新打开后不能滚动。只读既有 Debug JSONL 发现同类正文拒绝记录（2026-11-26 18:34 CST，`host_body_blocked: modal=false,phase=WAITING_FRAME,ready=true,visible=true`），未确认记录所属面板与本次复现完全相同。静态定位：真实内容首帧可令桌面尺寸事务直接从 WAITING_FRAME 转为 IDLE，但独立的 Compose 阶段副本仅在帧循环尾部更新；结束后提前返回使副本永远停在 WAITING_FRAME，正文继续消费滚动。按[尺寸交接与真实首帧](../design/SPATIAL-SHELL.md)合并为唯一可观察阶段，并在异步终态同步收尾。保留全部原输入门及实际帧/ticket校验，不改滚动算法。增加真实帧完成无需下一次 tick 即通知观察者的规格，差异检查、规格源码编译、模块边界及 Debug 构建（318项任务）通过，已保留数据仅安装。未执行动态测试，本次故障仍待用户复验环境窗及应用中心最小化、导航恢复和滚动。


## 独立应用中心窗口

按[正式应用中心设计](../design/SPATIAL-DESKTOP.md#full-app-center)及[系统窗口所有权](../design/SPATIAL-SHELL.md)，迁移 Full 首页应用中心为普通 Host 单例窗口：先登记窗口来源、规格、导航/控制面板入口、牌面与关闭恢复；提取 Shared/Full 共用列表工具、详情解析和反馈，保留 Shared 标签，独立窗内复用环境翻页和左侧分类附件，按 WindowId 管理页面返回及 UI 记忆；保留全部已有应用事务校验。核对[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)与[Augment 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)。最终差异检查、新窗口及导航定向样式（0错误、0警告）、模块边界、相关规格源码编译及 Debug 构建（320项任务）通过，已保留数据仅安装。旧首页的既有边框样式提示未改动；未执行运行测试，待用户手测独立入口、详情往返、窗口恢复及应用交易。


## 环境默认入场与首页控制面板收纳

2026-11-26 用户要求进场默认隐藏首页、控制面板，默认环境替代设置。按[入场设计](../design/SPATIAL-DESKTOP.md#22-full-space-入场与独立功能窗口)及[导航栏设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，将首页和控制面板从自动创建改为导航独立按钮按需创建，复用控制面板显隐和首页原恢复/关闭行为；将入场就绪从首页首帧改为实际导航定位及GPU栅格首帧，切换完成后仅创建居中环境窗。保留现有 Stage、环境、手势准备和普通窗口事务。核对[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)。验证：差异检查、定向样式（0错误，主入口已有2项collectAsState提示）、模块边界及 Debug 构建（316项任务）通过，已保留数据仅安装；未自动启动或执行运行测试，待用户手测入场四面板显隐、导航入口、控制收起、首页重开和环境换景。


## 设置按空间展示

2026-11-26 按[入口与作用域设计](../design/SPATIAL-DESKTOP.md#entry-points)，共用设置正文根据现有工作区模式状态，仅在 Full 展示「空间交互」和「空间桌面」。复用原设置组件及存储，不改变其它条目、保存校验或窗口结构。静态检查、Debug 构建及仅安装后交用户手测两个空间的功能分类。

定向样式检查、差异检查、模块边界与 Debug 构建通过，保留数据仅安装成功；两个空间的实际显示待用户手测。

## 模型放置

### 环境入口独立山峰图标

2026-11-25 用户拒绝图片相框语义，指定山形元素。按[环境页设计](../design/SPATIAL-DESKTOP.md#环境)，选择 PICO 插件 ICON 7.0 的 Mountain 资源 `icon70://7.0/ic_mountain`（原 Vector SHA-256 `d9bb8ae696ab33b1a0adebeaace57afd87bf792f0142c1988a548e62b292c380`），保留双山峰与底线轮廓，无图片框，颜色适配既有白色导航资源；导航按钮与环境窗口牌面继续共用同一资源。

差异、模块边界、Debug 构建通过，已保留数据仅安装，头显图标观感待手测。

### 卡片点击回归与紧凑上方通知

2026-11-25 用户报告新增卡片反馈后无法点击，并要求移除多余高亮、提示位置偏上、尺寸缩小、风格区别于普通窗口，导航环境图标改为场景图标。按[环境页](../design/SPATIAL-DESKTOP.md#环境)及[Stage 通知](../design/SPATIAL-SHELL.md#stage-系统通知)，撤除本轮新增卡片原生空间变换、额外 hoverable/pointerInput 与覆盖层，唯一点击使用原 Compose clickable 并共享其交互事件，缩略图单独绘制缩放；通知固定位置抬高、缩至紧凑深色胶囊，原置顶及输入穿透合同保持；导航资源库四格替换为白色山景轮廓。静态、Debug 构建、仅安装后交用户复验全部可用卡片、鼠标/按压动画、通知位置和图标。

已移除环境卡片额外的空间悬停变换、指针检测及覆盖色；原点击只保留一个 Compose clickable，预览从同一交互源与真实鼠标命中读取状态，在独立绘制层做4%放大及按压缩小，不改变布局或命中。通知改为300×68dp、宽0.30米、呼出时上移0.56米的深色提示胶囊，导航按钮与对应导航卡片均使用山景图标。静态、样式（0错误、0警告）、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；用户报告的点击失效根因尚待头显复验，不据静态修订声称运行故障已解决。

### 环境页交互反馈与 Stage 系统通知

2026-11-25 用户要求删除模式明确内置项不可删除，卡片有鼠标悬停及按压动画，场景切换使用空间固定的不可交互置顶系统通知，移除页内加载/结果文字。按[产品设计](../design/SPATIAL-DESKTOP.md#环境)和[Stage 通知设计](../design/SPATIAL-SHELL.md#stage-系统通知)，复用现有真实命中及离屏栅格反馈，统一卡片状态与删除禁用投影；扩展公共排序专用最前层，建立 Stage 通知租约与应用调用 API，接入环境加载及存档、物体操作状态，保留加载取消操作。静态、Debug 构建、仅安装，头显复验鼠标/手势动画、置顶遮挡、通知固定、加载成功取消失败及输入穿透。

已实现内置资源禁止删除覆盖层、统一卡片鼠标真实命中和悬停/按压动画、无输入 Stage 通知及公开主线程租约 API；场景真实应用前等待通知持续存在，成功/失败/取消结束，环境操作结果转为短时通知，取消加载保留独立操作卡片。通知真实栅格提交后开始短时计时，以正排序距离专用最前层和禁用深度测试显示。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[SortAsUIElementComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)。静态、样式（0错误、0警告）、置顶排序规格源码编译、TODO、模块边界及 Debug 构建通过，已保留数据仅安装；头显实测悬停/按压、固定位置、置顶及正常输入穿透待用户验证。

### 环境页文案精简

2026-11-25 用户明确场景选择的操作标题为「上传全景图片」「上传2D转全景」「删除场景」，按[环境页设计](../design/SPATIAL-DESKTOP.md#环境)统一中英文资源和场景删除模式命名，不改变卡片样式、占位功能或删除行为。静态检查、Debug 构建及仅安装后交用户手测。

已更新资源与对应删除模式命名；差异、TODO、模块边界及 Debug 构建通过，已保留数据仅安装，头显文案待手测。

### 环境页统一虚线操作卡片

2026-11-25 用户明确环境页所有操作应与图片卡片风格一致，保存用虚线框加号，删除用虚线框减号。按[环境页设计](../design/SPATIAL-DESKTOP.md#环境)，将存档保存和删除、场景背景与物体删除、透视区域添加/取消统一纳入原网格和同一个卡片组件；删除模式保留完成标题，现存资源删除叉号及原保存、导入、框选事务不变。旧紧凑 Debug 工作台入口继续单按钮，使用同一 Stage 框选状态。静态、Debug 构建和仅安装后交用户手测。

已将四个区块的操作全部合并到同一个图片网格组件，保存、添加/导入占位及框选使用加号，删除及取消框选使用减号，删除模式保留「完成」标题。旧工作台仅复用框选状态与单按钮；保存命名对话框继续使用既有窗口组件。核对[PICO Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)与现有公开悬停/栅格反馈路径。工作区并行笔迹接口及其规格同步完成后，静态、样式、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；现场卡片观感待用户手测。

### 环境存档置顶与透视区域恢复

2026-11-25 用户要求环境存档置顶、透视区域置底，并将调试面板的多余入口收敛为「添加透视区域」。按[正式环境页](../design/SPATIAL-DESKTOP.md#环境)、[透视区域操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)和[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，先复用唯一手绘入口并撤除直接创建、列表选择、方向移动等不再使用的路径；再为现有存档追加开口几何与深度，兼容无字段旧存档，导入成功整体替换并直接恢复已测距离，保持后续拖缩测距。静态、Debug 构建、仅安装后交用户手测四区块顺序、同一按钮启动和取消、多个矩形/多边形开口恢复、存档重启与旧存档恢复。

已收敛为单一手绘入口，移除旧直接创建、方向移动和选中开口状态；环境存档升级为兼容旧记录的版本2，保存已呈现开口位置、深度和轮廓，导入不执行首次测距。核对[PICO 手部追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_手部追踪.md)及[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)，保留原手绘与测距算法。静态、样式（0错误、0警告）、TODO、矩形/多边形往返及旧存档回归规格源码编译、模块边界、Debug 构建通过，已保留数据仅安装；头显实际多开口恢复、测距保持和手绘交互待手测。

### 环境页三组缩略图

2026-11-25 用户指定导航资源库改为「环境」，按[产品设计](../design/SPATIAL-DESKTOP.md#模型放置)与[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)首先核对当前固件场景及预览成员，按稳定 ID 配对；实际长方体几何生成预览。复用现有环境控制器、状态、放置及存档操作，抽取统一图片网格、圆角虚线加号占位和删除模式。存档摘要带背景 ID，存档卡片在删除模式点击仅删除；背景和物体的内置项始终不出现叉号。自定义全景上传、2D 转全景及 3D 导入仅占位，不实现业务。默认名称变为环境-1、环境-2，旧存档原名保持。验收覆盖九景和透视图片、环境切换、场景物体放置、三个删除模式、存档图片对应及点击恢复、占位无操作、滚动和窗口缩放。静态、Debug 构建与仅安装后交用户手测。

环境页已实现三段图片网格、统一占位和删除模式，当前环境显示「当前」，环境与存档按同一背景ID取图；旧存档名及数据保留。九张虚拟场景图片从已提取同版固件APK原始预览成员生成，透视用独立示意图、物体用实际GLB几何预览，见[资源来源](../research/full-stage-system-environments.md#2026-11-25-环境页固件预览资源)。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)及[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)，复用现有状态与按钮。静态、样式（0错误、0警告）、TODO、规格源码编译、模块边界、Debug构建及APK内11个预览资源核对通过，已保留数据仅安装。头显交互、滚动、图片观感和恢复待用户手测。

### 世界列表直接导入与删除模式

2026-11-25 用户要求移除独立「导入世界」按钮，直接点击条目加载；新增「删除世界」切换行内删除按钮。按[产品设计](../design/SPATIAL-DESKTOP.md#模型放置)与[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，复用存档原子写入和加载队列，按稳定 ID 删除记录，只在提交成功后更新列表；复用管理面板按钮及删除图标，取消旧选中存档及二次导入路径。验收覆盖直接导入、进入/退出删除模式、连续删除、保留当前场景及其他存档、重启后已删记录不再出现。静态、Debug 构建与仅安装后交用户手测。

已按稳定 ID 复用原子存档写入实现删除，条目直接导入，删除模式提供独立垃圾桶及完成按钮，不改变当前场景。核对[PICO Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)，沿用管理面板已有组件。静态、样式（0错误、0警告）、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；头显直接导入、删除及重启持久化待用户手测。

### 世界存档与快速长按旋转

2026-11-25 用户要求缩短旋转长按等待，增加保存世界、导入世界和历史列表。按[产品设计](../design/SPATIAL-DESKTOP.md#模型放置)及[Stage 所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，先调整模型底栏长按阈值为180毫秒；再实现独立存档序列化及原子持久化、默认名称生成、隐藏候选模型与环境选择事务、全场景替换；最后复用设置同款按钮、居中输入对话框和列表。验收覆盖默认连续命名、手动改名、多模型准确恢复、透视/虚拟环境切换、跨 Full/应用重启持久化、导入非追加及失败保留旧模型。静态检查、Debug 编译与仅安装后交用户手测。

已实现本地原子存档、默认命名与模型位姿序列化、Stage 候选加载和现有环境事务等待，以及模型面板的保存命名对话框、选择列表和导入按钮。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)、[坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)。默认命名及多模型位置、四元数、尺度和环境身份往返规格已编译；样式（0错误、0警告）、TODO、模块边界及 Debug 构建通过，已保留数据仅安装。未执行动态测试；命名窗口键盘输入、保存重启、完整场景替换、环境加载失败与180毫秒长按手感待头显手测。

### 参考 ShowMe3D 的物体编辑

2026-11-25 用户要求参考 [ShowMe3D 国内发布源码](https://github.com/GavinCGuo/ShowMe3D-China-Release/tree/75dd4ca798fe5c4410577b1324572a79b23b6d08) 重做模型操作。临时克隆放在 Git 忽略目录。源工程 SDK BOM 0.13.3，当前工程保持 6.1.9。参考代码的 ModelGrab/ManipulateModifier 将单手原生 SDK 增量直接提交，双手按真实接触更新位姿，SceneController 使用局部包围盒的虚线边。此前采用自由窗运动求解的模型路径被新物体编辑语义替代。按[正式设计](../design/SPATIAL-DESKTOP.md#模型放置)和[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，复用当前 Stage 输入识别与 Host 面板，独立实现三按钮及选中虚线 GPU 网格。左转、右转按用户要求提供短按和持续长按，删除直接释放所选实例。保持现有目录入口与工程样式。[SDK 6.1.9 空间拖动](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)

验证范围为素材入包、真实抓取归属、面板生命周期、网格可视与碰撞变化、静态检查、Debug 构建及仅安装。头显实际拖动、双手操作及三按钮由用户复验。

2026-11-25 已完成原生增量拖动、选中虚线包围盒、双手编辑及随模型的左转、右转、删除操作条。定向样式、差异、TODO、规格源码编译、模块边界、Debug 构建及 APK 内容核对通过，已保留数据仅安装。参考仓库已完整克隆，目录处于 Git 忽略状态。两工程实际拖动手感、转向和选中呈现待头显手测。

#### 水平模型及双排图标操作条

2026-11-25 用户反馈初始模型倾斜，要求始终水平放置，操作条须与现有窗口样式一致并分为两排图标。取消初始俯仰和横滚，实际模型朝向只由 Stage 竖轴角度确定。复用现有窗口底栏的图标按钮尺寸、深色图标和管理面板灰色磨砂，顶部两旋转图标、下排居中删除图标。操作条以实际高度保持在模型下方。图标使用插件 ICON 7.0 的旋转与删除资源，左转为旋转资源的水平镜像。原始 Android Vector SHA-256 分别为 `a8625b974890e2c1ac9639d68405d11eaf4caa24ed805117e38189856417251a` 和 `ab819d7311b034ccc7a590800da5a30d0b99ac056141d44cbcce1fbaa70cb39c`。头显复验倾斜目录窗创建模型、水平面、两排观感与长按旋转。[PICO SDK 6.1.9 EulerAngles](https://developer.picoxr.com/spatial-api/6.1.9/spatialfoundation/foundation/com.pico.spatial.core.math/-euler-angles/index.html)

已改为仅绕竖轴的初始姿态，并将操作面板收为 96×92dp，共用原 36dp 窗口图标按钮。静态、定向样式、规格源码编译、模块边界和 Debug 构建通过，已保留数据仅安装。实际水平放置、按钮可读性及交互待头显复验。

#### 直角角标与抓取缩放

2026-11-25 用户要求取消圆角、注视单角高亮并可抓取缩放，拉开左右转按钮并移除箭头中心圆点。按[产品设计](../design/SPATIAL-DESKTOP.md#模型放置)及[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，以八个独立直角三轴短线网格替代原圆角贴图；沿用窗口浅灰蓝配色和静止透明度，原生最近射线选择单角，抓取复用原模型位移识别及捕获；按对角线缩放，保持对角固定。首排按钮间距扩大至24dp，使用简洁镜像弧形箭头，不改变两排结构、长按旋转及删除逻辑。静态检查、Debug 编译与仅安装后交用户复验直角观感、单角高亮、缩放锚点、松手停止及连续旋转。

本轮核对 [PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)及 [SDK 6.1.9 MeshResource](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/-companion/create-with-mesh-model.html)，沿用项目眼动授权、最近命中和现有碰撞创建接口。样式检查（0错误、0警告）、TODO、模块边界、规格源码编译及 Debug 打包通过，已保留数据仅安装；未自动启动，实际注视高亮、角点缩放和观感待用户手测。

#### 连续旋转与八个角标

2026-11-25 用户反馈长按旋转不够流畅，要求选中视觉只显示八个角，样式与当前产品角标一致。源码确认原实现每50毫秒跳转3°，参考 ShowMe3D SceneController 的连续旋转按显示时间求解。本轮沿用已选旋转速率，长按仅登记当前实例的旋转，Stage 每帧从起始朝向和累计时间计算。释放、取消、切换和退役精确停转。八角复用窗口 ModelContours、ModelControlPaint、GPU 角标纹理和选中颜色，三面围成局部角，边中间留空。共用一个纹理和材质，各面为无输入叶，位置在尺度变化时更新。按[产品设计](../design/SPATIAL-DESKTOP.md#模型放置)静态检查、Debug 构建并仅安装，头显复验连续旋转、松手停止、八角观感及缩放后的边间空白。

已接入 Stage 显示帧驱动并复用窗口角标的共享绘制资源。八角的三面由同一纹理和材质呈现，普通模型深度遮挡生效。静态检查、回归规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装。头显转动流畅度和角标实际观感待手测。

依据[用户入口与操作](../design/SPATIAL-DESKTOP.md#模型放置)和[窗口与场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，先复用导航资源库按钮、普通 Host 设置窗的尺寸、开闭及正文框架，再接入 APK 内置 GLB 和 Stage 模型状态。用 SDK 6.1.9 的异步模型加载、局部可视包围盒和现有空间指针事件完成本体及八角操作。运行资源保留源模型 4×2×约 0.667 米的比例，初次放置做等比缩放。[PICO 模型加载](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/-companion/load-suspend.html) · [可视包围盒](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/get-visual-bounds.html) · [空间指针](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-pointer-event.html)

静态核对模型入包、窗口身份、场景所有权、资源清理及中英文文案。Debug 构建并仅安装后，由用户手测导航开窗和恢复、连续添加、切换选中、拖动、旋转、缩放、遮挡和离开 Full 后的清理。

2026-11-24 已接通导航入口、长方体的多次放置及本体与角点交互。定向 SpatialUI 样式、差异格式、TODO、模块边界、Debug 构建和 APK 内容核对通过，已保留数据仅安装。头显实际开窗、模型呈现与输入待手测。

### 复用自由窗口拖动

用户反馈模型本体拖拽手感不佳，要求直接复用自由窗口拖动。代码核对显示旧模型移动把光标射线投影到起始平面，并直接写入累积偏移。按[模型操作](../design/SPATIAL-DESKTOP.md#模型放置)和[场景所有权](../design/SPATIAL-SHELL.md#模型放置的窗口与场景所有权)，将本体接入 Stage 现有抓取与位移驱动，抽出同一套鼠标采样和惯性提交。近手消费原空间位移，远距手势沿用窗口的手部深度补偿。模型保持自身朝向、尺寸和真实碰撞归属；角点缩放/旋转继续沿各自操作路径。头显手测用鼠标及可用的手势交替拖模型和自由窗，比较抓取、横移、近远、松手惯性和连续重抓。[PICO SDK 6.1.9 空间拖动](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)

2026-11-24 已接入现有 Stage 控件拖动识别，并让模型及自由窗消费同一鼠标采样、空间位移求解、手部深度样本和惯性。差异、TODO、模块边界、窗口规格源码编译及 Debug 打包通过，已保留数据仅安装。拖动手感和相邻控件的交互待头显手测。

## 窗外设置导航与统一材质

2026-11-24 用户认可设置窗材质，要求控制面板与首页使用相同材质，并明确设置分类必须悬浮在正文窗外左侧。按[入场位置](../design/SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)及[独立功能窗口](../design/SPATIAL-DESKTOP.md#22-full-space-入场与独立功能窗口)，复用 Shared 左部 Augment 的尺寸、锚点和偏移，Full 通过现有 Stage 附件路径呈现。导航使用有限自适应高度和一个纵向滚动层。控制面板调整初始横向位置，为设置导航留位。三窗及相关管理导航复用设置窗的色值和着色器。静态检查、Debug 打包仅安装后，检查入场间距、六项分类、主窗拖缩、最小化恢复、关闭与配色。[PICO Augment 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)

已迁移为 130dp 的窗外附件，右缘与正文左缘相隔 16dp，滚动视口高度上限 360dp。控制面板初始左移到 2.10 米，以固件默认像素换算估算，参考眼位下与侧栏的水平间隔约 3.3°。定向样式、差异、TODO、模块边界及 Debug 构建通过，已保留数据仅安装。实际位置、点按、拖缩与显隐待头显手测。

## 设置居中入场

2026-11-24 用户报告进入 Full Space 即闪退。只读崩溃栈显示两层竖向 `ScrollNode` 嵌套，内层收到无限高度。锁定版 SDK 的 `SideNavigation` 已自带纵向滚动，修订为由它在设置左栏的有限视口内持有滚动，公共滚轮缓动读取同一 `ScrollState`。右栏继续独立滚动。待复验正常入场、缩至最小尺寸时分类滚动，以及关闭后从齿轮重开。[PICO SideNavigation 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-side-navigation.html) · [Compose 滚动约束](https://developer.android.com/develop/ui/compose/lists#avoid-nesting-scrollable)

按[入场位置](../design/SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)和[独立功能窗口](../design/SPATIAL-DESKTOP.md#22-full-space-入场与独立功能窗口)，从现有成功切入事务打开一次普通 Host 设置窗，使用已有场景眼高在中央定位。首页初始横向偏移从 0.35 米移至 2.75 米，给中央设置留出宽度。静态核对已完成切换才创建、退出关闭、换景保留和主动呼回，Debug 仅安装后由用户手测重新入场、三窗间距及设置关闭后重开。[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html) · [窗口物理尺寸依据](../research/full-stage-initial-placement.md)

2026-11-24 已接入入场自动打开。设置初始深度为 2.5 米，给下方标题栏和导航球留出间距。由固件默认像素换算值估算，场景中央参考眼位下设置和首页的正文边缘相隔约 5.5°。静态检查、模块边界与 Debug 构建通过，已保留数据仅安装。头显上的首帧、位置与交互间距待手测。

## 独立设置窗口

按[入场与独立功能窗口](../design/SPATIAL-DESKTOP.md#22-full-space-入场与独立功能窗口)及[窗口外壳](../design/SPATIAL-SHELL.md#components)，先把齿轮接到普通 Host 登记及恢复入口，再把原设置正文和分类复用到同一窗体。应用层保留已有设置数据源和保存通知，窗口层提供稳定记录、渲染、输入、尺寸和关窗。随后迁移 Full 首页的设置入口，为其正文和独立设置使用较柔和的灰色背景。其它面板在后续逐个迁移。

工程锁定 PICO SDK 6.1.9。沿用 Stage 内普通 Host 窗口及已交付的轻量磨砂着色器。验收覆盖齿轮开窗和重复呼回、六类设置与保存、拖缩、最小化牌面、关闭后重新打开，以及透视和虚拟环境中的色调。静态检查、Debug 打包和保留数据仅安装后交用户手测。[PICO 中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt) · [Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html) · [Full 面板材质依据](../research/full-stage-system-glass.md)

2026-11-24 已实现普通 Host 设置窗。窗体初始 840×560dp，最小 720×400dp，侧栏 172dp。Full 首页和设置正文在同一着色器中使用 `#E2C7CBD0`、`#E2BDC2C8`、`#E2B5BBC2` 三段灰色，侧栏使用 SpatialUI 的 `fillTertiary`，文字使用现有深色。定向 SpatialUI 样式、差异格式、TODO、模块边界和 Debug 打包通过，已保留数据仅安装。全量管理页样式扫描仍报告既有最近文件卡片描边。头显运行和色调对照待手测。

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

## 全局系统通知玻璃与离散回呼

按[产品环境通知](../design/SPATIAL-DESKTOP.md#环境)及[Stage系统通知](../design/SPATIAL-SHELL.md#stage-系统通知)，保留通知队列、租约、真实首帧计时及独立最前排序，复用导航公共玻璃着色器并增强通知底色透射对比。利用现有Stage HMD样本与帧钟实现角度持续偏离、淡出后重算槽位、淡入、退出渐隐；不增设跟踪源、碰撞、业务校验或栅格动画提交。静态审查、定向样式、Debug打包和仅安装，用户手测浅深场景与多窗遮挡、短暂和持续转头、连续通知、计时/任务结束、退出Stage；阈值与透明度为初始调校值，未验证前不宣称真机效果。

资料：项目固定Spatial BOM 6.1.9，未配置项目知识版本选择器；已读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[空间坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)（6.2通用语义），精确版本核对[SortAsUIElementComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)和[OpacityControllerComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-opacity-controller-component/index.html)，复用已有[排序机制与设备证据](../research/full-stage-window-stacking.md)，未引入新SDK调用或升级。

2026-11-27 实施完成：公共玻璃新增通知配色档（约63%～67%基底不透明度），保留导航原档；通知进入、重定位和退出均使用Stage帧驱动实体透明度，偏离25°持续750ms后淡出，在完全透明帧更新位姿并淡入。保留原计时、租约、最高层序和无输入特性。样式0错误/0警告、差异、244项TODO、动画规格源码编译、模块边界及Debug构建通过（316任务），保留数据仅安装成功；未执行单测、未启动或动态验证。实际透色、遮挡、头动阈值及动画待用户手测。

## 双弧流动、局部泛光与共享按压反馈

按[导航球外观](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，青白与蓝紫弧各有一个绕球心的视觉父级。用同一 Stage 帧钟驱动方向相反的往复转动，每弧的着色与球外柔光同源同位姿。暗背景看衰减，亮背景靠彩色边缘识别弧形；保留用户认可的局部泛光，略增辐射强度，不扩大外缘细环或命中体。柔光使用 [SDK 加色混合](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-blending-mode/index.html)，不捕捉背景，也不启用整屏 Bloom。

便签和导航球共用 Shell 按压弹簧，不复制系数；按下、松开直接取捕获边沿，而不是只看帧末的按压状态。抓住时停转，释放从原相位续转；减弱动效时关闭自主运动和弹跳。复验暗景、亮景和侧视时的亮芯与余光，再短捏、按住拖动、松手回弹。展开后从右侧第二页「空间组件」放置小组件；设置齿轮中心只有一个圆孔。

## 快捷启动拖拽身份、已安装目录与页签一致性

用户反馈长按拖错图标、终端等内置应用缺失、两页配色及矩形悬停不协调。按[导航交互设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，实际接收按下的图标捕获稳定身份与局部抓取偏移，父级长按处理持续持有拖动，排序使用目标槽位索引避免动画期间重复交换；保留边缘滚动、原序取消和持久化。快捷目录复用应用中心全部已安装卡片，内置和本地同样收录；本地冲突身份独立，原下载持久ID和启动策略保持。页签移除色块及矩形悬停、复用导航蓝白文字及细选中标记与动效。规格覆盖已安装来源、冲突身份及稳定槽位变更；静态、Debug组装、仅安装交手测。

交付：实际图标按下捕获身份、抓取偏移与宽度，父级长按拖动仅使用这份身份，按槽位索引调整排序；原滚动、启动事务和持久化保持。已安装目录包含下载、内置、注册本地、其他本地入口，保持原打开规则及冲突独立身份。页签采用透明白字/蓝色细线，文字统一悬停及按压反馈，不再使用矩形Segment控制。差异、244项TODO、定向样式（0错误0警告）、两模块规格源码编译、模块边界、Debug组装与保留数据仅安装通过；未运行测试，拖拽、边缘滚动、终端启动及配色待手测。

## 导航球双弧平稳同向流动

用户反馈条纹摆动杂乱。按[导航球外观](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)，两弧共享一个视觉父级和连续竖轴相位，取消独立反向摇摆及横滚，初始9秒一周、悬停最多加速20%，球体轻微等比呼吸而不反复变形。停转、续转、减少动效、按压弹簧、亮芯及柔光、透明球壳和碰撞保持。规格覆盖匀速、悬停增速与暂停续转；静态、Debug组装和仅安装交用户观察。

交付：双弧同一旋转父级，9秒一周、悬停最高20%增速，缩减为1.2%等比呼吸，原抓取回弹、局部光效及命中保持。首次构建遇到同时期引导代码的JVM setter命名冲突，只调整其内部属性命名保持原接口后重试成功。差异、244项TODO、规格源码编译、模块边界、Debug组装及保留数据仅安装通过；未运行测试，头显流光观感待手测。

用户复验认为光带转速过慢，旋转周期减半至4.5秒，保留同轴、悬停20%增速和暂停续转，呼吸独立保留原节奏。

转速调校交付：4.5秒一周规格及独立呼吸节奏规格已编译；差异、模块边界、Debug组装及保留数据仅安装通过，观感待手测。

用户复验要求大幅加速：光带周期由4.5秒改为1.8秒，速度再增2.5倍；呼吸周期仍为9秒，悬停增速比例、同轴和按压暂停规则保持。

交付：1.8秒旋转周期与独立呼吸规格已编译；差异、模块边界、Debug组装及保留数据仅安装通过。

## 恢复合并前光带轨迹及再次点击收起

用户要求保留最近pull后的形态、配色、光效，仅恢复原轨迹。Git reflog定位合并65cad027的本地主线父提交8aa51fbf，原UV球面中心线与双弧时序均从该提交提取；曲线用球面纬度/经度和解析切线转换到现有光带网格，不回退材质、光带截面、泛光、轮廓或共用按压弹簧。恢复原2.7秒相位及悬停增速，呼吸保持现行独立节奏。统一鼠标/手眼完成球体点击时切换展开/收起，操作面也随收起，拖动与教学门控保持，常驻只影响自动收起。按[产品设计](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)补轨迹及点击规格，静态、Debug、仅安装交用户手测。

交付：从8aa51fbf的球面UV中心线和前后弧运动公式恢复轨迹，保留新网格截面、泛光、颜色、球壳及独立呼吸；球体确认点击统一显隐，已展开操作层同时收起，常驻状态保留。差异、244项TODO、轨迹及点击规格源码编译、模块边界、Debug组装及保留数据仅安装通过；未运行测试，实际运动与点击待用户手测。

## 复验恢复合并前光带实际绘制路径

用户反馈仅恢复几何中心线与角度后仍不像旧轨迹。对照8aa51fbf，旧青色亮带只绘制球面正面、紫色只绘制背面，同时原UV纹理沿经度及纬度计算宽度、淡出和亮度，合并后两条独立条带分别重复前后面。恢复原完整球面UV墨迹函数与各自单侧剔除，按旧角度时间线移动，不复刻旧球壳。保留当前配色、烟蓝壳、细环、加色体积柔光及按压回弹，删掉双面几何墨迹和废弃atlas分支。静态对比原网格及UV函数逐字节一致；Debug组装与仅安装交用户观察。

交付：完整旧球面网格与arcColor函数经Git文本逐字节核对，分别恢复前后单侧墨迹，并保留现行加色柔光及触碰反馈。差异、244项TODO、规格源码编译、模块边界、Debug组装与保留数据仅安装通过；未运行测试，实际光带视觉待用户复验。

## 拖动导航球时保持光带流动

按[导航球外观](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)取消抓取期间的流动暂停条件；光带及呼吸继续沿原相位，按压收缩、回弹、拖动和真实命中不变，仅减弱动态效果暂停自主运动。静态、Debug及仅安装交手测。

交付：取消长按/拖动停转条件，现行原轨迹持续更新；差异、规格源码编译、模块边界、Debug组装及保留数据仅安装通过，运行待手测。

用户复验捏合时速度明显下降；光带增速与视觉悬停独立，抓取保留80%悬停增量（速度1.68倍基础值，相对悬停1.85倍仅慢约9%），使用原平滑响应；呼吸、收缩、回弹和原轨迹不变。

交付：抓取增速单独平滑调节；两次构建因并行入场引导实现尚未补齐符号失败，相关接口就绪后重试成功。差异、规格源码编译、模块边界、Debug组装及保留数据仅安装通过，运行待手测。

用户复验要求整体晃动速度降低20%，基础周期2.7秒调整为3.375秒，悬停及抓取相对增速、轨迹、独立呼吸与交互反馈不变。

交付：3.375秒基础周期规格已编译；差异、模块边界、Debug组装及保留数据仅安装通过。

## 空间物体放置与工具分离

右侧「空间组件」下半部分只提供桌子和黑板放置图标；已放置道具的旋转、锁定和移除在[本体工具](SPATIAL-SHELL-OBJECTS-PLAN.md#空间物体玻璃工具与锁定)。环境页仅管理存档、场景及透视窗口，课堂练习入口仍只在[指定步骤](FULL-SPACE-ONBOARDING-PLAN.md#课堂长方体与普通环境菜单分离)。

## 通用设置空间切换入口

按[入口设计](../design/SPATIAL-DESKTOP.md#entry-points)，通用顶部新增空间模式分组，复用WorkspaceModeButton及既有Application级切换事务，依据实际空间模式提供进入相反模式的中英文按钮；原首页、导航确认、忙碌限制与失败反馈保持，在Full栅格中沿现有帧请求更新。定向样式、Debug组装和仅安装；用户手测Shared和Full入口及原确认流程。

2026-12-10 交付：差异、定向SpatialUI样式（0错误、24项既有订阅警告）、模块边界、Debug组装（318项任务）及保留数据仅安装通过，未增加校验、未启动或运行，待用户手测两空间入口、取消及确认切换。

按用户修订将通用分组标题改为「模式切换」，横向同时显示「沉浸模式」「共享模式」两个按钮；实际所在模式禁用，另一按钮沿原确认与切换事务，忙碌期两按钮均禁用并保留切换状态说明。首页原按钮不变，中英文同步。

交付：差异、定向样式0错误（2项既有订阅警告）、模块边界、Debug组装及最终保留数据仅安装通过；按用户指定禁用当前模式，未新增其他校验或执行测试，待用户手测。

## 导航球共用窗口滚轮调深度

用户反馈导航球按住时无法像普通窗滚轮调远近。按[全局导航栏](../design/SPATIAL-DESKTOP.md#full-space-全局导航栏)与[Stage导航架构](../design/SPATIAL-SHELL.md)，静态定位ModelWindow.canAdjustDepth限定普通矩形窗框而排除导航球，导致同一个鼠标接触、ModelTitleDepthMotion、后续横向移动与恢复路径均未接入。将已注册的导航球移动命中纳入原自由窗深度资格，真实球面抓点转换到同一个位姿局部坐标；普通窗仍使用标题投影，滚轮后续抓取恢复使用实际导航球实体。原ADSR、滚轮步进、远近限制、捕获/释放和移动驱动共用，不引入独立运动公式；轻点开合及普通附属按钮仍按原规则。规格覆盖球面实际抓点和公共深度、尺度及视线关系，手测收起和展开状态按住滚轮前后调整、滚轮后继续横移、松手无误开合，以及普通窗口不变。

交付（2026-12-11）：差异、宿主规格源码编译、模块边界、Debug组装及保留数据安装通过（头显00:25:45，旧进程已退出）；未启动或运行用例，滚轮操作待用户手测。

## 入场瞬时闪烁定位

用户反馈每次进入Full闪烁。[现场证据](../research/device-validation-phase6.md#full-space-入场瞬时闪烁的现场时间线)确认同一切换中系统Stage开启与Shared launcher关闭动画重叠，但固件不支持本次ADB屏幕镜像录制，未得到光学帧；先区分进入Stage、引导和恢复场景的实际发生时点，再决定是否修订呈现交接，保持原Progressive100和状态事务，避免仅以延迟猜测修复。待用户录屏。

用户进一步确认闪烁在沉浸模式出现、共享首页退出之前，而非引导结束后虚拟场景渐入。只读另外两次同版系统事件，三次Stage开启超时均720ms，旧首页关闭分别提前166、66、164ms，重叠可重复。按[入场设计](../design/SPATIAL-DESKTOP.md#21-full-space入场与导航)将WorkspaceStageEntry共用入口的真实首帧等待之后与关闭旧首页之前增加720ms独立交接时间，明确它是过渡编排而非GPU/系统动画完成证明；正常切换在原事务内保持忙碌，恢复入口共用。既有首帧超时、失败回退、关闭确认、Progressive100及环境模型完全不变。待用户同一路径复验短闪，核对新系统日志中两次动画是否仍重叠；像素因设备录屏能力缺失仍待验证。

交付（2026-12-11）：差异、模块边界、Debug组装及保留数据安装通过（头显00:42:56，旧进程已退出）；未再次主动切换或录屏；用户复验确认效果明显改善，尚未确认完全无闪及新时间线。

## 合并后入场闪烁回归

2026-12-11 用户复报进入透视时瞬间闪屏。对照合并752446da与本地7f7dfdbe，原720ms首帧交接仍完整；[新现场时间线](../research/device-validation-phase6.md#合并后-full-入场闪烁回归)显示Stage开启动画已经结束，但系统沉浸度通知又晚约292ms。按[入场设计](../design/SPATIAL-DESKTOP.md#21-full-space入场与导航)，使用SDK 6.2.8公开StageImmersionListener跟踪本次Stage真实变化，首帧和最后一次回调均需留出原720ms过渡间隔再关闭首页；不设指定比例条件、不改变Progressive100和失败回退。初始引导彩透也经过现有ECS Update及实际引导首帧才宣布就绪。保存场景仍异步加载，不纳入交接超时。静态与Debug仅安装，用户手测进入透视、跳过引导、重复进入时的瞬间闪屏；没有像素证据前不宣称消除系统闪烁。

交付：差异静态检查、窗口模块规格源码编译、模块边界检查、Debug组装及保留数据覆盖安装均通过（头显13:12:09，旧进程已退出）。未启动应用、未运行单元或真机测试，实际入场闪烁、加载流畅度及展开效果待用户手测。

用户复验仍见短闪，撤回未产生实际交接变化的StageImmersionListener等待，保留已验收改善的720ms原交接以及引导实际ECS背景帧。13:12入口首帧54.965至切换提交55.686仍为721ms，系统原生的transition VST状态在54.367关闭、54.395重新开启（约28ms，早于应用首帧），55.092再次关闭；现已定位到更早的系统过渡候选，尚无像素证据证明其就是闪屏帧。合并没有改动Stage入口、Portal或开启动画路径，不再追加固定延时，也不擅自改Progressive100或调用隐藏接口。待用户提供系统录屏或明确授权最小对照验证。[现场](../research/device-validation-phase6.md#合并后-full-入场闪烁回归)

交付：撤回无效等待并保留真实ECS首帧的版本已与物品修订共同通过Debug组装及保留数据仅安装（13:20:30）；原生闪烁仍未解决，不把安装当作视觉验证。


## 常驻导航球渐显

2026-12-11 用户要求进入沉浸模式时导航栏不再瞬间出现。按[入场设计](../design/SPATIAL-DESKTOP.md#21-full-space入场与导航)，导航ModelWindow初始家族透明度为0，真实定位与栅格首帧就绪后的普通帧时钟驱动约360ms平滑渐显，复用既有家族透明度和渐变时序。独立于环境加载、系统切换就绪和用户物品入场；初次引导结束同样渐显，课程自身与手动回放退出保持既有过渡，减少动态效果直接呈现。不可见的导航球不接收普通碰撞输入，渐显初段之后恢复原操作。静态、Debug安装后由用户手测普通入场和首次引导退出。

交付：差异静态检查、窗口规格源码编译、模块边界检查、Debug组装及保留数据覆盖安装均通过（头显15:08:41，旧进程已退出）。未运行单元测试或启动应用，实际视觉效果待用户手测。

## 环境、导航栏、容器与环境物体依次入场

按[入场体验](../design/SPATIAL-DESKTOP.md#21-full-space入场与导航)与[呈现职责](../design/SPATIAL-SHELL.md)，沿用保存场景与透视回退的实际 ECS 帧交接，并将 Stage 可交接和所选环境就绪分开。复用导航真实栅格及渐显完成点，在此后通过原桌面计划呈现管理栏和活动空态，最后开放环境物体及小组件的恢复。对照 PICO SDK 6.2.8 的 [场景更新](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.event/-scene-events/-update/index.html)和 [SpatialView 附件](https://developer.picoxr.com/spatial-api/6.2.8/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)。

按[无限多轨的层间偏角](../design/MULTI-TRACK-WORKSPACE.md#5-接近圆柱的纵向偏角与两层展开)，设置缺省及恢复默认采用 30°，保留已保存的偏角和 5° 步进。静态检查、Debug 组装与仅安装后，由用户观察保存场景、透视、两种管理容器及环境物体的出现顺序，并检查偏角默认与手动设置。

交付（2026-12-12）完成差异检查、模块边界、应用与窗口模块规格源码编译、Debug 组装及保留数据仅安装。待佩戴头显复验入场顺序及偏角默认，未执行运行测试。
