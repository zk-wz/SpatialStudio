package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.max
import kotlin.math.tan

/**
 * Real constraints of one business window. Content pixels are joined to meters only through this
 * window's ppm. Attached panels are recorded per side; the title band always occupies the top edge,
 * so a top panel shares that band instead of adding a second one.
 */
internal data class ShellWindowFacts(
    val id: WindowId, val sizing: LinuxWindowSizing, val pixelsPerMeter: Float, val pose: ShellPose,
    val minimized: Boolean = false, val contentReady: Boolean = true, val manageable: Boolean = true,
    val modal: Boolean = false, val captured: Boolean = false, val guestDrag: Boolean = false, val resizing: Boolean = false,
    val accessoryLeftM: Double = 0.0, val accessoryRightM: Double = 0.0,
    val accessoryTopM: Double = 0.0, val accessoryBottomM: Double = 0.0,
    val followOwner: WindowId? = null,
) {
    /** Constraint updates can precede the real buffer that fits their new bounds. */
    val constraintsValid get() = pixelsPerMeter.isFinite() && pixelsPerMeter > 0f &&
        sizing.width > 0 && sizing.height > 0 && sizing.minWidth > 0 && sizing.minHeight > 0 &&
        sizing.maxWidth >= sizing.minWidth && sizing.maxHeight >= sizing.minHeight
    val usable get() = constraintsValid && sizing.width in sizing.minWidth..sizing.maxWidth &&
        sizing.height in sizing.minHeight..sizing.maxHeight
    val widthM get() = sizing.width.toDouble() / pixelsPerMeter
    val heightM get() = sizing.height.toDouble() / pixelsPerMeter
    /**
     * Real outside frame/edge and corner-hit reserve. A narrow body must keep the same physical
     * clearance as a wide one; using the body width alone let adjacent focused frames overlap.
     */
    val envelopeSideM get() = when {
        minimized -> 0.0
        sizing.isFullyFixed -> ShellDesktopDefaults.FREE_FIXED_SIDE_M
        else -> ShellDesktopDefaults.FREE_SIDE_M
    }
    val topExtentM get() = max(ShellDesktopDefaults.TITLE_M, accessoryTopM)
    val bottomExtentM get() = accessoryBottomM
    /** Complete body envelope; the layout rect is this, while the presented pose stays the body. */
    private val leftExtent get()=max(widthM/2+accessoryLeftM,ModelWindowChrome.TITLE_WIDTH_M.toDouble()/2)
    private val rightExtent get()=max(widthM/2+accessoryRightM,ModelWindowChrome.TITLE_WIDTH_M.toDouble()/2)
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
)

