# 窗口边框、距离与缩放角（1）

[指针、射线与窗口拖动](README.md)

## Full底部拖动栏悬停展开回归静态修订

2026-11-05，P6-049。用户报告所有Full窗口底部细柄在鼠标接近时不再放大/展开。本会话提交aa7707f新增的标题备用组及逐帧绑定属于回归范围；此前只确认上传与绑定标记，没有取得底栏展开验收，不能用这些标记证明交互正常。

提交差异与此前保存状态显示：备用标题在绑定窗口时清空Source及framed，再等待新提交后绑定后续分区；已出现Title已绑定但始终未提交、左右分区未绑定的状态。原控制动画在chromeProgress>0时把细柄比例固定为1，同时titleDragReady为false又保留细柄并不显示标题，形成接近后仍只看到小条的回归路径。输入命中、首帧等待与实际显示没有被此前性能统计完整覆盖，静态责任范围明确，不把它扩写成所有设备状态已复现。

本批撤回标题备用组和跨帧补绑，删除ModelChromeAttachments；三个分区按实际ModelWindow在创建时固定owner与稳定key，保留每窗内容函数缓存，仅由成员/placed/minimized决定声明；不把chromeProgress读入根声明。ModelHostRaster.owner恢复不可变，移除清空Source/framed后重新分配owner的路径，保留真实提交、关闭隔离及两帧目标退役。Scene共享显示/控制Mesh、三套控制目标有界准备、所属标题订阅与窗口列表行隔离保留。可能重新承担正常标题宿主初次创建成本，本批优先恢复已要求的展开行为，不宣称新窗轻顿已解决。

Debug assembleDebug、checkModuleBoundaries及既有规格源码compileDebugUnitTestKotlin通过；未运行测试。实际PicoTheme入口及标题条定向样式检查通过，静态引用确认没有备用组、晚绑定或owner重分配残留。固定Debug SHA-256为a5e4a36391852198ac9340fab959097352c71f489c853d49f5ab7c9e4193af70，94240418字节，经install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据仅安装。本轮未启动应用、Guest、窗口或进行截图/输入/Trace，按用户停止实测要求保持运行未验证；鼠标接近展开及收回待用户自行确认，不再请求Agent复验，Release不在范围。此次修订独立提交，不改写aa7707f历史。

## Full Stage最远距离调整为15米静态修订

2026-11-05，P6-039。用户要求窗口最远距离由8米调整为15米。ModelWindowLimits.MAX_DISTANCE_M统一改为15f，鼠标拖动、按住移动柄滚轮调距、手势径向推拉、释放惯性、超限Placement首次恢复及距离尺寸补偿均沿已有公共上限生效；最小距离.45m、默认生成距离1.75m、固定基准距离尺寸曲线和现有切向惯性保持，未修改用户拖动条样式。既有外界碰撞测试的起点改用公共上限，避免仍在8米处测试外界；历史8米版本Trace结果保留，不作为15米版运行证据。

已完成Debug assembleDebug、checkModuleBoundaries、spatial-window-host的compileDebugUnitTestKotlin及TODO/diff静态检查；本轮只编译规格，不执行JVM或设备测试。固定Debug APK SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee，94165022字节。通过scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh；未自动启动、开窗、采Trace、注入输入或运行Guest，Android Release及G0～G6不在本轮范围。

Spatial SDK保持BOM6.1.9，无新增SDK接口或依赖；官方中文llms.txt本轮网络读取失败，复用已有版本匹配的项目实现及固件证据。本项是产品距离策略变更，不宣称系统原生上限为15米。运行未验证，交用户手动打开后确认鼠标、手势及柄上滚轮能越过原8米范围并到达15米；远处尺寸/命中同步、松手滑动自然且不超新边界，拉近后恢复原尺度。旧版重复拖动获验收不代替本版极远处或多窗/长稳验证。

## Full Stage重叠角标与拖动条优先静态修订

2026-11-05，P6-051。用户报告Full Space鼠标或视线接近多个下角缩放控件时同时高亮，且角标覆盖拖动条反馈；要求拖动条优先，以及从窗口A正文或附近进入重叠区域时只突出A。Agent仅静态分析、修改、Debug编译及保留数据安装，没有启动应用、Guest、开关窗口、注入输入、截图或运行主机/设备测试。

