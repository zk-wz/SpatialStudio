# 真实成员、可见性与拖动（1）

[桌面引擎、窗口管理与导航](README.md)

## 无界与聚焦正文显隐恢复缺陷

### 用户事实与只读观察

2026-11-08，用户报告进入无界与聚焦后完全看不到窗口，并出现预览准备失败或缺帧类提示，原始文案未保留。该报告作为真实失败，不重放旧版本确认；窗口管理器其它设计仍暂停，只调查本次阻断问题。

读取既有Debug状态与私有滚动日志，未启动、切换模式、操作窗口、截图、注入输入或运行Guest。快照为FOCUS，转换IDLE且failure为空，活动Guest实例prepared/contentFrame均为true；但Stage当前presentationReady=false、跟踪STOPPED/NOT_IN_FULL_SPACE，根实体关闭不能单独证明原故障原因。冻结缓存/在途数均为0，也不能据此认定GPU捕获失败。现有日志未保留对应转换或冻结失败，不能恢复用户所见提示的准确原因。

### 源码结论与最小修正

确定缺陷位于ModelWindow.applyBodyExposure：正文曝光变为NONE时关闭plane/preview/cursor并退役租约，恢复为可见曝光时却只重新登记租约，未恢复plane.enabled。ShellSceneController的正文曝光会随预览角色及实际可见性变化；ModelWindow.tick在无resize、待退役target或尺寸请求时提前返回，不会为静止窗口补开平面，只有新内容帧或尺寸事务可能偶然将它恢复。因此“内容已就绪”与“实际平面仍关闭”可以并存；这是源码确定缺陷，但尚未证明用户本次所有提示都由它引起。

修正只在曝光变化回可见时，根据既有contentAlpha及Host/Guest真实帧事实恢复平面并更新预览，继续复用原Surface与已提交内容。没有伪造首帧、放宽revision/handle/尺寸认证、删除失败提示、强制Guest重绘或增加逐帧轮询、拷贝和离屏资源。

核对相关生产链：Host光栅恢复曝光会requestFrame，其draw在NONE判断前观察redraw状态；native Surface重绑由WindowModel产生Mapped/Remapped，再调用render_current，不依赖下一次Guest主动damage。以上为源码核对，不替代设备像素证据，未据此修改其它生产路径。

### 实际交付与未证明项

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

Debug构建、窗口测试源码编译、模块边界及42项JNI导出检查通过，未执行测试。最终APK96012930字节、SHA-256 `3f5060d0cf60357cb8aaf553f18e4908b823b1ac32acf404f0253340f67876f8`，经既有Windows ADB桥调用项目安装助手，allow_data_reset=false/start=false，设备base摘要一致。未启动或重启应用、未重开Full、未清数据；Release、模拟器、动态测试及G0～G6均不在本轮范围。不为本次真实GPU/生命周期故障另开模拟器，模拟器截图不能证明目标设备路径。

原故障保持待验证：用户手动进入无界/聚焦，确认活动窗口正文可见，静止窗口经过预览返回或离开/恢复后不必操作应用才能重新显示；若原缺帧提示仍在，应按发生时的准确文案和对应转换状态继续定位，不能把本修订写成全部故障已解决。其它窗口管理体验不恢复旧Plan范围。

## 自由窗外壳与无界多窗可用性审计

### 用户失败事实与调查边界

2026-11-08，用户在本轮手动测试中报告：自由foot终端反复缩放、移动后底栏中段黑缺、不能拖动且边缘不再出现；发现态边线/点阵及发光模糊，沿边出现“弱强弱强弱”而非两端弱中间强；无界整体拖动条同样模糊且与唯一正面窗口不平行；预览只有模糊边框/文字，要求固定纯点阵背景、无网格线/注视高亮、清楚的灰色目标面；旧终端加入无反馈，新终端加入后Firefox消失。无变化与看不到窗口是用户事实，“因此没有首帧”是待核实解释，不能直接当根因。用户只测无界，聚焦仅检查共享代码风险，不补其运行结论。

