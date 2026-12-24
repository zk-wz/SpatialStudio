# Full Stage底部拖动柄的固件依据

[输入与手势](README.md)

> 更新：2026-11-04；P6-039；用户指定20261001 OTA。本记录区分静态恢复、产品实现和待用户运行确认；不构成设备Gate或Release通过。

## 问题、输入与工具

用户报告Full Stage用手势拖动底柄时，移动轨迹及惯性仍明显不同于Shared Space。本轮只追底柄到窗口位置/旋转、松手与逐帧更新，不执行固件、启动应用或运行测试。停止线是找到实际消费者、恢复可实施的数学和默认值，并完成Debug仅安装；运行配置及头显效果保持待验证。

| 输入 | 来源 | SHA-256 |
|---|---|---|
| `WorldSpace.apk` | `system.img!/system/priv-app/WorldSpace/WorldSpace.apk` | `c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa` |
| `libworldspace.so` | APK的`lib/arm64-v8a/` | `b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda` |
| `com.pico.spatial.runtime_service.apex` | `system_ext.img!/apex/` | `aded7bbd2bf1d80bc64be2911b884dd5da9d0e0ef2e8e543490cf2e472a36a18` |
| `SpatialRuntimeService.apk` | APEX | `ceb6f12eb369e64778fadad6f53f408ca296995d98c8ac10f79dae77a279b9b9` |
| `libspatial-runtime.so` | Runtime APK的`lib/arm64-v8a/` | `c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233` |

从指定EROFS镜像只读提取，并核对已有运行库与原APEX身份。使用REA 6.8.0的IDA provider、直接IDA MCP/Hex-Rays及Capstone交叉核对；IDA最初提示许可未接受，用户处理后重试成功，自动分析与反编译均就绪。Ghidra运行库导入遇到客户端450秒截止，随后因已定位更准确的小库而显式关闭并确认所属进程结束，不重复冷导入、不把未完成导入当作证据。IDA元数据类型仅用于解释ARM64的三浮点返回，不修改固件原始字节；反编译遗漏的寄存器返回分支均以原指令复核。

REA Evidence是静态数据库观察，不是执行记录。主要编号：窗口组默认 `ev_d397d231d3ee9228cbb16dff3c4a132e59554cf4b54b90c4ae71d2fc1d3da8bc`；底柄owner `ev_07dd5dc41507f9341c10f3c4d07d72886ea35b560e38f3f0d4800b0e57ae3ba4`；构造 `ev_d7cfc1bbf7b573bd48e30385ab312db4ba7ff08a89de6d85836d534e9af50b57`；开始 `ev_eabf6d95168567741fb208df017cbe3923201be4d22c40600a5ff90de8e53115`；移动 `ev_1700c763b19b15c93dea91f859ad47151c78aa6f7375ab4eace9b39fbc60a985`；释放 `ev_0f1627e02e89a48b14cc4a33f5d332bedc43ec2637a722d1cc5866d06f4d12fd`；逐帧更新 `ev_f75edfca16b61f5493a87e9cab82dbe593ec5b8b35c2e8a591c47e154f782d3b`；朝向 `ev_ee93c50b623a9cda71779369cd1d8c1e30e238dcd2dcefc56a75357f16f64b2e`。Adapter不证明全部间接调用、运行可达性、数据库原始性或运行时配置；这里的归属另由明确调用和导出符号交叉验证。

## 实际底柄消费者

`ContainerGroup::initialize`在`0x31cb08`调用`CaptionBar::setControlTargetNode`，`0x31cb10–0x31cb20`设置PLANAR及dragType=1。`CaptionBar::setControlTargetNode 0x2f36bc`在`0x2f36f0`调用`DragComponent::setControlTargetNode`。普通窗口的`ChromeControls::create 0x2f6be4`也使用该入口；其dragType可由容器配置覆盖。因此本轮找到的是系统底柄实际控制器，不是邻近的通用输入稳定器。

| 函数 | 地址 | 责任 |
|---|---|---|
| `DragComponent`构造 | `0x3a51d8` | 默认配置 |
| `onDragBegin` | `0x3a6410` | 保存原生抓取点及平面锚点 |
| `onDragging` | `0x3a7d8c` | 消费位置、跟随及记录速度 |
| `getTargetPosition` | `0x3a8800` | 软边界纠正 |
| `getTargetRotation` | `0x3a8990` | 空间方向权重 |
| `onDragEnd` | `0x3a91f4` | 释放速度门槛与启动惯性 |
| `update(float)` | `0x3ab088` | 速度积分、衰减与边界回归 |

