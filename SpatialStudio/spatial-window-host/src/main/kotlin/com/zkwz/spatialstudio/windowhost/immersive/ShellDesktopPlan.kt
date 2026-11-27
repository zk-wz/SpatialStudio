package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.max
import kotlin.math.tan

/**
 * Real constraints of one business window. Content pixels are joined to meters only through this
 * window's ppm. Both window roles reserve the shared bottom toolbar's complete footprint,
 * including its action zones; attached panels share the corresponding side's envelope.
 */
internal data class ShellWindowFacts(
    val id: WindowId, val sizing: LinuxWindowSizing, val pixelsPerMeter: Float, val pose: ShellPose,
    val minimized: Boolean = false, val contentReady: Boolean = true, val manageable: Boolean = true,
    val modal: Boolean = false, val captured: Boolean = false, val guestDrag: Boolean = false, val resizing: Boolean = false,
    val accessoryLeftM: Double = 0.0, val accessoryRightM: Double = 0.0,
    val accessoryTopM: Double = 0.0, val accessoryBottomM: Double = 0.0,
    val followOwner: WindowId? = null,
    val dependentWindow: Boolean = false,
    val resizePolicy: WindowResizePolicy = WindowResizePolicy.Default,
    val snapOwner: WindowId? = null,
    val canJoinEnvironment: Boolean = true,
    val freeReferenceDistance: Float? = null,
    val freeDistanceScaleBase: Float? = null,
) {
    /** Constraint updates can precede the real buffer that fits their new bounds. */
    val constraintsValid get() = pixelsPerMeter.isFinite() && pixelsPerMeter > 0f &&
        sizing.width > 0 && sizing.height > 0 && sizing.minWidth > 0 && sizing.minHeight > 0 &&
        sizing.maxWidth >= sizing.minWidth && sizing.maxHeight >= sizing.minHeight
    val usable get() = constraintsValid && sizing.width in sizing.minWidth..sizing.maxWidth &&
        sizing.height in sizing.minHeight..sizing.maxHeight
    val widthM get() = sizing.width.toDouble() / pixelsPerMeter
    val heightM get() = sizing.height.toDouble() / pixelsPerMeter
    val topExtentM get() = accessoryTopM
    val bottomExtentM get() = max(ShellDesktopDefaults.FREE_BOTTOM_M, accessoryBottomM)
    /** Complete body envelope; the layout rect is this, while the presented pose stays the body. */
    private val leftExtent get()=max(widthM/2+accessoryLeftM,ModelWindowChrome.WIDTH_M.toDouble()/2)
    private val rightExtent get()=max(widthM/2+accessoryRightM,ModelWindowChrome.WIDTH_M.toDouble()/2)
    val envelopeWidthM get() = leftExtent+rightExtent
    val envelopeHeightM get() = heightM + bottomExtentM + topExtentM
    val envelopeOffsetX get() = (rightExtent-leftExtent) / 2
    val envelopeOffsetY get() = (topExtentM - bottomExtentM) / 2
}
internal data class ShellRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val left get() = x - width / 2
    val right get() = x + width / 2
    val top get() = y + height / 2
    val bottom get() = y - height / 2
}
internal data class ShellContentSize(val width: Int, val height: Int)
internal data class ShellPlannedWindow(val id: WindowId, val rect: ShellRect, val size: ShellContentSize,
    val pose: ShellPose?, val interactive: Boolean, val preview: Boolean = false, val visibility: Float = 1f,
    val edgeFade: ModelEdgeFade? = null)

/**
 * One transaction result. [limited] names windows that kept a legal current placement because the
 * requested row/task had no room; they are still present, never dropped or moved to a shared point.
 */
internal data class ShellDesktopPlan(
    val sourceRevision: Long, val metadataRevision: Long, val topology: ShellDesktopSnapshot,
    val windows: Map<WindowId, ShellPlannedWindow>, val affected: Set<WindowId>,
    val metadata: List<WindowMetadataMutation> = emptyList(), val reference: ShellPose,
    val preferences: DesktopPreferences,
    val limited: Map<WindowId, ShellPlanRejection> = emptyMap(),
    val tiledGeometry: ShellTiledGeometry? = null,
    val focusGeometry: ShellFocusGeometry? = null,
    /** A direct frame gesture can carry this window's attached modal with its visible target. */
    val frameGestureOwner: WindowId? = null,
    val recalledWindow: WindowId? = null,
) {
    fun blocksModal(id: WindowId, attachedModal: Boolean, dependentWindow: Boolean): Boolean {
        if (dependentWindow) return true
        if (!attachedModal) return false
        if (id != frameGestureOwner) return true
        val target = windows[id]
        return target?.interactive != true || target.pose == null
    }
}