本轮由主代理亲自审计，未派Scout、Sonic或审计代理；未修改运行代码、运行测试、构建或安装，未启动应用/模拟器、切模式、操作用户窗口、截图、注入输入或运行Guest。只经既有Windows ADB桥读取当前Debug快照、既有Kotlin/native滚动日志、设置中的桌面配置存在性及已装APK摘要；仍为96012930字节、SHA-256 `3f5060d0cf60357cb8aaf553f18e4908b823b1ac32acf404f0253340f67876f8`，Spatial BOM6.1.9。其它桌面重设计继续暂停，不把旧Plan重新当成实施授权。

### 只读设备事实

快照为TILED、revision3、转换IDLE/id10/failure为空；同一工作区有29格与40格两列，各一名20格高成员，viewportX为1.7779854727354496。原管理成员仍为OPEN/非用户最小化，但已无呈现实例；新foot终端为管理成员、已有真实内容，旧foot终端仍为自由窗、已有真实内容。两终端逻辑/内容尺寸匹配，revision分别49/49、7/7，未残留输入捕获。Stage当前presentationReady=false、跟踪STOPPED/NOT_IN_FULL_SPACE；暂停后的根实体、底栏不可见与标题就绪值不能还原此前故障瞬间。

native既有日志中，旧foot终端六次Surface接入后，下一条非effect_only的frame_presented分别在26、12、24、11、10、17ms后出现；当前正文也为prepared/contentFrame=true。这只证明native曾提交，不证明Host回执、实际控件或头显像素正确，但不支持“终端从未取得正文帧”的归因。既有日志没有保留该次无反馈操作的桌面命令及拒绝状态，不能从当前IDLE推导当时没触发、被拒绝或准备失败中的哪一种。

原管理成员在加入第二窗后仍留在拓扑，native先有正常提交，随后收到Host的visibility_level=0并发生surface_detached；未见这个业务窗口被关闭的对应证据。当前没有PREVIEW组件/边缘卡，原成员也不在resident集合，说明仅确认注册表“不丢ID”不足以保证用户仍看得到它。

### 按责任层的审计结论

1. **自由终端外壳：直接触发点仍待定位，不能标已解决。** ModelWindow的内容认证、ShellComponents的输入曝光、ShellWindowFrame的命中开关与ModelHostRaster的显示父节点互相牵连。TITLE光栅经bind挂到dragHandleEntity下面，窗口未就绪且已无捕获时，WINDOW_HANDLE变为VISUAL_ONLY，frame.setExposure会关闭该命中父实体；左右动作光栅不走同一父节点。由此存在“只关闭输入却连标题画面一起关闭”的结构风险，与中段缺损相符，但本轮没有故障瞬间的父实体/像素证据，因果保持[INFERENCE]。

2. **控制图层就绪标准不一致。** ModelControlVisual.render在syncAndDraw后直接drawn=true，不检查返回状态，也没有真实frame commit回执；该值通过dragHandlePrepared进入handleReady。ModelHostRaster.Target则等待真实commit后才promote/framed，两条路径对“prepared”的定义不同。提交返回不能独自证明控件像素已可用；这是源码风险，不把它直接认作本次黑缺已证明的原因，也不以更宽松布尔门控修复。

3. **缩放失败结束状态不完整。** ModelWindow在8秒失败分支恢复committedGeometry并将运动推进到淡入，但pendingTarget只会在真实frameReady或实例关闭时退役；只要新帧始终不来，pendingTarget仍阻止canResize/currentContentPrepared/下一次prepareDesktopSize。外层可以回到IDLE而内容准备仍被旧请求占住。此为确定代码路径；当前快照已就绪且没有对应超时证据，不能声称用户这次必然经过该分支。修订需统一真实目标所有权和可观察失败状态，不能伪造旧帧认证、强制重绘、自动反向resize或无声重试。

