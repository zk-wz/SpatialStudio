# 上下手势首轮诊断采样实施Plan

[手势模型与样本](README.md)

> 2026-11-16；状态：代码、静态检查、Debug构建及保留数据仅安装完成，HV运行验收与首轮实录待用户。有效设计为[手势调试§10](../../design/input/diagnostics/motion.md#10-上下手势首轮诊断采样)，沿用§8/9的诊断生命周期、[手势控制§10/11](../../design/input/gestures/calibration.md#10-面板精简与全窗录制提示当前ui合同)的界面与现有导航合同。范围是采样工具，不包含尚无实录依据的上下模型/参数和上下导航绑定。

## 1. 需求、默认与交付边界

已确认目标是在现有左右手势之外研究上下动作，先让用户多次实录、后由Agent分析模型。默认两手均提供上/下独立录制，沿原准备2秒、方向提示后3秒及全局ID；新增动作在原手势调试窗采集，个人四组水平校准数据保持。掌面形态已向用户询问，未回复前不对采样设置姿态门槛，后续以实际记录和回复为准。

按根AGENTS核心第3条和§3.5执行设计→引用设计的Plan→新会话实施；前一回合完成正式设计与可执行调查，用户后续明确要求实施，本轮复读设计、当前源码和局部AGENTS后交付。保留同工作区其它会话的桌面/键盘修改，不回退或覆写整文件。

## 2. 已核对的实现与证据

H表示SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost。

|位置|当前事实|本能力需处理的范围|
|---|---|---|
|H/immersive/HandGestureDebugPanel.kt|三种诊断入口、四项左右结果、历史与局部小字提示，已有LazyColumn和ModelPresentationFrame|原窗加入左右手上/下两行，根部提供灰色大字采样覆层并保留实际水平反馈；无垂直模型时不增加假结果|
|H/immersive/HandGestureTraceStore.kt|schema7，GUIDED固定RIGHT，expected为水平SwipeDirection；原raw已保存掌/腕/两指根、捏合和姿态，应用持有批次、单录制、计时与IO|诊断目标需要独立手别和四方向标签/采样用途，协议明确区分探索和已部署分类器；仅上下采样追加目标手原始关节，保持原文件兼容|
|H/immersive/HandGestureSession.kt|startTrace只重置/采右手，tick的GUIDED固定右手、NO_INTENT采双手；个人录制和诊断共用互斥入口|按当前诊断目标采对应手，停用仍可录；原左右识别继续真实运行，提示方向不进入accept，保持原录制互斥和生命周期|
|H/immersive/ShellHandTracking.kt|Stage唯一追踪源，traceSink接收同一SDK不可变样本|在同一回调观察目标关节，不新增Provider、相机、第二时钟或普通日志|
|H/immersive/HandGestureControlPanel.kt|个人录制已有灰色根覆盖、48sp大字、cueComposed与受管帧提交|复用提示外观/布局合同，若抽出公共呈现只抽共享UI；不能让诊断持有个人样本或复制其计时所有权|
|H/immersive/HandSwipeRecognizer.kt、HandGestureCalibration.kt、HandGestureProfiles.kt、HandGestureNavigation.kt|生产方向/事件、拟合、四组存储与导航均只定义左右|上下标注限定诊断用途，不盲目扩展生产SwipeDirection导致默认else被当作RIGHT，不进入个人拟合/导航|
|scripts/analyze-hand-gesture-traces.py、scripts/replay-hand-gesture-traces.py|摘要会对完整GUIDED比较expected，回放只运行水平生产核心|摘要按新协议显示采样信息/水平误触；上下识别结果为尚无模型，不以水平回放漏检充当上下评分，旧水平回放语义保持|

工程实际BOM由SpatialStudio/gradle/libs.versions.toml和versions/manifest.json锁定6.1.9；根目录及Android工程未找到.pico-env.json，不以全局知识版本替代该事实。本轮联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)和[手部追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_手部追踪.md)，索引为6.2语料、含6.2.8记录，不能据此升级SDK/权限。Web读取中文页失败后使用同源HTTPS有界直读成功；锁定版[HandJoint参考](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-joint/index.html)确认关节具有全局米制position及rotation，可复用已有handJoints而不引入新SDK。实际快速上下动作的追踪连续性与模型可分性仍需用户实录，API可读不等于已验证识别能力。

## 3. 实施顺序与依赖

|顺序|设计依据|实现及可审查产出|
|---|---|---|
|A 诊断目标与协议|§10.1/10.3，HV-03/06|将诊断标注与水平生产方向分离，记录目标手、UP/DOWN、探索用途、实际水平分类器/参数和生命周期；保持旧协议、全局编号和单录制写盘|
|B 共享采样集成|§10.3，HV-04/05|修改固定右手的诊断采样选择，接入目标手原始关节与实际姿态/捏合/时序；保存准备和动作段，停用时照录，断档不伪造；原左右在线行为及个人数据不改|
|C 调试面板与提示|§10.2，HV-01/02|现有窗口加入两行上/下录制；在同一根容器呈现灰色大字和原水平反馈，cue组合后才启动原计时，完整覆盖显示/输入边界，保持既有尺寸和可滚动正文|
|D 摘要和取数路径|§10.4，HV-05/06|扩展现有摘要对采样用途/目标手/方向、完整性和水平事件的显示；无垂直模型不输出失败评分。原提取脚本沿用，不自动连接设备收集新数据|
|E 静态交付|§10.5|复核全部调用者和旧协议，Debug构建/模块边界、定向样式、双语资源/差异/TODO静态检查，保留数据仅安装，交用户手动录制|

