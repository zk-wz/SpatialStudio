# window-model

Pure state model for presenting a Wayland toplevel in an independent PICO container or compositing it inside the root container of an explicit parent. No I/O, locks or Android/PICO dependencies.

## Lifecycle and relationships

Keep the model corrected in the 2026-08-15 review. Never collapse independent facts into a linear enum.

- `Lifecycle`: Creating, Active, Closing{by}, Closed, Failed(detail). Track `surface_ready`, `configure_acked`, `has_buffer` and `presented` independently.
- In Creating, surface readiness plus configure acknowledgment plus a buffer emits Mapped. After actual presentation, `mark_presented()` transitions to Active. Renewed surface readiness in Active emits Remapped.
- Close is idempotent. Any initiator enters Closing; `surface_gone` or `container_close_completed` then reaches Closed exactly once. After guest close reaches a terminal state, a late container close only confirms it. Never reopen a close transaction that could escalate to client-wide disconnect.
- Fields: windowId, optional launch_id, app_id, parent_id, title and visibility. `validate_parent` rejects SelfParent, UnknownParent, ParentClosed and Cycle.
- Only an exact xdg parent selects `PresentationMode::ParentEmbedded`. Store the requested protocol relationship in `parent_id`, actual presentation owner in `presentation_parent_id` and display revision in `presentation_revision`.
- For mapped windows, `wayland-core` commits setting, changing or clearing a parent only after the target frame succeeds. Never change guest lifecycle, discard buffers or treat old container retirement as guest close. Closing an embedded window must not close a host container.
- `WindowEvent` describes actions only: OpenContainerRequested, Mapped, Remapped, CloseContainerRequested, Closed{by}, Failed{detail}.

## Timing and geometry

- `CommitRateLimiter` uses a sliding window of 600 commits/s. Excess commits require presentation coalescing only, never protocol-error disconnect. Retain at most 601 timestamps, emit diagnostics at most once per second per client and recover automatically when frequency drops. `record(now)` takes monotonic timestamps.
- Pure frame pacing uses scheduling ticks for callback intervals. Keep absolute timer phase independent of rendering and maintenance time. Skip missed cycles rather than issuing catch-up bursts. An empty queue on timer fire consumes no window allowance; a slightly later commit may still use that tick, but never twice. `wayland-core` owns actual protocol queues, visibility and flush.
- `UiScale` centralizes 100/125/150% scales and inverse logical/physical transforms. For ordinary apps' initial windows, use the host's small-preset content pixel budget and fixed transparent margins. Scale the outer limit by 100/125/150% before subtracting the frame. Never hard-code Android density, launcher dimensions or transparent frame.
- Initial suggestions respect client min/max and fixed-size windows. Keep natural proportions as far as constraints allow. These are not permanent resize limits. This module never reads proc environments, depends on Android or performs resizing. `wayland-core` reads metadata and applies device policy.
- `ResizeFeedback` detects late commits by each window's last sent resize configure serial, using wrapping 32-bit comparison rather than wall time or timeouts. Keep existing policy for independent geometry changes under the latest or newer configure. Never globally disable client resizing. `wayland-core` owns actual configure sends, commit serials and resource cleanup.

Pure Rust host tests under `#[cfg(test)]` cover transition tables, out-of-order events, double close, remap and failure cleanup.
