# Full Stage主体优先级、整组羽化与手势推拉

[空间布局与窗口](README.md)

> 更新：2026-11-03；P6-039；Spatial SDK BOM6.1.9。用户禁止Agent动态测试；本轮静态分析、修改、Debug构建和安装，运行效果交用户手动确认，Android Release不在范围。

## 用户反馈与处理范围

用户报告正文羽化时关闭、最小化、拖动柄、侧边组件和缩放角标仍显示完整；离开焦点后羽化消失；多个Augment各自产生小圆；首页初始过低且短时间不能操作；手势需要反复推拉才能送远。鼠标后续反馈跟随与急停仍僵硬，当前实现以[鼠标专项修订](../input/full-stage-mouse-native-motion.md)为准。上述是用户提供的现象，未由Agent再次复现。

置顶及全部附件继续退出羽化发送/接收。显示默认位于普通family之上，只有普通窗明显更近且满足双阈值滞回时，才允许连续跨过相应置顶层；多个置顶family仍按最近明确聚焦排序。显示与命中采用统一层带，交换保留旧前景并以实时GPU视觉子叶320ms渐显，禁止全局降低新置顶family透明度而漏出普通背景；完整规则与待验边界见[统一层序](full-stage-window-stacking.md)及[底部标题条](immersive-workspace.md#底部标题条与置顶)。

窗口及其全部所属附件视为一个family：只比较主体优先级，一个来源family共享一张轮廓贴图，正文、SDK原生面板及控件消费该场。组内不产生遮挡关系，不再以四个圆槽位决定主体遮挡数量。首次生成与明确激活提升主体排序，鼠标悬停、移出和键盘失焦不改变排序。

## 固件羽化机制与圆形观感

静态制品为用户提供OTA内libspatial.engine.so，SHA-256为88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f。工具复用ELF解析、Capstone与已有SPIR-V文本，只分析文件，没有执行目标代码或shader；REA/IDA此前的服务与许可证阻塞没有通过改配置或重复冷导入绕过。

已闭合的原生链路是caster RenderGroup整片轮廓的深度纹理、固定宽度扩边及V/H模糊，并非“交集重心＋单圆半径”。普通模式以十二个方向按4、8、12、16、20、24、28纹素搜轮廓，随后半径21、43tap的分离模糊；Small模式以3、6、9、12、15纹素扩边，随后半径12、25tap模糊，另有预扩边。额外42/56及22.5/30纹素搜索只补深度，不能解释成透明圆内半径。当前没有证据确认目标运行时最终选择哪种模式。

因此极小的重叠也会得到宽圆弧过渡：扩边取决于固定投影纹素距离，而非交集面积趋零；没有一个已恢复的原生圆心。surface_custom_function.fs按caster数组层、packedRenderGroupWorldId及centerClipFromWorldMatrix，让接收组各片段在相同屏幕投影中采样同一遮罩。正文和附件分别渲染，不意味着应分别计算新的遮挡关系。

排序同样是持久状态：RenderGroupManager::getTranslucentPriority导出位于0x332bbd0，内部读取0x334b384；DepthAnalysisManager::addRenderGroup在0x2fcc358按priority建立有序树，0x2fcc450附近记录priority changed并置manager+0x254为dirty。数值大小方向和全部输入事件producer未恢复；产品采用用户明确要求的创建/点击/拖动激活规则，不声称全部原生规则已闭合。

## 当前轮廓实现

主体优先级与组内排除保留，单圆圆心/半径和四圆合并已弃用。当前正文及全部成员共享caster轮廓GPU纹理，采用固定扩边和纵横模糊，再按完整透视矩阵采样；具体原生参数、缓存预算、Host内部旗标适配和未证明项见[轮廓实现](../graphics/full-stage-contour-feather.md)。几何/成员/优先级失效后随显示帧合并评估并保留30帧更新窗口，悬停退出不清空；最高主体激活时保留旧遮罩并平滑移除，生成与消失共用连续过渡，见[动画说明](../graphics/full-stage-feather-transitions.md)。

## 手势径向映射

libspatial-runtime.so的SHA-256为c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233。ApplySphericalDrag3D入口0x9b2640，0x9b2abc至0x9b2b04取当前/前次手相对参考点的距离差Δh；0x9b2b2c至0x9b2b80更新保存半径r，再以当前手部距离为下界、归一化方向乘r生成目标。

trajectory构造0x9ed528为径向calculator写入(a=0,w=1.7,M=2,b=1,k=2,threshold=0,slope=4)，左手GazeHandleInteractor构造0xbf3160和选择开始0xbf3ed0关联到同一owner+0x2b0对象。恢复的默认式为r += Δh × (1+4r) × [1+1/(1+exp(-2×exp(2v/1.7)))]，v=abs(Δh)/dt。在2.2m处总增益约18.43～19.6，且随距离增大；这是输入径向映射，不能当作距离尺寸补偿公式。

产品空间拖动由ModelSpatialDepth以raw手部位姿独立恢复上述径向并替换SDK事件半径，保留SDK角向；ModelSpatialDrag按实际WorldSpace底柄每事件0.3跟随、PLANAR抓取锚点和松手速度衰减更新，不对SDK已有径向重复乘增益。鼠标改为绝对Move单流和公共底柄消费者，产品上限15m；完整归属、参数和未证明的Stage配置差异见[系统底柄消费者](../input/full-stage-native-motion.md)。

## 初始位置与输入边界

首页及未保存位置的新窗等待有效HMD真实采样，按Shared普通默认沿完整前向1.75m生成；统一像素物理基准，首页使用Shared880×600dp，不再统一1.2m宽。普通Placement继续恢复，放定后不跟随头部；采样不以绝对眼高门限裁掉合法Stage原点，依据与边界见[默认生成规则](full-stage-initial-placement.md)。

位姿就绪前根实体禁用，并且首页正文、关闭/最小化及恢复列表的AttachmentPanel不提前挂载；控制命中同样要求placed且root启用。这样消除“UI实体已挂载到默认位置但尚未移到可见窗口”的静态路径，不覆盖SDK AttachmentPanel的碰撞组件，也不创建透明全场输入平面。用户所述初始长时间不能点击是否全部来自此路径，尚无运行证据。

## 静态检查、部署与待手测

本轮Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，39项JNI导出一致；新增七项规格覆盖优先级稳定、微小附件最小半径、整组包围、预算合并、控件透明采样及一次手推/反向拉回，只编译未执行。SpatialUI样式检查0错误/0警告，未改变PicoTheme原生配色、内置Button或已有Stage背景和hover；Rust格式及TODO/diff检查为静态检查。

官方中文6.1语料与直接相关透明度、空间手势页面已联网核对；项目仍为BOM6.1.9，不升级SDK。当前没有项目级知识选择器，CLI的PICO_HOME及SDK注册诊断失败，不据此改全局环境或安装第二份SDK；项目既有Linux构建/设备脚本使用其独立配置，Debug实际构建结果与CLI诊断分开记录。

最终Debug APK SHA-256为`e1331fca70289f0e051a1ae2ec224b815ce3dacce3ff3e33af32db9f7ae4b16b`；`./scripts/install-linux.sh --configuration Debug --no-launch`已确认保留数据安装成功，未启动应用。用户手动确认：首次进入首页在视野中心附近且可立即操作；只点击拖动柄就能提升优先级；移开鼠标后羽化保持；同一窗口多个Augment只贡献一个宽圆；正文、关闭/最小化/拖动柄、侧栏及缩放角标连续淡化；一次手推能到远处、拉回不穿过手，鼠标横拖距离稳定。没有启动应用、运行主机或设备测试、截图、性能采样；实际图像、输入、帧率及完整Gate均未证明。

资料：[官方中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[透明度](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_透明度.md)、[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)、[既有固件依据](../graphics/full-stage-native-occlusion.md)、[鼠标球面与距离尺寸边界](full-stage-orbit-projection.md)。