SystemUI接收的`SDCaptionBarEventDTO`只有容器/组/事件四个整数，其处理更新状态、教程和统计，不包含连续位置。`libspatial.eal.fully.so`的`TransformForRenderSystem::UpdateWorldTransformForRender 0x39ce950`从世界矩阵直接写入显示变换；已检查出口没有后置惯性，不能把项目55ms响应安到该层。

## 移动及平面抓取锚点

`onDragging 0x3a7f08`读取`SpatialDragEvent::getLocation3DGlobal()`。设H为当前头位置，R为本次原生事件位置，P/T/U分别为前次事件位置、纠正目标和平滑目标，`0x3a7f28–0x3a80bc`恢复的公式为：

```text
k = min(1, length(T-H) / length(R-H))
A = T + k * (R-P)
Q = H + normalize(R-H) * length(A-H)
Q = correctBoundary(Q)
T = Q
U = 0.3 * Q + 0.7 * U
P = R
```

0.3来自构造偏移`+0x70`，每次输入事件应用一次，不是按秒计算。普通PLANAR在开始时保存`anchor = (root0 - grab0) / scale0`，移动时计算`root = U + scaleNow * anchor`，见`0x3a683c–0x3a68ac`和`0x3a8134–0x3a8264`。平面分支不把root中心绕头旋转，也不随新的窗口旋转再旋转该抓取offset；含旋转矩阵的分支只用于VOLUMETRIC且dragType=0。

边界函数从当前root的半径d、抓取开始半径B及保存的L计算`upper=max(min(d,B),softMax)`、`L=min(softMin,max(max(d,B),L))`，L初值为`min(B,softMin)`；若d越界，把root到对应边界的偏差加到Q。构造默认softMin=.4m、softMax=6.5m，正常边界为.45m/6m；setter可覆盖。它纠正事件目标，不能误写为直接限制Q半径。`getSmoothPosition 0x3abad0`虽有导出，直接调用扫描没有发现当前移动路径使用它，不据函数名替换实际的0.3插值。

SDK BOM仍为6.1.9；项目缺少知识版本选择器，本轮不修改全局工具配置。已联网读取[官方中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)和[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)，其位移示例消费dragAmount；锁定SDK的GestureHelper从实际事件position3d构造RuntimeDragData，raw设备位姿是另一字段。本项目在既有Local View→owner米制转换后，从开始抓取点累计dragAmount还原SDK角向轨迹；ModelSpatialDepth从公开raw手部位置独立恢复球面径向，替换原事件半径，避免重复增益。Stage实体与系统底柄的实际运行配置仍未证明；当前实现与边界见下述径向修订。

## 松手惯性

`onDragging 0x3a8394–0x3a8430`按新root位置与原控制节点位置计算方向及`speed = distance / GetFrameDeltaTime()`。`onDragEnd 0x3a93ec–0x3a94e4`将速度上限裁为20m/s；低于2m/s清零，达到门槛才设置速度动画状态。`update 0x3ab3d8–0x3ab404`执行`position += direction * speed * dt`，随后`0x3ab44c–0x3ab468`每次update令`speed *= .9`，低于.01m/s停止。这是独立松手滑动，会超过最后输入时的位置；不向旧目标产生回拉力。

这些默认值来自同一构造的`+0x74=.9`、`+0x78=20`、`+0x7c=2`；.9是逐显示更新衰减，不能换成自定固定毫秒阻尼。边界回归另走`SmoothingHelper::SmoothTo`，权重`1-pow(coefficient,dt)`，位置回归默认系数1e-5，旋转恢复.001；越界回归不能误认为窗口任意急停后的弹簧。

## 朝向

`getTargetRotation`直接由当前root、头位姿和配置计算，没有上一帧四元数或dt。窗口组默认dragType=1；相对头部水平前向的有符号仰角p决定pitch权重：[-10°,15°]内为0，向-30°/30°渐增至1；roll权重在[-40°,30°]内为0，向-70°/50°渐增至1。方向为`vectorSlerp(horizontalDirection,rootDirection,pitchWeight)`，up为`vectorSlerp(worldUp,headUp,rollWeight)`，再用右手`SafeQuatLookAt`；这些slerp是空间方向混合，不是时间跟随。普通平面不会因略高或略低就一直完全仰俯正对头部。