4. **边线/点阵清晰度：采样不足确定，多段明暗的全部成因未证明。** ModelControlTarget固定64×64，边缘扩大到0.282857m仍用64个长轴像素；6.4mm点阵光斑仅约1.448像素，0.33比例亮芯仅约0.478像素，格距约5.818像素。把更大的激活范围塞进同一低分辨率纹理后，亮芯落入亚像素采样。ModelControlPaint还对闭合轮廓叠加多档宽描边和halo，扩大光晕不能修复亮芯采样。源码纵向包络是两端渐隐、中部平台，没有主动定义两个亮峰；最终“弱强弱强弱”仍需实际像素区分采样、遮罩与叠绘贡献，不能假报已从渐变常量解释全部现象。

5. **发光不是全场Bloom，修正不能靠加模糊。** 当前是有界平面上的GPU录制、多档描边和缓存径向渐变，状态/遮罩未改变时ModelControlVisual不重新提交；没有全屏后处理或3D灯光。共享区域拖动条也使用该64×64目标，30cm长轴每纹素约4.6875mm，强制把整个胶囊设为GLOW_CORNER，普通发现态已经叠宽描边。应分清清晰主体、中心亮芯和低频光晕，按实际物理足迹分配有界采样，不能只把所有目标升成大纹理、每点建Entity或声称已获性能收益。本轮未采性能/GPU耗时。

6. **无界共享拖动条角度：两套计算不一致确定。** ShellRegionPresentation.sync用成员投影角点求left/right/bottom，但最终desired直接使用plan.reference；成员在ShellCurvedViewport.project中另外按曲面位置计算yaw/pitch。单成员仍可能因最小滚动和标题包络偏移不位于局部零点，控制条没有采用同一阅读方向，故不保证平行；聚焦共享该区域呈现代码，但不能凭此称聚焦已经实测同样失败。修正应明确共享控制面的几何参考与所属可见工作集，而不是每帧追头或逐应用加角度补偿。

7. **预览画面与要求不符是实现事实。** GhostCardBody只画透明底上的轮廓与文字，无灰色目标面、无点阵背景；shellDesktopCardPixels把长边上限512同时用于整个槽位及文字，没有区分低清任务缩略图和必须清晰的候选标识。窗口resize的既有占位反而用独立灰色Unlit平面，不能把“已有灰色resize占位”写成“管理预览已完成”。用户新要求为固定纯点阵、无网格线/注视高亮、清晰边界/文字及有面积的灰色目标，不在本次调查中擅自实现新桌面方案，也不承诺真实背景模糊已经实现。

8. **加入新窗使旧窗消失：主因链路不是缺首帧。** Join显式reveal新成员；ShellTilingLayout.reproject只保留完整包络通过外层角度检查的投影，ShellCurvedViewport把任一角超55°的成员排除；publish随后隐藏/停放非interactive成员。shellDesktopCardSpecs又只从已投影条目中生成边缘卡，被整窗剔除的近邻连带回卡也没有。原成员确实被Host退呈现且没有可见卡，和这条链一致；列表里仍有记录不能代替可见交接。

### 源码数值演算与未证明项

设备设置schema为1且没有shell.desktop，按当前codec取默认距离1.75m、横向曲率1、纵向0.35。依快照29/40格列宽、20格高度和实际viewportX，使用源码公式在无额外附件包络假设下离线演算：旧成员最外角约57.693°，越过55°外层界；新成员最外角约32.000°，恰好进入舒适域。新成员相对reference还带约−7.270°yaw与1.715°pitch，而共享抓手仍用reference朝向。此为有明示假设的[INFERENCE]计算，不是运行项目用例、PICO实际像素、HMD姿态回放或设备Gate。

修正优先顺序：先把自由窗口真实内容/尺寸事务、控件显示、输入捕获和真实控件commit的责任分清，避免一个resize/就绪失败撤掉整个外壳；再修可见集变化与有界带回入口的闭合，加入新窗不得无声消灭旧成员的可见存在；然后统一控制面朝向与候选预览语义；最后在主体保持清晰的前提下调整单峰渐隐、亮芯和光晕。保持真实尺寸、原GPU主路径、有限驻留和唯一输入/位姿所有者，不用放宽55°、强塞两窗、暗中缩正文或保活全部后台Surface当临时解法。是否让这两个大窗口同时完整展开属于用户尚待提供的整体布局方案，不能静默替用户决定。

