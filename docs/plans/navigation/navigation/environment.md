# 环境、模型与独立设置窗

[Full Space 全局导航栏](README.md)

## 环境默认入场与首页控制面板收纳

2026-11-26 用户要求进场默认隐藏首页、控制面板，默认环境替代设置。按[入场设计](../../../design/desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)及[导航栏设计](../../../design/desktop/experience/navigation.md#full-space-全局导航栏)，将首页和控制面板从自动创建改为导航独立按钮按需创建，复用控制面板显隐和首页原恢复/关闭行为；将入场就绪从首页首帧改为实际导航定位及GPU栅格首帧，切换完成后仅创建居中环境窗。保留现有 Stage、环境、手势准备和普通窗口事务。核对[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)。验证：差异检查、定向样式（0错误，主入口已有2项collectAsState提示）、模块边界及 Debug 构建（316项任务）通过，已保留数据仅安装；未自动启动或执行运行测试，待用户手测入场四面板显隐、导航入口、控制收起、首页重开和环境换景。


## 设置按空间展示

2026-11-26 按[入口与作用域设计](../../../design/desktop/experience/navigation.md#entry-points)，共用设置正文根据现有工作区模式状态，仅在 Full 展示「空间交互」和「空间桌面」。复用原设置组件及存储，不改变其它条目、保存校验或窗口结构。静态检查、Debug 构建及仅安装后交用户手测两个空间的功能分类。

定向样式检查、差异检查、模块边界与 Debug 构建通过，保留数据仅安装成功；两个空间的实际显示待用户手测。

## 模型放置

### 环境入口独立山峰图标

2026-11-25 用户拒绝图片相框语义，指定山形元素。按[环境页设计](../../../design/desktop/experience/spaces.md#环境)，选择 PICO 插件 ICON 7.0 的 Mountain 资源 `icon70://7.0/ic_mountain`（原 Vector SHA-256 `d9bb8ae696ab33b1a0adebeaace57afd87bf792f0142c1988a548e62b292c380`），保留双山峰与底线轮廓，无图片框，颜色适配既有白色导航资源；导航按钮与环境窗口牌面继续共用同一资源。

差异、模块边界、Debug 构建通过，已保留数据仅安装，头显图标观感待手测。

### 卡片点击回归与紧凑上方通知

2026-11-25 用户报告新增卡片反馈后无法点击，并要求移除多余高亮、提示位置偏上、尺寸缩小、风格区别于普通窗口，导航环境图标改为场景图标。按[环境页](../../../design/desktop/experience/spaces.md#环境)及[Stage 通知](../../../design/desktop/shell/notifications.md#stage-系统通知)，撤除本轮新增卡片原生空间变换、额外 hoverable/pointerInput 与覆盖层，唯一点击使用原 Compose clickable 并共享其交互事件，缩略图单独绘制缩放；通知固定位置抬高、缩至紧凑深色胶囊，原置顶及输入穿透合同保持；导航资源库四格替换为白色山景轮廓。静态、Debug 构建、仅安装后交用户复验全部可用卡片、鼠标/按压动画、通知位置和图标。

已移除环境卡片额外的空间悬停变换、指针检测及覆盖色；原点击只保留一个 Compose clickable，预览从同一交互源与真实鼠标命中读取状态，在独立绘制层做4%放大及按压缩小，不改变布局或命中。通知改为300×68dp、宽0.30米、呼出时上移0.56米的深色提示胶囊，导航按钮与对应导航卡片均使用山景图标。静态、样式（0错误、0警告）、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；用户报告的点击失效根因尚待头显复验，不据静态修订声称运行故障已解决。

### 环境页交互反馈与 Stage 系统通知

2026-11-25 用户要求删除模式明确内置项不可删除，卡片有鼠标悬停及按压动画，场景切换使用空间固定的不可交互置顶系统通知，移除页内加载/结果文字。按[产品设计](../../../design/desktop/experience/spaces.md#环境)和[Stage 通知设计](../../../design/desktop/shell/notifications.md#stage-系统通知)，复用现有真实命中及离屏栅格反馈，统一卡片状态与删除禁用投影；扩展公共排序专用最前层，建立 Stage 通知租约与应用调用 API，接入环境加载及存档、物体操作状态，保留加载取消操作。静态、Debug 构建、仅安装，头显复验鼠标/手势动画、置顶遮挡、通知固定、加载成功取消失败及输入穿透。

已实现内置资源禁止删除覆盖层、统一卡片鼠标真实命中和悬停/按压动画、无输入 Stage 通知及公开主线程租约 API；场景真实应用前等待通知持续存在，成功/失败/取消结束，环境操作结果转为短时通知，取消加载保留独立操作卡片。通知真实栅格提交后开始短时计时，以正排序距离专用最前层和禁用深度测试显示。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[SortAsUIElementComponent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)。静态、样式（0错误、0警告）、置顶排序规格源码编译、TODO、模块边界及 Debug 构建通过，已保留数据仅安装；头显实测悬停/按压、固定位置、置顶及正常输入穿透待用户验证。

### 环境页文案精简

2026-11-25 用户明确场景选择的操作标题为「上传全景图片」「上传2D转全景」「删除场景」，按[环境页设计](../../../design/desktop/experience/spaces.md#环境)统一中英文资源和场景删除模式命名，不改变卡片样式、占位功能或删除行为。静态检查、Debug 构建及仅安装后交用户手测。

已更新资源与对应删除模式命名；差异、TODO、模块边界及 Debug 构建通过，已保留数据仅安装，头显文案待手测。

### 环境页统一虚线操作卡片

2026-11-25 用户明确环境页所有操作应与图片卡片风格一致，保存用虚线框加号，删除用虚线框减号。按[环境页设计](../../../design/desktop/experience/spaces.md#环境)，将存档保存和删除、场景背景与物体删除、透视区域添加/取消统一纳入原网格和同一个卡片组件；删除模式保留完成标题，现存资源删除叉号及原保存、导入、框选事务不变。旧紧凑 Debug 工作台入口继续单按钮，使用同一 Stage 框选状态。静态、Debug 构建和仅安装后交用户手测。

已将四个区块的操作全部合并到同一个图片网格组件，保存、添加/导入占位及框选使用加号，删除及取消框选使用减号，删除模式保留「完成」标题。旧工作台仅复用框选状态与单按钮；保存命名对话框继续使用既有窗口组件。核对[PICO Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)与现有公开悬停/栅格反馈路径。工作区并行笔迹接口及其规格同步完成后，静态、样式、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；现场卡片观感待用户手测。

### 环境存档置顶与透视区域恢复

2026-11-25 用户要求环境存档置顶、透视区域置底，并将调试面板的多余入口收敛为「添加透视区域」。按[正式环境页](../../../design/desktop/experience/spaces.md#环境)、[透视区域操作](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)和[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，先复用唯一手绘入口并撤除直接创建、列表选择、方向移动等不再使用的路径；再为现有存档追加开口几何与深度，兼容无字段旧存档，导入成功整体替换并直接恢复已测距离，保持后续拖缩测距。静态、Debug 构建、仅安装后交用户手测四区块顺序、同一按钮启动和取消、多个矩形/多边形开口恢复、存档重启与旧存档恢复。

已收敛为单一手绘入口，移除旧直接创建、方向移动和选中开口状态；环境存档升级为兼容旧记录的版本2，保存已呈现开口位置、深度和轮廓，导入不执行首次测距。核对[PICO 手部追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_手部追踪.md)及[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)，保留原手绘与测距算法。静态、样式（0错误、0警告）、TODO、矩形/多边形往返及旧存档回归规格源码编译、模块边界、Debug 构建通过，已保留数据仅安装；头显实际多开口恢复、测距保持和手绘交互待手测。

### 环境页三组缩略图

2026-11-25 用户指定导航资源库改为「环境」，按[产品设计](../../../design/desktop/experience/spaces.md#模型放置)与[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)首先核对当前固件场景及预览成员，按稳定 ID 配对；实际长方体几何生成预览。复用现有环境控制器、状态、放置及存档操作，抽取统一图片网格、圆角虚线加号占位和删除模式。存档摘要带背景 ID，存档卡片在删除模式点击仅删除；背景和物体的内置项始终不出现叉号。自定义全景上传、2D 转全景及 3D 导入仅占位，不实现业务。默认名称变为环境-1、环境-2，旧存档原名保持。验收覆盖九景和透视图片、环境切换、场景物体放置、三个删除模式、存档图片对应及点击恢复、占位无操作、滚动和窗口缩放。静态、Debug 构建与仅安装后交用户手测。

环境页已实现三段图片网格、统一占位和删除模式，当前环境显示「当前」，环境与存档按同一背景ID取图；旧存档名及数据保留。九张虚拟场景图片从已提取同版固件APK原始预览成员生成，透视用独立示意图、物体用实际GLB几何预览，见[资源来源](../../../research/environment/system-scenes/sources.md#2026-11-25-环境页固件预览资源)。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)及[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)，复用现有状态与按钮。静态、样式（0错误、0警告）、TODO、规格源码编译、模块边界、Debug构建及APK内11个预览资源核对通过，已保留数据仅安装。头显交互、滚动、图片观感和恢复待用户手测。

### 世界列表直接导入与删除模式

2026-11-25 用户要求移除独立「导入世界」按钮，直接点击条目加载；新增「删除世界」切换行内删除按钮。按[产品设计](../../../design/desktop/experience/spaces.md#模型放置)与[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，复用存档原子写入和加载队列，按稳定 ID 删除记录，只在提交成功后更新列表；复用管理面板按钮及删除图标，取消旧选中存档及二次导入路径。验收覆盖直接导入、进入/退出删除模式、连续删除、保留当前场景及其他存档、重启后已删记录不再出现。静态、Debug 构建与仅安装后交用户手测。

已按稳定 ID 复用原子存档写入实现删除，条目直接导入，删除模式提供独立垃圾桶及完成按钮，不改变当前场景。核对[PICO Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)，沿用管理面板已有组件。静态、样式（0错误、0警告）、规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装；头显直接导入、删除及重启持久化待用户手测。

### 世界存档与快速长按旋转

2026-11-25 用户要求缩短旋转长按等待，增加保存世界、导入世界和历史列表。按[产品设计](../../../design/desktop/experience/spaces.md#模型放置)及[Stage 所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，先调整模型底栏长按阈值为180毫秒；再实现独立存档序列化及原子持久化、默认名称生成、隐藏候选模型与环境选择事务、全场景替换；最后复用设置同款按钮、居中输入对话框和列表。验收覆盖默认连续命名、手动改名、多模型准确恢复、透视/虚拟环境切换、跨 Full/应用重启持久化、导入非追加及失败保留旧模型。静态检查、Debug 编译与仅安装后交用户手测。

已实现本地原子存档、默认命名与模型位姿序列化、Stage 候选加载和现有环境事务等待，以及模型面板的保存命名对话框、选择列表和导入按钮。核对[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)、[坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)。默认命名及多模型位置、四元数、尺度和环境身份往返规格已编译；样式（0错误、0警告）、TODO、模块边界及 Debug 构建通过，已保留数据仅安装。未执行动态测试；命名窗口键盘输入、保存重启、完整场景替换、环境加载失败与180毫秒长按手感待头显手测。

### 参考 ShowMe3D 的物体编辑

2026-11-25 用户要求参考 [ShowMe3D 国内发布源码](https://github.com/GavinCGuo/ShowMe3D-China-Release/tree/75dd4ca798fe5c4410577b1324572a79b23b6d08) 重做模型操作。临时克隆放在 Git 忽略目录。源工程 SDK BOM 0.13.3，当前工程保持 6.1.9。参考代码的 ModelGrab/ManipulateModifier 将单手原生 SDK 增量直接提交，双手按真实接触更新位姿，SceneController 使用局部包围盒的虚线边。此前采用自由窗运动求解的模型路径被新物体编辑语义替代。按[正式设计](../../../design/desktop/experience/spaces.md#模型放置)和[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，复用当前 Stage 输入识别与 Host 面板，独立实现三按钮及选中虚线 GPU 网格。左转、右转按用户要求提供短按和持续长按，删除直接释放所选实例。保持现有目录入口与工程样式。[SDK 6.1.9 空间拖动](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)

验证范围为素材入包、真实抓取归属、面板生命周期、网格可视与碰撞变化、静态检查、Debug 构建及仅安装。头显实际拖动、双手操作及三按钮由用户复验。

2026-11-25 已完成原生增量拖动、选中虚线包围盒、双手编辑及随模型的左转、右转、删除操作条。定向样式、差异、TODO、规格源码编译、模块边界、Debug 构建及 APK 内容核对通过，已保留数据仅安装。参考仓库已完整克隆，目录处于 Git 忽略状态。两工程实际拖动手感、转向和选中呈现待头显手测。

#### 水平模型及双排图标操作条

2026-11-25 用户反馈初始模型倾斜，要求始终水平放置，操作条须与现有窗口样式一致并分为两排图标。取消初始俯仰和横滚，实际模型朝向只由 Stage 竖轴角度确定。复用现有窗口底栏的图标按钮尺寸、深色图标和管理面板灰色磨砂，顶部两旋转图标、下排居中删除图标。操作条以实际高度保持在模型下方。图标使用插件 ICON 7.0 的旋转与删除资源，左转为旋转资源的水平镜像。原始 Android Vector SHA-256 分别为 `a8625b974890e2c1ac9639d68405d11eaf4caa24ed805117e38189856417251a` 和 `ab819d7311b034ccc7a590800da5a30d0b99ac056141d44cbcce1fbaa70cb39c`。头显复验倾斜目录窗创建模型、水平面、两排观感与长按旋转。[PICO SDK 6.1.9 EulerAngles](https://developer.picoxr.com/spatial-api/6.1.9/spatialfoundation/foundation/com.pico.spatial.core.math/-euler-angles/index.html)

已改为仅绕竖轴的初始姿态，并将操作面板收为 96×92dp，共用原 36dp 窗口图标按钮。静态、定向样式、规格源码编译、模块边界和 Debug 构建通过，已保留数据仅安装。实际水平放置、按钮可读性及交互待头显复验。

#### 直角角标与抓取缩放

2026-11-25 用户要求取消圆角、注视单角高亮并可抓取缩放，拉开左右转按钮并移除箭头中心圆点。按[产品设计](../../../design/desktop/experience/spaces.md#模型放置)及[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，以八个独立直角三轴短线网格替代原圆角贴图；沿用窗口浅灰蓝配色和静止透明度，原生最近射线选择单角，抓取复用原模型位移识别及捕获；按对角线缩放，保持对角固定。首排按钮间距扩大至24dp，使用简洁镜像弧形箭头，不改变两排结构、长按旋转及删除逻辑。静态检查、Debug 编译与仅安装后交用户复验直角观感、单角高亮、缩放锚点、松手停止及连续旋转。

本轮核对 [PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)及 [SDK 6.1.9 MeshResource](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/-companion/create-with-mesh-model.html)，沿用项目眼动授权、最近命中和现有碰撞创建接口。样式检查（0错误、0警告）、TODO、模块边界、规格源码编译及 Debug 打包通过，已保留数据仅安装；未自动启动，实际注视高亮、角点缩放和观感待用户手测。

#### 连续旋转与八个角标

2026-11-25 用户反馈长按旋转不够流畅，要求选中视觉只显示八个角，样式与当前产品角标一致。源码确认原实现每50毫秒跳转3°，参考 ShowMe3D SceneController 的连续旋转按显示时间求解。本轮沿用已选旋转速率，长按仅登记当前实例的旋转，Stage 每帧从起始朝向和累计时间计算。释放、取消、切换和退役精确停转。八角复用窗口 ModelContours、ModelControlPaint、GPU 角标纹理和选中颜色，三面围成局部角，边中间留空。共用一个纹理和材质，各面为无输入叶，位置在尺度变化时更新。按[产品设计](../../../design/desktop/experience/spaces.md#模型放置)静态检查、Debug 构建并仅安装，头显复验连续旋转、松手停止、八角观感及缩放后的边间空白。

已接入 Stage 显示帧驱动并复用窗口角标的共享绘制资源。八角的三面由同一纹理和材质呈现，普通模型深度遮挡生效。静态检查、回归规格源码编译、模块边界及 Debug 构建通过，已保留数据仅安装。头显转动流畅度和角标实际观感待手测。

依据[用户入口与操作](../../../design/desktop/experience/spaces.md#模型放置)和[窗口与场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，先复用导航资源库按钮、普通 Host 设置窗的尺寸、开闭及正文框架，再接入 APK 内置 GLB 和 Stage 模型状态。用 SDK 6.1.9 的异步模型加载、局部可视包围盒和现有空间指针事件完成本体及八角操作。运行资源保留源模型 4×2×约 0.667 米的比例，初次放置做等比缩放。[PICO 模型加载](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/-companion/load-suspend.html) · [可视包围盒](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/get-visual-bounds.html) · [空间指针](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-pointer-event.html)

静态核对模型入包、窗口身份、场景所有权、资源清理及中英文文案。Debug 构建并仅安装后，由用户手测导航开窗和恢复、连续添加、切换选中、拖动、旋转、缩放、遮挡和离开 Full 后的清理。

2026-11-24 已接通导航入口、长方体的多次放置及本体与角点交互。定向 SpatialUI 样式、差异格式、TODO、模块边界、Debug 构建和 APK 内容核对通过，已保留数据仅安装。头显实际开窗、模型呈现与输入待手测。

### 复用自由窗口拖动

用户反馈模型本体拖拽手感不佳，要求直接复用自由窗口拖动。代码核对显示旧模型移动把光标射线投影到起始平面，并直接写入累积偏移。按[模型操作](../../../design/desktop/experience/spaces.md#模型放置)和[场景所有权](../../../design/desktop/shell/attachments.md#模型放置的窗口与场景所有权)，将本体接入 Stage 现有抓取与位移驱动，抽出同一套鼠标采样和惯性提交。近手消费原空间位移，远距手势沿用窗口的手部深度补偿。模型保持自身朝向、尺寸和真实碰撞归属；角点缩放/旋转继续沿各自操作路径。头显手测用鼠标及可用的手势交替拖模型和自由窗，比较抓取、横移、近远、松手惯性和连续重抓。[PICO SDK 6.1.9 空间拖动](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)

2026-11-24 已接入现有 Stage 控件拖动识别，并让模型及自由窗消费同一鼠标采样、空间位移求解、手部深度样本和惯性。差异、TODO、模块边界、窗口规格源码编译及 Debug 打包通过，已保留数据仅安装。拖动手感和相邻控件的交互待头显手测。

## 窗外设置导航与统一材质

2026-11-24 用户认可设置窗材质，要求控制面板与首页使用相同材质，并明确设置分类必须悬浮在正文窗外左侧。按[入场位置](../../../design/desktop/experience/first-run.md#21-full-space入场与导航)及[独立功能窗口](../../../design/desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)，复用 Shared 左部 Augment 的尺寸、锚点和偏移，Full 通过现有 Stage 附件路径呈现。导航使用有限自适应高度和一个纵向滚动层。控制面板调整初始横向位置，为设置导航留位。三窗及相关管理导航复用设置窗的色值和着色器。静态检查、Debug 打包仅安装后，检查入场间距、六项分类、主窗拖缩、最小化恢复、关闭与配色。[PICO Augment 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)

已迁移为 130dp 的窗外附件，右缘与正文左缘相隔 16dp，滚动视口高度上限 360dp。控制面板初始左移到 2.10 米，以固件默认像素换算估算，参考眼位下与侧栏的水平间隔约 3.3°。定向样式、差异、TODO、模块边界及 Debug 构建通过，已保留数据仅安装。实际位置、点按、拖缩与显隐待头显手测。

## 设置居中入场

2026-11-24 用户报告进入 Full Space 即闪退。只读崩溃栈显示两层竖向 `ScrollNode` 嵌套，内层收到无限高度。锁定版 SDK 的 `SideNavigation` 已自带纵向滚动，修订为由它在设置左栏的有限视口内持有滚动，公共滚轮缓动读取同一 `ScrollState`。右栏继续独立滚动。待复验正常入场、缩至最小尺寸时分类滚动，以及关闭后从齿轮重开。[PICO SideNavigation 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-side-navigation.html) · [Compose 滚动约束](https://developer.android.com/develop/ui/compose/lists#avoid-nesting-scrollable)

按[入场位置](../../../design/desktop/experience/first-run.md#21-full-space入场与导航)和[独立功能窗口](../../../design/desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)，从现有成功切入事务打开一次普通 Host 设置窗，使用已有场景眼高在中央定位。首页初始横向偏移从 0.35 米移至 2.75 米，给中央设置留出宽度。静态核对已完成切换才创建、退出关闭、换景保留和主动呼回，Debug 仅安装后由用户手测重新入场、三窗间距及设置关闭后重开。[PICO Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html) · [窗口物理尺寸依据](../../../research/workspace/full-stage-initial-placement.md)

2026-11-24 已接入入场自动打开。设置初始深度为 2.5 米，给下方标题栏和导航球留出间距。由固件默认像素换算值估算，场景中央参考眼位下设置和首页的正文边缘相隔约 5.5°。静态检查、模块边界与 Debug 构建通过，已保留数据仅安装。头显上的首帧、位置与交互间距待手测。

## 独立设置窗口

按[入场与独立功能窗口](../../../design/desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)及[窗口外壳](../../../design/desktop/shell/attachments.md#components)，先把齿轮接到普通 Host 登记及恢复入口，再把原设置正文和分类复用到同一窗体。应用层保留已有设置数据源和保存通知，窗口层提供稳定记录、渲染、输入、尺寸和关窗。随后迁移 Full 首页的设置入口，为其正文和独立设置使用较柔和的灰色背景。其它面板在后续逐个迁移。

工程锁定 PICO SDK 6.1.9。沿用 Stage 内普通 Host 窗口及已交付的轻量磨砂着色器。验收覆盖齿轮开窗和重复呼回、六类设置与保存、拖缩、最小化牌面、关闭后重新打开，以及透视和虚拟环境中的色调。静态检查、Debug 打包和保留数据仅安装后交用户手测。[PICO 中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt) · [Stage 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html) · [Full 面板材质依据](../../../research/graphics/full-stage-system-glass.md)

2026-11-24 已实现普通 Host 设置窗。窗体初始 840×560dp，最小 720×400dp，侧栏 172dp。Full 首页和设置正文在同一着色器中使用 `#E2C7CBD0`、`#E2BDC2C8`、`#E2B5BBC2` 三段灰色，侧栏使用 SpatialUI 的 `fillTertiary`，文字使用现有深色。定向 SpatialUI 样式、差异格式、TODO、模块边界和 Debug 打包通过，已保留数据仅安装。全量管理页样式扫描仍报告既有最近文件卡片描边。头显运行和色调对照待手测。

---

[上一节：导航外观、应用中心与快捷启动](launch.md) · [下一节：牌扇悬停、碰撞与反馈](hit-testing.md)
