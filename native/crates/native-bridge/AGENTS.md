# native-bridge crate 约定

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
