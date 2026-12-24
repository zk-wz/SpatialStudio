# Shared独立键盘被羽化的静态调查

[输入与手势](README.md)

后续用户已要求实施修复：独立键盘恢复正常可聚焦窗口、来源编辑租约与逻辑编辑焦点保留、物理键回输后收起及一次源窗口恢复已交付；实际羽化关系仍待用户手测，见[修订记录](../../evidence/input/shared.md#shared键盘前景激活与源编辑保留静态交付)。以下为修改前调查事实，NOT_FOCUSABLE不再是当前实现。

2026-11-17，用户报告Shared内置键盘容易被其它应用羽化，点击键盘后仍无法改变遮挡优先级，尤其持续被当前光标所属应用遮挡。本轮只核对代码、官方资料和用户提供的20261001 OTA静态制品，不启动应用、不读取输入正文、不注入输入、不执行主机或设备测试；不据静态结果宣称当前头显已复现或已修复。

## 结论及证据等级

当前SharedKeyboardActivity在onCreate中设置FLAG_NOT_FOCUSABLE，目的是让真实应用保留键盘焦点。该公开标志确实禁止键盘窗口取得Android按键焦点，同时允许触摸；因此键面可点击不等于键盘成为系统新焦点窗口。[Android标志说明](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)与本项目实际声明相符。

指定固件系统服务将Android焦点窗口变化传播成SpatialContainer焦点，WorldSpace容器focus路径随即提升渲染前景。当前代码没有为不可聚焦的独立键盘另外申请空间渲染前景，点击仅执行键面回调和原编辑端点回输。二者构成与用户现象高度吻合的原因链：原应用持续保有系统焦点及前景身份，键盘点击未更新这一排序，仍会被系统遮挡/羽化。尚未取当前固件的该次运行时系统焦点/渲染组关系，故最终因果和是否叠加其它系统分组条件保持待用户复验，不能把NOT_FOCUSABLE位单独说成原生羽化算法本身。

## 系统遮挡条件

Shared画面由系统管理：屏幕投影重叠与真实前后深度提供遮挡几何，渲染组前景优先级和窗口类别/效果开关决定哪些对象参与哪类处理。最近一次键面点击并非独立的无条件置顶规则；普通容器走实际焦点变化及moveToFront路径更新前景，同一容器组另有整组提升。键面按键回调、Android焦点、业务光标目标和渲染组优先级是不同状态，不能用其中一项冒充其余三项。

局部羽化和整组半透明是两条效果链。既有[固件分析](../graphics/full-stage-native-occlusion.md)确认局部羽化按显式深度pair生成caster轮廓并模糊，优先级和类别参与关系/预算；整组遮挡透明默认进入比率0.35、恢复0.30、目标opacity0.5，还有类别和开关分支。35%不是局部羽化的统一触发阈值，也不意味着任何窗口只要点击就无条件盖过所有深度关系。Full的自有ModelWindowStack/ModelOcclusionRegistry只控制本应用Stage，不控制Shared原生窗口。

## 已核对的固件链

|层级|静态事实|定位|
|---|---|---|
|系统窗口焦点|SpatialContainerManagerService.LocalService.updateFocusedWindowLocked根据newFocus的Task/Window解析容器；旧容器updateFocus(false)，新容器updateFocus(true)|pico-ext-services.jar DEX code_item 0x0786b4|
|容器调度|SpatialContainer.updateFocus更新hasFocus；获得焦点记录lastFocusTime，发调度事务及焦点消息|同DEX code_item 0x08011c，指令起点0x08012c|
|WorldSpace普通窗口|WindowContainer::focus先BaseContainer::focus，再调用本容器moveToFront；后者调用WindowContainerComponent::moveToFront|libworldspace.so 0x30e160、0x30e20c|
|WorldSpace分组|ContainerGroupManager.onContainerFocus检查分组/调度状态后提升所属组；ContainerGroup.moveToFront→NContainerGroup.setContainerGroupFocus→ContainerGroupComponent::focus→WindowContainerComponent::moveToFront|WorldSpace DEX code_item 0x1a31b0、0x1a44e8；native 0x33d7f0、0x3268e4|
|原生渲染优先级|DepthConflictResolveSystem以代理集合遍历回调依次分配优先级；回调经SRWindowContainerProxy的setRenderPriority路径写RenderGroupManager.setTranslucentPriority，受该组translucentEnabled约束|libspatial-runtime.so 0xfafcfc、0xfb199c、0x91d724；FB199C用原ARM64指令核对，Hex-Rays在调用点失败|

本轮没有完整恢复WindowContainerComponent.moveToFront内部IPC至代理集合重排的所有中间消息；不能据上表宣称已恢复全部排序数值方向、类别豁免或窗口置顶接口。系统焦点到WorldSpace显式提升、独立渲染优先级存在及当前键盘缺少这一激活过程均有直接静态依据。

|制品|SHA-256|
|---|---|
|WorldSpace.apk|c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa|
|libworldspace.so|b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda|
|pico-ext-services.jar|4dc73c33aac7ef9e220de0d3093217f2499143ffdb6248b17270326971dcb9e9|
|libspatial-runtime.so|c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233|
|libspatial.engine.so|88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f|

应用reverse-engineer-anything流程；REA Android接口返回JADX provider未配置，没有重试或安装工具，改用既有Android SDK DEX静态输出；IDA/Hex-Rays可打开已有两份数据库，已用反编译及必要原始指令核对。原始代码和工具输出只保留tmp，不复制入Git。项目BOM6.1.9未改，中文llms入口仍不可访问，未使用不匹配的全局知识版本。指定OTA不能替代当前OS6.3.0同位置的二进制或运行状态，跨版本行为只作与用户实测相符的推断。

## 后续修正方向

独立键盘需要拥有可由用户激活的空间窗口身份，而文字输入目标继续由当前真实光标端点持有。若沿普通可聚焦窗口实施，必须同步保留源应用编辑会话/候选、接管键盘Activity收到的物理按键并沿当前编辑端点回输、在键盘关闭/模式切换时恢复系统焦点；不能只清除标志后让键盘Activity吞掉物理输入。源失焦/停止与真正源退役也必须区分，保留既有窗口代际、当前编辑端点及连接校验。

另一条只提升空间渲染前景而不改Android输入焦点的路径，须先确认SDK6.1.9确有普通应用可用的接口及系统处理，不把native内部moveToFront/setRenderPriority导出当公开能力，不通过每个按键强制restore源应用来回抢焦点。当前仅给出调查结论与修正方向，未改运行代码、未构建安装；用户后续要求实施时按正式设计/Plan收口并交付手动复验，重点为点击键盘改变遮挡后原应用仍能连续拼音/英文/物理输入、切应用保持唯一键盘和当前目标。

