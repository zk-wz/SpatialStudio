# 鼠标跟随、惯性与滚动（1）

[指针、射线与窗口拖动](README.md)

## Full Stage鼠标边界惯性与松手长帧动态修复

2026-11-05，P6-039/P6-049。用户明确授权动态推动确认，并两次确认准备好；本轮仅两次约30秒Trace，首次定位、修复后一次同范围复验，用户通过正常入口手动打开并拖动现有Full Stage主窗口。Agent未自动启动、注入输入、截图、创建Guest窗口或清数据；复验用户反馈“这一次好像没有出现卡顿问题，我连续操作了十几次都是有效的”，达到停止线后不追加测试。现有拖动条样式保持。

目标为PICO Swan，Android16/API36、PICO OS6.2.0，fingerprint为Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261030112520:user/release-keys；Spatial SDK BOM6.1.9。首次诊断Debug APK SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167；最终固定Debug为560cce3c830a6ad681b7a9afd38b27adaa6c051104538bceb0d8d8d495d08754、94125962字节，安装后及复验中核对已安装包SHA一致。身份与会话机器状态只保留于项目忽略的tmp，不进入Git。

首次保留9个End均启动惯性，速度12.154～20m/s（原始快照最高49.522m/s，经20m/s上限处理）；6次约60～145ms后以BOUNDARY停止、2次自然衰减、1次下次抓取前未结束，无取消或释放低门槛。源码确认旧硬界任何裁剪都全速清零，球面纯切向第一步也被截停；原生固件是软界SmoothTo回归。产品保留.45～8m，只消除指向禁区的法向速度、保留切向.9衰减，完全阻塞或低于.01才停，2m/s不再对触界剩余速度重判。这是硬边界适配，不宣称原生软界完整复刻。

