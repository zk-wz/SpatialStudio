package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.Entity
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bounded spatial candidates: preview transactions show their target slots; background focus tasks
 * use named frozen rack cards. Current tiled members keep their own real bodies, never edge cards.
 * Nothing here is a business window: each card is one anchor Entity, one scheduler target and one
 * small host raster at the card's own resolution. Cold membership is never walked.
 */
internal class ShellDesktopPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    var cards by mutableStateOf<List<ShellDesktopCard>>(emptyList())
        private set
    val resizeGridPresentation = ShellResizeGridPresentation(scene)
    val canopyGrid = ShellGridMeshPresentation(scene,"canopy-grid")
    val landingPreview = ShellLandingPreview(scene)
    val canopyOutline = ShellCanopyOutlinePreview(scene)
    val rowHints = ShellRowHintPresentation(scene)
    val count get() = active.size

    private val active = LinkedHashMap<String, ShellDesktopCard>()
    private val byTarget = LinkedHashMap<ShellRegionId, ShellDesktopCard>()
    private var lastPlan: ShellDesktopPlan? = null
    private var lastPreview: ShellDesktopPlan? = null
    private var lastGhosts: Set<WindowId> = emptySet()
    private var lastResizeGrid: ShellResizeGrid? = null
    private var lastLanding: ShellLandingTarget? = null
    private var lastCanopyOutline: ShellCanopyOutline? = null
    private var lastReducedMotion: Boolean? = null
    private var lastCanopyGridActive = false
    private var lastGridCardCount = -1
    private var closed = false
    private val gridFade=ShellPreviewFade()
    private val gridScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var gridJob: Job? = null
    private var gridKey: Pair<Float, Float>? = null
    private var gridPose: ShellPose? = null
    private var preparedGrid: ShellPlanarMesh? = null
    private val feedbackFrames=scene.scheduler.registerFrameObserver {now ->
        if(!closed) {
            landingPreview.present(now)
            canopyOutline.present(now)
            val alpha = gridFade.sample(now)
            if (alpha > 0f && preparedGrid != null) uploadGrid()
            canopyGrid.updateOpacity(if (gridPose != null && gridKey?.let(canopyGrid::hasGeometry) == true) alpha else 0f)
        }
    }
    private fun targetGrid(plan: ShellDesktopPlan?, active: Boolean, reduced: Boolean) {
        gridPose = plan?.reference
        if (plan == null) {
            gridFade.clear()
            canopyGrid.updateOpacity(0f)
            return
        }
        val preferences = plan.preferences
        val key = preferences.canopyGeometryKey
        if (gridKey != key) {
            gridJob?.cancel()
            preparedGrid = null
            gridKey = key
            if (!canopyGrid.hasGeometry(key)) {
                canopyGrid.updateOpacity(0f)
                gridJob = gridScope.launch {
                    preparedGrid = withContext(Dispatchers.Default) {
                        ModelRenderTrace.section("ss.canopy.geometry") { preferences.canopySurface.mesh() }
                    }
                }
            }
        }
        gridFade.target(active, scene.frameTimeNanos, reduced)
        if (canopyGrid.hasGeometry(key)) {
            canopyGrid.update(key, plan.reference, gridFade.value) { null }
        } else if (active) uploadGrid()
    }

    // The idle preparation budget and the first visible frame share one upload path.
    fun uploadGrid(): Boolean {
        val geometry = preparedGrid ?: return false
        val pose = gridPose ?: return false
        ModelRenderTrace.section("ss.canopy.upload") {
            canopyGrid.update(gridKey, pose, gridFade.value) { geometry }
        }
        preparedGrid = null
        return true
    }

    fun hideCanopyGridForSwitch() {
        gridFade.clear()
        canopyGrid.updateOpacity(0f)
        lastCanopyGridActive = false
    }

    fun pause() {
        landingPreview.clear();lastLanding=null
        canopyOutline.clear();lastCanopyOutline=null
        gridFade.clear();canopyGrid.updateOpacity(0f)
        lastCanopyGridActive=false
    }

    private var rackOffset = 0
    val rackPageOffset get()=rackOffset
    private var lastFrozenVersion = -1L
    private val rackScroll = ShellRegionScrollAccumulator()
    private val visualContext=ShellComponentContext(ShellComponentRole.RACK_PREVIEW,false,true)
    private val interactiveContext=ShellComponentContext(ShellComponentRole.RACK_PREVIEW,true,true)

    /** Exact same plan references are the normal frame case and must cost one identity compare. */
    fun sync(plan: ShellDesktopPlan?, preview: ShellDesktopPlan?) {
        if (closed) return
        val frozenVersion = scene.frozenFrames.version
        val ghosts = scene.shell.previewGhosts
        val resizeGrid = scene.shell.resizeGrid
        val smallSnap = scene.windowFocus.landing ?: scene.windowSnap.landing
        val freeSnap = if (smallSnap == null) scene.shell.freeLandingTarget else null
        val landing = smallSnap ?: freeSnap ?: scene.shell.managedLandingTarget
        val outline = if (smallSnap == null) scene.shell.canopyLandingTarget else null
        val mode = plan?.topology?.mode
        val reduced = reducedMotion()
        val canopyGridActive = !scene.shell.canopySlideActive && (scene.shell.canopyGridActive || outline != null)
        if (plan === lastPlan && preview === lastPreview && lastFrozenVersion == frozenVersion &&
            lastGhosts == ghosts && lastResizeGrid == resizeGrid && lastLanding == landing &&
            lastCanopyOutline == outline && lastReducedMotion == reduced && lastCanopyGridActive == canopyGridActive) return
        lastPlan = plan
        lastPreview = preview
        lastFrozenVersion = frozenVersion
        lastGhosts = ghosts
        lastResizeGrid = resizeGrid
        lastLanding = landing
        lastCanopyOutline = outline
        lastReducedMotion = reduced
        lastCanopyGridActive = canopyGridActive
        rowHints.update(plan)
        val canopyPlan = plan?.takeIf {it.topology.mode == ShellDesktopMode.CANOPY}
            ?.let {base -> preview?.takeIf {it.topology.mode == ShellDesktopMode.CANOPY} ?: base}
        targetGrid(canopyPlan, canopyGridActive, reduced)
        landingPreview.target(landing, scene.frameTimeNanos, reduced)
        canopyOutline.target(outline, scene.frameTimeNanos, reduced)
        val specs = if (preview == null) mutableListOf()
            else shellDesktopCandidateSpecs(preview, expandedMembers() + ghosts).toMutableList()
        val tiledActive = mode == ShellDesktopMode.TILED
        val gridCount = if (tiledActive && resizeGrid != null) 1 else 0
        resizeGridPresentation.update(resizeGrid.takeIf { tiledActive })
        if (gridCount != lastGridCardCount) {
            StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "desktop_grid",
                fields = mapOf("count" to gridCount.toString(), "visible" to (gridCount > 0).toString()))
            lastGridCardCount = gridCount
        }
        if (plan?.topology?.mode == ShellDesktopMode.FOCUS && preview == null) {
            val tasks = ShellFocusRack.background(plan)
            rackOffset = ShellFocusRack.offset(tasks.size, rackOffset)
            tasks.drop(rackOffset).take(ShellFocusRack.VISIBLE_TASKS).forEachIndexed { index, task ->
                val member = task.members.firstOrNull() ?: return@forEachIndexed
                specs += ShellDesktopCardSpec(member.id, ShellDesktopCardKind.RACK, ShellFocusRack.pose(plan, index),
                    ShellFocusRack.WIDTH_M, ShellFocusRack.HEIGHT_M, plan.windows.getValue(member.id).size, task.id)
            }
        }
        reconcile(specs)
        active.values.forEach { it.syncThumbnails(plan) }
    }

    fun card(key: Any): ShellDesktopCard? = active[key]

    /** Members that are already expanded here: they move as real windows, never as ghost copies. */
    private fun expandedMembers(): Set<WindowId> {
        val membership = scene.shell.desktop.state.value.membership
        if (membership.isEmpty()) return emptySet()
        val result = LinkedHashSet<WindowId>(membership.size)
        for (id in membership.keys) {
            val window = scene.windows[id] ?: continue
            if (window.placed && !window.minimized && window.root.enabledInHierarchy) result += id
        }
        return result
    }

    /** O(1) resolution from the shared draw stack's target id; never scans the card list per frame. */
    fun card(id: ShellRegionId): ShellDesktopCard? = byTarget[id]

    fun pageRack(direction: Int) {
        val count = lastPlan?.let(ShellFocusRack::background)?.size ?: return
        val next = ShellFocusRack.offset(count, rackOffset + direction * ShellFocusRack.VISIBLE_TASKS)
        if (next != rackOffset) {
            rackOffset = next; lastFrozenVersion = -1
            lastPlan?.let(scene.frozenFrames::retargetRack)
        }
    }
    fun routeScroll(key: Any, delta: PointerAxisDelta): Boolean {
        if (active[key]?.kind != ShellDesktopCardKind.RACK) return false
        if (delta.vertical == 0f && delta.horizontal == 0f) return false
        val step = if (delta.source == PointerAxisSource.WHEEL)
            if ((if(delta.vertical!=0f)delta.vertical else delta.horizontal)>0f)1 else -1
        else rackScroll.add(delta, 80f)
        if (step != 0) pageRack(step)
        return true
    }
    fun endScroll() = rackScroll.reset()
    fun rackMemberPose(plan: ShellDesktopPlan, id: com.zkwz.spatialstudio.runtime.api.WindowId, geometry: ModelGeometry,
        ensureVisible: Boolean=true,offset: Int=rackOffset): ShellPose? {
        val task = ShellFocusRack.task(plan, id) ?: return null
        val tasks = ShellFocusRack.background(plan)
        val index = tasks.indexOfFirst { it.id == task.id }.coerceAtLeast(0)
        var pageOffset=offset
        if (ensureVisible && index !in rackOffset until rackOffset + ShellFocusRack.VISIBLE_TASKS) {
            rackOffset = ShellFocusRack.offset(tasks.size,index / ShellFocusRack.VISIBLE_TASKS * ShellFocusRack.VISIBLE_TASKS)
            pageOffset=rackOffset;lastFrozenVersion = -1
        }
        val slot = ShellFocusRack.member(task.members.size, task.members.indexOfFirst { it.id == id },
            geometry.widthM, geometry.heightM)
        val anchor = ShellFocusRack.pose(plan, index - pageOffset)
        return anchor.compose(ShellPose(slot.position, scale = slot.widthM / geometry.widthM))
    }

    /**
     * Central component policy input. A ghost is never ready, so it resolves to VISUAL_ONLY (real
     * pixels, no hit). An edge card becomes INTERACTIVE only after its own raster committed a frame.
     */
    fun componentContext(card: ShellDesktopCard): ShellComponentContext =
        if(card.interactive && scene.hostRasters[card.key]?.visible==true)interactiveContext else visualContext

    private fun reconcile(specs: List<ShellDesktopCardSpec>) {
        val wanted = LinkedHashSet<String>(specs.size)
        val ppm = shellDesktopCardPixelsPerMeter(scene)
        val retargets = ArrayList<ShellTransitionTarget>()
        var membershipChanged = false
        for (spec in specs) {
            if (!spec.widthM.isFinite() || spec.widthM <= 0f ||
                !spec.heightM.isFinite() || spec.heightM <= 0f) continue
            val key = shellDesktopCardKey(spec.windowId, spec.kind, spec.taskId)
            if (!wanted.add(key)) continue
            val existing = active[key]
            if (existing == null) {
                val pixels = shellDesktopCardPixels(spec.kind,spec.widthM, spec.heightM, ppm)
                val card = ShellDesktopCard(scene, key, spec.kind, spec.windowId, scene.nextRegionId(), Entity(),
                    IntSize(pixels.width, pixels.height), spec.widthM, spec.heightM, spec.contentSize, spec.pose,
                    spec.taskId)
                active[key] = card
                byTarget[card.id] = card
                membershipChanged = true
            } else if (existing.update(spec, ppm)) {
                retargets += ShellTransitionTarget(existing.target, spec.pose)
            }
        }
        for (key in active.keys.filterNot { it in wanted }) {
            val card = active.remove(key) ?: continue
            byTarget.remove(card.id)
            card.close()
            membershipChanged = true
        }
        if (membershipChanged) cards = active.values.toList()
        if (retargets.isNotEmpty()) {
            scene.scheduler.submit(ShellTransitionBatch(retargets, reducedMotion()))
        }
    }

    private fun reducedMotion(): Boolean =
        (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion

    override fun close() {
        if (closed) return
        closed = true
        lastPlan = null
        lastPreview = null
        val stale = active.values.toList()
        active.clear()
        byTarget.clear()
        cards = emptyList()
        resizeGridPresentation.close()
        gridScope.cancel()
        preparedGrid = null
        canopyGrid.close()
        feedbackFrames.close()
        landingPreview.close()
        canopyOutline.close()
        rowHints.close()
        for (card in stale) card.close()
    }
}