/** Transient request hint; it never becomes a second viewport source. */
internal data class ShellNavigation(val center: WindowId? = null, val reveal: WindowId? = null)

internal data class ShellCanopyInsertion(val id: WindowId, val drag: ShellCanopyDragSample?)

internal data class ShellLayoutInput(
    val source: ShellDesktopSnapshot, val target: ShellDesktopSnapshot, val metadataRevision: Long,
    val facts: Map<WindowId, ShellWindowFacts>, val reference: ShellPose, val preferences: DesktopPreferences,
    val affected: Set<WindowId> = target.membership.keys,
    val navigation: ShellNavigation? = null,
    /** False freezes every real current pixel size; the slot may only add integer padding. */
    val allowResize: Boolean = true,
    /** Transient edit hint: this member keeps the user's explicit body target and real size. */
    val focusEdit: WindowId? = null,
    val geometrySource: ShellDesktopPlan? = null,
    val invalidated: Set<WindowId> = emptySet(),
    /** Keep the committed reading coordinates even when its slot geometry must be rebuilt. */
    val reuseGeometry: Boolean = true,
    /** The active CANOPY edit supplies the moved member and optional exact content pixels. */
    val canopyEdit: ShellDesktopCommand.EditCanopyMember? = null,
    val canopyInsertion: ShellCanopyInsertion? = null,
    val tiledMoved: Set<WindowId> = emptySet(),
)
internal sealed interface ShellPlanResult {
    data class Success(val plan: ShellDesktopPlan) : ShellPlanResult
    data class Rejected(val reason: ShellPlanRejection, val windows: List<WindowId> = emptyList()) : ShellPlanResult
}
internal interface ShellLayoutStrategy { fun plan(input: ShellLayoutInput): ShellPlanResult }
internal object ShellDesktopDefaults {
    const val CELL_M = .04
    /** User-visible snap step: explicit edits land on this many layout cells. */
    const val SNAP_CELLS = 2
    const val SNAP_STEP_M = CELL_M * SNAP_CELLS
    /** One visible square of clearance between actual managed application footprints. */
    const val TILED_GAP_M = SNAP_STEP_M
    const val TILED_VISIBLE_NEIGHBOURS = 2
    const val MIN_WIDTH = 12
    const val MAX_WIDTH = 40
    const val MIN_HEIGHT = 8
    const val MAX_HEIGHT = 22
    /** Maximum content height: eleven visible two-cell squares. */
    const val ROW_HEIGHT = 11 * SNAP_CELLS
    const val GAP_M = .04
    /** First unbounded column width; a fresh member takes it instead of its own free size. */
    const val DEFAULT_COLUMN_CELLS = 28
    const val FOCUS_WIDTH_M = 2.0
    const val FOCUS_HEIGHT_M = 1.05
    const val SAFE_YAW_DEGREES = 55.0
    const val SAFE_PITCH_DEGREES = 35.0
    const val FREE_DEPTH_M = .12
    /** Outboard resize corners: their hit size and outset are the only lateral controls. */
    val FREE_SIDE_M = (ShellFrameLayout.FRAME_OUTSET + ShellFrameLayout.CORNER_HIT_SIZE / 2f).toDouble()
    /** Real lower toolbar edge: GAP_M is the centre offset, so only half the toolbar follows it. */
    val FREE_BOTTOM_M = (ModelWindowChrome.GAP_M + ModelWindowChrome.HEIGHT_M / 2f).toDouble()
}