这是spatial-design-to-app的existing_module/incremental_patch：只改现有手势调试区域和同窗覆层，继承同一个Stage、Host窗口/空间附件及受管GPU呈现路径。Compose实施时读spatial-ui-design-style和对应组件/架构引用；不新建主工程、Editor资产、窗口容器或并行追踪。主代理独立完成，无子代理分工。

首轮只收集真实数据，不能为了让按钮亮而添加临时上/下阈值，也不凭上下预期改变现有左右输出。新增诊断字段和协议用于准确说明数据用途，不增加手型、速度、样本最低数量、匹配率、注视、固定高度等拒绝保存条件；已有追踪可用性、录制互斥、隐私和生命周期保护保持。

## 4. 验证、安装与用户录制

实施默认进行静态调用链审查，核对四个新入口的手别/方向、单录制所有权、cue/截止与旧计时隔离、未启用仍采样、旧左右及无意图行为、个人数据隔离，以及新旧摘要协议。必要规格可编译，未经当轮明确授权不运行JVM/回放/单元测试或设备实验；之前水平模型的离线授权不扩张为本能力的头显测试。

按Linux工具链运行:app:assembleDebug和checkModuleBoundaries，定向样式覆盖修改UI及其主题根，核对双语资源、git diff --check和TODO。成功后仅以scripts/install-linux.sh --configuration Debug --no-launch保留数据安装；不自动启动应用/Guest/窗口、截图、注入输入、卸载清数据或构建Release。纯设计回合不执行构建与设备操作。

用户手测HV-01～06并开始采样：可先重复同一只手上挥/下挥，再换手，不要求固定次数或左右平衡；每次看到方向提示后做一次动作并自然收手，异常按ID备注。原无意图日志用于正常抬手/放手、捏合拖窗等负例。建议覆盖起始位置/速度的自然变化，但不要求为了录制先静止或做非日常动作。首轮无上下模型，用户只需确认提示/保存和是否发生既有左右误触，不要求报告不存在的上下按钮命中。

## 5. 后续模型分析交接

用户完成记录后，在新分析轮只读提取已录数据，按ID还原准备、主动作、回收以及姿态/捏合/追踪变化，优先判断主动上/下与正常举手/落手、左右挥动之间的可区分特征。先报告数据事实与缺口，再提出模型结构及分手/分轴参数方案；实际生产回放/算法测试取得该轮所需授权后进行，不编造初始准确率。

上下模型实现和无界上下绑定另以该分析和有效设计为依据推进，方向最终复用原手动上移/下移语义；若用户实际意图是应用正文滚动则先澄清作用对象。采样工具完成、有限数据离线拟合、新一轮用户复验分别记录，不把任何一个写成四方向导航已验收。

## 6. 实施与静态交付

已将诊断目标改为独立HandTraceTarget/HandTraceDirection，生产SwipeDirection、HandGesture、识别模型、校准算法与个人四组存储均未扩展。schema8对上下使用vertical-capture-v1，明确purpose、手别、UP/DOWN、target_model_available=false、真实水平模型/参数、世界向上/关节坐标及四元数顺序。原右手左右/双手无意图协议、全局批次ID、互斥/保存/中断机制保持；旧文件不迁移或重标。

HandGestureSession按诊断目标手选择raw/frame/decision/gesture，停用也记录目标手；上下开始不重置水平识别状态，不隐式开启或屏蔽原导航。目标手SDK实际关节位置/旋转在主动上下期间入原后台写入器，缺失保留null，正常识别不额外持久化关节。头眼/相机/输入正文未采集，没有新增追踪订阅、时钟、权限或数据清理。水平判定/事件不由标签驱动，当前无上下模型或匹配数字。

原调试窗新增右手/左手两行上/下录制；根Box内灰色全窗覆层使用原共享外观/输入阻断，48sp中心手别/准备/方向，四项真实水平反馈及ID继续可见。覆层自己的Compose效果确认方向已组合后才开启3秒动作截止，不从滚动列表中不可见的小字提前计时；原左右提示仍沿既有路径。继承原Stage Host附件、PicoTheme与WorkspaceButton，使用组件状态色和原gestureRecordingCover=#808080，没有新增容器/材质或修改原生主题颜色。

分析摘要默认为上下记录选目标手，报告关节样本/数量、完整性、准备/动作水平事件和跨方向误触，未知上下匹配为null；水平生产回放也按协议保留该边界，旧左右/无意图评分保持。记录头保存标签，即使未结束或部分文件没有end行，摘要仍能保留用户原标注；这不是补造动作或完成状态。本轮只做脚本语法静态解析，没有调用回放或执行算法测试。

最终:app:assembleDebug和checkModuleBoundaries通过；定向SpatialUI样式0错误/0警告，63键双语XML/格式占位一致，两份Python语法、源码空白、差异及244项TODO检查通过。通过scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、截图、注入输入、提取新轨迹、运行单元/回放/设备测试或构建Release，不把安装当作HV通过。

用户下一步按[指南](../../guides/desktop/SPATIAL-SHELL.md#full-space-手势控制与采集)手动录制并检查HV-01～06，报告异常ID和左右误触即可。新增上下模型/参数和业务绑定等待实录分析；实际提示可读性、计时/保存、停用采样和生命周期仍待该Debug版本用户手测，不提升既有Gate。

首批实录已由用户完成并只读提取：f73e1816为右手UP5/DOWN8，分析见[研究§12](../../research/input/gestures/directions.md#12-上下首批13例短横段误触与抬手速度重叠)。用户要求新增模型与灯光后，后续实施移交[四方向Plan](HAND-GESTURE-FOUR-DIRECTION-PLAN.md)，本采样工具的历史静态交付保持；用户实际完成录制不等于HV全部边界或新识别模型通过。

