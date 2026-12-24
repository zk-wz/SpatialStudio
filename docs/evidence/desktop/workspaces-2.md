# 布局入口、选择与工作区实验（2）

[桌面引擎、窗口管理与导航](README.md)

## Full Stage首页与控制面板透明静态修订

用户随后再次复验失败，只有拖动条可见、正文仍透明；当前处理见[呈现路径恢复](../scene/comparison.md#full-stage持续透明与呈现路径恢复)，本节构建安装不构成故障通过。

2026-11-04，用户报告进入沉浸后首页面板和控制面板均完全透明，询问是否由前轮流畅度改动导致。按公共Host呈现回归处理，前版未通过用户复验；不归因于环境选择、用户数据或Guest应用，也不将其它会话的首帧日志视为本版显示成功。本轮没有启动/重启应用、取图、采集日志或执行动态测试。

静态核对发现前轮ModelUiSourceView通过super.dispatchDraw捕获内部整个Compose View根；匹配SpatialUI1.2.5构造会调用PICO的setIsAndroidComposeView标记。普通离屏renderer消费这一View根与先前业务GraphicsLayer捕获不同，且已有source_recorded/gpu_committed只能证明遍历和提交，不能证明实际正文已捕获或最终像素可见。捕获层级差异确定，PICO标记是否为全部透明的唯一原因未由动态像素证明，见[当前捕获边界](../../research/graphics/frames/timing.md#回归处理)。

现由自有源直接调用内部已布局View的公开draw，在业务边界用持久GraphicsLayer.record/drawLayer捕获并回放内容，绕过父drawChild记录空间View根。确认本次源的正文捕获回调已发生后才发布源帧，继续核对尺寸/revision/ticket与真实GPU提交；该回调门控不伪装成非透明像素检测。所属源失效、Stage时钟合并、持久source/output及效果/正文分离继续保留。修改统一覆盖首页、常驻控制面板及其它Host UI，没有按应用特判、清数据、改退出通路或增加窗口。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行；含主题入口的本轮UI样式检查0错误/2条Main既有生命周期提示。包含新增捕获lambda的静态JVM核对224个外部成员/84个类型，最终APK依赖DEX访问标记通过，TODO和diff静态检查通过。固定项目内Debug快照87548642字节，SHA-256为34c98acdda47ca4b4e563c0bf3bda147b5393be0f5ceedd4a655c71162967190；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致，没有自动启动。

交用户手动检查：进入Full后首页和常驻控制面板是否恢复可见，退出再进入是否正常；恢复后确认应用中心滚轮、导航持续hover及窗口羽化仍能更新。原透明故障、最终像素和性能均待用户复验，P6-039保持进行中；没有新读取设备build，G0～G6与Android Release维持原证据。

## 沉浸工作区交互故障与常驻窗口列表

2026-11-02，用户在上一轮安装的Debug中反馈：首页无法鼠标点击，拖动和缩放无效，首页/应用中心/设置导航未显示；要求拖动柄旁直接提供最小化/关闭，并提供不可关闭的恢复列表。这是用户实际反馈，不将上一轮编译成功或旧Demo成功当作本版运行通过。当前仅静态定位，尚未证明具体运行根因，不执行启动、输入注入、截图或其它测试。

静态发现原生AttachmentPanel被自建CollisionComponent/InteractableComponent覆盖，原生内容使用自适应尺寸而模型按预期像素尺寸缩放，附属面板的测量尺寸也只在SDK回调中读取。上述做法有输入路由、可见区域及挂载更新不一致的风险；尚未证明哪一项是目标设备故障的运行根因。依据同版官方面板挂载说明，当前改为明确像素尺寸/居中对齐、正文填满实际缓冲，并在Compose中捕获各窗几何、最小化状态和附属面板测量尺寸，再驱动挂载更新。未测量完成的附属面板停用命中，禁止作为透明占位参与交互。

原生Host界面由SDK处理真实点击，正文只观察按下以激活所属模型，不生成映射点击；Stage空间指针只监听自有Linux内容碰撞，拖缩识别器只监听可见柄/下角。移除Host面板自建碰撞及透明多边形裁切，保留自然不透明面板和SDK输入，不再声称Host已完成精确遮挡/软羽化；Linux平面仍保留原两步位置映射及局部遮罩。管理正文固定显示六项导航，管理缩放下限复用主窗口最小可用尺寸；这些修改仍需复验原故障。

每窗（含管理窗）在蓝柄两侧各有一个独立小面板，分别最小化和正常关闭，未铺跨过柄或角标的透明操作条。常驻窗口列表直接归Stage owner所有，不属于可关闭/最小化的ModelWindow；列表能重新打开主窗口、进入真实应用中心及恢复/激活运行窗口。真正关闭的Linux应用遵守正常关闭及保存提示语义，从列表中的应用中心重新启动，不保存失效WindowId伪装恢复。最小化保留Host正文组合状态并停用原生面板，关闭才解除挂载；移除焦点窗先清理焦点及输入，列表在所有模型窗关闭后仍保留。

最终Debug的assembleDebug及checkModuleBoundaries通过（283项，13项执行）；新增沉浸组件样式检查0错误/0警告，TODO203项及diff空白检查通过。扩展扫描Main/ManagementPage时仍有既有的管理页border规则1错误及15项状态收集建议，已对照Git基线确认，不作为本轮全量样式通过。APK SHA-256为00525557f510806c42e6943d957ed50314892a50762dbc5198e23ebd932c73be；已由Debug/no-launch入口保留数据安装，部署摘要核对一致。未启动应用、运行Guest、测试或截图，原故障及新增按钮/恢复列表行为仍待用户手测，Android Release不在本轮范围。

## 沉浸工作区组件静态构建与仅安装

2026-11-02，按用户本轮要求由Demo进入正式组件实现；目标为PICO Swan/OS6.2.0、Android16/API36，工程BOM6.1.9。当前会话没有授权Agent测试，因此本轮只静态分析、Debug编译打包、模块/样式检查与仅安装，不启动应用、Guest或探针，不截图、不执行单元测试/smoke/设备测试；旧Demo确认不继承为新版功能通过。

主窗口提供Shared/沉浸切换及明确的销毁窗口确认；默认Shared不变，确认后关闭原Linux实例/Host窗口并等待注册表清空，再切换Stage与主入口。Full直接持有LinuxGPU目标与输入，管理面板也使用同一ModelWindow；下方仅拖动柄和左右下角圆角L形缩放指示，侧栏提供功能操作。Stage重建先退役旧呈现器再接受新Surface，关闭幂等，后台释放输入；实体行为仍待手测。

局部遮挡采用头显投影后的实际凸交集，Linux最终GPU blit执行窄范围alpha羽化，最大12mm且不超过18像素；同一交集的可见补集生成薄凸碰撞片。Host精确裁切和命中覆盖曾进入首版，但用户报告交互故障后已移除，当前不承诺Host同等软羽化；最新限制见上方交互故障记录。所有路径通过版本1、稳定WindowId、Surface handle和尺寸约束传输，不记录姿态/正文。实际光学遮挡、注视角标、隐藏区穿透、动态resize映射与性能均未验证。

文件管理正文从原Activity提取为FileManagerBody，两种模式共用业务；Host媒体复用原解码控制器/正文，翻译/图片及通用Augment、确认框、文件弹层和提示已有模型挂载。应用中心沿用正式目录与启动业务。常用挂载能力已编译不等于系统IME、截图工具及全部复杂弹窗已迁移验收；完整待测清单见[组件说明](../../research/workspace/immersive-workspace.md#8-本轮检查与用户手测)。

受控场景工作流run-e9188cea-7020-4ff4-8db3-3d099f49d614的源码与assembleDebug构建模块完成，但总交付Gate因direct_linux_models/reusable_components缺少行为验收证据而blocked；没有降低原验收要求或为通过Gate启动测试。另按项目入口完成Debug构建和checkModuleBoundaries，JNI导出/签名/资产等构建必需校验通过；新增UI样式静态检查0错误0警告。工作流状态不作为安装阻碍，也不把构建成功改写为功能通过。

收尾版本补充Stage旧呈现器先退役、就绪后才允许主入口交接及幂等清理，媒体源失效显示错误而不在组合时抛出异常，并补齐Back/平台返回去重、父窗弹层优先关闭及冻结能力策略。最终按项目入口assembleDebug和checkModuleBoundaries再次通过，APK SHA-256为1a5db55898dc0e7b0be7e56bec7df98b5df3e7709a3e03e7e9e1129ff070c900；新增UI样式静态检查0错误0警告。已通过install-linux.sh的Debug/no-launch入口保留数据安装，随后仅为确认部署读取已安装APK摘要，与上述最终产物一致；没有启动应用或确认运行效果，Release、完整G0～G6及Git提交/push不在本轮范围。

## Full Space首页与控制面板固定初始位置静态交付

2026-11-17用户报告首页/控制面板随进入Full瞬间头部朝向生成，要求固定为水平正视场景前方进入时的初始位置。静态确认两者共用ModelWindow.placeInFrontOfViewer，控制窗另可恢复旧变换；没有自行启动复现。按[产品§2.1](../../design/desktop/experience/first-run.md#21-full-space入场与导航)及[Plan§38](../../plans/desktop/management/stacking.md#38-full-space首页与控制面板固定初始位置)，ModelWindow.placeInitially改为两面板消费同一environmentEyeHeight与固定场景轴：首页中心(0,h,−1.75)m、控制中心(−0.9,h,−1.75)m，朝向复用原生求解但参照固定正视方向；旧变换不恢复，像素密度及尺寸路径保持。初建和逐帧补放统一入口，主动呼回仍走当前用户，普通应用的默认头向/已有位置恢复保持。无新增校验或拒绝条件。

工程Spatial BOM6.1.9，未找到项目.pico-env.json，本轮未使用pico-cli、knowledge MCP、Editor或模拟器。中文llms与容器页联网读取失败，采用[官方6.1.9 TransformComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)确认父局部米制变换，沿现有identity场景owner和环境眼高；不改变Stage、场景自身坐标或首次真实追踪/真实纹理就绪条件。

Debug assemble和checkModuleBoundaries通过，315项任务（11执行、304复用）；放置源码0违规、四项启发提示，人工核对本次不涉及包络容纳或前景细节深度补偿，未为提示增加防御校验。APK为99877917字节，SHA-256为20af768ed066c9f38624036112dbfc4a7a08a4ad731ffeaec2460322c17146f5；通过项目install-linux入口以Debug、保留数据、--no-launch仅安装成功，沿用既有本地testing供给。未启动/重启应用或Guest、运行主机/设备测试、注入、截图、卸载、清数据，Release不在本轮范围；无提交/push，不提升Gate。

待用户手测：正视/左右转头/抬低头进入再回场景正前方，两面板位置和旋转相同；手动移动后退出重进恢复固定初始位置，入场后转头不带动面板；拖缩和明确呼回控制面板仍正常，同一Stage换景不重置。只完成源码/构建/部署，原反馈的运行效果待验证。

同日用户复验要求两面板更远且向两侧分开，初始位置已调为首页(0.35,h,−2.25)m、控制面板(−1.2,h,−2.25)m；相对上一版两者深度增加0.5m、首页右移0.35m、控制面板再左移0.3m。只改唯一初始偏移，眼高/物理尺寸及原生朝向求解保持，普通应用/主动呼回不变，无校验变更。Debug assemble与模块边界315项任务通过（9执行、306复用），244项TODO及差异静态通过；最终APK为99885861字节、SHA-256 b979ffafa65cf9321b674cda1fe8f4e37df7aee923444a75304f628d915703f1，已保留数据--no-launch仅安装成功。未启动应用或执行测试，当前试用位置的距离/间距/可读性待用户手动确认，Release不在范围，无提交或push。

---

[前篇：布局入口、选择与工作区实验（1）](workspaces.md) · [后篇：聚焦窗口与主位切换](focus.md)