/** Windows that really change resource use: goal pose, content size, preview or interaction state. */
internal fun affectedPlanWindows(previous: ShellDesktopPlan?, windows: Map<WindowId, ShellPlannedWindow>): Set<WindowId> {
    if (previous == null) return windows.values.filter { it.pose != null || it.preview }.mapTo(LinkedHashSet()) { it.id }
    val before=previous.windows as? ShellProjectedWindows
    val after=windows as? ShellProjectedWindows
    if(before!=null && after!=null && before.base===after.base) {
        val changed=LinkedHashSet<WindowId>()
        for(id in before.projected.keys)if(before[id]!=after[id])changed+=id
        for(id in after.projected.keys)if(before[id]!=after[id])changed+=id
        return changed
    }
    val result = LinkedHashSet<WindowId>()
    for (window in windows.values) {
        val old = previous.windows[window.id]
        if (old == null) { if (window.pose != null || window.preview) result += window.id; continue }
        // Two cold entries only vote on future layouts; they own no resources in this transaction.
        if (old.pose == null && window.pose == null) continue
        if (old.pose != window.pose || old.preview != window.preview || old.size != window.size ||
            old.interactive != window.interactive || old.visibility != window.visibility ||
            old.edgeFade != window.edgeFade) result += window.id
    }
    // A closed business id is absent from the new plan on purpose: it owns no resource any more.
    return result
}

internal data class ShellFreePlanResult(
    val windows: Map<WindowId, ShellPlannedWindow>,
    val limited: Map<WindowId, ShellPlanRejection>,
    val rejected: List<WindowId>,
)

/**
 * Bounded, non-overlapping free expansion in the reference frame. Order comes from the caller's
 * reading order; no hash iteration, no NaN sentinel and no silent loss when the safe domain ends.
 */
internal object ShellFreeLayout {
    /** Everything that leaves the body on a free window; the next row never shares this band. */
    private class Insets(val left: Double, val right: Double, val top: Double, val bottom: Double) {
        val width get() = left + right
        val height get() = top + bottom
        val offsetX get() = (right - left) / 2
        val offsetY get() = (top - bottom) / 2
        fun scaled(scale: Double) = Insets(left * scale, right * scale, top * scale, bottom * scale)
    }

    private fun insets(fact: ShellWindowFacts,widthM: Double): Insets {
        val frame = if (fact.sizing.isFullyFixed) 0.0 else ShellDesktopDefaults.FREE_SIDE_M
        val side=max(frame,(ModelWindowChrome.WIDTH_M-widthM)/2)
        return Insets(
            left = max(side, fact.accessoryLeftM), right = max(side, fact.accessoryRightM),
            top = max(side, fact.accessoryTopM), bottom = max(ShellDesktopDefaults.FREE_BOTTOM_M, fact.accessoryBottomM))
    }

    internal fun restoredSize(fact: ShellWindowFacts, memory: ShellFreeLayoutMemory?): ShellContentSize =
        if (memory != null && memory.widthPx in fact.sizing.minWidth..fact.sizing.maxWidth &&
            memory.heightPx in fact.sizing.minHeight..fact.sizing.maxHeight)
            ShellContentSize(memory.widthPx, memory.heightPx)
        else ShellContentSize(fact.sizing.width, fact.sizing.height)

    /** Complete body-local footprint, shared by free expansion and boundary-aware detachment. */
    internal fun envelope(fact: ShellWindowFacts, size: ShellContentSize): ShellRect {
        val edge = insets(fact, size.width.toDouble() / fact.pixelsPerMeter)
        return ShellRect(edge.offsetX, edge.offsetY, size.width.toDouble() / fact.pixelsPerMeter + edge.width,
            size.height.toDouble() / fact.pixelsPerMeter + edge.height)
    }

