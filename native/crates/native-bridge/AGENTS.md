# native-bridge

## JNI boundary

- `libspatial_native.so` is the only JNI entry point, limited to version queries and controlled channels. `nativeVersion` reports the native version. Guest control uses a separate channel. Never publish a standalone `.so` outside Gradle or depend on the PICO SDK here.
- Dependencies: `jni 0.21` and workspace-pinned `runtime-ipc`.
- Map JNI exports exactly to `com.zkwz.spatialstudio.NativeBridge` and `com.zkwz.spatialstudio.compositor.CompositorNative`, including `nativeIme*` and `nativeClipboardSet`. `:app:verifyNativeJniExports` derives the full list from Kotlin `external fun` declarations and checks dynamic symbols before APK packaging. An ELF header check alone is insufficient.
- Keep JNI signatures synchronized with `CompositorListener` and Kotlin/Rust consumers.

## Windows and input

- `onWindowMinimizeRequest` uses a separate JNI callback with bounded local references. Forward only stable WindowId and presentationRevision to the Kotlin main-thread consumer. Never close the window or change guest geometry.
- `nativeSurfaceReady` forwards the Surface, actual content dimensions and content corner radius with the presentation revision. Never reinterpret PICO container outer dimensions or system corners as Wayland content geometry.
- Display migration uses `presentationRevision` from `onWindowRequest`, the same revision in `nativeSurfaceReady` and the `onWindowPresentationChanged` receipt. Retiring an old Android container must not send `nativeCloseWindow` or change guest role lifetime.
- Forward `preparing` through `onWindowRequest`. Separately pass stable WindowId, opaque SurfaceHandle and presentationRevision via `onWindowFrameSubmitted`. Bridge only real content swap receipts; never infer completion from logs or timers.
- The IME cursor upcall carries only stable WindowId, cursor rectangle in the content buffer and buffer dimensions, never text. `wayland-core` and `window-host` interpret coordinates.
- `nativeDragEvent` is a separate v1 control interface. Validate version, token/target lengths, actions and finite coordinates. Use local JNI frames for started/ended/icon upcalls. Cap icons at 512x512 RGBA. Never retain pixels or file contents.

## Closing and stopping

- `nativeRequestApplicationClose` forwards only stable WindowId in a separate control message. Never reuse the terminal acknowledgment semantics of `nativeCloseWindow`.
- `nativeForceStopApplication` separately conveys explicit instance force-stop, not a normal save request. `wayland-core` determines ownership, process identity and actual exit. JNI must not parse app names or guess PIDs.
- `nativeCountToplevels` is an IO-only bounded request/reply. Release the global compositor lock while waiting at most 500 ms. Return -1 (unknown) on lock contention, timeout, disconnect or lifecycle generation change. Only confirmed absence of a compositor or an explicit zero reply means empty. Never make the main thread wait for this query.
- `nativeBeginSessionStop` returns a positive monotonic permit (-1 for existing roles, 0 for unknown/busy). Reject `nativeStart` while held even if no compositor exists yet. Even after a 500 ms timeout, queue cancellation on the original instance so late permits are not lost.
- `nativeFinishSessionStop` consumes only a matching token. Without confirmed exit restore the original source; report failure unless restoration is confirmed. With confirmed exit join the old compositor and discard undispatched requests before opening a new lifecycle.
- `nativeBeginSessionStop` takes boolean `discardWindows`, default false for ordinary stops. True is only for app restart after save confirmation. Pass it via ControlMsg to StopBarrier, preserving generation, token and cancellation reply constraints. Do not change guest control protocol or execution source.

## Image and effect resources

- Image JNI handles only bounded sealed FDs. `nativeImageDecode` rechecks genuine Android isolation. Never decode untrusted images in the main process. The `image-decoder` crate owns parsing and pixel contracts. The Android image-decoder module owns Binder/same-UID protocols, bounded process reuse and timeouts. Never branch by app name or fall back to guest decoding.
- `nativeFeatherMask` bridges v4 host GPU masks for old/new states and initial progress. `nativeFeatherBlend` passes only finite scalar progress. Validate HardwareBuffer type and liveness, 256x224 FP16, SurfaceHandle and target dimensions. Acquire native references before ControlMsg. Only immutable buffers whose producer fences have been waited on may cross threads. No CPU pixels or app content. Closing a Java HB must not release queue/texture references early. Null clears resources. Keep Kotlin-derived exports synchronized with symbols.
- `nativeFeatherContours` bridges v5 shared casters: 0-3 each for current and old states. Match HB and positive-generation arrays exactly with one 9-float row-major matrix per entry. Require finite elements and valid target handle/dimensions before referencing and queuing each HB. Empty sets clear state. Matrices contain no user content. Generations are not raw addresses. The compositor owns texture sharing. Reject invalid descriptions as a whole, never partially apply them.
