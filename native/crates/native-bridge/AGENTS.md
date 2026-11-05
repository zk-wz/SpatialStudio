# native-bridge crate 约定

- onWindowMinimizeRequest仅桥接稳定WindowId与presentationRevision到Kotlin主线程消费者，使用独立JNI回调及有界局部引用；不调用关闭或修改Guest窗口几何，签名与CompositorListener同步维护。

- 责任：JNI 唯一出口 `libspatial_native.so`；仅版本查询与受控控制通道。
- Phase 1 只实现 `nativeVersion`；Phase 2 起扩展 guest 控制通道。
- 不得：绕过 Gradle 单独发布 .so；在本 crate 引入 PICO SDK 依赖。
- 依赖：`jni 0.21`、`runtime-ipc`（workspace 版本锁定）。
- JNI 导出名必须与 `com.zkwz.spatialstudio.NativeBridge` 以及
  `com.zkwz.spatialstudio.compositor.CompositorNative` 全限定名一一对应
  （含 nativeIme* / nativeClipboardSet）；`:app:verifyNativeJniExports`
  从 Kotlin `external fun` 派生完整清单并在 APK 打包前校验动态符号，禁止只验 ELF 头。
- `nativeSurfaceReady` 只透传 Surface、实际内容尺寸和内容圆角半径；不得在 JNI 层把
  PICO container 外框尺寸或系统圆角重新解释为 Wayland 内容几何。
- IME cursor upcall 只传稳定 WindowId、内容 buffer 光标矩形与 buffer 尺寸，不传正文；
  JNI 方法签名必须与 CompositorListener 同步，坐标解释属于 wayland-core 与 window-host。
- `nativeDragEvent` 是独立 v1 控制接口，校验版本、token/目标长度、动作及有限坐标。
  started/ended/icon upcall 使用局部 JNI frame；图标最多 512×512 RGBA，不保存像素或文件正文。

- `nativeRequestApplicationClose` 只透传稳定 WindowId 到独立控制消息；不能复用 `nativeCloseWindow` 的终态确认语义。
- `nativeForceStopApplication` 独立传递明确实例强退；不能发正常保存请求，所有权/进程身份
  与真实退出判断属于 wayland-core，JNI 不解析应用名或猜 PID。

- nativeCountToplevels 是 IO 专用的有界请求/回复：等待最多 500 ms，等待期间释放全局 compositor 锁；锁忙、超时、断线或生命周期 generation 变化均返回 -1（未知）。只有明确无 compositor 或回复零才为空；禁止让主线程等待此查询。

- nativeBeginSessionStop 返回正的单调许可（-1 有角色、0 未知/忙），许可期间拒绝 nativeStart，即使 compositor 尚未创建。500 ms 超时也向原实例排队取消，不能丢失迟到许可。nativeFinishSessionStop 只消费匹配 token：未确认退出恢复原源，确认退出 join 旧 compositor、丢弃未分派请求后才开放新生命周期。恢复未确认返回失败，不声称已恢复。

- nativeBeginSessionStop新增discardWindows布尔参数，默认为普通停止的false；true只来自保存确认后的应用重启，经ControlMsg传入StopBarrier，保留generation/token/取消回复约束。此变更不改guest控制协议或执行来源。

- 图像JNI只处理有界封印FD；nativeImageDecode再次核对Android真实隔离身份，主进程不解析不可信图像。解析及像素合同归image-decoder，Binder/同UID协议、有界进程复用和超时归Android image-decoder模块；不在JNI中识别应用名或回退Guest解析。

- 窗口显示迁移使用 onWindowRequest 的 presentationRevision、nativeSurfaceReady 的同版本参数及 onWindowPresentationChanged 回执；JNI 签名与 Kotlin/Rust 消费者同步维护。退役旧 Android 容器不发送 nativeCloseWindow，不能改变 Guest 角色生命周期。

- onWindowRequest 透传 preparing，onWindowFrameSubmitted 独立传递稳定 WindowId、不透明 SurfaceHandle 与 presentationRevision；只桥接真实内容交换回执，不读取日志或设延时推断完成。签名与 CompositorListener 同步维护。

- nativeFeatherMask为v4新旧遮罩与初始进度的宿主GPU效果资源桥，nativeFeatherBlend只传递有限标量进度：验证HardwareBuffer类型/存活、256×224 FP16、SurfaceHandle及目标尺寸，进入ControlMsg前取得原生引用；仅不可变且生产fence已等待的缓冲可跨线程，不传CPU像素或应用正文。关闭Java HB不得提前释放队列/纹理引用，空对象清除；导出清单从Kotlin external声明派生并与符号同步。

- nativeFeatherContours为v5共享caster资源桥：当前/旧态各0～3个，HB数组、正代际数组及9浮点行主序矩阵长度严格一致、元素有限，目标handle/尺寸有效才取得每个HB引用并入队；空集合清空。矩阵不含用户正文，代际不是裸地址，合成器负责纹理共享；非法描述整批拒绝，不能部分应用。