    fun plan(
        visible: List<WindowId>, minimized: Set<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        memories: Map<WindowId, ShellFreeLayoutMemory?>, reference: ShellPose, preferences: DesktopPreferences,
        reflow: Boolean, depthM: Double = 0.0,
    ): ShellFreePlanResult {
        val windows = LinkedHashMap<WindowId, ShellPlannedWindow>()
        val limited = LinkedHashMap<WindowId, ShellPlanRejection>()
        val rejected = ArrayList<WindowId>()
        if (!preferences.valid()) return ShellFreePlanResult(windows, limited, (visible + minimized).distinct())
        val distance = preferences.distanceM.toDouble() / reference.scale
        val halfWidth = distance * tan(ShellDesktopDefaults.SAFE_YAW_DEGREES * Math.PI / 180)
        val halfHeight = distance * tan(ShellDesktopDefaults.SAFE_PITCH_DEGREES * Math.PI / 180)
        var cursorX = -halfWidth
        var cursorTop = halfHeight
        var rowHeight = 0.0
        fun localScale(id: WindowId): Float {
            val memory = memories[id]
            return ModelDistanceScale(memory?.referenceDistance ?: ModelWindowPlacement.DISTANCE_M,
                memory?.baseScale ?: 1f).factor(preferences.distanceM) / reference.scale
        }
        fun preserved(id: WindowId, fact: ShellWindowFacts, size: ShellContentSize) {
            val local = reference.relative(fact.pose)
            val insets = insets(fact, size.width.toDouble() / fact.pixelsPerMeter).scaled(local.scale.toDouble())
            val bodyX = local.position.x.toDouble()
            val bodyY = local.position.y.toDouble()
            windows[id] = ShellPlannedWindow(id,
                ShellRect(bodyX + insets.offsetX, bodyY + insets.offsetY,
                    size.width / fact.pixelsPerMeter * local.scale + insets.width,
                    size.height / fact.pixelsPerMeter * local.scale + insets.height),
                size, fact.pose, true)
        }
        for (id in visible) {
            val fact = facts[id]
            if(fact==null) {rejected+=id;continue}
            if (!fact.usable) { rejected += id; continue }
            val size = restoredSize(fact, memories[fact.id])
            val scale = localScale(id)
            val insets = insets(fact,size.width.toDouble()/fact.pixelsPerMeter).scaled(scale.toDouble())
            val width = size.width.toDouble() / fact.pixelsPerMeter * scale
            val height = size.height.toDouble() / fact.pixelsPerMeter * scale
            val envelopeWidth = width + insets.width
            val envelopeHeight = height + insets.height
            val fitsRow = envelopeWidth <= halfWidth * 2 && envelopeHeight <= halfHeight * 2
            val kept = !reflow && legal(fact.pose)
            if (!fitsRow || kept) {
                if (kept) {
                    preserved(id, fact, size)
                    if (!fitsRow) limited[id] = ShellPlanRejection.NO_FEASIBLE_LAYOUT
                } else if (legal(fact.pose)) {
                    preserved(id, fact, size)
                    limited[id] = ShellPlanRejection.NO_FEASIBLE_LAYOUT
                } else rejected += id
                continue
            }
            if (cursorX > -halfWidth && cursorX + envelopeWidth > halfWidth + 1e-7) {
                cursorX = -halfWidth
                cursorTop -= rowHeight + ShellDesktopDefaults.GAP_M
                rowHeight = 0.0
            }
            if (cursorTop - envelopeHeight < -halfHeight - 1e-7) {
                if (legal(fact.pose)) {
                    preserved(id, fact, size)
                    limited[id] = ShellPlanRejection.NO_FEASIBLE_LAYOUT
                } else rejected += id
                continue
            }
            val envelopeX = cursorX + envelopeWidth / 2
            val envelopeY = cursorTop - envelopeHeight / 2
            val x = envelopeX - insets.offsetX
            val y = envelopeY - insets.offsetY
            windows[id] = ShellPlannedWindow(id, ShellRect(envelopeX, envelopeY, envelopeWidth, envelopeHeight), size,
                reference.compose(ShellPose(Vector3(x.toFloat(), y.toFloat(), (depthM / reference.scale).toFloat()),
                    scale = scale)), true)
            cursorX += envelopeWidth + ShellDesktopDefaults.GAP_M
            rowHeight = max(rowHeight, envelopeHeight)
        }
        for (id in minimized) {
            val fact = facts[id]
            if(fact==null) {rejected+=id;continue}
            if (!fact.usable) { rejected += id; continue }
            val size = restoredSize(fact, memories[fact.id])
            windows[id] = ShellPlannedWindow(id, ShellRect(0.0, 0.0, size.width.toDouble() / fact.pixelsPerMeter,
                size.height.toDouble() / fact.pixelsPerMeter), size, null, false)
        }
        return ShellFreePlanResult(windows, limited, rejected)
    }

    private fun legal(pose: ShellPose): Boolean =
        pose.position.x.isFinite() && pose.position.y.isFinite() && pose.position.z.isFinite() &&
            pose.rotation.w.isFinite() && pose.rotation.x.isFinite() && pose.rotation.y.isFinite() && pose.rotation.z.isFinite()
}
