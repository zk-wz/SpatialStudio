# compositor-host

## Responsibilities and dependencies

- `CompositorNative` (`com.zkwz.spatialstudio.compositor.CompositorNative`) is the JNI facade: `nativeStart`, `nativeStop`, `nativeSurfaceReady/Gone`, `nativePointer*`, `nativeKey`, `nativeFocus`, `nativeReadback`, `nativeRequestApplicationClose`, `nativeForceStopApplication`, `nativeCloseWindow`, `nativeSetLaunchId`, `nativeExtractXkb`, `nativeImePreedit/Commit/Delete`, and `nativeClipboardSet`.
- `CompositorHost` owns `CompositorState` (`Stopped/Starting/Running/Failed`), implements `LinuxSurfaceSink`, and marshals all upcalls to the main thread, required for PICO container calls.
- `AudioSink` alone reads `runtime/audio.pcm` (s16le, 48 kHz, stereo) for low-latency `AudioTrack` playback. Send the mix to shared background spectrum analysis only for visible audio ring subscribers. No second FIFO, PCM recording, or microphone. Keep metadata and controls off the audio thread.
- `XkbManager` extracts xkeyboard-config assets and maintains `xkb-extracted-v1`.
- Depend on `spatial-window-host`, `runtime-supervisor-api`, and `diagnostics`, never `:app`. No direct `com.pico.spatial.*` imports. Use the `spatial-window-host` facade, which owns the PICO container lifecycle.

## Session lifecycle

- Call `nativeStop` on IO. Joining the compositor thread on main causes ANRs.
- `observeWindowsForStop` runs off main only. Map native role counts to `EMPTY/PRESENT/UNKNOWN`; negative never means empty. This snapshot cannot block new guest windows.
- `beginSessionStop` and `start` share admission. Reject duplicate permits and any stop request while `Starting`. Pair positive tokens with `finish` in `finally`. Duplicate or stale `finish` cannot clear a current permit. Queue final host checks and successful stop cleanup on the listeners' own `mainHandler`, not another Main dispatcher that could bypass barriers. Resume protocol dispatch on failure. Allow restart only after a successful join and audio and host cleanup.
- `beginSessionStop` defaults `discardWindows` to `false`: normal stops require zero native roles. Only one-time all-work-saved confirmation in `ApplicationRestartWorkflow` permits `true`. Under one stop token, suspend dispatch and block startup. Restore the display source on failure; join and clean up after actual exit. Never extend this grant to close, Back, or resume from sleep.

## Window requests and presentation

- Compositor startup JSON carries the host-computed small-preset content budget (`initialWindowMaxWidth/Height`) and per-side edge (`initialWindowTransparentEdgePx`). The host uses launcher defaults in dp and actual Spatial density. Do not duplicate dimensions or use global Android density here. Native code scales the outer bounds by the window multiplier before subtracting the fixed frame. This budget applies only to the first ordinary root window and is not a permanent maximum.
- Link `onWindowRequest(windowId, appId, pid)` to `launchLookup(pid)` and then `nativeSetLaunchId`. Look up the peer PID in the supervisor's `guests` registry.
- `onWindowMetadataChanged` delivers an atomic native snapshot of `app_id` and title. Update the stable `WindowId` on the main thread and register the initial `peerPid`. The app composition layer resolves catalog and process names. Log only title length, never document titles.
- Mark placeholder requests with `onWindowRequest.preparing`. The first buffer's request at the same revision updates the existing container's natural dimensions and constraints without reopening it. A separate `onWindowFrameSubmitted` arrives only on the first successful real-content swap for that `SurfaceHandle` and revision. Recheck endpoint identity on the main thread before updating `contentReady` in window-host. Never use timers or logs to hide the animation.
- During Shared/Full transitions, keep the latest window request and metadata on the same callback queue. Deliver them to window-host only after the workspace switch completes. Clear pending requests on close, embedded revision replacement, or session stop. Late events must not start another guest.
- Coalesce client-initiated `window_geometry` changes to the latest `onWindowResizeRequest` and forward it to `spatial-window-host`. If the Activity or Surface is not ready, retain the request and replay it after `onSurfaceReady`. Use only window ID and dimensions, never app-id, executable, or toolkit exceptions.
- `onWindowMinimizeRequest` carries the `WindowId` and `presentationRevision` of the display root committed by native code. Dispatch on the same main-thread queue for window-host to request system minimization. Do not mutate Surface, input, or model state here or reuse the close API.
- `LinuxSurfaceSink` passes actual output pixels and the guest rendering budget separately in `SurfaceReady/SizeChanged`. Full defaults to equal values. The Shared magnifier varies output size without changing the guest budget. JNI must not adjust guest resolution automatically from output pixels.
- Pass the content corner radius from `LinuxSurfaceSink.onSurfaceReady` unchanged through JNI. It describes the small corners of visible xdg geometry inside the Surface, not the PICO `WindowContainer` frame.
- `onWindowRequest` and `nativeSurfaceReady` pass through `presentationRevision`. `onWindowPresentationChanged` arrives only after a successful native target frame. On the main thread, retire the old endpoint by revision, releasing its input leases, Surface, and IME before calling the window-host presentation retirement API. Endpoint retirement is not `nativeCloseWindow`.
- Keep per-frame metrics in native JSONL. There is no Kotlin `onFramePresented` upcall.

