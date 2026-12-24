# Immersive workspace

This directory owns the Full Space Stage, window presentation, interaction, and layout. Reuse the [window host](../../../../../../../../AGENTS.md) application-level identity and `LinuxSurfaceSink`. Never start another SRT session or Smithay compositor, create PICO source windows, or delegate input to `LinuxContainerActivity`.

- The host owns `ShellDesktop` and window metadata. `ShellSceneController` orchestrates the Stage. `ShellFrameScheduler` alone writes final window and region poses. Each window has one owner. Switching layouts must not destroy the space.
- `ShellInteraction` owns a single capture. Only the actual target receives a hit. Input, occlusion, and drawing share layer order. Previews must not change application-level identity or override actual dimensions. Readiness requires the first real content frame, not an ACK, timer, or thumbnail.
- Manage scenes, application windows, and resource leases separately. Keep the same Stage across scene changes. Operate and release SDK entities on Main. Release resources according to ownership on pause, close, and cancellation. Do not log actual eye height, poses, or input text.
- Test entries define required evidence only. Run host or device tests only with explicit authorization in the current session. Select the smallest targeted check under the [device test and window budget](../../../../../../../../../../scripts/AGENTS.md#device-test-and-window-budget). Never mark gaze, occlusion, input feel, or lifecycle behavior as passed without verification.

## References by task

| Task | Guide |
|---|---|
| Entry readiness, threading, Portal, eye height, environment transitions, and partial passthrough | [Stage, environment, and recovery](../../../../../../../../../../docs/engineering/immersive/STAGE.md) |
| Host rasterization and color, size handoff, frozen frames, resource reuse, and draw order | [Rasterization, first frame, and residency](../../../../../../../../../../docs/engineering/immersive/RENDERING.md) |
| Interaction surfaces, priorities, projection clipping, occlusion calculations, and GPU masks | [Hit testing, occlusion, and feathering](../../../../../../../../../../docs/engineering/immersive/OCCLUSION.md) |
| Capture, mouse, gaze, gesture model, bottom bar, grab points, distance, and inertia | [Pointers, gestures, and dragging](../../../../../../../../../../docs/engineering/immersive/INPUT.md) |
| Modal selection, keyboard focus, translation, screenshots, and pinned image placement | [Application attachments, input, and capture](../../../../../../../../../../docs/engineering/immersive/ATTACHMENTS.md) |
| Shared topology, capture and previews, modes and overview, infinite multi-track layout, and reading anchors | [Managed layouts and repositioning](../../../../../../../../../../docs/engineering/immersive/LAYOUT.md) |
| Grid and reference frames, poses, displacement, menu stacking, lessons, and verification | [Curved canopy](../../../../../../../../../../docs/engineering/immersive/CANOPY.md) |

[Engineering conventions](../../../../../../../../../../docs/engineering/README.md)
