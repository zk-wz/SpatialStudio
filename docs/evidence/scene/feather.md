# 羽化遮罩、投影与碰撞

[沉浸空间的绘制与层序](README.md)

## Full Stage首次羽化准备静态修订

2026-11-05，P6-045/P6-048/P6-049。用户报告少数新窗口第一次羽化轻微停顿，随后顺滑；此前连续羽化修复的验收保持。本次曾允许一次信息收集，尚未执行采集即按用户最新要求取消，改为静态排查和实施；没有采集动态日志、启动/重启应用、开窗、注入、截图或运行主机/设备测试。

已加入Scene共享最多16个未分配碰撞备用叶，每空闲显示帧补1个；分配后保持同一成员身份直至销毁，不跨主体回收UUID；超容量仍完整精确拆分。占用shader按renderer复用；共享遮罩四个真实GPU pass按空闲请求逐步准备，使用evaluation同一个在途Job与原fence，真实结果优先发布，实际caster覆写scratch时重置未完成准备。已有真实caster结果直接持有其图像，不重复准备；额外持有最多一张256×224 FP16图像，Scene关闭释放。

Host保留原业务GraphicsLayer和现有显示目标，每目标最多3次真实中性saveLayer/DstOut合成及3种常用程序准备。中性投影z恒0，擦除量恒0；已真实提交首帧、可见、无待绘制且无实际羽化时才提交，同一目标只允许一个准备commit在途。所有录制/提交/退役仍在Main，不发业务onCommit、不改变appliedEffect或内容就绪，不新增Surface/窗口。捕获、拖动、惯性、缩放、标题条或羽化过渡、暂停/切换期间停止追加，准备失败停止可选准备，正常效果走原路径。Linux HB导入保留线程已current的同一EGLContext及Surface，未持有时才用原pbuffer；真实图像代际缓存和GL状态恢复保持。完整约束见[首用分析与实现](../../research/graphics/feather/changes.md#新窗口首次羽化的初始化成本)。

SDK BOM保持6.1.9、Android16/API36、arm64；复用匹配SDK Main约束、Android HardwareRenderer/RuntimeShader官方说明以及固定Smithay0.7源码，未新增SDK或协议。羽化触发、优先级、精确投影、轮廓、扩边/模糊核和720ms过渡未改，两个Debug对照窗口仍只手动打开。

Debug assembleDebug、checkModuleBoundaries、窗口compileDebugUnitTestKotlin通过，规格只编译未执行；本轮Rust文件rustfmt与TODO/diff检查通过，41项JNI导出一致，APK签名及新增实现标记检查通过。全workspace格式检查曾被其它会话handlers.rs格式差异挡住，未改写该文件。最终固定项目内Debug快照94122038字节，SHA-256为5d35449768325d35858488ef676586a8c1e7ec704149785dac3f71ae2183524f，通过install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据安装成功，安装器返回INSTALL OK；沿用当前Debug本地testing供给，未改rootfs、补丁清单或签名方式。

这是静态交付，首次停顿的耗时占比和实际改善未量测，不能标故障已解决或全部首帧无停顿。请用户比较新建后第一次羽化、同窗后续羽化、关闭再开另一窗口的首用；检查羽化仍快速响应、整组形状与过渡保持，以及切换/关闭后无残留。用户立即拖动、备用未补齐、罕见多来源程序及新HB导入仍可能需要首次工作，不通过冻结输入或减少遮挡精度掩盖。未重新读取设备build，Android Release和G0～G6状态保持。

## Full Stage羽化动态定位与命中池修复

用户验收：2026-11-05，用户在最新版本实测后明确确认“现在确实不再卡顿了”。本轮报告的首页/控制面板交叠羽化及周期性长停顿已获用户确认修复；该反馈不扩展为全部附件、Linux、多窗口或长稳性能Gate通过，也不独自解释入口HMD就绪超时。

2026-11-05，P6-045/P6-049。用户确认目标为主Debug包及当前PICO Swan、单次30秒Perfetto，并明确授权自主修复与动态运行；复现为拖动首页在其它区域顺滑，一出现控制面板羽化即卡顿。首个修订后用户继续报告一段顺滑、一段卡顿，故按新证据追加最小回放；未启动应用矩阵或两个Demo。设备B3110、Android16/API36、OS6.2.0 build20261030112520；SDK6.1.9/SpatialUI1.2.5，Debug/testing及单PRoot/Smithay/GPU主路径保持，无环境包事务或清数据，Release及G0～G6不在本轮。

原30秒真实用户操作Trace中，616次ss.hit.mesh_upload累计4084.068ms、峰14.955ms，其中约3753.448ms为Sleeping。759278686376ns锚点处于29.958ms主帧，初始同步Binder事务0.049ms、服务reply0.018ms已返回，Main随后Sleeping13.981ms，下一Runtime空间帧回调App Binder线程才唤醒；支持应用同步等待资源完成，不证明服务端拥堵、CPU多边形运算或GPU模糊为唯一原因。Host同步提交原累计780.890ms，异步遮罩评估不能与Main耗时直接相加。

命中修复：保留原投影、优先级、差集和四分之一像素签名，将剩余凸片三角化后按最长边高精确分为直角三角形；Scene只创建一次六顶点凸三棱柱，成员复用碰撞叶池，边界变动只写正缩放/旋转/平移。输入只将实际命中叶归一到自己的注册主体，不跨窗口改派，不暂停命中或降频。2项JVM测试涵盖2000组随机面积/边界和退化输入；真机初轮回放294次主体射线零差错，运行期Mesh上传已消失。

周期性停顿修复：池化版仍测到约16ms重组及28～33msmeasure/layout/draw。将chromeVisible变为派生布尔后，工作区重组降至9次，但显隐切换仍有74～91ms帧；进一步从ModelWindowLayout移除显隐观察，固定挂载标题条的可见性在Stage tick内更新，再同步可见叶/真实命中，逐帧opacity和原动画保持。最终30秒回放2158个呈现回调，861帧存在控制面板mask/previousMask，522次窗口主体射线检查零差错，错误计数0；Main depth0帧2154个，平均6.420ms、峰24.237ms，7帧超过72Hz约13.89ms预算。运行期Mesh上传及整工作区composition提交均为0；Recomposer常规回调最大0.353ms，无原显隐周期的70～90ms长帧。此为本轮机制复验，不是所有实体操作或所有负载无卡顿的保证。

最终最长24.237ms帧中Stage tick4.642ms、hit tick1.571ms，SDK Choreographer#endSpatialFrame19.022ms，其中Main Sleeping18.379ms后由Runtime Spatial_Main唤醒；该帧没有同窗Binder长事务，不能将此额外等待写为模糊GPU瓶颈。最终6次GC SuspendAll累计0.117ms、峰0.051ms，不足解释原长停顿；后台遮罩评估峰69.818ms仍可形成迟滞，P6-048/050继续开放。gpu_slice为空，没有逐pass GPU执行闭环；Runtime派生GPU平均时间不能替代此证据。

构建与安装：assembleDebug、checkModuleBoundaries、2项几何测试及静态检查通过，最终性能采样核心版Debug APK SHA-256为ea96a625a30ba2bd8647ab0609985f2642817e5b821da1310b7f390e7ac3f525，以install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装，采样后设备base.apk摘要一致；当前进程限定日志未见ERROR。随后按本轮明确授权正常启动、从首页与确认框进入Full，复用两个现有面板进行固定30秒鼠标目标/释放惯性回放并恢复原变换，不创建Linux/第三方窗口；池化首轮曾有用户额外打开的Host窗口共存，后两轮只有两面板，故总体数字不作等负载收益百分比。每秒主体射线审核本身有诊断负载，回放不是实体鼠标或手势自动验收。

采集及分析命令类别：经项目adb-linux.sh的pico-cli perf trace record --duration 30 --pbtx default、pico-cli perf trace load/query、本包Debug状态及有界回放入口；全部本轮证据位于项目忽略目录tmp/session-output-20261105-013347，含原Trace、每条SQL/JSON、分专题及HTML报告。CLI日志缓冲及后台perfetto客户端生命周期曾导致两次协调未启动回放，相应Trace明确只记静止、不算通过；最终同进程启动采样/回放，并由六个ss.probe.phase实证覆盖。空间截图含无关远程桌面正文，检查后删除，不分享或入库。临时设备截图精确清理，所有回放已结束并恢复位置。

最后交付只追加Debug回放收尾释放引用：结束时只保留JSON元数据，释放旧Scene/Activity引用，并跳过已注销窗口的变换恢复；渲染和输入修复不变。Debug/模块/2项几何测试及静态检查再次通过，94,010,970字节APK SHA-256为d7d629215c23846ff7e0bb00de26eff63a063363ec932e041c7836f4aeadc555，已保留数据--no-launch安装。该最终版本正常入口复查遇到HMDTrackingProvider PENDING/SUPPORTED且无样本，8秒后回到Shared，未进入回放；只读设备为Awake/亮屏，尚不能证明实际佩戴或追踪链路就绪，已询问用户并停止原样重试。性能采样结果属于上述同渲染核心版本，不能把最后Debug收尾版的入口复查写为通过；不使用零初始姿态或降低就绪门槛绕过。

调试入口独立复核：Debug Provider仍受既有DUMP保护，不进Release；固定30秒只选择现有首页/控制面板，不接受任意位姿、文件正文或窗口创建，只有显式请求才启动，无启动钩子，保留元数据及射线计数。作为后续同场景回归入口维护，常规安装不触发。Trace标记只在Android Trace启用时生效，名称固定，不写逐帧磁盘日志；入口追踪诊断最多4次元数据，不记录头/眼位姿。入口曾因hmd_sample超过8秒超时，后续同诊断版一次正常约3.9秒进入；不据此宣称日志导致或已永久修复追踪就绪问题。

后续验收：原羽化卡顿已获用户确认修复；附件、手势、多窗口及长稳继续待验，羽化范围/显隐曲线与指针实际平面仍遵守原契约。本轮确认应用侧两条长停顿机制，尚有少量SDK帧尾等待与后台遮罩新鲜度成本，不把有限回放写为完全达到原生Shared。

## Full Stage置顶投影排序与标题拖动静态修订

2026-11-05，P6-051。用户确认当前置顶羽化隔离符合预期并要求保留，但双置顶窗A/B中聚焦并拖动A后，释放仍被B覆盖；要求交叠换序有渐隐渐显。另报告展开底条只能鼠标拖动、眼手无法拖动，以及首页点击顶部导航切页会让底条短暂展开。以上为用户实际反馈，Agent未自行复现或采集设备数据，前版对应项目不能记为通过。

静态核对SDK6.1.9官方排序API与[既有固件证据](../../research/environment/full-stage-environment-layering.md)：排序先沿sortingForward投影，前版以欧氏距离抵消偏置在离轴拖动时不成立。现仅对置顶叶使用当前HMD前向投影抵消原深度，按同一持久优先级分配正投影槽及子层偏置，所有参考保留在观察点前，真实位姿不变；捕获期间拒绝其它窗迟到激活，正常释放后保留被拖动窗口的激活顺序。该数学问题是确定的静态差异，但用户设备层序故障是否全部来自它仍需原操作复验。官方[SortAsUIElementComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)只承诺偏置及直接实体作用域，不据此宣称所有运行时排序已验证。

置顶隔离合同保留。新前景与原前景窗口投影相交时，新增220ms平滑渐显，从15%至完整，重叠处旧前景贡献随新前景透明度平滑淡出；旧窗自身保持完整，不让未交叠部分闪退或最终保持半透明。非交叠和同一已置顶前景重复聚焦不触发，进行中的反向切换不重置该窗进度，隐藏/取消置顶/退出清理。进度共用于Linux正文/控件根和Host真实显示叶，仅写已有opacity，不回到羽化组、不生成新遮罩或重新呈现Guest。15%起点用于保持眼手目标仍可见，参数及实际观感待用户确认。

展开条改为左88dp、标题224dp、右88dp三个稳定附着面板，视觉拼成原400×48dp圆角条。原细柄在完全展开时opacity为0，原生眼手选择与鼠标物理命中并不等价；现由标题的真实可见GPU实体注册原生DRAG，排除二维ModelUiInput运输，直接复用原ModelSpatialDrag，左右按钮使用互不重叠的原生命中范围。标题真实GPU首帧就绪后停用细柄热区；若已从细柄开始抓取，保持它的视觉、实体和命中至释放，再允许展开，不在手势中更换目标。没有新建WindowContainer或全场输入盒。

底条展开保持原来把所属窗口任意UI捕获都计入，首页顶部导航按下即可触发；现只接受底条自身按钮捕获或真正窗口拖动，正文、导航及缩放角不承担展开触发。鼠标接近位置只由真实进入/移动/滚动更新，按下/释放不覆写，以免局部点击样本被当成新空间位置。授权视线及鼠标来源互斥、权限和生命周期保持。

最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，当前41项JNI导出一致；定向SpatialUI样式0错误/0警告，TODO与diff静态校验通过。新增四项规格覆盖离轴拖动投影深度、头显轴/正深度、重复聚焦动效及隐藏清理，只编译不执行。未运行主机/设备测试、启动应用或开窗；Android Release及G0～G6不在本轮验证范围。

最终Debug APK SHA-256为a8c3e12b2b20bf0e84adccecaa47b02a6a0b89d4831342c6f18204a6bd5166bf，由本轮assembleDebug产物固定快照，通过install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。应用供给沿用当前Debug本地testing配置；未清除数据或改变用户环境，不把编译/安装成功记为层序或眼手问题已解决。

用户手动复验仅需本轮受影响路径：两个置顶窗交叠，分别点击/拖动A和B至离轴位置再释放，最近操作窗应保持在前，输入目标与显示一致；切换时旧前景平滑让位、新前景渐显，快速反向切换不闪跳，原羽化隔离保持。分别用眼手及鼠标抓住展开标题，确认移动/推拉/释放与按钮互不冲突；从细柄抓取也不应中断。首页顶部导航连续切页、点击正文及窗口缩放不应再无故撑开底条，真正靠近底条仍正常展开。实际效果、输入及持续稳定待用户确认。

## Full Stage羽化链路分离与共享轮廓静态交付

用户随后实测反馈羽化卡顿仍未解决；该批优化不得记为性能通过，用户本次运行成品完整摘要及分段耗时未提供。进一步静态判断与优先级见[瓶颈排序](../../research/graphics/feather/pipeline.md#用户复验后的瓶颈排序)，没有新设备采集或Agent复验。

2026-11-05，用户要求实施[全链路审查](../../research/graphics/feather/README.md)中的渲染组织改造。Host保持原Compose宿主和真实正文drawWithContent，Stage效果帧复用GraphicsLayer，最终节点录制前合并最新请求，整体alpha由可见叶opacity承担。Linux使用v5共享caster代际/FP16 HB/行主序投影矩阵，Native跨接收者及新旧态复用EGLImage，常见路径省去接收mask烘焙；当前/旧态每侧超过三个来源时仍完整GPU聚合为identity样本，不丢来源。补来源租约和等价描述释放，防止缓存退役关闭仍需发送的HB。

Stage在推进遮挡后统一发送本帧效果；Calloop控制消息本批只安排一次idle，合并每窗口最新状态呈现，纯效果不等待独立16ms维护timer。Guest frame callback、后台节流、真实内容FBO及首帧/尺寸确认语义保持；命中几何、触发阈值、扩边、模糊核与过渡曲线未改。直接投影去掉一次接收栅格的重采样，细微边缘数值差异未验。四pass真实fence、整批GPU关系发布及整窗输出仍存在；最终Stage ShaderGraph纯GPU遮罩接入未闭合，未承诺达到原生流畅度。

已通过Debug assemble、checkModuleBoundaries、窗口模块规格源码编译、定向Rust格式和diff检查；JNI导出完整性由APK构建检查。GLSL100正文/无alpha/调试/外部纹理四种实际shader变体经Khronos glslang16.2.0静态编译通过，没有创建GPU上下文或运行绘制。成品90,729,571字节，SHA-256为af4c688185dcf357a5714f3f0fd7ecaea199768d3942b476e968fbb2159e3779；以install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装，返回INSTALL OK，未启动、重启、截图、注入或执行主机/设备测试。Release与G0～G6不在本轮验证范围。

待用户手测：在控制面板手动打开两个动画对照窗，分别拖动Host/Linux使羽化持续变化，观察拖动响应与正文动画；切换前后优先级核对生成/消失过渡、整体透明与实际鼠标平面；检查首页及播放器正文/附件、暂停后的静止内容和滚轮/悬停；按正常使用需要检查多来源、缩放/最小化恢复及退出重进，不要求短时批量开窗。用户确认该批未解决原卡顿；实际像素、时序及持续稳定仍未补证。

## Full Stage羽化模糊合并采样静态交付

2026-11-05，P6-048。用户确认程序复用版仍存在卡顿，要求进一步处理。本批静态核对6.1.9文档：static mesh不宜动态物体，但convex mesh创建本身也昂贵，因此未实施逐帧多个凸体替换或其它碰撞表示改造；命中代码保持。当前独立修改GPU纵横模糊采样，保留上一批程序owner复用与全量输入绑定，算法依据及边界见[采样优化](../../research/graphics/full-stage-feather-update-optimization.md#等价模糊采样)。

原43点对称R核及22个系数字面值逐字保持，半径21、纵横两个pass、横向pow(R,2.5)及256×224 FP16输出保持。同侧相邻两点以权重和及加权位置进行一次线性采样；中心及±21尾项独立，两点都在纹理内才合并，否则逐点零填充。非边界像素每方向的采样调用从43次减为23次，减少的是调用与算术，不代表底层纹素读取、带宽或帧耗时减少同样比例；浮点/FP16插值舍入不保证逐位相同。扩边仍NEAREST，只有模糊输入LINEAR。

G深度在源轮廓与十二方向扩边保留；当前全部可见接收者只读取模糊图.r，Linux接收raster也先由ModelMaskShader构造，故两个模糊pass不再进行未被消费的G加权/计数。这只适用于本项目现有链路，不是原生系统深度通道删除结论。ModelMaskShader全类、扩边、GPU draw/fence/引用计数与关闭代码对照一致；ModelOcclusion、ModelHitPlanes、ModelControlVisual及ModelOcclusionProjection与提交基线逐字一致，优先级、触发、淡入淡出、刷新预算、输入实体和拖动逻辑均未更改。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过；新增43点系数重建及224/256长度边缘/脉冲/密集信号回归规格仅编译，未执行。实际Kotlin生成的纵/横shader均通过主机Skia144.1 RuntimeEffect静态编译，无GPU执行或图片生成；这不能替代目标Android驱动编译及像素确认。APK DEX确认新pairAt程序且无自动开窗钩子，环境清单与负载排除校验通过。APK为87772210字节，SHA-256为fc27c3d36dba47c345a836ed8a1649a1e59845ec85a0c176000a56c72d5ed59a，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未主动启动应用、Guest或窗口，未注入输入、截图、采集运行日志或执行动态/主机测试，Android Release不在范围。用户手动从控制面板开对照窗，连续交叠拖动并切换焦点，确认原整窗半透明、局部羽化范围/渐变保持，尤其遮挡移至纹理四边与角落时无亮边或范围跳变；再比较拖动流畅度和羽化响应。主线程网格创建、GPU完成往返和长期稳定仍开放，不能以静态采样减少宣称原卡顿已解决。

## Full Stage羽化接收程序独立复用静态交付

2026-11-04，P6-043。已按用户要求将本会话基线提交568f079并推送origin/master，随后继续羽化优化；用户最新反馈为羽化刷新及交叠拖动仍远低于Shared流畅度。当前不恢复旧组合优化，只在ModelContourRenderer内按实际receiver key复用ModelMaskShader，并为过渡快照保留独立owner；沿用其既有最多8种程序缓存，按prune及关闭释放。此次后续改动保持未提交。

每次调用仍完整绑定所有纹理、矩阵及size/erase/blend。静态逐字核对ModelMaskShader整类、caster、filter/fence与扩边/模糊生成代码保持；ModelOcclusion、ModelHitPlanes、ModelControlVisual、ModelOcclusionProjection与推送基线一致。未改优先级、关系、触发阈值、渐变、范围、刷新预算、命中表示、图像所有权或GPU完成依赖，未增加线程；细节见[当前优化范围](../../research/graphics/full-stage-feather-update-optimization.md)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；APK环境清单与负载排除校验通过，静态DEX确认接收程序缓存存在、自动开窗钩子及旧独立fence线程不存在。APK为87750450字节，SHA-256为b41d5cbd38e224255fbb0c69b908f3584ce7d14f01f346f38758ab9b6a252475，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功；未主动启动、开窗、注入输入、截图、采样或执行动态/主机测试，Release不在范围。

实际效果保持、快速交叠响应及持续稳定待用户手测，不以源码等价或构建成功证明运行通过。用户可从控制面板手动开Host/Linux对照窗，按原方式形成/移除遮挡及切换焦点，先确认整窗透明、局部羽化和生成/消失动画保持，再比较拖动时响应。该项只减少重复程序创建，主线程部分命中网格及GPU多pass等待仍是下一步重点，尚未量化各项占比，原卡顿不关闭。

## Full Stage遮挡羽化更新优化静态交付

2026-11-04，P6-039及P6-043/044/045/048。用户确认放大后的Host/Linux对照动画及普通拖动流畅，但交叠羽化变化卡顿；本轮组合优化版随后获用户明确反馈“所有的羽化和遮挡效果全部都消失了”。这是用户原操作结果，优化失败，不能根据编译或静态数学比对记录为效果保持、性能改善或故障解决；细节与后续边界见[遮挡更新优化](../../research/graphics/full-stage-feather-update-optimization.md)。

已撤回ModelContourMask、ModelOcclusion、ModelHitPlanes及ModelControlVisual的本轮优化，逐字恢复到修改前保存的源码快照。撤回内容包括新增shader/绑定缓存、评估跳过及投影复用、矩形命中快路、控制叶绘制复用和独立CPU fence等待线程；其它窗口、环境和对照应用改动保留。组合改动中的具体失效环节尚未静态确认，不将某一项写成唯一根因。原主体优先级、投影、整窗渐隐与局部轮廓羽化均沿恢复前基线；运行显示仍需用户确认，原卡顿继续开放。

恢复版普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行规格测试；APK环境清单与负载排除校验通过。固定交付APK为87749498字节，SHA-256为5c9806a469c29c3b360e1507d2ebb04d95603e694964c743c2a954c0e24fc005；通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。未主动启动应用、Guest或窗口，未注入输入、采集画面/运行日志或执行主机/设备测试，Android Release不在范围。

用户手动启动并重复原遮挡操作，先确认整窗半透明及局部羽化重新出现、生成/消失动画和优先级切换恢复，再确认高优先级窗口显示与鼠标平面一致。确认恢复前不叠加后续性能改造；后续每次只改一类可独立撤回的机制并交用户确认。源码恢复、构建与安装不等于原故障已通过复验，P6-039和专项任务保持开放。

---

[前篇：三窗显存、提交与局部更新（2）](cost-2.md) · [后篇：对照窗口、模型与帧管线](comparison.md)