## Input and clipboard

- Forward IME enable, disable, and cursor events to `LinuxImeTarget`. Retain configuration and cursor snapshots for the current stable `WindowId`. Replay on late attachment or Activity recreation, clear on disable, stop, or fatal failure, and check target identity on detach.
- Route Linux Back through the compositor as standard keyboard/mouse input for the owning client to handle. Dispatch input only by the single seat and actual `WindowId`.
- Android/PICO uses one Activity per spatial window, but Wayland has one seat. Deduplicate pointer button ownership across this module. Route cross-Activity releases to the original press window. If a new window presses while an old owner remains, send release plus frame to the old owner first. Never leave a Smithay click grab active.
- `GuestDragState` owns the single-seat drag token and source button lease. Acquire the lease synchronously on native `started`. Start Android drag-and-drop via window-host on the main thread. While leased, suppress raw pointer events and focus-loss releases. Terminate only through the v1 drag channel. `ENDED/CANCEL` after `DROP` and stale token callbacks cannot overwrite the result. End the lease and release system drag-and-drop on source or current target closure, Surface destruction, session stop, or native failure. Smithay MIME/action validation determines success. Verify file transfer and consumption by the application separately on hardware.
- Under the existing focus rules, send guest copy upcalls to the shared system clipboard bridge independently of the original history consumer.
- Send host screenshots to the single compositor via `clipboardSetImage/nativeClipboardSetImage` as PNG up to 16 MiB. Never convert to text or route by app name. Verify actual image consumption and Android URI grants separately. Enqueuing clipboard data does not prove a paste.

## Closing applications

- `requestApplicationClose` sends only a Wayland application close request. Do not close the PICO container or create a timeout escalation ticket. Applications may keep windows open to save or cancel. If the container is lost, window-host provides a replacement. Confirm terminal state via a separate callback.
- `onCloseEscalated(windowId, launchId?, stage)` arrives on the compositor thread. Marshal it to the main thread and do only two things: record `CLOSE_ESCALATED`, and call the injected `stopLaunch(launchId)` only if `stage == "term_sent" && launchId != null`. `AppGraph` injects this constructor argument via `appScope.launch { supervisor.stopLaunch(...) }`. The supervisor handles idempotence and liveness. Never guess a PID.
- `forceStopApplication` explicitly terminates an instance via a separate JNI/control message, without sending xdg close. Native code uses trusted process identity from the Wayland socket. If unknown, fall back only to a supervisor-registered `launchId`. Never guess from an app name or displayed PID. The running-app list must ask for confirmation covering shared instances and unsaved work.

## Feather rendering

`onFeatherContours` passes through v5 shared immutable casters, in-process resource generations, and row-major perspective matrices, with at most three direct samples per side. Retain `onFeatherTransition` for v4 clearing and compatibility. Include stable `WindowId`, current Surface handle, and actual target dimensions. Check finite parameters, source count, 256x224 dimensions, and liveness. JNI also checks FP16 and acquires references. `onFeatherBlend` still carries scalars only. No CPU pixels or app-name exceptions. The presentation side controls overall opacity. `spatial-window-host` owns geometry, family, and full GPU aggregation for inputs exceeding the budget.
