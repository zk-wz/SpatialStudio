# guest-window-probe

This static musl multi-window probe covers orient, geometry, multi, parent, popup, subsurface and the modes below. It is not a product component. Only `scripts/build-guest-rust.sh guest-clients` builds it into guest-bin assets.

## Evidence

- Use native/Kotlin JSONL for assertions. Guest stdout also records `probe:<mode>:<fact>` in `files/linux/runtime/session-output/session-output.log`.
- Update hash and pixel assertions whenever patterns or dimensions change. The current `scripts/smoke_device.py` is read-only and does not run the historical window smoke cases below.
- Every mode must bind wl_output before get_toplevel and report `probe:output:initial_scale`. Use `PROBE_EXPECT_OUTPUT_SCALE` to assert initial output density. Report surface enter/leave by WIndex to independently check output membership for main windows, popups and subsurfaces without changing existing patterns or pixel assertions.

## Mode invariants

- `geometry` tests only the guest-to-host resize round trip when a mapped toplevel independently changes visible window geometry. Do not depend on a particular GUI toolkit or app.
- `popup`: ack and paint can arrive in either order. Both configure handlers must call `popup_commit_after_ack`. Attach and commit only once `painted && acked`; ack must precede any commit with a buffer since Smithay often sends xdg_popup.configure first. Create the popup only once. An outside press dismissing it must not call new_popup again.
- `subsurface`: use set_desync for sub2. Keep deterministic overlap colors for z-order pixel assertions.
- `metadata` sets a new app_id after the first configure/paint and updates the title three times in succession. The window naming gate must observe the final title, not just the first upcall. This verifies display metadata only and cannot raise an app's compatibility rating.
- `fullscreen` toggles fullscreen on each left click, sending the same request twice. Emit `probe:fullscreen:acked:true/false` only after actually receiving and acknowledging Wayland state. Shared Space acceptance requires two enter/exit cycles and pixel checks. Server configure-send logs cannot replace client acknowledgments.
- `parent-late` uses the same three mapped windows (two roots and a cyan child) throughout one run. Successive clicks set, change, clear and restore the parent, then destroy the child. Repeat identical set_parent calls at each step to check idempotence. Prove display migration with actual Surface pixels, topology and Activity recreation, not just client request logs.
- `commit-burst`: once ready, a click sends 1201 valid commits with frame callbacks. The last uses a separate buffer with a cyan marker. Verify the connection survives, all 1201 callbacks return, the final frame has the expected pixels and a later click receives a recovery callback. Rate-limit logs or process liveness alone are insufficient.
- `multi` reports the Activated configure actually received by each toplevel to verify focus swaps between two windows. Host send logs cannot replace client protocol receipts.