另有9次End后100ms内35.080～53.111ms的App doFrame，主要为Running中的重组/布局；同窗stage.tick约3.27～3.76ms、endSpatialFrame约.46～.90ms，不支持把共性问题直接归为GPU或SDK帧尾。现将mouseControl指针图标读移到Modifier.composed，补PicoTheme内容组合计数，限定高层重组传播。固件、公式、官方Compose依据和证据分层见[鼠标专项](../../research/input/full-stage-mouse-native-motion.md#两轮动态定位与修复)。

最终Trace保留8个End均成功启动；5次自然衰减、3次被后续抓取或Trace尾截断，无BOUNDARY/取消/低门槛。7/8次释放窗口最大帧6.688～7.088ms，1次仍为70.238ms，含重组/布局、销毁及约9ms HWUI同步等待，具体对象及下游等待未闭合。新增边界计数均0，未实际触界，不能据无BOUNDARY终止宣布真机8m切向滑动通过；前后速度及初始窗口距离不同，也不能把改善唯一归因于Modifier隔离。

两次Trace使用32MB环形缓冲，overwritten bytes分别56688640和65273856，并有discarded chunks/patches；9/8是保留窗口内标记数，不是完整30秒总操作数，不能与用户所述最初几次按序对应。完整Runtime/OpenXR/GPU诊断表未具备，性能KB未暴露，仅以实际SQL及源码作有范围结论。HTML报告已从专题与汇总生成，概览指标因缺少OpenXRClientSpatialFrames留空，不伪造总体Late/Miss。报告及原始SQL保留项目tmp/fullstage-mouse-boundary/的本轮时间戳目录，第一次数据归档到其performance-data/before-run/。

检查：授权内定向JVM共28项（边界7、原拖动10、速度采样11）全部通过；assembleDebug及checkModuleBoundaries通过。部署使用scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch，保留数据成功；设备采集、拉取、身份核对及精确删除自有远端Trace均经过scripts/adb-linux.sh；现有pico-cli perf会话仅本地SQL分析，结束关闭两个自有会话，不停止共享daemon。没有Release构建/安装或全窗口矩阵，G0～G6与其它任务保持原状态。用户重复拖动体验本轮已通过；实际8m触界、独立70ms峰值、多窗/长稳和Shared同期对照保留待验证。

## Full Stage鼠标原生释放边界静态修订

2026-11-05，用户确认上一轮修订无效，并澄清“按住时顺滑，松手后突然停住”。这是本轮症状边界，原故障未解决；不将其误记为按住阶段普遍掉帧或恢复已通过。用户随后询问动态测试是否必要，此时未明确授权Agent采集、启动或运行测试。

复用同摘要WorldSpace的REA/IDA/IDAPython证据及SDK6.1.9字节码，静态确认End直接读取已存速度，不按末包年龄衰减，也不以UP位置重做onDragging。产品上一轮两项处理均不符：90Hz的5m/s快照经20ms额外年龄制动约降至1.79m/s，随后低于2m/s直接清零；变化UP也可能重算为低速度。已移除这两项，真实Move的速度快照与显示追赶仍分离，仅补尚未显示的真实Move，后续按既有帧dt积分。按住轨迹、当前标题条/细柄、材质、按钮和命中形状保持，依据见[释放对比与诊断](../../research/input/full-stage-mouse-native-motion.md#重复鼠标拖动偶发失去惯性)。

SDK静止包可能被Node层过滤，不能靠“没有回调”确认真实静止。当前仅在本次实际root显示位移进入原生float epsilon时清空旧快照，使用实际步长而非目标残差，避免远离原点时浮点ULP使收敛判定永久失败。原生2/20门槛及.9/.01衰减、产品.45～8m和取消/暂停/滚轮清理保留。新增停止原因只读属性及Trace标记，开启系统Trace才记录raw/used速度大小、样本年龄、取消及停止分支，不记录指针位置、输入或文件正文，不写逐帧日志。

最终Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过；十一项相关规格仅编译未执行。中途模块编译产物引用缺失，在重编spatial-window-host后完成全套最终检查；未以该失败结果标完成。APK静态确认主包com.zkwz.spatialstudio、新诊断计数、StopReason与当前标题条类存在，自定首惯性帧截断函数已移除。最终固定快照94027958字节，SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167；install-linux.sh --configuration Debug --apk <本轮最终快照> --no-launch保留数据仅安装成功，应用数据、供给及rootfs未改。

未启动/重启应用、运行Guest、开窗、注入、截图、执行主机/设备测试或采集本轮Trace，没有重读设备build；G0～G6及Android Release范围保持。已在项目忽略目录准备30秒单窗Trace配置及具体采集计划，尚未执行。建议用户手动做3次快拖松手及1次停稳松手，Agent在获明确授权后只采集并关联释放速度门槛、Cancel、边界/自然衰减与现有stage帧时间；一次定位、修复后至多一次同范围复验。真实停止分支、主观平滑度、静止包频率与Shared等价仍未证明。

## Full Stage鼠标重复拖动惯性静态修订

2026-11-05，用户报告相同鼠标拖动有时顺滑且带惯性、有时突然停死，并明确保留已改标题条/细柄样式。已按同摘要WorldSpace固件重新核对REA/IDA及IDAPython：移动事件保存位移/帧间隔速度，结束只应用原生2/20m/s门槛，逐帧.9衰减。静态确认产品逐帧重放缓存点以及同帧End额外追赶会覆盖速度，不能把显示补间视为新输入；原生函数、证据及未证明项见[鼠标分析](../../research/input/full-stage-mouse-native-motion.md#重复鼠标拖动偶发失去惯性)。

真实鼠标包现保存时间和当前显示状态的只读下一步速度快照，显示追赶不覆盖；不维护另一套可能落后的滤波位置。相同时间/位置去重，同毫秒不同末点替换同一采样区间快照，旧时间拒绝；UP保留最终位置并计入真实静止间隔。末显示只补剩余帧比例，首个惯性帧只积分释放后时间，取消/暂停/最小化及滚轮清除旧速度；眼手算法、原生参数、距离尺寸及产品边界保持。原标题条/细柄视觉、材质、按钮、展开和置顶逻辑不作本轮改动，Debug现有探针只适配时间参数，未运行它。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过；十项新增规格仅编译未执行。APK静态确认新速度采样/首帧计时类与函数及当前标题条类存在。固定项目内Debug快照94023882字节，SHA-256为754c1f7f3f1f55a9e4e575884b99231e2c084ca237d682ce63d8675065820e95；install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch已保留数据仅安装成功。沿用当前Debug供给和环境/场景清单，未改rootfs、补丁、发行配置或签名方式。

SDK BOM仍为6.1.9，缺少项目知识选择器，继续使用匹配官方中文llms/空间手势页面和锁定SDK证据；PICO CLI0.6.1的Doctor未识别现有项目工具链，报告自身PICO_HOME/SDK发现缺项，未安装第二套工具或修改配置。实际项目全局Linux工具链已完成Debug构建，部署遵循仓库设备脚本；CLI诊断不是应用运行或设备Gate证明。

未启动/重启应用、运行Guest、开窗、注入、截图、采集本轮运行轨迹或执行主机/设备测试，没有重读设备build；Android Release及G0～G6状态保持。交用户在细柄与展开标题两种入口重复快速横拖/斜拖并立即松手，检查惯性是否稳定；同时检查显示追赶后局部反向松手、按住停稳再松手、滚轮调整后继续拖动及取消/最小化无残余滑动。Shared逐包/实际帧率一致性、SDK偶发Cancel与全部急停唯一根因仍未证明，原故障保持待用户复验。

## Full Stage键盘触控板滚动静态修订

2026-11-04，用户澄清Full比Shared慢的是PICO键盘触控板滑动，而非普通鼠标滚轮。结合既有蓝牙触控板真机记录和当前源码，确认Full遗漏Shared已实现的双指触摸流、gesture距离轴、历史采样和触控板速度设置；只比较H/V滚轮刻度不足以定位本问题。来源与适配边界见[触控板分析](../../research/input/controls/routing.md#pico键盘触控板滚动路径)。

新增ModelTouchpadScroll复用decodePointerAxis与withTouchpadSpeed，距离优先、比例回退；Window/Stage在普通点击前处理已分类手势，按device/pointer/downTime固定起始实际命中及锚点，逐历史时间/轴转发。零轴DOWN/UP/CANCEL及无有效命中不会生成点击；结束、隐藏、退役和暂停清理，Window已处理的接触包在Stage去重。Linux使用内容像素和既有速度设置，以FINGER及独立motion/axis帧发送；Host按自身栅格密度和目标View滚轮系数转换为本地SCROLL消费，保留设备ID，不用整张Stage视口缩小单窗口滚动。普通滚轮、眼手和窗口拖动算法保持。

Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO220项及本轮差异检查通过。全量git diff --check提示其他范围app-catalog/AGENTS.md已有末尾空行，本轮未修改该文件。APK SHA-256为b45af3c88689f60b8451f16b0feb452893305b94112bf678abddd57bbef09425，install-linux.sh --configuration Debug --no-launch保留数据安装成功；环境与场景供给沿用当前Debug清单，不变更rootfs或发行配置。

未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重读设备build；G0～G6及Android Release状态保持。交用户用同一PICO键盘比较Full/Shared纵横双指滚动、短慢滑/长快滑、Linux速度设置、抬指不误点及滚动期间不换窗；Host惯性、附属层比例和最终速度一致性待头显确认，原速度问题不标已解决。

## Full Stage鼠标拖动显示节奏静态修订

2026-11-04，用户确认鼠标轨迹接近原生，但拖拽过程明显卡顿，而眼手拖拽流畅；用户判断更像鼠标处理而非渲染问题。本轮保留其轨迹认可，只定位鼠标调度，不改Surface、纹理队列或眼手算法，也未自行启动复现或采样性能。

静态确定上一版只有Move回调调用motion.point及写入Entity，按住阶段显示tick不推进跟随；SDK鼠标onDrag虽未提交轨迹，仍执行重复坐标转换、光标更新和遮挡失效。鼠标包与显示帧节奏不同会使窗口在没有新包的帧停住，符合本次现象；没有测量实际包率，不能宣称这是全部卡顿的唯一根因或全面排除呈现因素。

鼠标Move现只保存最新有效绝对位置，已有withFrameNanos显示循环逐帧推进同一.3跟随；同帧多包合并，输入间隙沿最后目标继续收敛，速度使用同一显示dt，不外推未知鼠标位置，也不向系统伪造Move事件。SDK鼠标onDrag在坐标转换/光标/遮挡失效前直接返回。松手前补交尚未消费的最后样本，取消丢弃待样本，暂停/最小化清理；滚轮先提交待样本再改深度。眼手、轨迹几何、跟随系数及释放速度衰减保持，具体边界见[鼠标依据](../../research/input/full-stage-mouse-native-motion.md)。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO210项及diff检查通过。最终APK SHA-256为43e87d490525471f1bbcd96596f5712d60aa0c2183b9c1986b26745e1157afc0，install-linux.sh --configuration Debug --no-launch已保留数据安装成功；沿用现有Debug本地供给和环境/场景清单，未改分发配置。

未启动/重启应用、运行Guest、开窗、注入、截图或执行主机/设备测试，没有重读设备build；G0～G6及Android Release状态保持。交用户手测连续横拖和斜拖的流畅度、按住急停、反向及快慢松手；确认已认可的轨迹不变、眼手仍流畅、滚轮后继续拖动正常。运行流畅度与Shared对照待复验，鼠标卡顿尚不标已解决；其余呈现恢复与正文滚动问题独立开放。

## Full Stage鼠标原生跟随与急停静态修订

2026-11-04，用户报告鼠标拖柄跟随、急停和轨迹僵硬，要求继续查系统算法。REA/IDA及ARM64/SDK字节码恢复与核对：WorldSpace公共底柄消费者只过滤POKE，不排除鼠标；未发现鼠标专用参数覆盖。已确认产品首包可能重复累计位移，以及raw只写pointer、SDK回调才提交target的双流耦合。来源、枚举降级边界、入口、Evidence及未闭合节奏见[鼠标依据](../../research/input/full-stage-mouse-native-motion.md)。

鼠标改为真实Move绝对点立即进入ModelSpatialDrag，SDK保留开始/结束/取消和消费，不叠同包delta；采用原生每事件.3跟随、PLANAR抓取锚点与角度权重，松手速度2～20m/s及逐显示帧.9衰减。不再调用产品55ms显示滤波、固定中心半径和时间slerp。真实零位移Move到达时可继续原生跟随，不按计时器伪造事件；滚轮保留显式产品远近调整和后续输入深度offset，不注入释放速度；手部径向适配及.45～8m产品边界保持。

Debug assembleDebug、checkModuleBoundaries与spatial-window-host:compileDebugUnitTestKotlin通过，新增首包/静止样本规格仅编译未执行；TODO210项及diff静态检查通过。最终APK SHA-256为08f7e774053ddb006a04253c231e7fb4622f7822427be55290cc7b5be7e3be8b，install-linux.sh --configuration Debug --no-launch已保留数据安装成功，沿用当前Debug本地供给及环境/场景清单，没有改资源分发或系统设置。

未启动/重启应用、运行Guest、开窗、注入、截图或执行主机/设备测试，没有重新读取设备build；G0～G6及Android Release状态保持。交用户手测首包不跳、连续横拖/反向/持续按住急停、慢停松手与快甩松手、滚轮后继续拖动及取消/最小化无残余滑动。SDK位置与native location3DGlobal逐包等价、急停后重复drag事件频率及真实Shared对照未证明，不能标故障已解决或原生1:1；原呈现恢复与滚动卡顿等问题独立保留。

## Full Stage滚轮与连续点击静态修订

2026-11-04，用户确认鼠标悬停开始有效，但滚轮仍未映射，应用中心普通点击多次后闪退；用户明确并非只点击一下，未提供固定最后一项或堆栈。本次仅按用户反馈记录改善与故障，不扩大为其它控件/注视/设备Gate已通过；Agent未自行启动复现、采集日志或运行测试。

静态确认Window入口没有ACTION_SCROLL，Linux独立被动输入只送移动而无滚动轴。现Window/Stage统一接收滚轮，Host向实际所属二维View发送真实ACTION_SCROLL并保留轴；Linux真实命中独立送WHEEL及frame，含捕获的原路径统一复用公共androidScrollToWayland。SDK scrollDelta横轴取原AXIS_HSCROLL、纵轴已取反，因此先还原再用项目公共转换，保持分数刻度及Shared的单位/方向；模型拖动与Guest捕获旁路Window运输，避免距离双调。无新目标的滚轮只用同一指针最后有效位置重求当前碰撞，不按优先级改派，不注入按钮或聚焦，详见[滚轮与清理分析](../../research/input/controls/routing.md#滚轮转发与连续点击的取消重入)。

连续点击审阅发现输入清理重入风险：旧cancel/leave先向View回调后才清状态，内层send又无条件清掉外层dispatching；回调若触发焦点/端点退役，可能再次处理旧事件。现先解除所属状态再回调，事件由取出它的操作在finally独占回收，leave用独立副本；Up在onClick前释放捕获，Enter回调已取消则不恢复旧hover，反馈节点退役后不invalidateDraw。未吞异常、未对应用名称特判，缺少堆栈仍不能确认这是本次实际闪退根因或宣称闪退已解决。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive及模式入口样式0错误/0警告，140个外部成员/45个公开类型访问核对及最终APK DEX标记通过，TODO和本轮diff通过。最终APK SHA-256为96a352848be4c29833182143f3b5e36711023d8d558061e968c99cd5d4ef5e43，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path和已安装APK摘要一致。未启动应用、Guest、开窗、输入注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：在应用中心列表/详情及内置文件列表上滚动，再检查Linux窗口纵向/横向滚轮和分数刻度；普通正文滚轮不改变窗口距离，按住底柄再滚轮只调整一次距离。原持续悬停、点击和菜单归属保持；在应用中心重复正常分类、详情返回及按钮操作，观察闪退是否再次出现。滚轮实效与连续点击稳定性仍待用户复验，P6-039及设备Gate开放。

## Full Stage系统底柄轨迹与松手惯性静态修订

2026-11-04，用户报告手势拖底柄的移动与惯性仍明显不同于Shared Space。依据用户指定20261001 OTA，已用REA/IDA及原ARM64指令定位WorldSpace的CaptionBar→DragComponent真实消费者；恢复每事件0.3跟随、PLANAR抓取锚点、空间角度权重，以及松手2m/s门槛、20m/s速度上限、逐显示帧0.9衰减和.01m/s停止值。输入稳定器与头部跟随未混作窗口惯性；来源摘要、函数地址、Evidence编号与未知范围见[固件依据](../../research/input/full-stage-native-motion.md)。

产品ModelSpatialDrag直接消费既有SDK拖动事件位置，不再从raw手部位置重建输入球面和重复施加增益；按真实平面抓取offset及当前scale定位root，输入回调立即写Entity。松手独立积分速度，不再用手势55ms显示差距冒充惯性；朝向按系统窗口组dragType=1的角度权重处理。鼠标继续原固定半径及55ms响应；产品.45～8m硬边界碰界停止，未照搬系统6/6.5m越界回归。取消、后台与最小化停止空间惯性并重置呈现时钟，不累计暂停时间。

最终Debug的assembleDebug、checkModuleBoundaries与spatial-window-host的compileDebugUnitTestKotlin通过，相关规格只编译未执行；TODO及diff静态检查通过。APK SHA-256为`8d0bdd0721ac53507ba528e2fb261be50ad44a1a52ba2f75564545cb43483801`，install-linux.sh --configuration Debug --no-launch已保留数据安装；有效供给为Debug静态资源缓存的三份已校验归档，目标环境清单261103。本轮未启动/重启应用、开窗、运行Guest、注入、截图或执行主机/设备测试；没有读取设备新固件build，原G0～G6及Release状态保持，Android Release不在本轮范围。

交用户手动确认：手势拖底柄横移和推拉是否接近Shared、慢拖与快甩后松手是否有对应停下/单向滑动、持续按住急停是否不回拉；从柄的不同位置抓取与远近缩放不应跳位，普通高度应保持较直立而高低角度逐渐仰俯。惯性中重新抓取应立即接管，取消/最小化/后台后恢复不应甩远，8m边界及鼠标固定半径继续有效。Stage输入轨迹配置、最终手感和实际帧率未证明，P6-039保持开放。

## Full Stage鼠标退出与持续状态静态修订

2026-11-04，用户明确复验上一版完全无改善：仍只有鼠标移动时有反馈，静止后无效果，点击可用。此前来源可观察性、指针归属和重复包保护没有解决问题，持续悬停保持失败/待修状态；Agent未自行启动复现或采集事件日志。

静态核对仍有同源HOVER_EXIT无条件leave的分支，缺失/退化空间样本也可被当作未命中；动画没有鼠标停留超时，所属纹理的动画提交与当前RenderNode保留路径本轮未修改。已将被动Exit改为核对该包的真实Stage射线：仍命中当前可见、可交互raster且位于自身范围内时保留状态，不发送Exit或清理接近位置；有效离开才退出，Exit不先进入新目标。无效/退化射线及无法投影的被动包保留最后有效状态，真实Window失焦会取消输入，隐藏/销毁/暂停等原清理继续保留。详情及未知边界见[持续悬停分析](../../research/input/controls/routing.md#鼠标停留状态与事件流归属)。

本轮没有合成空闲MOVE、固定刷新任务、全场输入盒、按帧碰撞查询或额外羽化计算；只在实际退出包及原有无目标被动包上查询已有碰撞体，反馈静止后靠持有的状态维持。未取得实际包序列，不能把静态分支称作已证明的唯一运行根因，也不能据代码表达的预期声称用户效果通过。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive与模式按钮样式0错误/0警告，140个外部成员/45个公开类型访问核对及最终APK DEX标记通过，TODO及本轮diff通过。最终APK SHA-256为7f0e0dff7c45effe16c05a629e3e52d9f3dae4a30b1c4b470aea358fc8c9838d，install-linux.sh --configuration Debug --no-launch已保留数据安装，pm path与安装包摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：鼠标停在首页按钮中心数秒应保持高亮，顶部导航静止停留后应展开；移到另一按钮、窗口空白或系统区域时原高亮应消退且不残留。再检查点击后停留、窗口隐藏/切页、原点击和拖缩，以及鼠标使用中不被注视抢占。实际效果仍未复验，P6-039与设备Gate开放。

## Full Stage鼠标球面与视线投影静态修订

2026-11-03，用户反馈第三方应用缩放原画面区缺灰色预览、鼠标横拖距离不断增加、距离尺寸缺补偿，以及聚焦后方A时前方分离B未羽化。用户当前禁止动态测试；本轮仅本地静态分析、修改、Debug构建和保留数据安装，未启动应用、运行测试或收集设备运行证据。

已改为固定半径的鼠标球面拖动及惯性投影；遮挡使用观察点射线与窗口平面的等价二维截面，羽化前方遮挡者，不要求物理相交；保守圆覆盖全部截面顶点。灰色缩放层前移并关闭深度测试，frameReady不能隐藏仍在进行的预览。距离尺寸为固定生成基准的平方根近似，固件最终函数未恢复，不宣称1:1；详细机制与静态调查见[修订说明](../../research/workspace/full-stage-orbit-projection.md)。

Debug构建、checkModuleBoundaries、39项JNI导出匹配及compileDebugUnitTestKotlin通过；新增8项回归规格只编译，未运行。SpatialUI样式0错误/0警告；最终APK SHA-256为`2c6386cfbd3e02ece7d914058f2d2ccebc7cd8ed1f3022001850b4efcf44c596`，install-linux.sh --configuration Debug --no-launch确认安装成功。实际鼠标/手势输入、灰色预览、遮挡图像及帧率均待用户手测，P6-039与完整Gate状态不因构建安装改变。

---

[前篇：窗口边框、距离与缩放角（2）](resize-2.md) · [后篇：鼠标跟随、惯性与滚动（2）](mouse-2.md)
