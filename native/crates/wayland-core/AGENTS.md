# Wayland compositor

`wayland-core` uses Smithay 0.7 for guest Wayland protocols, window policy, calloop, presentation scheduling and input. `window-model` supplies the state model. `host-renderer` owns drawing and fences. No PICO/Android dependencies. Route JNI only through `native-bridge`. See the [native workspace](../../AGENTS.md) for toolchain and patches.

- Route surfaces and commits by Wayland `ObjectId`. Never use client-local numbers as global keys. Link actual toplevels to the host by WindowId. Composite popups, subsurfaces and parented dialogs inside their owning root.
- Retain the current buffer for re-presentation. Deduplicate by object identity on close and wait for renderer drain. Normal close must not dismantle the window, impose a save timeout or affect other documents on the same client. Force-stop and session stop require separate permits.
- Real commits, frame callbacks, hidden-window throttling and input transforms must share the committed presentation relationships. Report capabilities by actual import path. L1 uploads are not zero-copy.

Test entries specify evidence only. Run host or device tests only with explicit authorization in the current session. Choose the smallest relevant case under the [device test and window budget](../../../scripts/AGENTS.md#device-test-and-window-budget).

## Task references

| Task | Guidance |
|---|---|
| Object identity, size, density, parenting, close tickets and stop barriers | [Wayland windows and closing](../../../docs/engineering/wayland/WINDOWS.md) |
| Buffer paths, frame throttling, popups, focus, scrolling, IME, drag and drop, clipboard | [Wayland presentation and input](../../../docs/engineering/wayland/RENDER-INPUT.md) |

[Engineering conventions](../../../docs/engineering/README.md)
