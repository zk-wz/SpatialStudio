# Full Stage顶部导航与原生TabBar对照

[空间布局与窗口](README.md)

2026-11-03，P6-039，SDK BOM 6.1.9、SpatialUI 1.2.5。用户反馈首页顶部导航进入正文区域、选中首项整块发黑且内容不可见、鼠标移入缺少响应、点击后导航消失。以上为用户事实，本轮没有Agent复现；按静态分析、Debug构建、保留数据安装及交用户手测流程执行，不启动应用、运行测试或安排Android Release。

## 静态来源及确认边界

本次按reverse-engineer-anything流程分开核对原生TabBar组件和输入分发，使用javap、现有DEX反汇编及SDK AAR资源，没有启动目标或伪造反编译服务Evidence。分析的是当前Shared Space实际调用的SDK组件及已有固件Android16框架，不把SDK默认资源当作头显运行时override或完整系统材质证据。

| 制品 | SHA-256 |
|---|---|
| SDK design.jar | 4d04516804f2074ba6824d2f94e334e3b3d5cf48d7f60bb38110f4f69a62b1bc |
| SDK foundation.jar | 4c00826028d19d03cd1f9fc3e51452a8c2454e720781b1e692cbf9bc5ec75b36 |
| SDK UI 1.2.5 ui.jar | b53386be071468d05dbc46ff0aaa576cfb7283bafd06a7975969b971c8c8b5f8 |
| 固件framework-base.jar | 23691d5e4cadfc055d76201d03e4f5ccafd58854ac6314d0d6e0ad063a2accb7 |

官方中文[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)明确锚点属于父窗口归一化坐标、alignment属于附件自身、offset在对齐后施加。网页工具未能打开，随后有界curl取得正文；原生常量和调用参数由本地SDK字节码交叉确认。官方[空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)说明效果可以在客户端之外执行，不能假定离屏记录会把原空间RenderNode的悬停效果一起带走。

## 原生机制与本轮修改

| 问题 | 静态证据及处理 |
|---|---|
| 导航在正文内 | TabBarKt.TabBar-942rkJo字节码663～755传TopFront、TopCenter和TabBarTopOffset=-88dp；替代实现错误取反并用BottomCenter。现按原参数定位，归一化Top.y=0，Full面板固定在父窗顶边之外。 |
| 选中项不可读 | 原生TabBarItemContainer使用clickable及fillPrimary，TabBarItemContent为选中slot提供labelPrimaryLight、未选中labelPrimary，并提供自己的LocalTextStyle。现移除替代项的Button包装，按原角色配对绘制，提供LocalContentColor并清除父正文TextStyle中的固定颜色，图标/文字持续挂载。不能仅凭配色差异认定其为黑块的唯一原因。 |
| 鼠标移上无动效 | 原生通过spatialHoverEffectGroup、RenderNode裁剪/alpha及系统高亮工作，而当前Full输出在独立GPU raster上。现由已实际命中的实体向自己的raster发布局部鼠标位置，区域状态只在进入/离开时变化，驱动可记录的Canvas高亮、裁剪与透明度。Shared继续调用原SDK组件。 |
| 点击后消失 | 原生点击回调只调用item.onClick，没有隐藏导航逻辑。旧替代悬停不断改变测量高度，ModelHostRaster逐尺寸创建Surface/纹理/mesh并等待首帧；丢失可见命中又会反向触发收起，形成资源及显隐反馈风险。现导航使用固定最大画布，切换选项和悬停不替换显示目标；是否覆盖用户全部消失原因仍待手测。 |

原生主体固定最大布局为有标签88dp、仅图标64dp，收起可见64dp；项目保留两层各4dp内边距、项最小宽64dp、可见高度48→72dp、圆角24dp、间距4dp。标签始终测量且挂载，仅改变裁剪与alpha，避免AnimatedVisibility和逐帧尺寸动画。展开/收起采用已恢复的420ms、1000ms延迟和Bezier(.3,0,.2,1)；原生额外slot的显隐延迟为1200/800ms。首页六项没有额外slot，完整extra内容及跟随视点不是本轮运行验收范围。

鼠标移入的即时高亮使用公开lightenHover角色与120ms动画，按压90ms、选中底色180ms是项目参数，不称为已恢复的系统高亮常数。导航背景沿用公开TabBarContainerBgColor以保证离屏呈现可读；原生实际使用materialSpatialHoverEffect及fillLight层，不能据这份纯色近似声称复刻了原生玻璃、背景模糊或最终光学颜色。通用Full Augment/弹窗底板改为高不透明度浅色fillLight，避免深色fillPrimary底与默认深色正文混用，不修改PicoTheme ColorScheme。

应用中心及设置的左侧导航复用workspaceNavigationHover：Shared保留既有系统声明，Full由相同局部鼠标状态驱动可录制的高亮、轻微放大和抬起。没有改变主体优先级、真实命中区域差集或跨窗口选择，移出、隐藏、模态阻挡及退役清理hover。区域使用derivedStateOf过滤同一区域内的鼠标坐标变化，避免按原始鼠标频率重组整条导航。

## 输入反证与性能边界

固件View.dispatchGenericMotionEvent（DEX 0x34425c）对source&2且action为7/9/10会调用dispatchHoverEvent；SDK AndroidComposeView最终走super。getRuntimeDragData没有要求pressed或dragging，直接读取SpacePointerInfo.entityUUID；AttachmentPanel各自创建ComposeView，共用ViewRoot不等于共用ComposeView。因此本轮没有无依据地全局改source/toolType或切换输入分发方法，也没有恢复跨窗口点击改派。真实hover包的source/toolType/entityUUID未采集，若仍无hover需由后续用户现象继续缩小边界。

本轮动画不改变首页导航的实际Surface宽高，不重做羽化模糊、Guest合成或CPU读回。代价是固定最大导航纹理以及小范围Canvas裁剪/alpha/高亮绘制；每个显示帧最多沿现有队列合并一次最新呈现。此处仅为静态工作量分析，GPU耗时、分配峰值、温度与头显帧率没有测量。

设备用户复验仍报告黑块及无动效。当前按纯Vibrant回退和独立纹理动画帧提交做公共修订，普通二维颜色通过组件colors接口传入，不能继续把PicoTheme角色当作原始RGBA；见[后续修订](../graphics/full-stage-raster-colors-animation.md)。

## 交付及用户手测

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，规格源码只编译未执行；SpatialUI样式0错误/0警告、TODO207项及本轮文件空白检查通过。APK SHA-256为d5b5f254cd0fbf3784d925f1252afcc0a5abd8584a1c4b84ac4b2a5b31b1f782；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功，随后仅查询安装包路径并核对设备base.apk摘要一致。没有启动应用、Guest、开窗、输入注入、截图、日志采样或运行主机/设备测试。

用户手动确认：首次进入首页导航应在主窗上方，选中首项图标及展开文字可读；鼠标移入各项立即出现平滑高亮，停留约一秒后文字展开，移出后平滑收起。连续切换首页/应用中心/设置等页面，导航应持续显示；同时检查分类/设置侧栏悬停与弹窗可读性，以及窗口移动、遮挡和点击平面。原始黑块、消失、实体hover与性能问题保持待用户复验，P6-039和设备Gate未关闭。