/** Transient request hint; it never becomes a second viewport source. */
internal data class ShellNavigation(val center: WindowId? = null, val reveal: WindowId? = null)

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
)
internal sealed interface ShellPlanResult {
    data class Success(val plan: ShellDesktopPlan) : ShellPlanResult
    data class Rejected(val reason: ShellPlanRejection, val windows: List<WindowId> = emptyList()) : ShellPlanResult
}
internal interface ShellLayoutStrategy { fun plan(input: ShellLayoutInput): ShellPlanResult }
internal object ShellDesktopDefaults {
    const val CELL_M = .04
    const val MIN_WIDTH = 12
    const val MAX_WIDTH = 40
    const val MIN_HEIGHT = 8
    const val MAX_HEIGHT = 22
    const val ROW_HEIGHT = 24
    const val GAP_M = .04
    /** First unbounded column width; a fresh member takes it instead of its own free size. */
    const val DEFAULT_COLUMN_CELLS = 28
    val TITLE_M = ModelWindowChrome.HEIGHT_M.toDouble()
    const val FOCUS_WIDTH_M = 2.0
    const val FOCUS_HEIGHT_M = 1.05
    const val SAFE_YAW_DEGREES = 55.0
    const val SAFE_PITCH_DEGREES = 35.0
    const val FREE_DEPTH_M = .12
    /** Outboard free frame: corner hit plus frame outset, because both are real input bounds. */
    val FREE_SIDE_M = (ShellFrameLayout.FRAME_OUTSET + ShellFrameLayout.CORNER_HIT_SIZE / 2f).toDouble()
    /** A fixed free window hides its corners and keeps only the edge band. */
    val FREE_FIXED_SIDE_M = ShellFrameLayout.EDGE_DEPTH.toDouble()
    /** The lower toolbar and its gap; the body's own bottom edge is not the envelope's bottom. */
    val FREE_BOTTOM_M = (ModelWindowChrome.GAP_M + ModelWindowChrome.HEIGHT_M).toDouble()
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
    }

    private fun insets(fact: ShellWindowFacts,widthM: Double): Insets {
        val frame = if (fact.sizing.isFullyFixed) ShellDesktopDefaults.FREE_FIXED_SIDE_M else ShellDesktopDefaults.FREE_SIDE_M
        val side=max(frame,(ModelWindowChrome.WIDTH_M-widthM)/2)
        return Insets(
            left = max(side, fact.accessoryLeftM), right = max(side, fact.accessoryRightM),
            top = max(side, fact.accessoryTopM), bottom = max(ShellDesktopDefaults.FREE_BOTTOM_M, fact.accessoryBottomM))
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
        val distance = preferences.distanceM.toDouble()
        val halfWidth = distance * tan(ShellDesktopDefaults.SAFE_YAW_DEGREES * Math.PI / 180)
        val halfHeight = distance * tan(ShellDesktopDefaults.SAFE_PITCH_DEGREES * Math.PI / 180)
        var cursorX = -halfWidth
        var cursorTop = halfHeight
        var rowHeight = 0.0
        fun content(fact: ShellWindowFacts): ShellContentSize {
            val memory = memories[fact.id]
            return if (memory != null && memory.widthPx in fact.sizing.minWidth..fact.sizing.maxWidth &&
                memory.heightPx in fact.sizing.minHeight..fact.sizing.maxHeight) {
                ShellContentSize(memory.widthPx, memory.heightPx)
            } else ShellContentSize(fact.sizing.width, fact.sizing.height)
        }
        fun preserved(id: WindowId, fact: ShellWindowFacts, size: ShellContentSize, insets: Insets) {
            val local = reference.relative(fact.pose)
            val bodyX = local.position.x.toDouble()
            val bodyY = local.position.y.toDouble()
            windows[id] = ShellPlannedWindow(id,
                ShellRect(bodyX + insets.offsetX, bodyY + insets.offsetY,
                    size.width / fact.pixelsPerMeter + insets.width, size.height / fact.pixelsPerMeter + insets.height),
                size, fact.pose, true)
        }
        for (id in visible) {
            val fact = facts[id]
            if(fact==null) {rejected+=id;continue}
            if (!fact.usable) { rejected += id; continue }
            val size = content(fact)
            val insets = insets(fact,size.width.toDouble()/fact.pixelsPerMeter)
            val width = size.width.toDouble() / fact.pixelsPerMeter
            val height = size.height.toDouble() / fact.pixelsPerMeter
            val envelopeWidth = width + insets.width
            val envelopeHeight = height + insets.height
            val fitsRow = envelopeWidth <= halfWidth * 2 && envelopeHeight <= halfHeight * 2
            val kept = !reflow && legal(fact.pose)
            if (!fitsRow || kept) {
                if (kept) {
                    preserved(id, fact, size, insets)
                    if (!fitsRow) limited[id] = ShellPlanRejection.NO_FEASIBLE_LAYOUT
                } else if (legal(fact.pose)) {
                    preserved(id, fact, size, insets)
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
                    preserved(id, fact, size, insets)
                    limited[id] = ShellPlanRejection.NO_FEASIBLE_LAYOUT
                } else rejected += id
                continue
            }
            val envelopeX = cursorX + envelopeWidth / 2
            val envelopeY = cursorTop - envelopeHeight / 2
            val x = envelopeX - insets.offsetX
            val y = envelopeY - insets.offsetY
            windows[id] = ShellPlannedWindow(id, ShellRect(envelopeX, envelopeY, envelopeWidth, envelopeHeight), size,
                reference.compose(ShellPose(Vector3(x.toFloat(), y.toFloat(), depthM.toFloat()))), true)
            cursorX += envelopeWidth + ShellDesktopDefaults.GAP_M
            rowHeight = max(rowHeight, envelopeHeight)
        }
        for (id in minimized) {
            val fact = facts[id]
            if(fact==null) {rejected+=id;continue}
            if (!fact.usable) { rejected += id; continue }
            val size = content(fact)
            windows[id] = ShellPlannedWindow(id, ShellRect(0.0, 0.0, size.width.toDouble() / fact.pixelsPerMeter,
                size.height.toDouble() / fact.pixelsPerMeter), size, null, false)
        }
        return ShellFreePlanResult(windows, limited, rejected)
    }

    private fun legal(pose: ShellPose): Boolean =
        pose.position.x.isFinite() && pose.position.y.isFinite() && pose.position.z.isFinite() &&
            pose.rotation.w.isFinite() && pose.rotation.x.isFinite() && pose.rotation.y.isFinite() && pose.rotation.z.isFinite()
}