本轮只完成调查与证据归档，没有新APK或“已修复”结论，不要求用户重跑旧验收矩阵。自由终端失控的现场触发、原加入操作未提交的原因、多段明暗的最终像素及聚焦模式实际影响仍未证明；后续修订必须针对这些边界，不再以单个显隐补丁或构建成功替代端到端结果。

## 自由外壳与无界可用性修复交付

### 范围与实现

2026-11-08，用户在前述审计后明确要求“请执行修复并commit”。本轮只修这组缺陷，整体窗口管理器新方案继续暂停；架构、尺寸事务、算法与最终代码由主代理审定，Sonic只承担合并后的平面视觉实现工作包，不另开审计代理。沿用Spatial BOM6.1.9、Android16/arm64和单PRoot/Smithay/GPU主路径，未升级SDK或另开模拟器。

自由窗口：尺寸超时保留FAILED及最后已提交画面，不再以旧frame伪造IDLE；显式新resize/prepare精确退役失败候选并重新认证真实附着目标，同尺寸失败也须重新准备。自由外壳的已提交几何与正文新帧分离，永久DRAG父节点在VISUAL_ONLY保留TITLE显示，只撤命中租约；modal及进行中的交接仍约束输入。控制叶改认真实HardwareRenderer commit，Surface失效可诊断，丢帧交原Stage后续绘制，不添后台重试循环。

无界呈现：正文仍按原完整包络及安全边界裁剪，左右最近隐藏成员按卡片自身小包络独立生成带回入口，更多远端成员仍从索引访问；不删除ID、暗缩正文、放宽55°或唤醒整批后台Surface。共享条改用中央可见成员阅读方向及完整可见包络，单成员法向应一致；整组移动仍保持原固定参考的平移语义。

绘制：边线使用开放单中心线与单峰渐隐，固定点阵保留相位，发现态沿用原亮度/halo，确认抓握再扩域增亮；主体/亮芯与光晕分开，胶囊不再套角标宽描边。目标按形状有界取样，注视点不一并升采样。候选有固定纯点阵背景、灰色半透明目标面、内缩完整描边及独立清晰标签预算；背景由缓存AGSL一次绘制，正确预乘alpha，无网格线/注视高亮/输入/逐点Entity。灰面只是现有resize占位的近似，不是真实背景模糊；更高取样不算性能改善证据。

