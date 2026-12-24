# Full Stage鼠标底柄跟随与急停

[输入与手势](README.md)

> 更新：2026-11-05；P6-039；两轮授权单窗采集与Debug复验完成，用户连续十几次拖动均有效；实际8m触界、独立长帧及Shared全链路仍待验证。

用户报告鼠标拖动底柄的跟随、急停和轨迹僵硬，要求继续找系统算法依据。本轮从既有指定OTA的WorldSpace和客户端输入库追鼠标是否被底柄消费者排除，不把手势参数无条件套给鼠标，也不凭手感调整55ms常数；后续授权动态范围及结果见[两轮动态定位与修复](#两轮动态定位与修复)。

WorldSpace.apk SHA-256为c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa，libworldspace.so为b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda；同OTA Runtime APK的libspatial_client.so为3b9d0ef669ae91f46ff9af5f39155d11e3899eb272462e85d910faab26563448，来源身份沿用[默认生成依据](../workspace/full-stage-initial-placement.md)。REA的IDA provider恢复onDragging/onDragEnd，并以ARM64指令和SDK6.1.9字节码核对。

## 系统路径与默认

WorldSpaceSession.handleInputEvent 0x40a5ec在0x40a804拉取Scene.pullSpatialDragEvents，在0x40a88c构造DragEvent，经0x40a980送NodeManager.onInputEvent。DragComponent的begin/dragging/end在0x3a64d4/0x3a7e28/0x3a92ac均只过滤interactionKind==2。native客户端0xbb76c0表与0x5933e0/0x595f04按值索引的消费者共同确认：NONE=0、DIRECT_PINCH=1、POKE=2、GAZE_PINCH=3、RAY_BASED_PINCH=4、POINTER=5，过滤的2是POKE。此版本客户端getter 0x5b31e4会把kind>=5回落0，因此不能声称鼠标getter必定返回5；无论保留5还是回落0，都不会被POKE过滤。

已检查导出符号和该链，未发现鼠标独立的底柄跟随参数覆盖。公共消费者按原生location3DGlobal计算方向及纠正目标，每事件U=.3×Q+.7×U，以初始PLANAR抓点偏移和当前scale恢复root，朝向直接用空间pitch/roll权重；不是将中心锁到固定半径再用55ms时间滤波。松手速度低于2m/s清零，其余裁到20m/s，逐显示帧position+=direction×speed×dt、speed*=.9，低于.01m/s停止；不追赶旧目标。完整公式及配置见[WorldSpace消费者](full-stage-native-motion.md)。

本轮REA Evidence：移动ev_4ca02191f2df85832536af84fab058f6c412c21254eda2819317247e8dbc9213，释放ev_e858b7846b06596eb9a0405f531ca8d03e6c94ddd994eaf695768477a757725b；证据已导出，所属IDA会话已关闭。它们是静态数据库观察，不是设备运行证明。

## 产品差异与修订

SDK检测器以当前RuntimeDragData.position调用onDragStart，同一DRAGGING分支随后又回调当前position3d减previousPosition3d。原ModelMouseOrbit用当前点初始化后仍累加同包delta，下一原始包才用绝对位置覆回，存在首包前冲/回正。另一路mousePoint只更新pointer，不提交窗口target；SDK回调才更新target，而absolute标记又永久禁用delta，造成两个流的提交耦合。两者均来自PointerInputChange.position3d，不能把其中一路称为已证明独立的native location3DGlobal。

用户复验确认轨迹接近原生，但鼠标拖动明显卡顿、眼手拖动流畅。静态确认上一版鼠标只在Move回调推进.3跟随，按住阶段显示tick完全不推进；SDK鼠标onDrag虽然不更新位置，仍重复执行两次坐标转换、光标更新和遮挡失效。鼠标包节奏与显示帧不同会形成按包阶梯位置，符合用户所述差异；未测量实际包率，不宣称已证明唯一根因或排除所有渲染问题。

当前Move回调只保存最新有效绝对点，由已有withFrameNanos显示循环每帧消费一次并推进.3跟随；同帧多包合并为最新点，输入间隙继续推进到最后目标，速度使用相同显示dt。SDK鼠标拖动回调在转换/失效前返回，不重复处理；不另加55ms滤波、不改变几何映射、不外推未知指针位置。这里是产品输入节奏适配，不是证明原生鼠标每帧发送相同事件，也不向系统注入或伪造Move。

鼠标释放速度由真实移动包触发的ModelMouseDragVelocity快照提供；显示帧重复追赶不能覆盖它。快照复用当前可见ModelSpatialDrag的目标纠正、PLANAR锚点、.3下一步及帧间隔，不维护另一套滞后滤波位置；反向也从当前显示状态判断。UP只终止、不重新估速；仅补尚未显示的真实Move一次，End直接使用已存速度，update按现有显示帧间隔积分；跟随数值收敛、取消、暂停/最小化及滚轮清除旧速度。眼手事件消费、几何公式、.3系数、朝向、独立释放衰减及手部径向适配保持；没有修改呈现器/纹理/Surface队列。

按住柄滚轮仍是产品显式远近调整：同步移动保存的目标、滤波点和输入基准，保留深度offset供后续绝对包，不注入释放速度；此不是已恢复的系统滚轮公式。边界采用.45～15m硬限制，未复刻系统软边界回归。旧ModelMouseOrbit/ModelDragMotion仍供既有数学规格编译，实际ModelWindow不再调用它们。

SDK BOM 6.2.8 的 `com.pico.spatial.ui:foundation` 仍有同包的 `onDragStart`（当前三维位置）与可选 `onDrag`（当前减上一位置）。两次回调引用该包同一 `InputDevicePose`，下一包重新构造；位置不变时首包可能只有 start。因此只消除已经按绝对位置处理的同包增量，不一律丢弃第一个 move。鼠标没有滚动时使用当前空间光线和持有抓点的深度，不能把新命中的前景或背景当作纵向拖动。实际便签输入的旧版差异及未覆盖项见[同一次手测](../../evidence/environment/objects.md#桌面小组件手测反馈)。

## 重复鼠标拖动偶发失去惯性

2026-11-05，用户复验速度快照版仍无效，并进一步明确：按住时顺滑，松手后偶发突然停住。当时原故障没有解决；先收敛释放边界和准备诊断，不据此改动按住轨迹、标题条、细柄、材质、按钮或命中形状。是否需要动态测试的提问不等同已授权采集或启动。

已有同摘要WorldSpace的REA/IDA及IDAPython证据可直接复用。onDragging 0x3a83a0–0x3a8418保存本次root位移/GetFrameDeltaTime的速度；Component::GetFrameDeltaTime 0x37e3ec–0x37e488来自Spatial Session。onDragEnd 0x3a93ec–0x3a94e4只读取已存速度、执行2m/s下限及20m/s上限，没有按末次输入年龄再次衰减，也没有读取终止事件坐标再做onDragging。update按帧做.9衰减，低于.01停止；这些是算法静态事实，不证明实际停止发生在哪个分支。

REA Evidence：移动ev_a4b9a3953118399863265b1275db501ab42d75b47bcefda1dc7a43316e098465；结束ev_d9cd6dad9c8de83ef0eb486e329c02b5bdd96dbb1fb9e13b0cd7124bb6661125；更新ev_8445fafaaa9d33d1df9e0ffac4d1cef23414c156f3906d2812bd5843bc97aade；输入分发ev_6d5c2a4df5b7434a7681a6666f7cd299d80ee23b38b3f549d4eb704164cc5522；帧时钟ev_54df3a5949e4aee38642b0ce1883a4112ab0da6cf07cedc4708379e4b736c3b0。证据已导出，所属会话已关闭，原始固件未修改。

| 释放边界 | 固件依据 | 当前产品规则 |
|---|---|---|
| 末次事件到UP的间隔 | End直接读已存速度 | 删除dt/(dt+age)额外制动，年龄只作Trace诊断 |
| UP位置 | End不重新计算位移 | 终止包只记结束时间，不覆盖末Move坐标/速度 |
| 尚未显示的真实Move | onDragging消费一次后End读速度 | 仅补尚未显示的真实Move一次，随后直接用快照释放 |
| 首个惯性更新 | update使用实际帧dt并逐帧衰减 | 使用既有presentationDelta，不加入部分帧alpha或自定首帧截断 |
| 停稳后释放 | 原生按位移及glm float epsilon判零 | 本次实际root显示位移进入原生float epsilon时清空旧快照，不用包年龄或speed<2推断静止 |

上一轮额外制动存在明确的门槛效应：90Hz、末速度5m/s、UP间隔20ms时，5×(1/90)/((1/90)+.02)约为1.79m/s，低于原生2m/s，随后直接清零。坐标略变的UP还可能覆盖有效末Move速度。这些是可以直接从源码确定的差异，但用户观察与具体分支的对应仍需动态证据，不能据计算宣布卡顿已解决。

锁定SDK6.1.9字节码另确认Node.buildCache会根据局部isIn/wasIn把Move改为Enter/Exit，并在2D及position3d均未变时过滤Move，未比较Runtime gestureState。SpatialDragGestureDetector对送达包读取RuntimeDragData，零位置差只更新内部lastData而不调用onDrag；End用保存的lastData和Offset3D.Zero构造值。因此现有raw或onDrag不能保证收到真实静止通知。用户当前已确认按住顺滑，本轮不扩张该输入调度修订；实际包频率、过滤/取消分支保持未证明。

ModelMouseDragVelocity继续只保存真实输入触发的下一步速度快照，velocityForMousePoint与move共用correctedTarget，基于当前可见filtered/target/previousInput及PLANAR锚点，不维护滞后的影子位置；同时间同位置去重，同毫秒不同末点替换同一采样区间，旧包拒绝。数值停稳比较实际root步长并复用float epsilon，不能以target残差替代实际步长，不另设置静止毫秒阈值；无包停顿的更早识别仍需真实运行事件。2/20门槛、.9/.01衰减及眼手路径保持，当前产品边界为.45～15m；下文动态证据来自当时8m版本。

## 松手诊断标记

仅在系统Trace开启时记录以下有界计数；不写逐帧日志，不记录指针位置、输入正文、标题或文件正文。ModelRenderTrace既有stage帧段可对照是否存在长帧；停止分支与帧成本分别核对，不将突然停止直接标成渲染卡顿或唯一算法根因。

| Trace标记 | 含义 |
|---|---|
| ss.drag.mouse.release.raw_mm_s | End读取的速度快照大小 |
| ss.drag.mouse.release.used_mm_s | 原生门槛/上限处理后实际启动速度 |
| ss.drag.mouse.release.age_ms | 快照年龄，只观察、不改变物理 |
| ss.drag.mouse.cancel | 本次是否明确调用取消 |
| ss.drag.mouse.follow_settled | 当前显示跟随是否数值收敛 |
| ss.drag.inertia.stop | 0未停止，1释放门槛，2取消，3边界，4自然衰减 |
| ss.drag.inertia.boundary_contacts / boundary_side | 本次惯性触界次数及内/外侧；只观测、不改物理 |
| ss.drag.inertia.speed_mm_s | 当前惯性速度，核对触界后是否继续衰减 |
| ss.compose.spatial_content | PicoTheme内容组合次数，补足外层workspace计数观察范围 |

用户随后明确授权并完成两次约30秒采集：首次诊断、修复后同范围复验，均由用户手动打开和拖动现有主窗口。Agent仅采Trace，没有自动启动、创建Guest窗口、截图或输入注入；得到用户正面反馈后结束，不追加测试。

前一静态交付的十一项相关源码规格仅编译，覆盖快照不被显示追赶重采样、回调延迟不制动、重复/旧包、显示进度变化、真实静止包、反向、滚轮清理、局部反向、同毫秒末包、原生限速衰减及远离原点的浮点停稳。部署、检查与未验范围见[原生释放边界静态修订](../../evidence/pointer/mouse.md#full-stage鼠标原生释放边界静态修订)。

## 两轮动态定位与修复

两轮在目标PICO OS 6.2.0、Android 16/API36、SDK BOM6.1.9的Debug APK上执行，最终APK SHA-256为560cce3c830a6ad681b7a9afd38b27adaa6c051104538bceb0d8d8d495d08754。完整固件build、命令类别及部署身份见[真机记录](../../evidence/pointer/mouse.md#full-stage鼠标边界惯性与松手长帧动态修复)。用户原反馈前几次正常、随后大多突停；复验反馈为“这一次好像没有出现卡顿问题，我连续操作了十几次都是有效的”。

| 保留窗口内指标 | 修复前 | 修复后 |
|---|---|---|
| 记录到End | 9，全部成功启动惯性 | 8，全部成功启动惯性 |
| 随后停止分支 | 6次BOUNDARY，约60～145ms；2次自然衰减；1次至下次抓取未结束 | 5次自然衰减；3次被后续抓取或Trace尾截断；无取消或BOUNDARY |
| End后100ms最大App doFrame | 9次均35.080～53.111ms，重组/布局为主要成本 | 7次6.688～7.088ms；1次70.238ms |
| 修复版边界接触 | 未具备新增接触计数 | 计数0，不能认定实际触界通过 |

第一次Trace证明这些动作不是低速释放或取消，而是启动后进入硬边界全速停止。旧实现对每步候选位置先裁到.45～8m，位置只要改变就把全部速度置零。在8m外球面，纯切向一步也会形成sqrt(8²+(v×dt)²)>8，因而第一步就停止；这解释了反复拖远后特别容易失去惯性的机制，但计数本身不能恢复每次输入的径向/切向占比。

原生update 0x3ab2f8～0x3ab348及0x3ab210～0x3ab240使用软范围和SmoothTo回归；产品既定8m硬限制不能照搬。现按触界法线n分解v：外侧移除max(dot(v,n),0)×n，内侧移除min(dot(v,n),0)×n，保留剩余切向/允许方向，再继续原生.9逐帧衰减；仅完全阻塞或低于.01m/s才停止。2m/s只在End判初始释放，不对触界剩余速度再次套用。每个输出位置仍限制在.45～8m，未引入完整连续碰撞求解。

另一条独立动态证据是旧版9个End均伴App重组/布局长帧；同窗stage.tick约3.27～3.76ms、endSpatialFrame约.46～.90ms，不支持将这些共性长帧直接归因于SDK帧尾或GPU。原workspace计数在PicoTheme外，未变化不能排除内部内容lambda重组。现把mouseControl的指针图标读取移入Modifier.composed，并增加内容组合计数；这是有范围的因果干预，依据[Compose官方延后状态读取](https://developer.android.com/develop/ui/compose/performance/bestpractices#defer-reads)，没有修改拖动条样式或按住轨迹。

修复后7/8个End窗口无旧布局长帧模式，内容组合计数也未在End后100ms增加；仍有一个70.238ms帧，含重组、布局、销毁及约9ms HWUI同步等待，具体对象和底层等待未闭合。不能据此宣称完全无长帧或把改善唯一归因于上述一处Modifier调整。前后速度、距离和触界情况不同；第二轮没有实际触界，因此真机8m切向滑动仍待覆盖，7项边界数值回归不能代替该证据。

两次32MB环形Trace均覆盖了早段，traced_buf_bytes_overwritten分别为56688640和65273856，且存在discarded chunks/patches。上述9/8个End仅是保留窗口内案例，不是完整30秒动作总数，也不能按顺序与用户“最开始几次”对应；用户十几次主观操作与保留8个标记不矛盾。已完成28项定向JVM、Debug构建及模块检查、保留数据--no-launch安装，并核实运行安装包SHA与最终APK一致。性能KB未暴露，完整OpenXR/Runtime/GPU诊断帧表缺失；报告按真实SQL和源码证据生成，不计算无来源的Late/Miss，也不改变Release或G0～G6。

## 证据边界与交接

固件证明公共底柄控制器不排除鼠标，并恢复其跟随/释放算法；尚未证明SDK位置生产者与系统location3DGlobal逐包等价，也未闭合鼠标急停后是否持续生成相同位置事件。完整真实包节奏、head movement及Shared同期体验对照保持待验；本次重复释放已获用户确认改善，不能据此宣称全链路1:1或所有卡顿解决。已联网读取[官方中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)，SDK仍为6.1.9，公开示例不证明系统输入节奏。

本轮动态授权范围内执行7项边界、10项拖动及11项鼠标速度规格，28项均通过；Debug构建、模块检查及保留数据安装完成。用户连续十几次复验均有效后停止采集；独立70ms帧、实际8m触界、多窗/长稳及Shared严格同期对照保持待验证，不因本次反馈追加操作。

## Swan 6.3.0鼠标拖拽与滚轮合成

2026-11-19，用户确认6.3.0系统窗口能够边拖边滚，并报告Full切后台再回来偶尔只剩滚轮。已有手测日志在同一进程恢复输入模式后记录五次已取消原生接触的操作，滚轮入队3、2、17、25、5包，横移均为零。此前同一进程七次组合操作各接受118～458个横移样本。摘要无法区分操作系统没送移动、送出的原生包没有相对轴，或旧接收器拒绝该类移动。

REA/IDA只读分析用户指定Windows固件子集的Swan 6.3.0 build 20261113120437。WorldSpace.apk SHA-256 `b769c8e9d7cd99d150e0c87aea1d412d180c17a9133e611521d39a9b8c071611`，APK内libworldspace.so SHA-256 `8d31a8ee6576c76a9da516a32b9139a691b7e1b2ab283d22b969294b324ecb74`。该分析子集只保留SpatialRuntimeService的DEX，缺少该APK内运行时ELF。通过项目设备入口只读提取当前Swan 6.3.0 build 20261118083453的libspatial-runtime.so，SHA-256 `ddcce03fe965c2aa91ca3702ed9b0bf2febd8f5c13aee33d4adff4d061c7a2b0`。设备WorldSpace库摘要为 `f8987667d09d8347241c3488a70c7bbe17955d39e25b934bdc0fed1d991defa2`，两版均导出鼠标专用拖动与目标函数，地址略有变动。两批静态证据各归其构建，未执行固件代码。

| 位置 | 静态证据 |
|---|---|
| 指定WorldSpace `CaptionBar::getOrAddDragComponent` `0x2dde58` | `0x2ddf38`给标题实体挂接原生`PointerDepthControlComponent`。REA `ev_588bb2f8c134c6056523dcc0ff3bbb3507b37d85ab0898122667af29f03c0ea6`。 |
| 设备Runtime `0xbbd394` → `0xbbd2a4` → `0xbbcf80` | 同次输入读取选择键、移动与滚轮。允许深度控制的已选实体将深度改成 `max(0, r - scrollY * coefficient)`，再用当前鼠标射线生成 `R = O + r * F`。REA `ev_6b69f358341c94e2943894e51e76154a3d8990372812b663c2c84fc9dc362f7b`、`ev_225ee342daa2f3436ae131589ef43e384d92e54ec4e99a885ef1c25e3dc5fb4c`、`ev_dc1c5fedb200cfd271add4dd17a613fe9e6201be3b379c32b480720971f606d6`。 |
| 设备Runtime `XRIDebugConfig` | 构造在 `0x71cf4c` 初始化卷轴深度系数字段为字符串`0.06`，`0xbcb668`读数，`0xbbc3b4`装入拖动控制器。目标设备的对应系统属性未设覆盖值。REA `ev_365ba02ed3588a5fd6c553823bf5b1e55a91d0864de2caa349f8c95e7bd7edec`、`ev_9d5f89594b7beea274e780b0cee8d048a5100e04adbba05377310513679e6498`。 |
| 指定WorldSpace `WorldSpaceSession::handleInputEvent` → `DragComponent::onDragging` → `onPointerDragging` | 从场景拉取同一个拖动事件。每次由绝对点变化及上个目标距离求候选 `T + (R - P) * length(T - O)`，在当前射线上按候选半径生成目标；`getPointerTargetPosition`补偿边界，减振位置按0.3向目标跟随，随后写根位置和朝向。REA `ev_27a941b02da9af9a99e21df3c01420c9279b53583b529ebf4faf099d7dcf3e08`、`ev_86a94c54a3122820faa06925693005972e1f989ad4ca3d8205add83dd09cdfd2`、`ev_e5d46fc6cf404004c6b64904f6bc8af28cd380ab2755639b23d50e67bfa456e7`、`ev_95433d10be4853b62d7d5676e727ab7659d025b798a2af3d843f950de02b2581`。 |

项目BOM 6.1.9的公开核心库含InteractableComponent。原生PointerDepthControlComponent存在于系统客户端，锁定Java SDK没有该组件入口。实现通过现有Android MotionEvent、SDK三维样本及Stage帧调度重建同类轨迹。物理轮格对应原生Android竖轴单位，方向沿已经确认的产品规则，.06米为射线输入深度系数；中心步长随上次抓取距离增加。窗口用同一个三维抓点目标和.3位置跟随，使用实际标题局部锚点、已有距离尺寸和产品1～15米中心硬界。静止滚动不改变抓点方向；只有当前连续控制源提供角向变化时才续拖。View全局与Stage局部输入统一坐标，取消后首个无相对轴样本建立基准。生命周期清理、真实窗口对象归属、同一捕获和原正文输入继续走公共模块。原生软边界及系统专用输入部署和Full应用内Stage仍是两种承载，实际固件事件分组和头显体验须复验。[PICO中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt) · [产品架构](../../design/desktop/shell/attachments.md#components)

### 普通平面窗口的最近距离

2026-11-19用户确认前版组合拖滚体验通过，随后要求最近距离与PICO一致。复核指定固件和设备留存的两份Swan 6.3.0 WorldSpace。`DragComponent`构造给`+0x50`、`+0x60`分别写入0.45米稳定近端和0.40米拖动过程软边界。`ChromeControls::create`在`0x2e1f20`读取窗口形式，并在`0x2e1f2c`传给`CaptionBar::setWindowContainerForm`；`ContainerGroup::initialize`在`0x305bc8`显式传入平面形式值0。`CaptionBar::setWindowContainerForm`在`0x2de808`至`0x2de80c`为普通平面形式选0.45米并调用`setMinimumDeviceDistance`，该setter按5厘米余量派生过程软边界。`DragComponent::update`用`+0x50`作为释放回归的近端阈值。以0.45米作为Full滚轮硬下限并复用现有普通拖动限值，15米为项目原远端。证据仅覆盖固件静态配置与旧版体验，调整后的新近端由用户手测。

