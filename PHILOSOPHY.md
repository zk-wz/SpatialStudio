# Design philosophy

SpatialStudio lets people use desktop software on a headset without asking the software to become a headset app. A text editor should still be a good text editor. We take responsibility for what changes around it: where the window lives, how a hand reaches it, and what happens to it when the user changes spaces.

The same distinction guides the code. A reader should be able to see the structure of the problem, not the order in which features arrived.

## Start with a system that already works

A mature design is valuable for the cases it has already reconciled. A window manager that looks simple has answers for transient dialogs, focus, stacking, and the awkward moment when a window disappears halfway through a gesture. Designing those features one at a time makes it easy to give them contradictory answers.

Spatial Shell takes its starting point from the Linux desktop shell. Applications own their content. A shell organizes windows into workspaces, directs attention, and lets people find their way back to a task. That division of responsibility works in a headset, too. The assumption that everything lies on one flat screen does not.

So we keep the model and rethink its geometry. A window has a position and an orientation relative to the viewer. A ray can pass through several candidate targets. A layout has to account for the space occupied by a window and its attached controls, not just its center. Freeform, Curved Canopy, and Infinite Multi-track are different ways to arrange the same windows, not three implementations of a desktop.

Study the complete precedent before inventing a local convention. Use a standard or an existing implementation where its assumptions hold. Where they fail, name the assumption and change that part. Borrowing a sound model need not mean importing a whole desktop environment, copying its appearance, or inheriting its limitations.

## Share decisions, not shapes

Two pieces of code can look alike for very different reasons. Constraining a resize to an application's minimum size and keeping a panel within reach both involve bounds. Only one is a promise to a Wayland client. A shared policy would make a change in ergonomics capable of breaking a protocol.

A little duplication is cheaper than an abstraction that keeps asking which caller it serves. Extract a rule when the callers should change together. Share the geometry if it is genuinely the same geometry; leave the decisions with the people who own them.

The reverse matters just as much. A layout can propose a destination, but it cannot independently animate a window that is also being dragged. The [frame scheduler](SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellFrameScheduler.kt) gives those operations one place to resolve ownership and write the final pose. An additional layout should not add another clock.

## Ask what can disappear

A thumbnail needs fewer pixels than the original. If the decoder can return an image at the requested size, the caller has no reason to keep a second full-size bitmap, a queue to resize it, or a rule for when to release it. Three design decisions disappear with one unnecessary copy.

Ask the same question of a refactor as of a new feature: what would stop working if this part were gone? Remove it if the answer is nothing. If two modules now make one decision and live and die together, let one of them do the job. Keep a boundary when it protects a real difference, such as the one between decoding an untrusted image and displaying it.

## Give each fact a home and a lifetime

A Linux window, an Android surface, and a spatial presentation of that window have different lifetimes. Replacing a surface does not close the document. Moving the window into another space does not launch the application again. Carry the stable identity across the handoff and keep the replaceable resources local to the presentation that owns them.

For any piece of mutable state, it should be possible to point to the writer, explain what readers observe, and say when an observation expires. Derive a view from an authoritative value rather than keeping a second value synchronized by convention. For a borrowed buffer or file descriptor, make the point of transfer and the last permitted use equally clear, especially across Kotlin, Rust, and C.

This is also how we make invalid combinations difficult to express. A pending resize belongs to a particular request. A late frame for an earlier size cannot complete it. That relationship belongs in the representation of the operation, not in a growing collection of guesses at each call site.

## Leave room for the next real change

A useful extension point is often a boundary, not an interface. We know that new arrangements of windows will need the same identities, input capture, and motion rules. Keeping placement separate from applying the pose is useful today and gives a future layout a natural place to live.

There is no need to build a layout plug-in registry, negotiate capabilities, or implement unused branches on the strength of that prediction. Make the likely change local; wait for the next concrete use to tell us what the general API should be. If the next use disproves our prediction, little has to be undone.

## Treat clarity as a result

A refactor can be worth doing even when it adds no feature and saves no frame time. If a reader can now explain a transition without reconstructing the order of five callbacks, the system has improved. The useful measure is the complexity left behind, not the number of lines in the patch.

Consider a press that stops motion. Even if nothing is moving at the instant of the press, that press has happened. If we remember it only after finding a moving target, a later delivery of the same press can stop a preview that began *after* the press. [ShellPressMotion](SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellPressMotion.kt) records the press before looking for targets. The order expresses the rule. A [small behavioral test](SpatialStudio/spatial-window-host/src/test/kotlin/com/zkwz/spatialstudio/windowhost/ShellPressMotionTest.kt) protects the reason for that order.

Choose names that expose the distinction, use comments for the non-obvious reason, and remove the old path once its callers have moved. Finish the thought within the change at hand. A clearer press handler does not require redesigning every input device.

## Fix the layer that made the promise

If every application receives the wrong pointer coordinates after a resize, fix the mapping where the coordinate systems meet. A multiplier in one application's launcher would merely make the error harder to see. Conversely, a workaround required by a particular upstream package belongs in its recipe, not in a global dispatch table keyed by window titles.

Know what the other side can actually report. Wayland can deliver a Back key without telling us whether an application used it. An unchanged picture is not permission to close the window. A timeout gives us elapsed time, not proof of a successful resize. Preserve that uncertainty in the code and describe the limitation honestly to the user.

## Make performance claims about the whole path

Start by asking what can be skipped. A still window need not generate work just because a neighbor is moving. A thumbnail needs a small image, not a full-resolution round trip through the CPU. Avoiding an unnecessary copy also removes a resource lifetime and a synchronization point.

Then trace a real frame. GPU composition after a CPU upload is still GPU composition, but it is not zero-copy presentation. A fast isolated operation says little about typing beside a video in a busy scene. Measure the path people use, on the hardware that runs it, and keep observations separate from proposed improvements.

## Preserve the user's work, not every implementation

The freedom to reorganize the code comes with a more demanding commitment at the boundary. A released home directory, a saved workspace, and a file edited yesterday must remain the user's own through an upgrade. A development-only representation need not live forever. Keep compatibility where someone depends on it and retire the machinery that no longer serves them.

The same test applies to the desktop itself. Changing the arrangement of windows should not change the documents inside them. The best sign that the underlying systems cooperate is that the user can carry on working.

[Architecture](README.md#architecture) · [Cross-module contracts](docs/engineering/CONTRACTS.md) · [Layout and motion](docs/engineering/immersive/LAYOUT.md)
