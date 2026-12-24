# Spatial window host

`:spatial-window-host` is the product's sole PICO window adapter. It handles container registration, opening, presentation, closing, and Surface and input forwarding. See [Android module boundaries](../AGENTS.md) for dependencies. The Application injects the host through `SpatialWindowHostProvider`. `:compositor-host` implements `LinuxSurfaceSink`. This module neither starts Linux sessions nor implements a compositor.

- Use only `WindowId` for application-level identity. Never persist numeric PICO IDs. Check both generation and `presentationRevision` in asynchronous callbacks. Handle presentation, normal close, force quit, container loss, and presentation migration separately.
- Lay out windows using actual geometry and constraints. Exclude transparent borders from content size. Presentation, screenshots, and input must share content bounds. Window creation, receipts, and PixelCopy do not prove what appears on the headset.
- Back sends only standard Linux events. The host must not guess the result or close the window. Keep a single input owner for keyboard, mouse, IME, and attached surfaces. Never log text content or eye movements.
- Before changing Full layout, rendering, input, or environment integration, read the [immersive workspace rules](src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md). Shared must neither register Full objects nor clear their state.

Test entries define required evidence only. Run host or device tests only with explicit authorization in the current session. Select the smallest targeted check under the [device test and window budget](../../scripts/AGENTS.md#device-test-and-window-budget).

## References by task

| Task | Guide |
|---|---|
| Registry, first windows, transparent edges, recreation, presentation, migration, and close | [Spatial containers and window identity](../../docs/engineering/window/CONTAINERS.md) |
| Shared keyboard and mouse events, touchpad, drag-and-drop, IME, focus, and sidebar | [Keys, scrolling, and input methods](../../docs/engineering/window/INPUT.md) |
| Decoder Surfaces, visual evidence, child window geometry, lists, paths, and file associations | [Player and file selection](../../docs/engineering/window/MEDIA-FILES.md) |
| Screenshot editing, saving, pinning, translation scaling, detachment, shortcuts, and OCR | [Window capture and translation](../../docs/engineering/window/CAPTURE-TRANSLATION.md) |
| Notes, calendar, clock, speakers, locking, tools, contact surfaces, and scaling | [Widgets and spatial objects](../../docs/engineering/window/OBJECTS.md) |

[Engineering conventions](../../docs/engineering/README.md)