## 产品实施及证据边界

`ModelSpatialDrag`采用上述0.3跟随、普通平面缩放锚点、角度权重及独立释放惯性，上游由SDK角向轨迹与ModelSpatialDepth径向适配合成；输入回调立即写Entity，显示帧只积分释放阶段，避免最后MOVE在暂停或重新抓取前丢失。眼手速度使用现有呈现帧的实际时间差，不用UI回调间隔代替原生FrameDeltaTime。鼠标显示追赶与真实输入估速已分离，采用同一当前显示状态的只读下一步投影，UP只终止、End直接读最后完整移动速度，细节与桥接边界见[重复拖动惯性](full-stage-mouse-native-motion.md#重复鼠标拖动偶发失去惯性)。取消、后台及最小化清理惯性和呈现时钟，恢复不累计暂停秒数；重新抓取建立新的锚点和速度。没有记录手/眼/位置样本。

产品继续执行.45～15m硬边界；触界只去掉指向禁区的法向速度，保留切向继续.9衰减，完全阻塞或低于.01m/s才停止，不照搬固件6/6.5m的越界后回归。这是产品硬界适配，旧全速清零导致的突停及本轮动态边界见[鼠标专项](full-stage-mouse-native-motion.md#两轮动态定位与修复)。鼠标已按[鼠标专项证据](full-stage-mouse-native-motion.md)改为绝对Move单流及同一底柄消费者，不再附加55ms或固定中心半径。距离尺寸采用[已恢复的WorldSpace曲线](../workspace/full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)，以原生成尺寸归一，不把输入增益当作尺寸公式。近共线方向保留现有旋转，未复刻系统全部fallback分支。

| 调查问题 | 结论 |
|---|---|
| 是否定位系统底柄真实位置消费者 | 已回答：WorldSpace CaptionBar→DragComponent |
| 跟随、平面锚点及释放数学 | 已回答：静态默认与主PLANAR分支 |
| 系统窗口组默认朝向模式 | 已回答：PLANAR、dragType=1 |
| Stage输入轨迹和系统底柄配置是否相同 | 已发现按ClientSceneMarker区分球面/线性，实体枚举与当前运行覆盖值未证明；产品显式替换径向 |
| 最终头显移动、惯性及帧率 | 待用户手测；不能由构建或安装证明 |

## 上游输入层与延展平面

运行库`HandleRayPoseStabilizer 0x9b0164`的3帧启动追赶属于手柄输入，默认阈值为.6°、8°/s、5mm、.12m/s；释放清空状态，不提供窗口惯性。`IncrementalInput 0xb6c9d0`在球面轨迹前分别过滤颈部`headPosition+rotate(headRotation,(0,-.15,.07))`和手部位置；使用`h=20*dt`，先低通过滤`input-previousFilteredPosition`，再按`.01+3*length(filteredDelta)`改变位置截止参数，指数常量为-4.355172157287598，差值未除dt。这些属于上游事件生成；产品径向适配直接读取raw设备位姿并使用手部过滤器，覆盖原事件半径，不能把过滤及增益再次应用到SDK已经放大的径向位移。

`IncrementalTrajectoryCalculator::BeginDragSetting 0x9b1a2c`保存按下实体，平面选择的`getTarget 0x9b32d8`经`0x9e50a0/0x9e5334`以保存实体当前世界变换求无限延展平面交点，没有矩形边界裁剪；3D选择返回轨迹目标。它支持选择期保持目标身份，但不证明公开SDK已暴露系统鼠标平面owner配置。`SmoothDelayDriver`属于follow_head，也不能作为底柄的惯性来源。

## 推拉费力的径向修订

用户在距离尺寸曲线接入后反馈：最近推到最远需要反复抬手，Shared Space明显更省力。源码及锁定SDK字节码没有窗口scale除入dragAmount的路径，不能把该现象归结为尺寸补偿缩小了输入；先前“SDK位置与系统底柄上游等价”的实现前提尚未成立。本轮继续使用REA的IDA provider恢复分发器、默认配置和径向参考点，没有运行目标代码或动态取证。

`IncrementalTrajectoryCalculator::RefreshMoveLocation 0x9b1d94`在正常3D选择路径先检查目标有效性和全局DragDrop状态；无有效目标或DragDrop开启走球面。有效目标存在ClientSceneMarker且其+0xc等于1时走球面0x9b2090，否则走线性0x9b2420，包括有效目标缺少marker时。0x94165c/0x9b2108是marker的Has/Get；0x104ee90–0x104eeb4及0x1052c24显示+0xc来自ClientSceneDescriptor首整数，并非公开Interactable设置。没有证明该整数1对应哪种公开容器枚举，也没有读取当前设备的运行覆盖值；不能写成“Stage没有增益”或把Java ordinal当作native枚举。

构造0x9ed528的球面径向配置为(a=0,w=1.7,M=2,b=1,k=2,threshold=0,slope=4)，线性XYZ各为(0,1.275,1.5,.75,2,0,2)。距离项分别为1+4r与1+2r；速度项分别为1+1/(1+exp(-2exp(2v/1.7)))与.75+.5/(1+exp(-2exp(2v/1.275)))。0x9b2570–0x9b25c4证明线性路径也有增益，且按世界XYZ速度分别计算，不能简单给整个向量乘固定常数冒充球面。

球面0x9b2640默认pivot为headPosition+rotate(headRotation,.08×Forward+.02×Down)，不是直接以眼睛为径向基点；已交叉核对同APK的libspatial.foundation.so（SHA-256 a31ed09e9f362a76c485e7dd66975545581d10f6ec9c65ff49b98056c1be3576）导出常量：ForwardVector在0x8224a4为(0,0,+1)，DownVector在0x822498为(0,-1,0)，所以实际offset=(0,-.02,+.08)，不能把SDK视觉前向−Z代入该原生常量；内部开关可改为filteredNeck，此分支当前配置未证明。0xb6a7a8/0xb6a7e8只保存当前和上一帧hand/pivot；0x9b2abc–0x9b2b04的Δh确为length(filteredHand−pivot)的逐帧差，0x9b2b2c–0x9b2ba4按球面两项增益积分r并以当前手部距离为下界。手部先使用前述adaptive filter，不把原始手抖直接放大。

新增ModelSpatialDepth保留SDK目标的方向，以独立积分的球面r替换目标到pivot的半径，然后交同一个WorldSpace消费者；不会在SDK原径向上叠乘。抓取初始r来自真实抓点，scale只用于下游PLANAR锚点，不参与手位移或增益。缺失/全零手位姿不积分，恢复时重建物理基准；首次有效样本迟到时从当前抓点建立适配，不跳回初始抓点。上限为15m；距离尺寸曲线及用户手动尺寸保持。

现行实现以同一帧手到参考点的伸出距离进行滤波，避免将头部平移和滞后的世界手位之差当作推拉。起抓时若手在目标外侧，保留已经存在的间距而不将物品弹到掌心；追踪恢复不累计空档。径向重建后的点直接作为跟随目标，不再经过鼠标和近手使用的射线深度修正。窗口和摆件只在该运动中心上转向。

本次没有重建球面完整角向参考帧、启动死区和运行时属性：角向仍由SDK提供；滤波及径向速度使用现有显示帧dt，SDK事件与运行时输入帧节奏是否一致未测量。这是有固件数学依据的径向替换，不能标作全链路1:1或已确认当前故障根因。Shared对照、单次舒适推拉覆盖、头部移动与手跟踪恢复仍待用户测试。

新增REA Evidence：分发ev_521617aeb18ddfe3409370975bcf9bf841cc8a825bf531fc6cc013da77b5695d，线性ev_67fe875c262c3b06b6cc686d0a4958eceaa8a4f79299b6a4340162c46beb1788，球面ev_463c561188b96c7ba203f32e8f54c55748be381b22bc5d85553405d2bce2a3ec，构造ev_d0f917976f24626405796dabc2ce96b58d03a7685e2631b5eddd3cc7522bb77d，参考点记录ev_d3945181d9023fd06d1e84b46b5085e8cc5aad1e6660a67a123241b60c59d05a及ev_d29f8c271ed785f984df438d4f3fa01dfaaac594339546c40dbf8e9f6683c7ac。ARM64多浮点返回缺类型处以指令复核；ClientCommand处理函数反编译失败，枚举来源仅由原指令确认，没有重试同一失败请求。证据已导出，所属IDA会话已关闭。