API依据：[Android RuntimeShader（API33起）](https://developer.android.com/reference/android/graphics/RuntimeShader)要求透明输出为预乘alpha，绘制使用现有Android硬件Canvas路径。PICO官方中文llms入口本轮返回首页HTML、备用入口为空，未据此作新的平台能力结论；区域位姿与生命周期复用仓库锁定版本及既有真机合同，不把构建当新SDK能力证明。

### 实际静态交付

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
python3 scripts/check_todos.py
```

最终Debug构建成功，窗口与app回归源码编译、模块边界、42项JNI导出及235项TODO格式检查通过，最终UI样式检查0错误/0警告。回归源码覆盖FAILED后新票据、自由外壳/正文门控、同尺寸失败重新准备、单成员共享朝向及29/40格成员整窗被裁剪后仍有带回卡；只编译，未运行任何测试，不计入历史测试通过数。

最终APK96035950字节，SHA-256 `abb161d1abd9f8e1631598dc7029da3d03c108fef7ba9022f9b6ddc5af5caded`；经既有Windows ADB桥调用项目安装助手，`allow_data_reset=false/start=false`，未清数据，设备base摘要与成品一致。仅确认安装结果，没有启动/重启应用、切模式、打开或关闭窗口、输入、截图、运行Guest或初始化rootfs；Release、模拟器与G0～G6不在本轮范围。保留无关子模块修改，不push。

### 待用户验证与停止线

原故障仍标待验证，不把上述修订写成现场触发已证实或端到端通过。最小手动复验：自由终端缩放后再移动，标题中段、细柄、边框及动作仍可用；Firefox与终端先后加入同一无界工作区，旧成员有实际正文或明确带回卡且可恢复；单成员共享条与正文平行；候选灰面/点阵/标签及边线/固定点阵清晰、两端弱中间强、确认pinch后进一步增亮扩域。聚焦共享路径也需按实际使用确认，不附整套新窗口矩阵。

原自由外壳失控的瞬时触发、旧终端加入无反馈的准确拒绝原因、多段明暗最终光学来源、真实手势成功率、动画、驻留内存和帧成本尚未证明；再次失败按准确提示和发生时状态继续定位，不以宽松就绪、自动补偿或新增PRoot会话掩盖。

## 无界初始朝向抓拖与全窗展开修复

### 用户事实与只读调查

2026-11-09，用户明确要求直接解决：Firefox首次从自由窗进入无界后不面对当前人位，共享拖动条样式/朝向不对；人换位后再次抓拖不随原生规则转向；foot自身菜单加入报首帧类失败，而改从桌面选择可加入；加入后只剩一个正文、另一个被改成带回入口。用户明确否定当前工作区主动隐藏正文的设计，要求所有成员展开。网络已由用户解决，本轮不追加网络排查、初始化、清数据或环境改造。

本轮主代理亲自审计架构、几何、输入、Wayland反馈和资源所有权，未开审计/实现子代理。只读取现存JSONL和一次`model_workspace_state`，不重放用户操作；快照是SHARED/FREEFORM、revision0、无窗口/成员、转换IDLE，不能用它否定此前故障。Android日志没有桌面准备事务的失败细节，但native日志保留了下述真实尺寸反馈链。

2026-11-08T13:57:00.540Z，终端`win-12b56468-3bcc-49bc-91bc-18340885a1e0`收到configure serial11，逻辑目标1253×761；00.588Z提交同serial的合法取整geometry1248×759，前一geometry1270×781。该提交被记成`client_geometry_resize_requested`，Android随后记录`client_geometry_resize_dispatched`的物理目标1560×949；00.926Z又发serial12，把宿主目标改成1248×759。原目标对应FBO1566×951，反向请求后改成1560×949。13:57:13.757Z另一次configure serial13重新请求1253×761。原生每次Surface接入后都有GPU提交，终端相关首次提交约10ms；这些是GPU呈现事件，不能直接认证Kotlin目标Surface的新内容已就绪。

这确认了尺寸反馈覆盖链：客户端响应宿主configure时取整，被误判成自主改变窗口大小，反向重建宿主目标，桌面仍等原目标的真实帧。源码`client_geometry_resize`在前后geometry相同时不再回报，也解释了重复操作可能不再触发这条反馈；“两个入口本身使用不同准备规则”未被证明。旧事务具体失败阶段和提示未保留，不能补造当时的Kotlin状态，但不再把原生已有帧说成完全没有出帧。

协议依据：[Wayland官方stable xdg-shell](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/raw/main/stable/xdg-shell/xdg-shell.xml)的`xdg_toplevel.configure`尺寸为建议值，客户端以`ack_configure`关联响应，不保证字节级等于提示尺寸。保留真实geometry与宿主目标的不同责任，不能按应用名特判、强迫客户端假报尺寸或放宽Surface认证。PICO侧复用[官方空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)的坐标/输入合同与既有[原生运动研究](../../research/input/full-stage-mouse-native-motion.md)；BOM仍为6.1.9，官方中文索引覆盖OS6.1，不升级SDK或宣称新固件能力。

### 修订范围与真实边界

- 初次管理转换读取当前有效追踪采样，单次规划只采一个参考；无界主要成员明确居中，候选与确认共用原参考。新增现有工作区成员不重置参考。自由窗和区域抓取都复用原生朝向算法及当前追踪缓存，确认抓取即更新朝向，位置跟随、惯性和距离补偿参数不重写。
- 区域抓取通过现有DIRECT租约把成员和工作参考作同一刚体变换；不是仅平移，也不让每个成员各自追头。距离边界相对当前观察位置，取消/拒绝恢复原批次；释放重定位不再附带另一次画布导航。普通头动不搬桌面。
- 共享胶囊视觉为18cm×2.2cm，复用正常清晰抓手画法与256×64目标，原30cm×6cm命中容错保留；不改边缘发现态、固定格点或抓握增强基准。
- 当前无界工作区全部非用户最小化成员投影为正常正文和输入，不因32°/55°视域改成预览或停放。曲面保持逻辑x/y间隔、前向深度渐近有界，不绕回或丢掉远列；精确完整包络碰撞前增加保守范围扫描。移除无界EDGE卡、旧行邻域索引及专属资源/调用；后台工作区和聚焦任务架、用户最小化、真实约束仍保留。
- Wayland `ResizeFeedback`记录待应用的configure响应：旧serial不消费待响应状态，首个应用当前serial的root提交照常更新真实geometry，但不反向改变宿主目标；后续同serial的真实自主尺寸变化仍允许。渲染就绪的旧serial隔离不变，未延长超时、伪造frameReady、自动回滚或更改Guest渲染路径。
- `desktop_content_preparation`与`desktop_transition_repair`记录事务ID、目标/实际尺寸、生产源、待附着/活动端点状态、revision及明确失败分支；只在请求/失败/晚帧修复边界写入，不逐帧刷日志，不记录正文、位姿或原始Surface句柄。Debug只读状态增加同类诊断字段，accepted仍不等于完成。

当前工作区完整展开意味着其实际正文资源随活动成员增加；后台冷状态仍复用索引并按原保护规则回收。没有本轮设备帧成本、内存或热样本，不把去掉隐藏或增加采样说成性能改善。

### 静态检查与安装

```bash
source scripts/lib/linux-common.sh && cargo check --manifest-path native/Cargo.toml -p window-model --tests --offline
rustfmt --check native/crates/window-model/src/resize_feedback.rs
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

上述检查通过：Rust协议回归源码编译、Debug/arm64原生与Kotlin、窗口/app回归源码编译、模块边界及42项JNI导出通过，测试没有执行。首次构建发现后台工作区的文案还引用旧带回资源，已迁到现有“显示”文案，后续完整Debug构建成功；未通过恢复废弃EDGE路径消除编译错误。

Debug APK91432481字节，SHA-256 `9890cb61acf335f52a48b9e75ba72e13add8d0e71c44af409f70e1e9c592b40d`；通过既有Windows ADB桥及项目安装助手，以`allow_data_reset=false/start=false`保留数据安装，设备base摘要一致。安装后未启动应用界面、切模式、开关窗口、输入、截图或运行Guest/测试；没有Release、模拟器或新G0～G6验收。保留用户无关子模块和其它既有修改，不push。

### 待用户手动复验

1. 从当前人位把Firefox转为无界，正文和细抓手面对自己且平行；换位置再次确认抓拖，整组连续转向，松手无回跳，普通转头不搬桌面。
2. 从foot自身菜单加入当前工作区，再从桌面内选择其它窗口加入；均完成真实帧交接，Firefox和终端同时保留正文，不再用带回卡替代其中一窗。失败时保留准确提示和本轮事务诊断，不清数据重试。
3. 明确最小化、恢复及切换工作区保持原意图；按实际使用检查自由窗和聚焦共享抓取路径，不附整套开窗矩阵。

原故障在最终成品上的操作结果、共享条光学清晰度、真实手势成功率及性能仍待用户确认。代码修订、原生日志与构建/安装不是端到端故障已解决的证据。

---

[前篇：整理菜单、交互反馈与可用性审计](usability.md) · [后篇：真实成员、可见性与拖动（2）](reorder-2.md)
