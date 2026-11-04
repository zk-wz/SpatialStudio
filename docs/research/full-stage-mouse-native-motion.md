# Full Stage鼠标底柄跟随与急停

> 更新：2026-11-04；P6-039；静态恢复和Debug构建交付，运行及Shared对照仍待用户测试。

用户报告鼠标拖动底柄的跟随、急停和轨迹僵硬，要求继续找系统算法依据。本轮从既有指定OTA的WorldSpace和客户端输入库追鼠标是否被底柄消费者排除，不把手势参数无条件套给鼠标，也不凭手感调整55ms常数；没有自行启动或测试。

WorldSpace.apk SHA-256为c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa，libworldspace.so为b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda；同OTA Runtime APK的libspatial_client.so为3b9d0ef669ae91f46ff9af5f39155d11e3899eb272462e85d910faab26563448，来源身份沿用[默认生成依据](full-stage-initial-placement.md)。REA的IDA provider恢复onDragging/onDragEnd，并以ARM64指令和SDK6.1.9字节码核对。

## 系统路径与默认

WorldSpaceSession.handleInputEvent 0x40a5ec在0x40a804拉取Scene.pullSpatialDragEvents，在0x40a88c构造DragEvent，经0x40a980送NodeManager.onInputEvent。DragComponent的begin/dragging/end在0x3a64d4/0x3a7e28/0x3a92ac均只过滤interactionKind==2。native客户端0xbb76c0表与0x5933e0/0x595f04按值索引的消费者共同确认：NONE=0、DIRECT_PINCH=1、POKE=2、GAZE_PINCH=3、RAY_BASED_PINCH=4、POINTER=5，过滤的2是POKE。此版本客户端getter 0x5b31e4会把kind>=5回落0，因此不能声称鼠标getter必定返回5；无论保留5还是回落0，都不会被POKE过滤。

已检查导出符号和该链，未发现鼠标独立的底柄跟随参数覆盖。公共消费者按原生location3DGlobal计算方向及纠正目标，每事件U=.3×Q+.7×U，以初始PLANAR抓点偏移和当前scale恢复root，朝向直接用空间pitch/roll权重；不是将中心锁到固定半径再用55ms时间滤波。松手速度低于2m/s清零，其余裁到20m/s，逐显示帧position+=direction×speed×dt、speed*=.9，低于.01m/s停止；不追赶旧目标。完整公式及配置见[WorldSpace消费者](full-stage-native-motion.md)。

本轮REA Evidence：移动ev_4ca02191f2df85832536af84fab058f6c412c21254eda2819317247e8dbc9213，释放ev_e858b7846b06596eb9a0405f531ca8d03e6c94ddd994eaf695768477a757725b；证据已导出，所属IDA会话已关闭。它们是静态数据库观察，不是设备运行证明。

## 产品差异与修订

SDK检测器以当前RuntimeDragData.position调用onDragStart，同一DRAGGING分支随后又回调当前position3d减previousPosition3d。原ModelMouseOrbit用当前点初始化后仍累加同包delta，下一原始包才用绝对位置覆回，存在首包前冲/回正。另一路mousePoint只更新pointer，不提交窗口target；SDK回调才更新target，而absolute标记又永久禁用delta，造成两个流的提交耦合。两者均来自PointerInputChange.position3d，不能把其中一路称为已证明独立的native location3DGlobal。

用户复验确认轨迹接近原生，但鼠标拖动明显卡顿、眼手拖动流畅。静态确认上一版鼠标只在Move回调推进.3跟随，按住阶段显示tick完全不推进；SDK鼠标onDrag虽然不更新位置，仍重复执行两次坐标转换、光标更新和遮挡失效。鼠标包节奏与显示帧不同会形成按包阶梯位置，符合用户所述差异；未测量实际包率，不宣称已证明唯一根因或排除所有渲染问题。

当前Move回调只保存最新有效绝对点，由已有withFrameNanos显示循环每帧消费一次并推进.3跟随；同帧多包合并为最新点，输入间隙继续推进到最后目标，速度使用相同显示dt。SDK鼠标拖动回调在转换/失效前返回，不重复处理；不另加55ms滤波、不改变几何映射、不外推未知指针位置。这里是产品输入节奏适配，不是证明原生鼠标每帧发送相同事件，也不向系统注入或伪造Move。

松手前仅补交显示帧后尚未消费的最后样本，再启动既有释放惯性；取消直接丢弃待样本，暂停/最小化清理状态。滚轮操作先提交待样本再调整深度，保持输入顺序。眼手事件消费、几何公式、.3系数、朝向、独立释放衰减及手部径向适配保持；本轮没有修改呈现器/纹理/Surface队列。

按住柄滚轮仍是产品显式远近调整：同步移动保存的目标、滤波点和输入基准，保留深度offset供后续绝对包，不注入释放速度；此不是已恢复的系统滚轮公式。边界保留.45～8m硬限制，未复刻系统软边界回归。旧ModelMouseOrbit/ModelDragMotion仍供既有数学规格编译，实际ModelWindow不再调用它们。

## 证据边界与交接

固件证明公共底柄控制器不排除鼠标，并恢复其跟随/释放算法；尚未证明SDK位置生产者与系统location3DGlobal逐包等价，也未闭合鼠标急停后是否持续生成相同位置事件。真实包节奏、帧率、head movement及Shared体验对照保持待验，不能宣称全链路1:1或故障已解决。已联网读取[官方中文语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)，SDK仍为6.1.9，公开示例不证明系统输入节奏。

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过；新增首包/静止样本规格仅编译，不执行测试。最新部署状态见[显示节奏修订](device-validation-phase6.md#full-stage鼠标拖动显示节奏静态修订)。交用户手测：底柄按下开始是否跳位；连续横拖、反向、持续按住急停是否自然；慢停后松手是否停住、快速甩动松手是否单向衰减；滚轮调整后继续拖动是否保留深度，取消/最小化后是否无残余滑动。实体命中、画面和性能以头显结果为准。
