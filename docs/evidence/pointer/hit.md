# 优先命中与平面坐标

[指针、射线与窗口拖动](README.md)

## Full Stage原生命中平面静态修订

2026-11-03，用户确认前版 APK a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886 已能点击选中A，但系统鼠标仍落在物理前方B的平面，点击后改派方案不符合要求。本轮目标改为悬停阶段即命中A的实际平面；以上为用户事实，Agent没有动态复现，Android Release不在范围。

已新增ModelHitPlanes统一注册窗口主体及附属叶的真实Stage碰撞面，按持久主体优先级及同组层序做观察点投影差集；无覆盖保留简单shape，完整覆盖撤去碰撞，部分覆盖用单份1mm剩余static mesh，状态/几何签名未变不重建，资源两显示帧退役。停用旧Attachment代理原生命中并分离逻辑显隐，业务ComposeView与GPU记录保留。删除ModelPriorityInput和聚焦回调拦截，ModelUiInput只从原生实际命中UUID向自己的UI运输事件；Linux/手柄拖缩沿用原路径。SDK/固件依据、主线程网格成本、HMD投影和旧代理原生命中缓存的未验边界见[实现记录](../../research/input/full-stage-native-hit-plane.md)。

最终Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，规格源码只编译未执行；SpatialUI样式0错误/0警告，本轮文件diff及TODO207项通过。静态APK检查确认包含ModelHitPlanes/ModelUiInput且旧ModelPriorityInput已不在DEX中。最终APK SHA-256为`35fb31563e6aa4c63663bb2b24e4097fedc3d90dc68a9a20634a31647d50bcc0`；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。未启动应用、初始化Guest、开窗、输入注入、截图、日志采样或执行测试。

交用户手动确认：不点击而只悬停时，A优先且处于B之后的覆盖区域应使系统鼠标落在A平面；B未覆盖部分仍可正常操作。随后检查点击/菜单/滚轮与落点一致，首页/播放器持续出图及视频更新，移动柄/缩放角和手势可用，连续移动重叠窗口没有明显卡顿。真实落点、旧代理排除、持续出图及资源开销均未证明，P6-039与完整Gate保持开放。

2026-11-03的[网络初始化Debug仅安装](../../research/delivery/network-initialization-20261103.md)：最终Debug为83965349字节，构建、模块边界、下载清单及负载排除检查通过；保留数据覆盖安装，已安装APK摘要匹配。未执行应用启动、初始化、Guest或运行测试，固定镜像下载与补丁链由用户手动验收；Release不在本轮范围。

## Full Stage优先点击实际入口静态修订

2026-11-03，用户对前版Debug（APK摘要d55ccd5277f90b775bf179b7b67331511a20c7ba0073244442ea794f3817f519）复验仍失败：A视觉在前但物理在B后，点击A的重叠区域会聚焦B。本轮没有Agent动态复现，Android Release不在范围，原问题保持待验证。

静态复核确认SDK实际Initial事件的当前/历史位置属于接收Modifier局部坐标，原MotionEvent仍为owner原事件；此前将Activity事件XYZ当作Stage Global的前提不充分。已将选择入口接到每个真实Host面板和Stage，使用源局部位置及实际平面重建射线；旧来源的聚焦/弹层处理尊重消费和本次归属，旧Linux指针/控制叶回调不能重复提升B。正确源附件保留SDK原流，跨附件才路由，避免同ComposeView重入保护吞掉点击；可见高优先级区域暂不可交互也不下漏。Window.Callback仅对已重路由Host捕获流保持虚拟设备身份，固件保留设备头但只复制当前样本的边界已记录；回调是否被绕过并未证明，不作为既定根因。

最终Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，后者只编译规格源码；本轮文件diff检查、SpatialUI样式0错误/0警告及TODO207项通过。最终APK SHA-256为`a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886`，install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。未启动应用、初始化Guest、打开窗口、注入输入、截图、日志采样或运行任何测试。

本版待用户手动复验：先聚焦物理靠后的A，在与B重叠处点击A正文及控件，应投递给A且B不被提升；再覆盖Host/Host、Host/Linux、Linux/Host和Linux/Linux，以及菜单、右键、滚轮、按住跨重叠区和移动柄/缩放角标。只需按实际使用场景确认，不以静态构建或安装替代原故障复验。源码机制、固定SDK边界及其他未验项见[当前说明](../../research/input/full-stage-priority-input-host.md)。

## Full Stage优先点击与Host图层静态修订

2026-11-03，用户报告优先窗口可见但重叠区点击落到物理前窗、系统播放器局部羽化失败/大遮挡透明、菜单及Augment被父正文盖住、常驻管理面板黑屏，并要求常驻面板可移动且不能关闭/最小化。以上为用户事实；本轮没有运行复现，Android Release不在范围。

静态定位到显示/输入排序分离、当前RenderNode在自身commit后被清空、TextureView帧通知为空和Video显示叶缺少同组层序。现增加持久主体优先输入与真实完整流捕获、Host本地二维组件路由、Linux原sink及鼠标控制叶复用；最终硬件Canvas统一羽化/alpha，保留当前root至后继提交，真实视频帧驱动提交；Video叶使用公开SortAsUIElement归一同组距离并按子层偏置排序。常驻列表改为独立可移动persistent主体，Scene与模型入口禁止关闭/最小化且固定尺寸。手势/控制器的位置识别保持SDK路径；固定SDK输入适配器及运行未证边界见[实现依据](../../research/input/full-stage-priority-input-host.md)。

最终Debug assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin通过；后者仅编译规格源码，没有运行测试。SpatialUI样式0错误/0警告、TODO203项和diff静态检查通过。最终APK SHA-256为`d55ccd5277f90b775bf179b7b67331511a20c7ba0073244442ea794f3817f519`；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。APK使用本地testing供给及环境配方261102-1，没有启动应用、Guest初始化、开窗、输入注入、截图、日志采样或性能测试。

用户手动确认重叠区的点击/右键/滚动与按住跨窗归属，文件菜单/播放器Augment显示和点击，播放器播放/暂停、大小遮挡及缩放后羽化/视频恢复，常驻列表静止显示及移动柄、普通鼠标和手势拖缩、文本编辑与首页恢复。此版本的优先点击已获用户复验失败：A视觉在前但物理在B后，点击仍聚焦B；其他项目未获新增结果，未标已解决或Gate通过，后续入口修订见本页最新记录。

---

[前篇：注视、鼠标悬停与控件反馈](hover.md)