原实现逐窗口独立计算接近状态，角标遍历还会覆盖DRAG选择；现由ModelControlHover在Scene统一选择当前来源的一项控件，拖动条优先、重叠角标沿进入窗口归属保持，鼠标每个被接受的实际样本更新、获权注视沿现有显示帧更新。失选角标同帧清除视觉淡出残留并退出实际碰撞，拒绝失选角标迟到事件；按下即保留控件，已捕获拖缩不被其它接近目标抢占。移出、来源切换及生命周期清理短期ID状态，不记录位置轨迹。规则、官方依据和未验边界见[控制反馈设计](../../research/input/controls/routing.md#拖动条优先与重叠角标的进入归属)。

加载scripts/lib/linux-common.sh及Java代理后，bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain通过；git diff --check及python3 scripts/check_todos.py通过。最终Debug APK为SpatialStudio/app/build/outputs/apk/debug/app-debug.apk，SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee，经./scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功，未授权清数据或Release。有效供给仍为既有Debug本地testing及固定环境成品清单，本轮不改供给、Guest环境或软件包。

待用户手动启动：分别从A、B窗口内部移入同一重叠角标区，确认仅所进入窗口角标亮且操作一致；进入拖动条范围立即关闭全部角标高亮；移出再从另一窗口进入能重选，静止不跳选；缩放按下后越过其它窗口仍操作原窗；鼠标/眼手切换、最小化和关闭目标无残留，单窗左右角、原拖动及缩放后正文恢复保持。运行行为与性能未验证，原置顶层序及距离例外仍按既有待验范围交接，Android Release及G0～G6状态不变。

## Full Stage相邻缩放角静态交付

2026-11-22 用户反馈两个缩放角靠近但未重叠时，邻窗角伸入当前窗正文并在鼠标前往本窗角的途中抢高亮。已在公共仲裁加入角标近邻归属，覆盖普通和管理成员外框、附属翻译及透视调试窗。Debug 打包、回归规格源码编译及模块边界共 317 项 Gradle 任务通过，差异和 244 项 TODO 静态检查通过。Debug 主 APK 已保留数据仅安装，沿用本地 testing 供给和已固定环境清单。未运行单元测试或启动头显应用，Release 不在本轮范围。[实施 Plan](../../plans/desktop/frame/hit.md#相邻缩放角的鼠标归属)

待手测时布置两个实际热区未重叠的相邻缩放角，使 A 的角位于 B 正文内。从 B 正文越过 A 角并拖动 B，再从 A 侧进入验证 A 仍可拖动。用同样的路径复验自由窗、吸附组、环境成员与附属面板，核对离开邻域、原有重叠角标及捕获后的归属切换。

用户随后报告后一个方向仍失败。静态核对定位到局部退出采用邻窗正文归属，以及正文投影会裁掉已选中的角标碰撞。补充修订后，最终 Debug APK 已保留数据仅安装。回归规格源码、模块边界及静态检查通过，运行和上述双向手势待验证，Release 不在本轮范围。

2026-11-22 用户要求改由点击窗保持缩放角优先。依据其现场查看请求，只读采集一次当前空间视野，未见终端与 Mousepad，进程枚举无 SpatialStudio，临时画面已清理。随后 Debug、回归规格源码和模块边界共 317 项 Gradle 任务通过，差异和 244 项 TODO 静态检查通过，已保留数据仅安装。安装后未启动或注入鼠标，头显待核对点击 Mousepad、拖其右下角、直接点击终端切换，以及移出后恢复邻窗角。Release 不在本轮范围。[实施 Plan](../../plans/desktop/frame/hit.md#点击窗口后的缩放角归属)

## Full Stage底条统一动画与连续抓取静态修订

2026-11-05，P6-051。用户确认当前模式逻辑正确，但眼手展开动画不明显、整体过快，要求适当放慢，并确保细柄、过渡和展开后都可拖动。该确认限现有模式互斥行为，不扩大为置顶、其它模式或输入/恢复Gate通过；Agent没有自行复现或执行测试。

前版眼手展开为25ms指数响应，鼠标为55ms，静态存在两套速度；现统一ModelChromeMotion为320ms展开/200ms收起、三次缓出，离开550ms保持不变，没有新停留或点击门槛。原生按下即锁定当前值，HELD/拖动及底条按钮捕获期间暂停进度，松开/取消后从当前值续播，反向连续，模式退出/暂停重置旧时间线。模式通知和仅眼手获权注视门控完整保留，没有鼠标注视例外。

前版从细柄owner切到标题显示叶作为DRAG目标，首帧/低透明度及按下到正式拖动之间存在换目标路径；现只注册一个永久DRAG owner及其命中身份。细柄GPU叶和真实标题GPU显示叶均归该owner，只有视觉叶交叉淡入淡出；标题不再另建碰撞或二维输入，输入仍沿原ModelSpatialDrag。初始热区13×3.2cm，展开中央热区复用224dp标题物理尺寸，左右按钮互不重叠。按下冻结进度使捕获中热区不改，整个owner不设opacity=0或原生hover缩放；标题GPU帧未就绪时仍保留细柄视觉，不以空白输入盒代替可见内容。

ModelHostRaster标题显示叶使用永久owner父空间转换，排序仍用Stage绝对点；标题继承family透明度一次，避免与Pinned渐显叠乘。解绑先把显示叶移回Stage owner并禁用，再销毁ModelWindow根，避免组合延迟退役时访问已销毁子实体。UP、取消、失焦、最小化和销毁配对解除按下锁。现有共享PRoot、窗口身份、Guest呈现、羽化和模式来源保持。接口按锁定SDK6.1.9的[InteractableComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-interactable-component/index.html)及现有下角owner/视觉子叶模式核对，未引入新的私有SDK或系统调用；具体头显抓取仍待复验。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，41项JNI导出一致；定向样式检查0错误/0警告，TODO223项及diff静态校验通过。新增四项动画规格覆盖中间帧/时长、过渡按下冻结、收起抓取保持及反向/重置；只编译未执行。固定项目内Debug快照94027958字节，SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167，使用install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据仅安装，安装器返回INSTALL OK；沿用当前Debug本地testing供给。未启动应用/Guest/窗口、截图或运行主机/设备测试；Android Release和G0～G6状态不变。

用户手动复验：鼠标靠近及系统眼手注视时应看到相同、稍慢的展开/收起，模式互斥保持；分别在细柄、刚展开、展开一半和完全展开时按下并拖动，窗口应立即跟随，动画保持当时状态，松手后续播，不因目标替换丢失。检查连续按下/取消、失焦再回来、关闭/最小化恢复无冻结状态；左右按钮和标题拖动不冲突。实际帧动画、眼手/鼠标连续抓取及生命周期未验证。

## Full Stage注视底柄与置顶羽化隔离静态修订

2026-11-05，P6-051。用户确认鼠标接近底柄会展开，但手眼模式下眼睛看向底柄没有放大，并要求最小化改为下划线；置顶调整为完全脱离羽化，多个置顶窗按最近聚焦直接遮挡。该反馈不能据前版编译或安装记作注视通过。本轮没有自行复现、启动或采集设备数据。

静态确认底柄的chromeNear原已包含授权视线，但hoveredControl只消费鼠标，手眼来源缺少同一悬停放大状态；现二者统一消费当前来源位置。EyeTrackingProvider改用当前会话DataListener样本，逐显示帧按STARTED/SUPPORTED读取，暂停/失权/切换Pointer/退出解除监听并隔离迟到回调，不模拟鼠标或使用头部朝向。官方中文6.1的视线追踪和DataProvider页已联网核对：Full Space允许实时读取，但仍需要运行时授权且数据可用；不能承诺所有状态始终有有效眼睛数据。用户原来的注视故障是否完全来自悬停状态或数据启动路径仍待复验。

置顶family及全部附属成员从羽化/整窗半透明评估快照中排除，既不生成caster也不作为receiver。切换同步清除本组遮罩/整窗透明及其他成员对该来源的旧效果，扁平过渡保留来源family集合，防止过渡历史遗留；进行中的旧GPU结果按revision拒绝。显示与真实命中保留独立置顶层序，普通窗保持原羽化关系；多个置顶窗只按最近明确聚焦直接遮挡，取消后重新参与普通评估。机制与权限来源见[当前设计](../../research/workspace/immersive-workspace.md#底部标题条与置顶)。

最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，当前工作区41项JNI导出校验通过；定向SpatialUI样式0错误/0警告，TODO与diff静态校验通过。新增两项回归规格覆盖置顶内部焦点顺序与退出效果组时清除旧遮罩/取消渐变，只编译、不运行。工作区同期羽化JNI与GPU链路修改已一并编译，不据本轮构建扩大其运行或性能结论；没有绕过JNI检查。Android Release不在范围，原G0～G6及性能/稳定性状态不变。

最终Debug APK SHA-256为543d97f06b22c7b46ba94d255c0cf0ae386f573192cac1627f40a1dc464fb0e6，从本轮assembleDebug产物建立项目内固定快照，通过install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。有效应用供给沿用当前Debug本地testing配置；未启动应用、Guest或窗口，未截图、注入输入、清除数据或运行主机/设备测试。

待用户手动检查：最小化为单条横线；明确切回手眼输入且已授权后，仅看向底柄就展开/放大，移开后收起，鼠标操作不受眼睛扫视抢占；置顶窗及附件完整显示，既不被普通窗羽化也不令普通窗羽化；两个置顶窗交叠后，最后明确聚焦者直接显示在上方且命中一致，不产生羽化或整窗半透明；快速置顶/取消及过渡中切换没有旧遮罩残留，普通窗口原效果继续工作。

## Full Stage底部标题条与置顶静态交付

2026-11-05，P6-051。用户提供展开与未聚焦两张参考图，要求替换蓝色拖动按钮及两侧按钮。现为默认半透明浅灰细横条，当前鼠标或授权视线靠近后显示圆角浅灰标题条；中间真实窗口标题单行省略并保留原生拖动，左侧后退/最小化，右侧置顶/关闭。组件尺寸、动画、返回策略和输入边界见[设计与实现](../../research/workspace/immersive-workspace.md#底部标题条与置顶)。

统一family优先级加入置顶组，普通创建/激活保持低于置顶组；显示叶采用仍在观察点前的虚拟排序距离，原生碰撞及遮挡复用同一顺序，置顶标志纳入进程内Placement快照。操作条复用一个稳定AttachmentPanel及GPU栅格，隐藏后停用完整条的显示/碰撞，只保留细柄小热区；中央拖动与两侧按钮沿原来的两条输入路径处理，未使用回调重选目标。普通下两角缩放继续保留，热区与标题条分离。

项目Spatial SDK BOM6.1.9/SpatialUI1.2.5不变；本轮联网读取PICO官方中文6.1索引、空间悬停及透明度页面，复用已有目标设备输入/排序依据，没有采集新的设备运行证据。最终Debug assembleDebug、checkModuleBoundaries通过；三个相关Compose文件连同既有PicoTheme宿主的定向SpatialUI样式检查0错误/0警告，未提供设计JSON，因此未运行JSON视觉保真检查；沿用现有工作区色值，无新增全局主题。TODO及diff静态校验通过。没有执行单元测试、主机回归、smoke或设备实验。

最终普通Debug APK为SpatialStudio/app/build/outputs/apk/debug/app-debug.apk，SHA-256为6e1326b683cb2c5ea960bf48b95d61e5682582d9971f2d67a953dd1f3510bfd5；通过./scripts/install-linux.sh --configuration Debug --no-launch保留数据安装，安装器返回INSTALL OK。有效应用供给沿用当前Debug本地testing配置，环境/应用版本与本轮安装来源不因控件改动改变。未主动启动或重启应用、Guest或窗口，没有截图、输入注入、动态验证或数据清除。Android Release不在本轮范围，G0～G6及既有性能/稳定性状态不变。

待用户手动确认：默认细柄、靠近展开与离开收起；在当前鼠标/空间输入来源下分别确认悬停与授权注视，不应相互抢来源；长标题尾部省略、中央拖动和四个按钮命中不冲突；后退按应用声明导航、最小化从常驻列表恢复、关闭允许保存确认；Host与Linux窗口交叠时，置顶窗在新建或聚焦普通窗后仍显示在上层且输入一致，取消置顶恢复普通顺序；拖动、左右下角缩放及重建恢复保持。实际画面、眼动权限、命中、叠放与持续稳定仍待验证，P6-051保持进行中。

## Full Stage默认位置与尺寸静态修订

2026-11-04，用户报告Full Stage首页初始距离很远且大小不同于Shared，要求统一应用默认生成规则。已恢复指定OTA中普通无caller/placement/special窗口的生成链：沿当前真实HMD完整前向1.75m，初始朝向使用原生pitch/roll权重；初始物理宽高来自实际像素×基础像素米制比例×S(1.75)，Spatial SDK应用不另乘Android第三方普通应用的.8缩放。原制品摘要、地址、SDK公开转换与Evidence见[默认生成依据](../../research/workspace/full-stage-initial-placement.md)。

产品ModelWindowPlacement统一距离和初始倍率，既有identity owner下的公开convertPosition差分取得当前Stage基础米/px，避免硬编码机器比例；新应用保留各自逻辑尺寸/宽高比，不再全部1.2m宽。首页改为Shared WindowContainerSpecs.LAUNCHER的880×600dp并同步上下界，移除1200/760分母；不再混用旧首页的scale/像素密度，普通已摆放窗口继续恢复。未取得真实位姿前禁用root，首页就绪仍关联真实可见GPU首帧，没有增加源PICO窗口、计时假就绪或动态复现。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，新增规格仅编译未执行；TODO207项及diff静态检查通过。最终APK SHA-256为3859a4dee266327a4cfc650f247394893b99177dcd2976be35242b3fd885f0f1。install-linux.sh --configuration Debug --no-launch在30秒内未发现ADB设备而失败，随后同项目adb-linux.sh devices -l仍为空；本版尚未安装，待连接后继续保留数据仅安装，不卸载或清数据。

未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重新读取设备build；G0～G6及Android Release状态保持。恢复连接并安装后交用户手动对照：首页初始距离和880×600dp布局、不同应用初始尺寸及比例、抬头/低头进入时的落点、拖远拉回的尺寸连续性和已摆放普通窗恢复。系统caller相邻排布、实际C/默认距离覆盖值、绝对头显标定及性能未证明，P6-039保持进行中。

## Full Stage手势推拉径向静态修订

2026-11-04，用户报告距离尺寸补偿后推拉更费力，最近到最远需要反复抬手，Shared Space较省力。已记录为P6-039未解决用户反馈；没有自行启动复现。源码/SDK没有把窗口scale除入dragAmount的路径，REA/IDA恢复按ClientSceneMarker分发的两套输入轨迹及其默认：球面距离项1+4r、速度约1.88～2；线性距离项1+2r，速度项另有配置且逐轴计算。当前设备实体枚举和运行属性未读取，不能据此断言Stage没有增益或根因已完全确认；制品摘要、地址及Evidence见[径向依据](../../research/input/full-stage-native-motion.md#推拉费力的径向修订)。

产品新增ModelSpatialDepth，用公开InputDevicePose的手位置、HMD局部(0,-.02,+.08)m参考点和恢复的adaptive filter独立积分球面径向，替换SDK事件原半径，继续使用SDK角向和WorldSpace下游抓取锚点/0.3跟随/松手惯性，避免重复增益。初始尺度、距离尺寸曲线与8m上限保持；跟踪缺失冻结半径，恢复及迟到首样本重新建基准，不积分空档。完整球面角向参考帧、启动死区、事件/显示帧节奏及运行属性未闭合，不标原生全链路一致。

最终Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin通过，新增规格仅编译未执行；TODO/diff静态检查通过。APK SHA-256为`e4ba4c38449700153d019159afb2de9c535175a26bdac513797b9a3ebed381a2`，install-linux.sh --configuration Debug --no-launch已保留数据仅安装成功；有效供给沿用三份已校验Debug静态资源缓存，目标环境清单261103。未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重读设备固件build；G0～G6及Android Release状态保持。

交用户手动检查：从近处向远处一次舒适推手的覆盖范围，再连续拉回及反向调整；慢推与快速推拉是否可控、停手和松手惯性是否合适；远近尺寸是否保持预期，反复抓取及手跟踪恢复是否跳位。原推拉费力问题、Shared手感对照及性能均待复验，P6-039保持进行中。

## Full Stage原生距离尺寸曲线静态修订

2026-11-04，用户报告窗口拖远后比Shared Space小很多。本轮REA/IDA静态恢复WorldSpace的WindowContainerRoot::calculateDynamicScale：S(d)=(.8×max(d,.5)+.1)/C，普通平面AUTOMATIC在创建时解析为DynamicScale；C默认约.839且可覆盖。已核对距离到root倍率写入链，现有远拖入口没有漏调用，原平方根补偿强度不足；原始制品摘要、函数地址、Evidence及模式解析见[距离尺寸依据](../../research/workspace/full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)。

ModelDistanceScale改为同一曲线相对生成基准的比值，正系数C相消；保留已有初始尺寸、用户手动缩放与8m产品上限，.45～.5m尺寸保持原生平台段。手势、释放惯性与鼠标滚轮继续共用root统一倍率，正文/附件/Host栅格/输入及遮挡继承同一世界变换，不重配buffer或把倍率折入基础pixelsPerMeter；重复抓取不重设基准，不累积放大。

最终Debug的assembleDebug、checkModuleBoundaries与spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO与diff检查通过。APK SHA-256为`96a352848be4c29833182143f3b5e36711023d8d558061e968c99cd5d4ef5e43`，install-linux.sh --configuration Debug --no-launch保留数据仅安装成功；有效供给沿用三份已校验Debug静态资源缓存，目标环境清单261103。未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，也未重读设备固件build；G0～G6及Release状态保持，Android Release不在范围。

待用户手测：近/中/远拖动是否按Shared Space程度保留尺寸、拉回及反复抓取是否恢复原尺度、用户手动缩放后再推拉是否保留选择、Linux与Host正文/控件的尺寸及命中是否同步。距离关系与默认模式已静态恢复，绝对物理标定、实际视角、运行属性和性能未证明；P6-039及原故障继续开放。

---

[前篇：平移、调距与手势切换](movement.md) · [后篇：窗口边框、距离与缩放角（2）](resize-2.md)
