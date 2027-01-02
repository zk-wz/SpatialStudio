@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialViewAttachments
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.pico.spatial.ui.foundation.gesture.data.InputDevicePose
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.input.pointer.position3d
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.sqrt

internal data class ModelWindowLayout(val window: ModelWindow,val geometry: ModelGeometry,val minimized: Boolean,
    val chrome: List<ModelChromePart>)
internal data class ModelPanelLayout(val entry: ModelPanelEntry,val size: androidx.compose.ui.unit.IntSize,val alpha: Float,val ownerAlpha: Float,val popupAnchor: androidx.compose.ui.unit.IntRect,val popupViewport: androidx.compose.ui.unit.IntSize,val visualProgress: Float)

/** The visual background commit is distinct from the catalog's durable selection. */
private data class EnvironmentPresentation(val id: String? = null, val switching: Boolean = false, val surface: SceneSurfaceSource? = null)
internal class WorldEnvironmentReplay(val id: String) {
    val completed = CompletableDeferred<Boolean>()
}

internal class ImmersiveScene(val host: SpatialWindowHost, val activity: ComponentActivity) : ImmersiveWindowPresenter, AutoCloseable {
    // Passthrough is ready before saved scenery.
    private var backdrop: PassthroughBackdrop? = null
    private val defaultLighting = StageDefaultLighting()
    internal fun useDefaultEnvironmentLighting(enabled: Boolean) = defaultLighting.setEnabled(enabled)
    fun environmentOwner(photo: Boolean): Entity = checkNotNull(backdrop).let { if (photo) it.photoScenery else it.scenery }
    internal fun updateEnvironmentVisibility(visible: Boolean, photoSurface: Entity? = null) {
        backdrop?.updateEnvironmentVisibility(visible, photoSurface)
    }
    private val environmentPresentation = MutableStateFlow(EnvironmentPresentation())
    private val passthroughMaskHidden = MutableStateFlow(true)
    private var worldImportConcealsPassthrough = false
    private val passthroughConcealed get() = environmentPresentation.value.switching || worldImportConcealsPassthrough
    internal val propSceneSurface get() = environmentPresentation.value.surface.takeUnless { passthroughConcealed }
    internal var worldEnvironmentReplay by mutableStateOf<WorldEnvironmentReplay?>(null)
        private set

    private suspend fun awaitConcealedPassthrough() {
        finishPassthroughDrawing()
        passthroughApertures.forEach { it.clearHighlight() }
        // Wait for the actual empty mask submission, not a fixed animation delay.
        passthroughMaskHidden.first { it }
    }

    internal suspend fun concealPassthroughForEnvironment() {
        environmentPresentation.value = environmentPresentation.value.copy(switching = true)
        modelPlacement.endSceneDrag()
        awaitConcealedPassthrough()
    }

    internal fun environmentPresented(id: String?, geometry: SceneSurfaceSource? = null) {
        environmentPresentation.value = EnvironmentPresentation(id, surface = if (id == null) roomSensing.propSurfaces else geometry)
    }

    internal suspend fun concealPassthroughForWorldImport() {
        worldImportConcealsPassthrough = true
        modelPlacement.endSceneDrag()
        awaitConcealedPassthrough()
    }

    internal fun finishWorldImportPassthrough() { worldImportConcealsPassthrough = false }

    /** Clear-selection can persist before its scenery fade ends; wait for the actual visual commit. */
    internal fun environmentRegionIds()=passthroughApertures.map {it.id}.toSet()
    internal fun environmentRegionOpening(id:Long?)=passthroughApertures.any {it.id==id && it.openingAnimationRunning}
    internal fun clearEnvironmentOnboarding(baseline:Set<Long>) {
        if (drawingPermissionRequest?.handReady == false) handPermissionRequested = false
        drawingPermissionRequest=null
        drawingPermissionDenied=false
        modelPlacement.clearLesson()
        finishPassthroughDrawing()
        passthroughApertures.filter {it.id !in baseline}.toList().forEach(::closePassthroughRegion)
    }

    internal suspend fun awaitEnvironmentPresentation(id: String?, source: WorkspaceEnvironmentSource): Boolean =
        combine(environmentPresentation, source.state) { presentation, selection ->
            when {
                selection.activeId != id || selection.pendingId != null -> false
                !presentation.switching && presentation.id == id -> true
                else -> null
            }
        }.first { it != null } == true

    /** Same-background world imports reuse the existing loaded hierarchy but replay its fade. */
    internal suspend fun replayWorldEnvironment(id: String): Boolean {
        val request = WorldEnvironmentReplay(id)
        worldEnvironmentReplay = request
        return try { request.completed.await() }
        finally { if (worldEnvironmentReplay === request) worldEnvironmentReplay = null }
    }

    internal val passthroughApertures = mutableStateListOf<PassthroughAperture>()
    internal var passthroughDrawing by mutableStateOf<PassthroughDrawing?>(null)
        private set
    internal val propSurfaces = PropSurfaces()
    internal val roomSensing = RoomSensing(this)
    private var nextPassthroughRegionId = 1L
    private var selectedPassthroughRegionId by mutableStateOf<Long?>(null)
    internal var passthroughRegionFailed by mutableStateOf(false)
        private set
    val sink=checkNotNull(host.surfaceSink())
    val owner=Entity()
    val resources=ModelResources()
    override val modelPlacement = ImmersiveModelPlacement(this)
    internal val onboarding = FullSpaceOnboarding(this, com.zkwz.spatialstudio.windowhost.BuildConfig.DEBUG && host.workspace.playOnboardingEveryEntry)
    internal val notifications = ShellNotifications(this)
    override fun showSystemNotification(title: String, message: String?, durationMillis: Long?) =
        notifications.show(title, message, durationMillis)
    internal val hostRasters=mutableMapOf<Any,ModelHostRaster>()
    val modeSelection = ShellModeSelection()
    fun contentKey(id: WindowId) = "content-${id.raw}"
    fun chromeKey(id: WindowId,part: ModelChromePart)="chrome-${part.name.lowercase()}-${id.raw}"
    fun isChromeKey(key: Any,id: WindowId)=ModelChromePart.entries.any {key==chromeKey(id,it)}
    private val stageControlsTarget=ShellTargetId.Region(ShellRegionId(-1))
    internal fun componentOwner(key: Any,id: WindowId?): ShellTargetId = when {
        keyboard.owns(key) ->keyboard.displayTarget
        key==ShellNavigationBar.KEY || key==ShellNavigationBar.UTILITY_GLASS_KEY || key==ShellNavigationBar.UTILITY_TOOLTIP_KEY || key==ShellNavigationBar.SHORTCUTS_KEY || key==ShellNavigationBar.SHORTCUTS_GLASS_KEY || key==ShellNavigationBar.TITLE_KEY ||
            key==ShellNavigationBar.OPERATION_KEY || key==ShellNavigationBar.UTILITY_RAIL_KEY || key==ShellNavigationBar.OVERFLOW_CARD_KEY || key is NavigationCardKey ->
            ShellTargetId.Window(ShellNavigationBar.Window)
        isShellDesktopCardKey(key) ->checkNotNull(desktopPresentation.card(key)).target
        region.ownsKey(key) ->region.target
        id!=null ->ShellTargetId.Window(id)
        else ->stageControlsTarget
    }
    internal fun componentKind(key: Any,id: WindowId?): ShellComponentKind = when {
        isShellDesktopCardKey(key) ->ShellComponentKind.PREVIEW
        key==region.barKey || key==region.tooltipKey ->ShellComponentKind.REGION_NAVIGATION
        region.isMenuKey(key) ->ShellComponentKind.REGION_MENU
        region.isOperationsKey(key) ->ShellComponentKind.REGION_NAVIGATION
        region.isEmptyKey(key) || key==region.desktopBadgeKey ->ShellComponentKind.REGION_EMPTY
        id!=null && key=="content-${id.raw}" ->ShellComponentKind.BODY
        id!=null && key==chromeKey(id,ModelChromePart.TITLE) ->ShellComponentKind.WINDOW_HANDLE
        id!=null && isChromeKey(key,id) ->ShellComponentKind.WINDOW_ACTIONS
        isSideControls(key) ->ShellComponentKind.WINDOW_ACTIONS
        panels.entries[key]?.semanticKey==TRANSLATION_ACCESSORY_PANEL_KEY ->ShellComponentKind.REQUIRED_PANEL
        else ->ShellComponentKind.REQUIRED_PANEL
    }
    private val controlContext=ShellComponentContext(ShellComponentRole.FREE_WINDOW,true,true)
    private val absentContext=ShellComponentContext(ShellComponentRole.FREE_WINDOW,false,false)
    private val regionContexts=mutableMapOf<Any,ShellComponentContext>()
    internal fun componentContext(key: Any,id: WindowId?): ShellComponentContext {
        if(key==FullSpaceOnboardingKey && !onboarding.showGuideInput || key==FullOnboardingCueKey && !onboarding.showCueInput)
            return controlContext.copy(ready=false)
        if(isShellDesktopCardKey(key))return desktopPresentation.card(key)?.let(desktopPresentation::componentContext)?:absentContext
        if(region.ownsKey(key))return regionComponentContext(region,key)
        return if(id==null)controlContext else windows[id]?.let(shell::componentContext)?:absentContext
    }
    /** Every fixed region face certifies its own raster, independently of member content. */
    internal fun regionComponentContext(value: ShellRegionPresentation,key: Any=value.barKey): ShellComponentContext {
        val ready=hostRasters[key]?.visible==true && !shell.transitions.preparing
        val visible=value.surfaceAttached(key)
        val previous=regionContexts[key]
        if(previous!=null && previous.ready==ready && previous.visible==visible &&
            previous.managementBlocked==shell.transitions.preparing)return previous
        return ShellComponentContext(ShellComponentRole.MANAGED_REGION,ready,visible,
            managementBlocked=shell.transitions.preparing).also {regionContexts[key]=it}
    }
    internal fun componentExposure(key: Any,id: WindowId?): ShellComponentExposure =
        ShellComponents.resolve(componentKind(key,id),componentContext(key,id))
    fun registerHostRaster(raster: ModelHostRaster): AutoCloseable {
        hostRasters.put(raster.key,raster)?.takeUnless {it===raster}?.close()
        raster.bind(mounted[raster.key])
        return AutoCloseable {if(hostRasters[raster.key]===raster)hostRasters.remove(raster.key)}
    }
    private var compositionCount=0L
    internal fun recordComposition() {ModelRenderTrace.counter("ss.compose.workspace",++compositionCount)}
    private var spatialContentCompositionCount=0L
    internal fun recordSpatialContentComposition() {ModelRenderTrace.counter("ss.compose.spatial_content",++spatialContentCompositionCount)}
    var presentationFrame=0L;private set
    private var sortViewer: Vector3?=null
    private var sortForward=Vector3(0f,0f,-1f)
    internal val drawLayers=ModelWindowLayers()
    private var farthestWindow=0f
    internal fun inputOrderSnapshot(): List<Any> = drawLayers.stack.inputOrder.ifEmpty {occlusion.priority.snapshot()}
    private val environmentDrawOrders=mutableSetOf<EnvironmentDrawOrder>()
    fun registerEnvironmentDrawOrder(order: EnvironmentDrawOrder): AutoCloseable {
        environmentDrawOrders+=order
        try {sortViewer?.let {order.sync(it,maxOf(farthestWindow,drawLayers.maximumSortDistance))}}
        catch(failure: Exception) {environmentDrawOrders-=order;throw failure}
        return AutoCloseable {environmentDrawOrders-=order}
    }
    private fun updateForegroundGroup(): Set<Any> {
        val desktop = shell.desktop.state.value
        val localLayers = desktop.mode.usesLocalWindowLayers
        val managedRegion=region.active && !onboarding.active || managedOnboardingActive && localLayers
        val snapGroups = windowSnap.groups().values
        val switching = windowFocus.switchingGroups()
        if (!managedRegion && snapGroups.isEmpty() && switching.isEmpty()) {
            occlusion.setContainerPolicy(null)
            occlusion.setForeground(emptySet())
            return emptySet()
        }
        val membership = desktop.membership
        val containerFocused=focusedTarget==region.target || (focusedTarget as? ShellTargetId.Window)?.id in membership
        val inactive=membership.keys.filterTo(hashSetOf<Any>()) {!shell.occlusionCasterReady(it)}
        val openMenu = region.independentMenuKey.takeIf { key ->
            !onboarding.active && localLayers && region.surfaceVisible(key) && hostRasters[key]?.visible == true
        }
        val freeWindows = if (managedRegion && localLayers) windows.values.mapNotNullTo(hashSetOf()) { window ->
            window.id.takeIf { window.hasWindowFrame && !window.persistent && it !in membership }
        } else emptySet()
        val policy = ModelContainerPolicy(region.id.takeIf { managedRegion },
            membership.keys, inactive, usesLocalWindowLayers = managedRegion && localLayers,
            compactControls = region.barKey.takeIf { !onboarding.active && region.active && localLayers }, expandedMenu = openMenu,
            expandedMenuFocused = openMenu != null && focusedTarget == region.target,
            windowGroups = snapGroups + switching, freeWindows = freeWindows)
        occlusion.setContainerPolicy(policy)
        val foreground=policy.focusGroup(containerFocused)
        occlusion.setForeground(foreground)
        return foreground
    }
    private fun updateDrawOrder(now: Long=java.lang.System.nanoTime(), activeGroup: Set<Any>?=null) {
        // Use one tracking sample for both axes. Retain the last valid reference through a gap.
        val pose=head.latestData?.hmdPose
        pose?.position?.let {owner.convertPositionFrom(it,null)}?.takeIf {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        }?.let {sortViewer=it}
        val viewer=sortViewer?:return
        if(pose!=null) {
            val direction=owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(Vector3(0f,0f,-1f)),null)-viewer
            val length=kotlin.math.sqrt(direction.x*direction.x+direction.y*direction.y+direction.z*direction.z)
            if(length.isFinite() && length>.00001f)sortForward=direction*(1f/length)
        }
        // Sample every root once. Snapped members share their anchor's distance and depth.
        farthestWindow=0f
        for (window in windows.values) {
            val d=window.root.convertPositionTo(Vector3.ZERO,owner)-viewer
            val distance=sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
            if(distance.isFinite())farthestWindow=maxOf(farthestWindow,distance)
            window.sortDistance=distance
            window.sortDepth=d.x*sortForward.x+d.y*sortForward.y+d.z*sortForward.z
        }
        val foreground=activeGroup ?: updateForegroundGroup()
        val families=occlusion.priority.snapshot()
        val visible=ArrayList<ModelWindowStack.Window>(families.size+desktopPresentation.count)
        fun append(id: Any) {
            if(id==keyboard.family) {
                val position=keyboard.pose?.position
                if(keyboard.visible && position!=null) {
                    val d=position-viewer
                    visible+=ModelWindowStack.Window(id,keyboard.pinned,kotlin.math.sqrt(d.x*d.x+d.y*d.y+d.z*d.z),
                        d.x*sortForward.x+d.y*sortForward.y+d.z*sortForward.z)
                }
                return
            }
            val card=(id as? ShellRegionId)?.let(desktopPresentation::card)
            val regionAnchor = when (id) {
                region.id -> region.root.takeIf { region.active }
                region.independentMenuKey -> region.menuAnchor.takeIf { id == occlusion.containerPolicy?.expandedMenu }
                else -> null
            }
            val entity = card?.anchor ?: regionAnchor
            if (entity != null) {
                val d=entity.convertPositionTo(Vector3.ZERO,owner)-viewer
                visible+=ModelWindowStack.Window(id,false,kotlin.math.sqrt(d.x*d.x+d.y*d.y+d.z*d.z),
                    d.x*sortForward.x+d.y*sortForward.y+d.z*sortForward.z)
            } else (id as? WindowId)?.let(windows::get)?.takeIf {
                it.placed && !it.minimized && it.root.enabledInHierarchy && !it.waitingForDesktopReveal
            }?.let {window ->
                val anchor = windowSnap.owner(window.id)?.let(windows::get) ?: window
                visible+=ModelWindowStack.Window(window.id,occlusion.priority.isPinned(window.id),anchor.sortDistance,anchor.sortDepth)
            }
        }
        families.forEach(::append)
        val ghosts = buildSet<Any> {
            for (card in desktopPresentation.cards) if (card.kind==ShellDesktopCardKind.GHOST) {
                append(card.id)
                add(card.id)
            }
        }
        frozenFrames.appendStack(visible,viewer,sortForward)
        navigationBar.presentation?.takeIf { it.placed && it.root.enabledInHierarchy && (!onboarding.active || onboarding.teachingNavigation) }?.let {window ->
            val position=window.shellPose().position
            val delta=position-viewer
            visible+=ModelWindowStack.Window(window.id,false,sqrt(delta.x*delta.x+delta.y*delta.y+delta.z*delta.z),
                delta.x*sortForward.x+delta.y*sortForward.y+delta.z*sortForward.z)
        }
        val stack=drawLayers.stack
        val landingFeedback = buildSet<Any> {
            if (desktopPresentation.landingPreview.visible) add(desktopPresentation.landingPreview.stackId)
            if (desktopPresentation.canopyOutline.visible) add(desktopPresentation.canopyOutline.stackId)
            addAll(windowSnap.activationPreviewIds)
            for (highlight in onboardingSnapHighlights.values) if (highlight.visible) add(highlight.stackId)
            onboardingFocusHighlight?.takeIf {it.visible}?.let {add(it.stackId)}
            onboardingCanopyHighlight?.takeIf {it.visible}?.let {add(it.stackId)}
            onboardingTrackHighlight?.takeIf {it.visible}?.let {add(it.stackId)}
        }
        val background = buildSet<Any> {
            addAll(passthroughApertures)
            passthroughDrawing?.let {add(it)}
            addAll(desktopPresentation.rowHints.visibleIds)
            addAll(landingFeedback)
            if(desktopPresentation.canopyGrid.visible) add(desktopPresentation.canopyGrid.stackId)
            if(desktopPresentation.resizeGridPresentation.visible) add(desktopPresentation.resizeGridPresentation.stackId)
        }
        // Landing previews remain input-free, above the dragged bodies and their foreground group.
        val feedback = if (landingFeedback.isEmpty() && passthroughDrawing==null) ghosts else buildSet {
            addAll(ghosts)
            addAll(landingFeedback)
            passthroughDrawing?.let {add(it)}
        }
        drawLayers.windowOrderFacts(visible,feedback)
        val desired = stack.desired(visible, background, foreground, feedback, occlusion.containerPolicy)
        val pins = if (visible.none {it.pinned}) emptySet() else visible.mapNotNullTo(hashSetOf()) {if (it.pinned) it.id else null}
        stack.update(desired,pins,now,occlusion.containerPolicy) {a,b ->
            !scheduler.windowMotionActive &&
                ((a is WindowId && b is WindowId && overlaps(a,b)) || drawLayers.overlaps(a,b,owner,viewer))
        }
    }
    private fun syncDrawLeaves() {sortViewer?.let {viewer ->
        drawLayers.sync(owner,viewer,sortForward) {passthroughView()?.baseline}
        val maximum=maxOf(farthestWindow,drawLayers.maximumSortDistance)
        environmentDrawOrders.forEach {it.sync(viewer,maximum)}
    }}
    val head=HMDTrackingProvider()
    private class HeadSamples {
        @Volatile var latest: com.pico.spatial.tracking.hmd.HMDTrackingData?=null
        @Volatile var receivedAt=0L
        val listener=com.pico.spatial.tracking.DataProvider.DataListener<com.pico.spatial.tracking.hmd.HMDTrackingData> {
            latest=it;receivedAt=java.lang.System.nanoTime()
        }
    }
    private var headSamples: HeadSamples?=null
    private var reportedHeadState: com.pico.spatial.tracking.DataProvider.State?=null
    private var reportedHeadSupport: com.pico.spatial.tracking.DataProvider.SupportState?=null
    private var reportedHeadSample=false
    private var headReports=0
    internal fun headReadiness()=mapOf("state" to head.state.name,"support" to head.supportState.name,
        "callbackSample" to (headSamples?.latest!=null).toString(),"frames" to presentationFrame.toString())
    private fun reportHeadReadiness() {
        if(presentationReady || headReports>=4)return
        val state=head.state;val support=head.supportState;val sample=headSamples?.latest!=null
        if(state==reportedHeadState && support==reportedHeadSupport && sample==reportedHeadSample)return
        reportedHeadState=state;reportedHeadSupport=support;reportedHeadSample=sample;headReports++
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_tracking",result="entry_state",fields=headReadiness())
    }
    private fun startHeadTracking() {
        if(headSamples!=null)return
        val samples=HeadSamples()
        headSamples=samples
        head.addListener(samples.listener)
        head.start()
    }
    private fun stopHeadTracking() {
        val samples=headSamples
        headSamples=null
        notifications.pauseTracking()
        if(samples!=null)head.removeListener(samples.listener)
        head.stop()
    }
    fun placementPose(): com.pico.spatial.tracking.hmd.HMDPose? {
        if(head.state!=com.pico.spatial.tracking.DataProvider.State.STARTED ||
            head.supportState!=com.pico.spatial.tracking.DataProvider.SupportState.SUPPORTED)return null
        return headSamples?.latest?.hmdPose
    }

    internal fun passthroughView(): PassthroughView? {
        val head = placementPose() ?: return null
        val eye = owner.convertPositionFrom(head.position, null)
        val rotation = owner.convertRotationFrom(head.rotation, null)
        val forward = rotation.rotateVector(Vector3(0f, 0f, -1f))
        return PassthroughView(eye, EnvironmentCutoutDirection.fromOffset(forward),
            rotation.rotateVector(Vector3(PASSTHROUGH_APPROXIMATE_IPD_M, 0f, 0f)))
    }
    private val eyes=com.pico.spatial.tracking.eye.EyeTrackingProvider()
    private class EyeSamples {
        @Volatile var latest: com.pico.spatial.tracking.eye.EyeTrackingData?=null
        @Volatile var receivedAt=0L
        val listener=com.pico.spatial.tracking.DataProvider.DataListener<com.pico.spatial.tracking.eye.EyeTrackingData> {
            latest=it;receivedAt=java.lang.System.nanoTime()
        }
    }
    private var eyeSamples: EyeSamples?=null
    private var gazeOverlay: ShellGazeOverlay?=null
    private class ControllerHoverSession : AutoCloseable {
        private val provider=ControllerTrackingProvider()
        private val samples=ModelControllerHoverSamples()
        private val listener=DataProvider.DataListener<ControllerTrackingData> {
            samples.received(it,java.lang.System.nanoTime())
        }
        init {provider.addListener(listener);provider.start()}
        fun current(): ControllerTrackingData? =
            if(provider.state==DataProvider.State.STARTED && provider.supportState==DataProvider.SupportState.SUPPORTED)
                samples.current(java.lang.System.nanoTime()) else null
        override fun close() {provider.removeListener(listener);provider.stop()}
    }
    private var controllerHoverSession: ControllerHoverSession?=null
    private fun syncControllerHover() {
        if(active && !closed && systemInputMode==WorkspaceInteractionMode.CONTROLLER) {
            if(controllerHoverSession==null)controllerHoverSession=ControllerHoverSession()
        } else {controllerHoverSession?.close();controllerHoverSession=null}
    }
    private var systemInputMode=WorkspaceInteractionMode.UNKNOWN
    val gazeInteractionEnabled get()=systemInputMode.allowsGaze
    fun inputSourceFor(eventSource: WorkspaceInputSource)=systemInputMode.inputSource(eventSource)
    private val inputModeObserver=WorkspaceInteractionModeObserver(activity.contentResolver) {mode ->
        val wasSpatialHover=gazeInteractionEnabled || systemInputMode==WorkspaceInteractionMode.CONTROLLER
        systemInputMode=mode
        controlHover.clear()
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_input_mode",result=mode.name.lowercase())
        mode.source?.let(uiInput::selectInputSource)
        if(!gazeInteractionEnabled) {
            gazeOverlay?.hide()
            uiInput.gaze(null,null,null)
        }
        if(wasSpatialHover)windows.values.forEach {it.clearGazeProximity()}
        syncControllerHover()
        syncEyeTracking()
    }
    fun syncEyeTracking() {
        val allowed=!closed && active && gazeInteractionEnabled &&
            androidx.core.content.ContextCompat.checkSelfPermission(activity,EYE_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED
        if(allowed && eyeSamples==null) {
            val samples=EyeSamples();eyeSamples=samples
            eyes.addListener(samples.listener);eyes.start()
        } else if(!allowed)stopEyeTracking()
    }
    private fun stopEyeTracking() {
        gazeOverlay?.hide()
        val samples=eyeSamples?:return
        eyeSamples=null;eyes.removeListener(samples.listener);eyes.stop()
    }
    var clearNativeFocus: () -> Unit = {activity.currentFocus?.clearFocus()}
    internal val textInput=HostTextInput((activity.applicationContext as SpatialWindowHostProvider).chineseInput, host,
        onEditorInteraction={hardwareKeyboardView?.releaseInputFocus();keyboard.editorActivated(it)},
        onPhysicalInput={keyboard.physicalTyping(it)},retainUnfocusedEditor=false) {focused.takeIf {acceptsContentInput}}
    internal var hardwareKeyboardView: ModelHardwareKeyboardView?=null
    internal fun focusHardwareKeyboard() {
        val owner=focused?.let(windows::get)
        val nativeEditor=screenshots[focused]?.controller?.nativeEditorFocused==true ||
            ((owner==null || owner.hostContent!=null) &&
                activity.currentFocus?.let {it.onCheckIsTextEditor() && it.hasWindowFocus()}==true)
        if (!closed && active && !host.recordingShortcut && textInput.session == null && !textInput.ownsFieldFocus && !nativeEditor) {
            if (screenshots[focused]?.claimKeyboardFocus() != true) hardwareKeyboardView?.claimInputFocus()
        } else hardwareKeyboardView?.releaseInputFocus()
    }
    internal fun hardwareFocusObserved(focused: Boolean) {
        (activity.applicationContext as SpatialWindowHostProvider).chineseInput?.observeHardwareFocus(focused,this.focused)
    }
    internal fun hardwareKeyObserved(action: Int) {
        (activity.applicationContext as SpatialWindowHostProvider).chineseInput?.observeHardwareKey(action,focused)
    }
    internal val keyboard=ModelKeyboard(this)
    internal var keyboardMode by mutableStateOf(LinuxKeyboardMode.HIDDEN)
        private set
    internal var inputMethod by mutableStateOf(LinuxInputMethod.SYSTEM)
        private set

    val panels=ModelPanelRegistry(::activate,{if(focused==it){textInput.blur();clearNativeFocus()}})
    val windows=mutableStateMapOf<WindowId,ModelWindow>()
    private var relationRevision=-1L
    private var dependentOwners: Set<String> = emptySet()
    internal fun hasDependentWindow(id: WindowId): Boolean {
        val revision=host.registry.relationshipRevision
        if(relationRevision!=revision) {
            val records=host.registry.windows.value
            dependentOwners=records.values.filter {it.parentId!=PARENT_ID_MAIN && it.state!=WindowState.CLOSING && it.state!=WindowState.CLOSED}
                .mapTo(HashSet()) {it.parentId}
            relationRevision=revision
        }
        return id.raw in dependentOwners
    }
    private val captures=mutableMapOf<WindowId,Int>()
    internal fun captureHeld(id: WindowId)=captures.getOrDefault(id,0)>0
    internal fun holdCapture(id: WindowId): AutoCloseable {
        captures[id]=captures.getOrDefault(id,0)+1
        var released=false
        return AutoCloseable {
            if(!released) {
                released=true
                captures[id]?.let {if(it==1)captures.remove(id)else captures[id]=it-1}
            }
        }
    }
    private val translationTools=mutableMapOf<WindowId,TranslationWindow>()
    private val screenshots=mutableMapOf<WindowId,FullWindowScreenshot>()
    private var screenshotPinOwner: WindowId?=null
    internal fun screenshotEdited(id: WindowId) {screenshotPinOwner=id;focusHardwareKeyboard()}
    internal fun screenshotEnded(window: ModelWindow, returnFocus: Boolean) {
        val id = window.id
        if (windows[id] !== window) return
        panels.bodyInput(id)?.takeIf { it.semanticKey == SCREENSHOT_PANEL_KEY }?.let(panels::retire)
        if (screenshotPinOwner == id) screenshotPinOwner = null
        if (returnFocus && acceptsInput && window.contentInteractive && !panels.modal(id)) {
            when (focused) {
                id -> focusHardwareKeyboard()
                null -> activate(id)
            }
        }
    }
    private val screenshotShortcuts=ScreenshotShortcutKeys(activity,pin={
        val selected=screenshots[focused]?.controller?.takeIf {it.hasEditor}
        (selected?:screenshots[screenshotPinOwner]?.controller)?.pinSelection()==true
    })
    internal fun screenshot(id: WindowId): FullWindowScreenshot? {
        val window=windows[id]?:return null
        if(window.persistent)return null
        return screenshots.getOrPut(id) {FullWindowScreenshot(this,window)}
    }
    private fun screenshotKey(event: KeyEvent): Boolean {
        if(host.screenshotShortcutPresses.consumeExisting(event.keyCode,event.downTime,
                event.action==KeyEvent.ACTION_UP,event.repeatCount>0))return true
        if(closed || !active || host.workspace.state.value.switching)return false
        if(screenshotShortcuts.key(event))return true
        val id=focused
        val shot=id?.let(screenshots::get)
        if(shot?.controller?.active==true || shot?.save?.open==true)return shot.controller.key(event)
        if(id!=null && windows[id]?.let {!it.minimized && it.contentInteractive}==true && !panels.modal(id)) {
            val controller=screenshot(id)?.controller
            if(controller?.key(event)==true)return true
            val file=host.screenshotPinSource(id)
            if(file!=null && controller?.pinKey(event,file)==true)return true
        }
        return false
    }
    private var pendingTranslation: WindowId?=null
    private var translationTransition: Long?=null
    fun translationTool(id: WindowId): TranslationWindow? {
        val window=windows[id]?:return null
        if(window.persistent ||
            host.registry.windows.value[id]?.contentSource==WindowContentSource.HOST_TRANSLATION)return null
        return translationTools.getOrPut(id) {checkNotNull(screenshot(id)).translation}
    }
    fun toggleTranslation(window: WindowId): Boolean {
        val id = windowSnap.rootId(window)
        val provider=activity.applicationContext as SpatialWindowHostProvider
        if(closed || !active || host.workspace.state.value.switching || panels.modal(id) ||
            host.recordingShortcut || !provider.translationPreferences.enabled)return false
        val record=host.registry.windows.value[id]?:return false
        if(record.contentSource==WindowContentSource.HOST_TRANSLATION)return false
        if(!restore(id, recall = false))return false
        pendingTranslation=id
        translationTransition=(shell.result as? ShellCommandResult.Accepted)?.takeIf {it.plan!=null}?.id
        finishTranslation()
        return true
    }
    private fun finishTranslation() {
        val id=pendingTranslation?:return
        val transition=translationTransition
        if(id !in host.registry.windows.value || transition!=null &&
            (shell.transitions.phase==ShellTransitionPhase.FAILED || transition!=shell.transitions.transitionId && focused!=id)) {
            pendingTranslation=null;translationTransition=null;return
        }
        val window=windows[id]?:return
        if(focused!=id || !window.contentInteractive || window.desktopAlpha<=.15f || !shell.isInteractive(id))return
        pendingTranslation=null;translationTransition=null
        translationTool(id)?.openInput()
    }
    fun translationKey(event: KeyEvent): Boolean {
        if(closed || !active || host.workspace.state.value.switching)return false
        if(host.translationShortcutPresses.consumeExisting(event.keyCode,event.downTime,
                event.action==KeyEvent.ACTION_UP,event.repeatCount>0))return true
        val id=focused?:return false
        if(windows[id]?.minimized!=false || panels.modal(id))return false
        return translationTool(windowSnap.rootId(id))?.key(event)==true
    }
    private val repeatingDesktopActions=mutableMapOf<Int,DesktopAction>()
    private var desktopBindingsSource: DesktopPreferences?=null
    private val desktopBindingCodes=IntArray(DesktopAction.entries.size) {-1}
    private fun desktopNavigationAllowed(action: DesktopAction? = null): Boolean {
        val mode = host.workspace.desktop.state.value.mode
        val turn = action?.rotatesTrack(mode) == true
        val owner = interactions.capture?.owner
        // The frame queue waits for the click and layout transaction to finish before moving.
        val contentPress = owner == ShellInputOwner.CONTENT_LINUX || owner == ShellInputOwner.CONTENT_HOST
        return acceptsInput && !modelDragActive && mode != ShellDesktopMode.FREEFORM &&
            !host.recordingShortcut && !panels.modal(focused) &&
            (owner == null || turn && contentPress) && (!shell.transitions.preparing || turn)
    }
    private fun desktopInputAllowed(): Boolean =
        desktopNavigationAllowed() &&
            activity.currentFocus?.onCheckIsTextEditor()!=true && textInput.session==null && focused?.let(::imeActive)!=true
    private fun desktopShortcutCandidate(event: KeyEvent): DesktopAction? {
        if(event.action!=KeyEvent.ACTION_DOWN || event.repeatCount!=0)return null
        val preferences=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences
        if(desktopBindingsSource!==preferences) {
            for(index in desktopBindingCodes.indices) {
                val binding=preferences.binding(DesktopAction.entries[index])?.let(KeyboardShortcut::parse)
                desktopBindingCodes[index]=binding?.let {(it.keyCode shl 4) or it.modifiers}?:-1
            }
            desktopBindingsSource=preferences
        }
        val code=(event.keyCode shl 4) or event.shortcutModifiers
        for(index in desktopBindingCodes.indices)if(desktopBindingCodes[index]==code)return DesktopAction.entries[index]
        return null
    }
    private fun containerShortcut(event: KeyEvent, binding: DesktopAction?): DesktopAction? {
        if(event.action!=KeyEvent.ACTION_DOWN || event.repeatCount!=0)return null
        val mode=host.workspace.desktop.state.value.mode
        if(event.shortcutModifiers==(KeyboardShortcut.CTRL or KeyboardShortcut.ALT)) {
            ShellOperation.entries.firstOrNull {it.keyCode==event.keyCode}?.targetAction(mode)?.let {return it}
        }
        return binding?.takeIf {it.rotatesTrack(mode)}
    }

    // An independent attachment can own the Android window without a focused Compose child.
    internal fun attachmentNavigationKey(event: KeyEvent): Boolean {
        if(onboarding.active || textInput.deliveringToEditor)return false
        return desktopKey(event,containerShortcut(event,desktopShortcutCandidate(event)))
    }

    private fun desktopKey(event: KeyEvent,action: DesktopAction?,container: Boolean=true): Boolean {
        if(host.desktopShortcutPresses.consumeExisting(event.keyCode,event.downTime,
                event.action==KeyEvent.ACTION_UP,event.repeatCount>0)) {
            if(event.action==KeyEvent.ACTION_UP)repeatingDesktopActions.remove(event.keyCode)
            else if(event.repeatCount>0 && desktopInputAllowed())repeatingDesktopActions[event.keyCode]?.let {action ->
                if(action.ordinal<=DesktopAction.NEXT_CONTEXT.ordinal)shell.enqueue(action)
            }
            return true
        }
        // Container navigation belongs to the stage even when a text editor owns focus.
        val claim=action ?: return false
        if(container) {
            if(!desktopNavigationAllowed(claim))return false
        } else if(!desktopInputAllowed())return false
        host.desktopShortcutPresses.claim(event.keyCode,event.downTime)
        if(!container)repeatingDesktopActions[event.keyCode]=claim
        else repeatingDesktopActions.remove(event.keyCode)
        shell.enqueue(claim)
        return true
    }
    val targets=mutableMapOf<Entity,ModelHit>()
    var focused by mutableStateOf<WindowId?>(null)
    /** Interaction focus may belong to the container even when it has no keyboard-input window. */
    private var focusedTarget: ShellTargetId?=null
        private set
    var content: SpatialViewContent?=null
        private set
    private var binding: AutoCloseable?=null
    val interactions = ShellInteraction()
    /** One confirmed-click classifier for host and guest content; it never owns layout or focus. */
    internal val memberClick = MemberClickTracker()
    /**
     * Bounded operation tracing: one line per Down and per terminal, joined by a monotonic contact
     * id. No coordinates, titles or content; a missing rejection log is never treated as delivery.
     */
    private var contactSequence=0L
    internal fun nextContactId(): Long = ++contactSequence
    internal fun inputContact(path: String,stage: String,contact: Long,pointer: Long,window: WindowId?,
        fields: Map<String,String> = emptyMap()) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.DEBUG,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "input_contact",windowId=window?.raw,
            fields=buildMap {
                put("path",path);put("stage",stage);put("contact",contact.toString())
                put("pointer",pointer.toString());putAll(fields)
            })
    }
    private var guestContact=-1L
    private var drag: ModelHit?=null
    private var positionedDragSample: InputDevicePose?=null
    private var managedFreeResize=false
    private var controlPress: Pair<Long,ModelHit>?=null
    private data class TitleGrab(val target: Entity,val hit: ModelHit?,val depthTarget: ModelTitleDepthTarget,val start: Vector3,val localPivot: Vector3?)
    private data class TitleWheelResume(val device: Int,val grab: TitleGrab)
    private data class TitleWheelPosition(val timeNanos: Long,val ray: ModelTitleCursorRay)
    private class MouseTitlePress(val device: Int,val pointer: Int,downTime: Long) {
        val contact=ModelTitleMouseContact(downTime)
        var pendingGrab: TitleGrab?=null
        var wheelDrag: ModelTitleDepthTarget?=null
        var continuedDrag=false
        var wheelPosition: TitleWheelPosition?=null
        val wheelOwnsDrag get()=wheelDrag!=null
        var sawScroll=false
        var sawDeviceScroll=false
        var sawVerticalScroll=false
        var motionUnavailable=false
        var acceptedPackets=0
        var queuedPackets=0
        var dragPackets=0
        var relativeDragPackets=0
        var cursorFollowPackets=0
        var relativeHoverPackets=0
        var relativeScrollPackets=0
        var declinedRelativePackets=0
        var positionPackets=0
        var positionDragPackets=0
        var wheelPositionPackets=0
        var wheelPositionDragPackets=0
        var missingMotionPositionPackets=0
    }
    private var mouseTitlePress: MouseTitlePress?=null
    private var titleWheelResume: TitleWheelResume?=null
    private class PlacementWheelResume(val press: MouseTitlePress, val anchor: ImmersiveModelPlacement.MouseAnchor)
    private var placementWheelResume: PlacementWheelResume? = null
    private var directPinchPointer: Long?=null
    private var directPinchPoint=Offset3D.Zero
    private var pendingOrbPinch: Vector3?=null
    private var onboardingOrbClickAtDown=false
    private fun releaseControlPress() {
        if(controlPress?.second?.window?.isNavigationBar==true)navigationBar.framePressed=false
        controlPress=null
    }
    private fun finishFramePress(pointer: Long, cancelled: Boolean) {
        val hit=controlPress?.takeIf {it.first==pointer}?.second?:return
        releaseControlPress()
        interactions.finish(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer)
        if(cancelled)memberClick.cancel(ShellInputOwner.WINDOW_FRAME,pointer)
        else confirmFrameClick(hit,pointer)
    }
    private fun confirmFrameClick(hit: ModelHit,pointer: Long) {
        val id=memberClick.up(ShellInputOwner.WINDOW_FRAME,pointer)?:return
        if(hit.window.isNavigationBar) {
            if(onboarding.active) {
                if(onboardingOrbClickAtDown && onboarding.navigationClickEnabled)
                    navigationBar.toggle(host.workspace.inputSource==WorkspaceInputSource.POINTER)
                return
            }
            navigationBar.toggle(host.workspace.inputSource==WorkspaceInputSource.POINTER)
        } else if(!onboarding.active)shell.memberConfirmed(id)
    }
    internal fun confirmedControl(id: WindowId,panel: ModelPanelResize? = null): ModelControl? =
        (drag ?: controlPress?.second)?.takeIf {it.window.id==id && it.panel===panel}?.control
    val modelDragActive get()=drag!=null
    val guestPointerCaptured get()=capture!=null
    internal val scheduler = ShellFrameScheduler(::directWindowMotion)

    private fun directWindowMotion(): Boolean =
        windowExit.active || windowFocus.animating || windowSnap.landingActive ||
            frozenFrames.moving || windows.values.any { it.automaticPoseMotion }
    internal val components = ShellComponents()
    private val regionState=lazy {ShellRegionPresentation(this)}
    internal val region by regionState
    internal fun endDesktopScroll() {
        if(regionState.isInitialized())region.endScroll()
        if(desktopPresentationState.isInitialized())desktopPresentation.endScroll()
    }
    private val desktopPresentationState=lazy {ShellDesktopPresentation(this)}
    internal val desktopPresentation by desktopPresentationState
    val frozenFrames = ShellFrozenFrames(this)
    private var nextPresentationRegion = -2L
    fun nextRegionId() = ShellRegionId(nextPresentationRegion--)
    internal fun routeDesktopScroll(key: Any, point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta) =
        region.routeScroll(key,point,delta) || desktopPresentation.routeScroll(key,delta)
    internal val navigationBar=ShellNavigationBar()
    internal var frameTimeNanos=0L;private set
    private val normalShell by lazy { ShellSceneController(this) }
    private var lessonShell by mutableStateOf<ShellSceneController?>(null)
    val shell get() = lessonShell ?: normalShell
    /** Asynchronous endpoint events keep their own desktop even while the lesson is foreground. */
    internal fun shellForWindow(id:WindowId):ShellSceneController =
        lessonShell?.takeIf {onboarding.isDemo(id) || host.registry.windows.value[id]?.onboardingOwned==true} ?: normalShell
    internal fun beginManagedOnboarding(mode:ShellDesktopMode) {
        // Only the canopy classroom follows the entry pose. Tracks use the real desktop origin.
        val reference=if(mode==ShellDesktopMode.CANOPY) {
            val head=placementPose() ?: return
            val eye=owner.convertPositionFrom(head.position,null)
            val position=owner.convertPositionFrom(head.position+head.rotation.rotateVector(Vector3(0f,0f,-5f)),null)
            WindowArcPlacement.facingPose(position,eye)
        } else null
        modeSelection.finish()
        val lesson=lessonShell
        if(lesson==null)lessonShell=ShellSceneController(this,reference,mode)
        else if(reference!=null)lesson.retargetLessonReference(reference)
    }
    internal val managedOnboardingActive get() = lessonShell!=null
    internal val windowSnap = ShellWindowSnap(this)
    private val onboardingSnapHighlights=mutableMapOf<ShellWindowSnapEdge,ShellLandingPreview>()
    private var onboardingFocusHighlight: ShellLandingPreview?=null
    private var onboardingCanopyHighlight: ShellCanopyOutlinePreview?=null
    private var onboardingTrackHighlight: ShellLandingPreview?=null
    private var onboardingDragArrow: OnboardingDragArrow?=null
    private var onboardingTargetHighlight: OnboardingTargetHighlight?=null
    internal val windowFocus = ShellWindowFocus(this)
    internal val windowExit = ShellWindowExit(this)

    internal fun canJoinEnvironment(id: WindowId) =
        (host.registry.windows.value[id]?.contentSource?.independentlyManaged != false ||
            managedOnboardingActive && onboarding.isDemo(id)) &&
            windowSnap.canJoinEnvironment(id) && windowFocus.canJoinEnvironment(id)

    /** Tutorial Host windows are eligible for the small focus shelf, not environment layout. */
    internal fun canJoinFocusShelf(id: WindowId): Boolean = canJoinEnvironment(id) ||
        onboarding.active && onboarding.page.focusLesson && onboarding.isDemo(id) &&
            windowSnap.canJoinEnvironment(id) && windowFocus.canJoinEnvironment(id)

    internal fun smallContainerDragSource(window: ModelWindow): Boolean =
        host.registry.windows.value[window.id]?.parentId == PARENT_ID_MAIN

    internal fun smallContainerViewer(): Vector3? =
        placementPose()?.position?.let { owner.convertPositionFrom(it, null) }
    var gazeCursorEnabled=false
    /** Free-window bottom bar: false reveals on approach, true stays expanded (display controls). */
        set(value) {field=value;if(!value)gazeOverlay?.hide()}
    private val handTracking=ShellHandTracking()
    internal val handProximity=ShellHandProximity(handTracking)
    internal val gestures=HandGestureSession(handTracking, host.handGestureTraces, host.handGestureProfiles) { direction ->
        if(onboarding.active)onboarding.managedGestureRecognized(direction)
        else shell.enqueueGesture(direction)
    }
    var mouseControl by mutableStateOf(false)
        private set
    private data class Metadata(val time: Long,val buttons: Set<Int>,val mouse: Boolean,val scrollX: Float,val scrollY: Float,
        val hand: Boolean?, val device: Int?)
    fun isHandContact(info: SpatialPointerInfo): Boolean =
        metadata[info.pointerId.value]?.takeIf {it.time==info.uptimeMillis}?.hand ?:
            (info.kind==InteractionKind.GazePinch || info.kind==InteractionKind.DirectPinch ||
                info.kind==InteractionKind.RayBasedPinch || info.kind==InteractionKind.Poke)
    private val metadata=mutableMapOf<Long,Metadata>()
    fun claimPlacementMouseDevice(info: SpatialPointerInfo): Int? {
        val device = metadata[info.pointerId.value]?.takeIf { it.time == info.uptimeMillis && it.mouse }?.device
        // The SDK's confirmed solid handle supersedes any title tentatively hit by the Window pass.
        mouseTitlePress?.takeIf { it.device == device }?.pendingGrab = null
        return device
    }
    val nativePlacementMousePress get() = mouseTitlePress?.let { modelPlacement.placementMouseDevice(it.device) } == true
    // A Stage-only Down may acquire its native device identity on the first joint Window/Stage report.
    fun confirmPlacementMousePress(pointer: Long, event: MotionEvent) {
        if (!modelPlacement.bindMouseDevice(pointer, event.deviceId)) return
        val press = mouseTitlePress?.takeIf { it.device == event.deviceId }
            ?: MouseTitlePress(event.deviceId, event.getPointerId(0), event.downTime)
        press.pendingGrab = null
        mouseTitlePress = press
    }
    fun isPrimaryPlacementContact(info: SpatialPointerInfo): Boolean {
        val packet = metadata[info.pointerId.value]?.takeIf { it.time == info.uptimeMillis && it.mouse } ?: return true
        return packet.buttons.isEmpty() || LinuxEvdev.BTN_LEFT in packet.buttons
    }
    private var capture: Pair<Long,ModelWindow>?=null
    private var guestFocusOnly=false
    private val pressed=linkedSetOf<Int>()
    private var guestMouseDevice: Int? = null
    private var guestContactPoint: Vector3? = null
    private var guestDrag: GuestDragRequest? = null
    private val keys=linkedSetOf<Int>()
    private var closed=false
    private var active by mutableStateOf(true)
    val occlusion: ModelOcclusionRegistry=ModelOcclusionRegistry {canPrepareRendering}
    val hitPlanes=ModelHitPlanes(this)
    var placementReady by mutableStateOf(false);private set
    var presentationReady by mutableStateOf(false);private set
    // Environment placement needs the scene and the first real tracking sample, not a UI texture.
    var environmentEyeHeight by mutableStateOf<Float?>(null);private set
    var entryBackdropAttached by mutableStateOf(false); private set
    private var entryBackdropPresented = false
    var entryEnvironmentPresented by mutableStateOf(false); private set
    var entryWorkspaceEnvironmentPresented by mutableStateOf(false); private set
    val navigationAttachmentAllowed get() = placementReady &&
        (if (onboarding.active) onboarding.teachingNavigation else entryWorkspaceEnvironmentPresented)
    var entryObjectsReady by mutableStateOf(false); private set
    var restoreEntryEnvironmentAfterOnboarding by mutableStateOf(false); private set
    private var gestureEntryPrepared = false
    private var gestureLessonTicked=false
    fun markEntryBackdropPresented() {
        entryBackdropPresented = true
    }

    fun markEntryEnvironmentPresented(workspace: Boolean) {
        if (closed) return
        if (!entryEnvironmentPresented) {
            entryEnvironmentPresented = true
            reportPresentation("entry_environment_frame")
        }
        if (workspace && !entryWorkspaceEnvironmentPresented) {
            entryWorkspaceEnvironmentPresented = true
            reportPresentation("entry_workspace_environment_frame")
        }
    }

    private val entryWindows = EntryWindows(this)
    internal fun entryPose(id: WindowId) = entryWindows.pose(id)

    private fun presentEntryObjects(time: Long) {
        if (entryObjectsReady || !presentationReady || !acceptsInput) return
        if (shell.desktop.state.value.mode != ShellDesktopMode.FREEFORM) {
            if (!region.active) {
                // A rejected initial plan has no surface to wait for.
                if (shell.result !is ShellCommandResult.Rejected && shell.transitions.phase != ShellTransitionPhase.FAILED) return
            } else {
                if (scheduler.moving(region.target) || hostRasters[region.barKey]?.visible != true) return
                if (region.emptySurfaceKeys.any { region.surfaceVisible(it) && hostRasters[it]?.visible != true }) return
            }
        }
        if (!entryWindows.present(time)) return
        entryObjectsReady = true
        modelPlacement.showEntryObjects()
        reportPresentation("entry_objects_ready")
    }
    suspend fun prepareGestureEntry() {
        val weights = host.handGestureProfiles.prepareForEntry()
        if (closed) return
        gestures.prepare(weights)
        gestureEntryPrepared = true
        reportPresentation("entry_gestures_prepared")
    }
    private fun captureEnvironmentOrigin() {
        if (environmentEyeHeight != null || content == null) return
        val position = placementPose()?.position ?: return
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return
        val height = owner.convertPositionFrom(position, null).y
        if (height.isFinite()) environmentEyeHeight = height
    }
    private var presentationWaitReason=""
    private data class PanelOcclusion(val entity: Entity,val visual: ModelOcclusionVisual,val lease: AutoCloseable,
        val family: Any? = null)
    private val panelOcclusion=mutableMapOf<Any,PanelOcclusion>()
    private val mounted=mutableMapOf<Any,Entity>()
    private val onboardingCanvasSizes=mutableMapOf<Any,androidx.compose.ui.unit.IntSize>()
    private val mountedParents=mutableMapOf<Any,Entity>()
    private val panelVisibility=mutableMapOf<Any,Boolean>()
    fun panelVisible(key: Any)=panelVisibility[key]==true && panels.entries[key]?.presented!=false && (!keyboard.owns(key) || keyboard.visible)
    internal fun panelBounds(id: WindowId,key: Any): ShellFrameRect? =
        panels.entries[key]?.takeIf {it.owner==id && it.presented}?.envelope?.rect
    fun bodyRaster(id: WindowId)=hostRasters[contentKey(id)]
    fun rasterByNativeHit(nativeUuid: Long): ModelHostRaster? {
        val uuid=hitPlanes.canonical(nativeUuid)
        if(hitPlanes.suspended(uuid))return null
        windows.values.firstOrNull {it.root.getUUID()==uuid}?.let {window ->
            val editor=panels.bodyInput(window.id)?.let {hostRasters[it.key]}
            return editor?.takeIf {it.visible && it.framePrepared}?:bodyRaster(window.id)
        }
        return hostRasters.values.firstOrNull {!it.nativeDrag && it.hitEntity.getUUID()==uuid}
    }
    private val hostPanelOwners=mutableMapOf<Entity,WindowId>()
    private val ime=ModelImeEndpoint(this)
    val uiInput=ModelUiInput(this)
    var touchpadScrollPercent=TouchpadScrollSpeed.DEFAULT
    fun scrollGuest(window: ModelWindow,point: androidx.compose.ui.geometry.Offset,delta: PointerAxisDelta,time: Long): Boolean {
        val id=window.id
        if(window.hostContent!=null || !window.contentInteractive || panels.modal(id))return false
        sink.onPointerAt(id,point.x,point.y,time,delta.vertical,delta.horizontal,delta.source)
        return true
    }
    override val acceptsInput get()=!closed && active && !onboarding.active && !host.workspace.state.value.switching
    /** Business input belongs to the normal desktop, not the exclusive welcome presentation. */
    val acceptsContentInput get()=!closed && active && (!host.workspace.state.value.switching || presentationReady)
    fun inputChildOrder(key: Any): Long=panels.entries[key]?.let {1_000_000L+it.order}?:when {
        key==region.desktopBadgeKey -> 3L
        key==ShellNavigationBar.OPERATION_KEY -> 6L
        key==ShellNavigationBar.TITLE_KEY || key==ShellNavigationBar.UTILITY_TOOLTIP_KEY -> 5L
        key==ShellNavigationBar.UTILITY_GLASS_KEY -> -2L
        key==ShellNavigationBar.SHORTCUTS_KEY -> 2L
        key==ShellNavigationBar.SHORTCUTS_GLASS_KEY -> -1L
        key==ShellNavigationBar.OVERFLOW_CARD_KEY -> 1L
        key is NavigationCardKey ->
            (navigationBar.presentedCardFaces.indexOfFirst {it.id==key}-navigationBar.presentedCardFaces.size).toLong()
        key is PassthroughDrawing -> -1L
        key.toString().startsWith("chrome-") -> {
            // The full-width title pane is the managed bar background; action rasters stay above it.
            if(key.toString().startsWith("chrome-title-"))ModelWindowChrome.TITLE_ORDER else ModelWindowChrome.ACTION_ORDER
        }
        else -> 0L
    }
    private val sideHintDwell=SideControlHintDwell()
    internal var sideControlHint by mutableStateOf<SideControlHintTarget?>(null)
        private set
    private var sideHintCanvasSize=androidx.compose.ui.unit.IntSize.Zero
    private fun updateSideControlHint(time:Long) {
        val pointer=host.workspace.inputSource==WorkspaceInputSource.POINTER
        val target=if(uiInput.hasCapture || modelDragActive || !acceptsInput || onboarding.active)null
            else panels.entries.values.firstNotNullOfOrNull {entry ->
                if(entry.sideHintItems.isEmpty() || entry.retiring)return@firstNotNullOfOrNull null
                val raster=hostRasters[entry.key]?.takeIf {it.framePrepared && it.visible && rasterInputEnabled(it)}?:return@firstNotNullOfOrNull null
                val point=(if(pointer)raster.hoverPosition else raster.gazePosition)?:return@firstNotNullOfOrNull null
                val size=raster.inputSize?:return@firstNotNullOfOrNull null
                val geometry=sidePanelGeometry(entry.sideHintItems.size)
                val local=point-raster.inputOrigin
                // The raster retains both mutually exclusive mode slots; the shown rows are centered.
                sideHintTarget(entry.key,entry.sideHintItems,local.x*geometry.width/size.width,
                    geometry.height/2f+(local.y-size.height/2f)*geometry.width/size.width)
            }
        sideControlHint=sideHintDwell.update(target,time)
        syncSideControlHint()
    }

    private fun clearSideControlHint() {
        sideHintDwell.clear()
        sideControlHint=null
        setPanelVisibility(FullSideControlHintKey,false)
    }

    /** The tooltip follows the real folded sidebar, including translation and attached-window offsets. */
    private fun syncSideControlHint() {
        val panel=mounted[FullSideControlHintKey]?:return
        val target=sideControlHint
        val raster=target?.let {hostRasters[it.panelKey]}
        val plane=raster?.presentationPlane
        val geometry=raster?.presentationGeometry
        if(target==null || plane==null || geometry==null || raster?.visible!=true) {
            setPanelVisibility(FullSideControlHintKey,false)
            return
        }
        val unit=geometry.widthM/sidePanelGeometry(target.count).width
        val y=unit*(sidePanelGeometry(target.count).height/2f-(8f+target.index*56f+24f))
        val width=unit*SIDE_HINT_WIDTH_DP
        val center=Vector3(geometry.widthM/2+unit*SIDE_HINT_GAP_DP+width/2,y,.008f)
        val position=plane.convertPositionTo(center,owner)
        val worldWidth=(plane.convertPositionTo(center+Vector3(width,0f,0f),owner)-position).length()
        setPanelTransform(panel,position,fittedScale(panel,sideHintCanvasSize.width,sideHintCanvasSize.height,worldWidth),
            plane.convertRotationTo(Quat(),owner))
        setPanelVisibility(FullSideControlHintKey,true)
        hostRasters[FullSideControlHintKey]?.syncPose()
    }

    fun isSideControls(key: Any)=panels.entries[key]?.semanticKey==WINDOW_SIDE_CONTROLS_KEY
    fun hostInputEnabled(key: Any,id: WindowId): Boolean {
        if(region.ownsKey(key))return components.exposure(key)==ShellComponentExposure.INTERACTIVE
        if (!shell.isInteractive(id) || components.exposure(key)!=ShellComponentExposure.INTERACTIVE) return false
        val window=windows[id]?:return false
        val entry=panels.entries[key]
        return if(entry!=null)entry.presented && !entry.retiring && entry.alpha>.15f && entry.resizeController?.busy!=true && window.contentInteractive && !panels.blocked(entry)
            else if(key=="content-${id.raw}")window.contentInteractive && !panels.modal(id)
            else !panels.modal(id) && (!isChromeKey(key,id) || window.chromeVisible)
    }
    /** The same chapter gate is used by actual hit leaves, dispatch and UI controls. */
    internal fun onboardingRasterInputEnabled(key: Any,owner: WindowId?): Boolean =
        !onboarding.active || when(key) {
            FullSpaceOnboardingKey -> onboarding.showGuideInput
            FullOnboardingCueKey -> onboarding.showCueInput
            ShellNavigationBar.SHORTCUTS_KEY -> onboarding.launchEnabled
            ShellNavigationBar.UTILITY_RAIL_KEY -> onboarding.tutorialUtilityIndex>=0
            ShellNavigationBar.OPERATION_KEY -> onboarding.managedModeInput
            region.barKey -> onboarding.managedBarInput
            region.operationsKey -> onboarding.managedDirectionInput
            is ModelPlacementToolbarKey -> (onboarding.environmentTurnInput || onboarding.environmentDeleteInput) && modelPlacement.lessonSelected
            is NavigationCardKey -> key is NavigationCardKey.Window && onboarding.canPreviewNavigationCard(key.id)
            else -> owner!=null && onboarding.isDemo(owner) &&
                (onboarding.appCenterRasterEnabled(key,owner) || onboarding.environmentRasterEnabled(key,owner) || isSideControls(key) && onboarding.sideControlsEnabled(owner) ||
                    panels.entries[key]?.semanticKey==WINDOW_FOCUS_SHELF_KEY && onboarding.focusShelfInputEnabled ||
                    key==chromeKey(owner,ModelChromePart.RIGHT) && (onboarding.canDetachSnap(owner) || onboarding.canRemoveManaged(owner)) ||
                    key==chromeKey(owner,ModelChromePart.LEFT) && onboarding.canMinimizeDemo(owner))
        }
    internal fun rasterInputEnabled(raster: ModelHostRaster): Boolean =
        onboardingRasterInputEnabled(raster.key,raster.owner) && components.exposure(raster.key)==ShellComponentExposure.INTERACTIVE &&
            navigationBar.navigationInputEnabled(raster.key) &&
            (raster.owner?.let {hostInputEnabled(raster.key,it)}!=false)
    internal fun rasterFocusOnly(raster: ModelHostRaster): Boolean {
        val id=raster.owner?:return false
        val window=windows[id]?:return false
        if(!shell.isInteractive(id) || !window.contentInteractive)return false
        if(raster.key==contentKey(id))return window.bodyFocusOnly
        // A deeper modal can also cover a screenshot editor or an attached translation panel.
        // Keep their existing real hit target, but never send this selection to the blocked View.
        val entry=panels.entries[raster.key]?:return false
        return components.exposure(raster.key)==ShellComponentExposure.INTERACTIVE &&
            entry.presented && !entry.retiring && entry.alpha>.15f && entry.resizeController?.busy!=true && panels.blocked(entry)
    }
    fun attach(value: SpatialViewContent) {
        check(content==null);content=value
        val prepared = host.environmentPreparation.takeBackdrop() ?: PassthroughBackdrop.create()
        backdrop = prepared
        prepared.attach(this)
        value.addEntity(owner)
        try {
            defaultLighting.attach(owner)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "default_environment_lighting", result = "attached")
        } catch (failure: Exception) {
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "default_environment_lighting",
                result = "error", fields = mapOf("reason" to failure.javaClass.simpleName,
                    "resourceError" to ((failure as? com.pico.spatial.core.ecs.resource.ResourceLoadingException)?.errorCode?.name ?: "")))
        }
        entryBackdropAttached = true
        reportPresentation("attached")
        binding=host.workspace.bind(this)
        inputModeObserver.start();startHeadTracking();syncEyeTracking()
        captureEnvironmentOrigin()
    }
    internal fun stageReference(): ShellStageReference {
        return ShellStageReference(owner.convertPositionTo(Vector3.ZERO,null),owner.convertRotationTo(Quat(),null),
            owner.convertScaleTo(Vector3(1f,1f,1f),null).x)
    }

    fun defaultPixelsPerMeter(): Float {
        val view=checkNotNull(content)
        // Measure through the same public conversion used by input, over a long span for precision.
        val origin=view.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,owner)
        val end=view.convertPosition(Vector3(1024f,0f,0f),ViewCoordinateSpace.Local,owner)
        return ModelWindowPlacement.pixelsPerMeter(end-origin,1024f)
    }

    fun revision(id: WindowId)=host.registry.windows.value[id]?.presentationRevision?:0
    /** Current owner-space native facing, shared by free-window and whole-region direct manipulation. */
    fun spatialFacing(position: Vector3,viewer: Vector3,
        pose: com.pico.spatial.tracking.hmd.HMDPose? = placementPose(), standardUp: Boolean = false): com.pico.spatial.core.math.Quat? {
        if(pose==null)return null
        fun direction(local: Vector3)=owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(local),null)-viewer
        val up=if(standardUp) Vector3(0f,1f,0f) else direction(Vector3(0f,1f,0f))
        return ModelSpatialDrag.facing(position,viewer,direction(Vector3(0f,0f,-1f)),up,standardUp=standardUp)
    }
    internal fun recallPose(current: ShellPose, recall: ModelWindowRecall,
        head: com.pico.spatial.tracking.hmd.HMDPose? = placementPose()): ShellPose? {
        if (head == null) return null
        val world = owner.convertPositionTo(current.position, null)
        val headLocal = head.rotation.conjugate().rotateVector(world - head.position)
        if (!ModelWindowRecall.outsideView(headLocal)) return null
        val eye = owner.convertPositionFrom(head.position, null)
        val front = owner.convertPositionFrom(head.position + head.rotation.rotateVector(recall.frontOffset(1f)), null) - eye
        val position = ModelWindowRecall.recentered(current.position, eye, front)
        return current.copy(position = position, rotation = spatialFacing(position, eye, head) ?: current.rotation)
    }
    override fun open(id: WindowId,sizing: LinuxWindowSizing) {
      if (!presentationReady && !entryObjectsReady && id !in shell.desktop.state.value.membership) return
      ModelRenderTrace.section("ss.window.open") {
        if(windows.containsKey(id))return
        val slot=(0..windows.size).first { slot -> windows.values.none { it.slot==slot } }
        val prepareHidden = id in shellForWindow(id).preparedHiddenIds
        val window=ModelRenderTrace.section("ss.window.construct") {ModelWindow(id,this,sizing,slot,
            initialDesktopAlpha=if(prepareHidden)0f else 1f, prepareHidden=prepareHidden)}
        startPresentation(window)
      }
    }
    override fun openHost(id: WindowId,sizing: LinuxWindowSizing,initialStageOffset: Vector3?,
        bindPlacement: ((ModelWindow) -> AutoCloseable)?,content: @Composable () -> Unit) {
        if(windows.containsKey(id))return
        val slot=(0..windows.size).first { slot -> windows.values.none { it.slot==slot } }
        val tutorial=host.registry.windows.value[id]?.onboardingOwned==true
        if (!presentationReady && !entryObjectsReady && !tutorial && bindPlacement == null &&
            initialStageOffset == null && id !in shell.desktop.state.value.membership) return
        val prepareHidden = id in shellForWindow(id).preparedHiddenIds
        val window=ModelWindow(id,this,sizing.normalized(),slot,content,
            initialDesktopAlpha=if(bindPlacement != null || tutorial || prepareHidden)0f else 1f,
            prepareHidden=prepareHidden,initialStageOffset=initialStageOffset,bindPlacement=bindPlacement)
        startPresentation(window)
        if(host.registry.windows.value[id]?.contentSource==WindowContentSource.HOST_GESTURE_DEBUG)gestures.attach(id)
    }
    internal var handPermissionRequested by mutableStateOf(false)
        private set
    internal val handPermissionRequired get() = handTracking.permissionRequired
    internal fun requestGesturePermission() { handPermissionRequested = true }
    internal fun setGestureEnabled(enabled: Boolean) {
        gestures.profiles.setEnabled(enabled)
        if (enabled && handPermissionRequired) requestGesturePermission()
    }
    internal fun resumeHandTracking() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(activity, ShellHandTracking.PERMISSION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        handTracking.resume(granted)
        if (granted && drawingPermissionDenied) {
            drawingPermissionDenied = false
            publishPassthroughRegions()
        }
    }
    internal fun handTrackingCallback(): (Boolean) -> Unit {
        val request = drawingPermissionRequest
        return { granted -> handTrackingResult(request, granted) }
    }
    private fun handTrackingResult(request: DrawingPermissionRequest?, granted: Boolean) {
        if (closed) return
        if (active && activity.lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) resumeHandTracking()
        // The grant is shared, but a retired drawing must never continue a later one.
        if (drawingPermissionRequest !== request) return
        handPermissionRequested = false
        if (request != null && !request.handReady) {
            if (granted) {
                request.handReady = true
                request.handJustGranted = true
            } else {
                drawingPermissionRequest = null
                drawingPermissionDenied = true
                publishPassthroughRegions()
            }
        } else if (!granted && !onboarding.active) {
            notifications.show(activity.getString(R.string.hand_gesture_permission),
                activity.getString(R.string.hand_gesture_permission_retry_hint), durationMillis = 5000L)
        }
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "shell_hand_tracking_permission",
            result = if (granted) "granted" else "denied")
    }
    private data class DrawingPermissionRequest(val teaching:Boolean,var handReady:Boolean=false,
        var handJustGranted:Boolean=false,var roomRequested:Boolean=false,var roomReady:Boolean=false)
    private var drawingPermissionRequest:DrawingPermissionRequest?=null
    private var drawingPermissionDenied=false
    private val mutablePassthroughRegions = kotlinx.coroutines.flow.MutableStateFlow(PassthroughRegionControlState(false, false, false))
    override val passthroughRegionUpdates: kotlinx.coroutines.flow.StateFlow<PassthroughRegionControlState> = mutablePassthroughRegions
    private fun publishPassthroughRegions() {
        mutablePassthroughRegions.value = PassthroughRegionControlState(passthroughDrawing != null,
            passthroughDrawing?.aperture != null, passthroughRegionFailed,
            passthroughApertures.filterNot { it.preparing || it.retiring || it === passthroughDrawing?.aperture }.mapNotNull { aperture -> aperture.savedPlacement?.let { opening ->
                val span = maxOf(opening.halfWidth, opening.halfHeight)
                PassthroughRegionEntry(aperture.id, opening.outline.map { point ->
                    (point.x * opening.halfWidth / span) to (point.y * opening.halfHeight / span)
                })
            } },
            selectedPassthroughRegionId,handPermissionDenied=drawingPermissionDenied)
    }

    override fun identifyPassthroughRegion(id: Long) {
        val aperture = passthroughApertures.firstOrNull { it.id == id && !it.preparing && !it.retiring } ?: return
        selectedPassthroughRegionId = id
        passthroughApertures.forEach { if (it === aperture) it.identify() else it.clearHighlight() }
        publishPassthroughRegions()
    }

    override fun deletePassthroughRegion(id: Long) {
        val aperture = passthroughApertures.firstOrNull { it.id == id && !it.preparing && !it.retiring } ?: return
        if (selectedPassthroughRegionId == id) selectedPassthroughRegionId = null
        aperture.beginRemoval()
        publishPassthroughRegions()
    }

    private fun addPassthroughAperture(placement: EnvironmentCutoutOpening, restored: Boolean = false): PassthroughAperture {
        val aperture = PassthroughAperture(this, nextPassthroughRegionId++, placement, restored)
        passthroughApertures.add(aperture)
        return aperture
    }

    internal fun snapshotPassthroughRegions(): List<EnvironmentCutoutOpening> =
        passthroughApertures.mapNotNull { it.savedPlacement.takeUnless { _ -> it === passthroughDrawing?.aperture } }

    internal fun restorePassthroughRegions(regions: List<EnvironmentCutoutOpening>) {
        finishPassthroughDrawing()
        passthroughApertures.toList().forEach(::closePassthroughRegion)
        regions.forEach { addPassthroughAperture(it, restored = true) }
    }

    override fun togglePassthroughDrawing() {
        if (finishPassthroughDrawing() || !(acceptsInput || onboarding.environmentDrawingInput)) return
        if (backdrop == null || drawingPermissionRequest!=null) return
        drawingPermissionDenied=false
        // Both authorization results are resolved while the normal environment UI is still visible.
        val request=DrawingPermissionRequest(onboarding.active)
        drawingPermissionRequest=request
        if(androidx.core.content.ContextCompat.checkSelfPermission(activity,ShellHandTracking.PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (handPermissionRequired) resumeHandTracking()
            request.handReady=true
        } else requestGesturePermission()
        publishPassthroughRegions()
    }

    private fun resumeAuthorizedDrawing() {
        val request=drawingPermissionRequest ?: return
        val relevant=if(request.teaching)onboarding.active && onboarding.page==FullOnboardingPage.ENV_DRAW_ENTRY else !onboarding.active
        if(!relevant) {
            if (!request.handReady) handPermissionRequested = false
            drawingPermissionRequest=null
            return
        }
        if(!request.handReady || activity.lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED ||
            !(acceptsInput || onboarding.environmentDrawingInput))return
        if(!request.roomRequested) {
            request.roomRequested=true
            (activity as ImmersiveWorkspaceActivity).requestRoomData {granted ->
                if(closed || drawingPermissionRequest!==request)return@requestRoomData
                // Spatial data is optional; a denial selects the ordinary half-metre fallback.
                request.roomReady=true
                StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"passthrough_room_permission",
                    result=if(granted)"granted" else "fallback")
            }
            // A system permission overlay may pause the Stage before the subsequent frame.
            return
        }
        if(!request.roomReady)return
        drawingPermissionRequest=null
        startPassthroughDrawing(permissionJustGranted=request.handJustGranted)
    }

    private fun startPassthroughDrawing(permissionJustGranted:Boolean=false) {
        passthroughRegionFailed = false
        drawingPermissionDenied=false
        releasePointerOperations()
        try {
            if (!permissionJustGranted) handTracking.resumeForDrawing()
            passthroughDrawing = PassthroughDrawing(this)
        } catch (failure: Exception) {
            finishPassthroughDrawing()
            reportPassthroughFailure(failure)
        }
        publishPassthroughRegions()
        if(passthroughDrawing!=null)onboarding.environmentDrawingStarted()
    }

    private fun finishPassthroughDrawing(keepAperture: Boolean = false): Boolean {
        val drawing = passthroughDrawing ?: return false
        passthroughDrawing = null
        try {
            if (!keepAperture) drawing.aperture?.let { aperture ->
                StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_placement",
                    result = "discarded", fields = mapOf("region_id" to aperture.id.toString()))
                closePassthroughRegion(aperture)
            }
        } finally {
            try { unmountPanel(drawing) }
            finally { drawing.close() }
        }
        publishPassthroughRegions()
        return true
    }

    private fun tickPassthroughDrawing(time: Long) {
        val drawing = passthroughDrawing ?: return
        try {
            drawing.tickEffects(time, (activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion)
            if (drawing.aperture != null || backdrop?.environmentHiddenForDrawing != true) return
            val now = System.nanoTime()
            val view = passthroughView()
            val sample = handTracking.latest(now)
            drawing.reportDrawingInput(sample,view,handTracking::status)
            drawing.tick(sample, view, now)?.let { placement ->
                drawing.beginPlacement(addPassthroughAperture(placement))
            }
            drawing.updateGuide(sample, view?.eye, time)
            mounted[drawing]?.let { positionDrawingGuide(drawing, it) }
        } catch (failure: Exception) {
            finishPassthroughDrawing()
            reportPassthroughFailure(failure)
        }
    }

    private fun tickPassthroughPresentation(time:Long) {
        backdrop?.updateDrawingFade(passthroughDrawing!=null,time)
        tickPassthroughDrawing(time)
        presentPassthroughRegions(time)
    }

    private fun positionDrawingGuide(drawing: PassthroughDrawing, panel: Entity): Boolean {
        val pose = drawing.guidePose
        val visibilityChanged = setPanelVisibility(drawing, pose != null)
        if (pose == null) return visibilityChanged
        val scale = checkNotNull(panel.components.get<TransformComponent>()).scaleVector
        return setPanelTransform(panel, pose.position, scale, pose.rotation) || visibilityChanged
    }

    private fun presentPassthroughRegions(time: Long) {
        val drawn = passthroughDrawing?.aperture
        var drawnReadyId: Long? = null
        val reducedMotion = (activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val displayed = passthroughApertures.toList().mapNotNull { aperture ->
            try {
                aperture.present(time, reducedMotion, passthroughConcealed || manualOnboardingSnapshot?.regions?.contains(aperture.id)==true)?.let { opening ->
                    if (aperture === drawn) drawnReadyId = aperture.id
                    opening
                }
            } catch (failure: Exception) {
                closePassthroughRegion(aperture)
                reportPassthroughFailure(failure)
                null
            }
        }
        val openings = displayed
        try {
            val environmentReady = backdrop?.updateOpenings(openings) != false
            val modelsReady = modelPlacement.syncPassthroughVisuals(backdrop?.passthroughModelOwners.orEmpty(),
                backdrop?.modelOpenings.orEmpty())
            val ready = environmentReady && modelsReady
            if (ready) passthroughMaskHidden.value = openings.isEmpty()
            passthroughApertures.filter { it.retired }.forEach(::closePassthroughRegion)
            if (drawnReadyId != null && ready) {
                StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_window",
                    result = "created", fields = mapOf("region_id" to drawnReadyId.toString()))
                finishPassthroughDrawing(keepAperture = true)
                roomSensing.stopMeasurement()
            }
        } catch (failure: Exception) {
            if (drawnReadyId != null) finishPassthroughDrawing()
            reportPassthroughFailure(failure)
            // Retain the last complete mask so the next frame can retry the change.
        }
        publishPassthroughRegions()
    }

    private fun reportPassthroughFailure(failure: Exception) {
        if (passthroughRegionFailed) return
        passthroughRegionFailed = true
        val site = failure.stackTrace.firstOrNull { it.className.startsWith("com.zkwz.spatialstudio.") }
        StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "passthrough_window",
            result = "error", fields = buildMap {
                put("reason", failure.javaClass.simpleName)
                site?.let { put("source", "${it.fileName}:${it.lineNumber}") }
            })
    }

    internal fun closePassthroughRegion(aperture: PassthroughAperture) {
        if (!passthroughApertures.remove(aperture)) return
        if (passthroughDrawing?.aperture === aperture) finishPassthroughDrawing(keepAperture = true)
        if (selectedPassthroughRegionId == aperture.id) selectedPassthroughRegionId = null
        aperture.close()
        if (passthroughApertures.none { it.preparing }) roomSensing.stopMeasurement()
        publishPassthroughRegions()
    }

    private fun startPresentation(window: ModelWindow) {
        val id=window.id
        if(onboarding.active && !window.isNavigationBar && host.registry.windows.value[id]?.onboardingOwned!=true)
            window.setOnboardingSuspended(true)
        host.registry.windows.value[id]?.let {host.registry.setContentReady(id,it.generation,it.presentationRevision,false)}
        val previousTarget=focusedTarget
        val previousFocus=focused
        windows[id]=window
        val endpointShell=shellForWindow(id)
        try {
            ModelRenderTrace.section("ss.window.start") {window.start()}
            endpointShell.opened(window)
            if(window.managed && endpointShell.currentPlan?.windows?.get(id)?.interactive!=true)window.minimize(true)
            if(!window.minimized && !window.onboardingSuspended && host.registry.windows.value[id]?.widgetMenu?.libraryFor == null &&
                !endpointShell.suppressOpeningFocus(id))activate(id)
            // A remapped Linux surface can inherit Hidden from Shared. Even a window
            // restored without a focus change needs its current tier to receive a first frame.
            syncGuestTier(window)
        } catch(failure: Exception) {
            if(windows.remove(id,window)) {
                closeRasters(id);window.close();endpointShell.retired(id)
                if(focused==id || (focusedTarget as? ShellTargetId.Window)?.id==id)activateTarget(previousTarget,previousFocus)
            }
            throw failure
        }
    }
    private fun closeRasters(id: WindowId) {
        panels.entries.values.filter {it.owner==id}.forEach {it.resizeController?.close();it.resizeController=null}
        val rasters=hostRasters.values.filter {it.owner==id}
        for(raster in rasters) {
            raster.close()
            if(hostRasters[raster.key]===raster)hostRasters.remove(raster.key)
        }
    }
    internal fun zoomWindow(id: WindowId, ratio: Float): Boolean {
        val window = windows[id] ?: return true
        window.applyDisplayZoom(ratio)
        if (window.managed && !shellForWindow(id).zoomMember(window)) {
            window.applyDisplayZoom(1f / ratio)
            return false
        }
        windowFocus.geometryChanged(id)
        return true
    }
    override fun resize(id: WindowId,sizing: LinuxWindowSizing)=windows[id]?.resize(sizing)==true
    override fun constraintsChanged(id: WindowId,sizing: LinuxWindowSizing) {
        windows[id]?.constraintsChanged(sizing)
        shellForWindow(id).geometryChanged(id)
    }
    override fun screenshotPlacement(source: WindowId, widthPx: Int, gapPx: Float): ShellPresentationMemory? =
        windows[source]?.takeIf {it.placed}?.screenshotPlacement(widthPx, gapPx)
    internal fun park(id: WindowId): Boolean {
        val window=windows[id]?:return true
        if(window.persistent || shellForWindow(id).protections(id)!=0)return false
        if(gestures.windowId==id)gestures.pause("parked")
        if(focused==id)activate(null)
        releaseInput(window)
        host.registry.windows.value[id]?.let {host.registry.setContentReady(id,it.generation,it.presentationRevision,false)}
        if(window.hostContent==null)sink.onVisibility(id,0)
        shellForWindow(id).retired(id)
        windowSnap.retired(id)
        translationTools.remove(id)?.cancelInput();host.translationSessions.forgetEndpoint(id)
        screenshots.remove(id)?.close()
        if(screenshotPinOwner==id)screenshotPinOwner=null
        closeRasters(id)
        windows.remove(id);window.close();invalidateMasks()
        return true
    }
    override fun closePresentation(id: WindowId, complete: () -> Unit) {
        if (windowExit.closing(id)) return
        windowExit.finish(id)
        windowFocus.prepareExit(id)
        val window = windows[id]
        if (window != null && (windowFocus.contains(id) || windowSnap.contains(id))) {
            windowExit.start(window, minimizing = false) { restoreFocus -> removePresentation(id, restoreFocus); complete() }
        } else {
            remove(id)
            complete()
        }
    }
    override fun remove(id: WindowId) = removePresentation(id)
    private fun removePresentation(id: WindowId, restoreFocus: Boolean = false) {
        val value=windows[id]
        if(value?.persistent==true)return
        propSurfaces.remove("window:${id.raw}")
        windowSnap.removed(id)
        val focusSuccessor=windowFocus.removed(id)
        gestures.detach(id)
        modeSelection.remove(id)
        frozenFrames.remove(id)
        val wasFocused=focused==id || restoreFocus
        if(wasFocused)activate(null)
        translationTools.remove(id)?.cancelInput()
        screenshots.remove(id)?.close()
        if(screenshotPinOwner==id)screenshotPinOwner=null
        host.translationSessions.forgetEndpoint(id)
        closeRasters(id)
        windows.remove(id)
        value?.close()
        shellForWindow(id).removed(id)
        if(wasFocused)activate(focusSuccessor?.takeIf {windows[it]?.onboardingSuspended!=true} ?: windows.values.firstOrNull {
            !it.minimized && !it.onboardingSuspended && it.contentInteractive && shellForWindow(it.id).isInteractive(it.id)
        }?.id)
        invalidateMasks()
    }
    override fun frameReady(id: WindowId, contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int): ShellContentSize? {
        val committed=ModelRenderTrace.section("ss.window.frame_ready") {
            windows[id]?.frameReady(contentLeft,contentTop,contentWidth,contentHeight)
        }
        if(committed!=null)shellForWindow(id).contentCommitted(id)
        return committed
    }
    override fun minimize(id: WindowId): Boolean {
        if(onboarding.active) {
            val window=windows[id] ?: return false
            if(!onboarding.canMinimizeDemo(id))return false
            windowExit.start(window,true) {
                setOnboardingAlpha(window,0f)
                window.minimize(true)
            }
            return true
        }
        if(!acceptsInput || windows[id]?.persistent==true)return false
        return shell.request(ShellDesktopCommand.Minimize(id)) is ShellCommandResult.Accepted
    }
    override fun restore(id: WindowId): Boolean = restore(id, recall = true)

    private fun restore(id: WindowId, recall: Boolean): Boolean {
        if(onboarding.active) {
            if(!onboarding.canRestoreDemo(id))return false
            val window=windows[id] ?: return false
            val pose=recallPose(window.shellPose(),ModelWindowRecall.FRONT) ?: window.shellPose()
            if(!window.presentImmediate(pose))return false
            window.adoptDistanceBaseline()
            window.minimize(false)
            setOnboardingAlpha(window,1f)
            return true
        }
        if(!acceptsInput)return false
        val result=shell.request(ShellDesktopCommand.Restore(id, recall))
        return result is ShellCommandResult.Accepted || result==ShellCommandResult.Unchanged
    }
    /** The fan's close affordance and mouse middle click have identical semantics. */
    fun closeNavigationCard(key: NavigationCardKey) {
        if (!acceptsInput || !navigationBar.cardInputEnabled(key)) return
        val background = (activity.applicationContext as SpatialWindowHostProvider).backgroundApps
        when (key) {
            is NavigationCardKey.Background -> background.quit(key.app)
            is NavigationCardKey.Window -> {
                if (host.workspace.metadata.get(key.id, ShellMetadata.windowOptions)?.minimized != true) return
                if (!background.quitLastWindow(key.id)) closeWindow(key.id)
            }
        }
    }
    fun closeWindow(id: WindowId) {
        if(!acceptsInput)return
        val record=host.registry.windows.value[id]?:return
        if(record.contentSource==WindowContentSource.LINUX)sink.requestApplicationClose(id)else host.closeWindow(id)
    }
    fun togglePinned(id: WindowId) {
        if(closed || host.workspace.state.value.switching)return
        val window=windows[id]?:return
        val pinned=!window.pinned
        if(windowFocus.setPinned(window,pinned)) {updateDrawOrder();return}
        if(id in host.registry.windows.value) {
            val metadata=host.workspace.metadata
            val options=metadata.get(id,ShellMetadata.windowOptions)?:ShellWindowOptions()
            if(!metadata.commit(metadata.revision,listOf(WindowMetadataMutation.Put(id,ShellMetadata.windowOptions,options.copy(pinned=pinned)))))return
        }
        window.updatePinned(pinned);updateDrawOrder()
    }
    fun backWindow(id: WindowId) {
        if(!acceptsInput || windows[id]?.let {!it.minimized && !it.persistent}!=true)return
        activate(id);routeBack(id, dismissNavigation = false)
    }
    internal data class ResolvedSpatialHit(val entity: Entity?, val point: Vector3?)

    /** Ray input follows the mixed render layers; direct contact still uses physical hits. */
    private fun rayHit(origin: Vector3, point: Vector3): ResolvedSpatialHit? {
        val delta = point-origin
        val length = delta.length()
        if (!length.isFinite() || length < .00001f) return null
        val direction = delta * (1f/length)
        val distance = maxOf(hitPlanes.rayDistance(origin), modelPlacement.rayDistance(origin))
        val scene = owner.scene ?: return null
        val group = com.pico.spatial.core.ecs.simulation.CollisionGroup()
        val nearest = scene.rayCast(origin, direction, distance,
            com.pico.spatial.core.ecs.simulation.CollisionCastHitMode.NEAREST, group, owner)
            ?.results?.minByOrNull { it.distance } ?: return null
        val first = hitPlanes.canonical(nearest.entity)
        val locked = modelPlacement.isLockedBody(first)
        val hit = if (modelPlacement.isDragTarget(first)) {
            val candidates = scene.rayCast(origin, direction, distance,
                com.pico.spatial.core.ecs.simulation.CollisionCastHitMode.ALL, group, owner)?.results.orEmpty()
            val physical = if (locked) candidates.filter { !modelPlacement.isLockedBody(hitPlanes.canonical(it.entity)) }
                .minByOrNull { it.distance } ?: nearest else nearest
            val objectRoot = modelPlacement.drawingRoot(hitPlanes.canonical(physical.entity)).takeUnless { locked && physical === nearest }
            val panels = candidates.mapNotNull { candidate ->
                val family = hitPlanes.familyOf(candidate.entity) ?: return@mapNotNull null
                if (objectRoot != null && !drawLayers.panelInFrontOfObject(family, objectRoot)) return@mapNotNull null
                candidate to family
            }
            val order = inputOrderSnapshot()
            val pinned = panels.mapNotNull { (candidate, family) ->
                if (occlusion.priority.isPinned(family)) candidate to order.indexOf(family) else null
            }.maxWithOrNull(compareBy({ it.second }, { -it.first.distance }))?.first
            pinned ?: panels.minByOrNull { it.first.distance }?.first ?: physical
        } else nearest
        if(hitPlanes.suspended(hit.entity))return null
        return ResolvedSpatialHit(hitPlanes.canonical(hit.entity), origin + direction * hit.distance)
    }
    fun entityOnRay(origin: Vector3,point: Vector3): Entity? = rayHit(origin, point)?.entity

    private fun resolveModelHit(entity: Entity?, point: Vector3?, kind: InteractionKind, rawHand: Offset3D): ResolvedSpatialHit {
        if(entity!=null && hitPlanes.suspended(entity))return ResolvedSpatialHit(null,point)
        val original = ResolvedSpatialHit(entity, point)
        if (entity == null || point == null || kind == InteractionKind.DirectPinch || !modelPlacement.isDragTarget(entity)) return original
        val viewer = placementPose()?.position?.let { owner.convertPositionFrom(it,null) }
        val origin = if (kind == InteractionKind.RayBasedPinch) handPosition(rawHand) ?: viewer else viewer
        return origin?.let { rayHit(it, point) } ?: original
    }
    internal fun resolvePointerHit(info: SpatialPointerInfo) =
        resolveModelHit(info.targetedEntity, framePoint(info.position3D), info.kind, info.inputDevicePose.rawPosition)
    internal fun navigationCardAt(raster: ModelHostRaster?,eye: Vector3,point: Vector3): NavigationCardKey? {
        val key=raster?.key as? NavigationCardKey?:return null
        val size=raster.inputSize?:return null
        val pixel=raster.hit(eye,point)?.minus(raster.inputOrigin)?:return null
        return key.takeIf {NavigationCardGeometry.containsSurface(pixel,size)}
    }

    internal fun rasterByRayHit(entity: Entity?,eye: Vector3,point: Vector3): ModelHostRaster? {
        val native=entity?.getUUID()?.let(::rasterByNativeHit)
        if(native?.key !is NavigationCardKey)return native
        // Stage decides the hit family. Within the overlapping fan, use the same front-to-back
        // order as the visible textures and test each card's actual rounded surface.
        for(face in navigationBar.presentedCardFaces.asReversed()) {
            val raster=hostRasters[face.id]?:continue
            if(rasterInputEnabled(raster) && navigationCardAt(raster,eye,point)!=null)return raster
        }
        return null
    }

    fun rasterOnRay(origin: Vector3,point: Vector3)=rasterByRayHit(entityOnRay(origin,point),origin,point)
    private fun guestPlanePoint(window: ModelWindow, origin: Vector3, point: Vector3): Vector3? {
        val h=window.plane.convertPositionFrom(origin,owner)
        val q=window.plane.convertPositionFrom(point,owner)
        if(abs(q.z-h.z)<.00001f)return null
        val t=-h.z/(q.z-h.z)
        if(t<=0f)return null
        return h+(q-h)*t
    }
    fun guestHit(entity: Entity,origin: Vector3,point: Vector3): Pair<ModelWindow,androidx.compose.ui.geometry.Offset>? {
        if(!acceptsInput || modelDragActive || guestPointerCaptured)return null
        val window=targets[hitPlanes.canonical(entity)]?.takeIf {it.control==ModelControl.CONTENT}?.window?:return null
        if(window.hostContent!=null || !window.contentInteractive || window.minimized || panels.modal(window.id))return null
        val p=guestPlanePoint(window,origin,point) ?: return null
        val surface=window.surfacePixels(p) ?: return null
        if(!window.visiblePixels(surface))return null
        return window to surface
    }
    fun passivePointer(entity: Entity,origin: Vector3,point: Vector3,time: Long,scrollX: Float=0f,scrollY: Float=0f): Boolean {
        if(!acceptsInput || modelDragActive || guestPointerCaptured)return false
        val role=targets[hitPlanes.canonical(entity)]?.takeIf {it.control==ModelControl.CONTENT}?:return false
        val window=role.window
        if(window.hostContent!=null || !window.contentInteractive || window.minimized || !shell.isInteractive(window.id) || panels.modal(window.id))return false
        val p=guestPlanePoint(window,origin,point) ?: return false
        val surface=window.surfacePixels(p) ?: return false
        if(!window.visiblePixels(surface))return false
        val x=surface.x;val y=surface.y
        if(scrollX.isFinite() && scrollY.isFinite() && (scrollX!=0f || scrollY!=0f)) {
            // SDK scrollDelta.y is already -AXIS_VSCROLL; x remains AXIS_HSCROLL.
            sink.onPointerAt(window.id,x,y,time,androidScrollToWayland(-scrollY),androidScrollToWayland(scrollX),PointerAxisSource.WHEEL)
        } else {
            sink.onPointerAt(window.id,x,y,time)
        }
        return true
    }
    /** One bounded line per distinct rejection reason; no per-frame spam and no input content. */
    private var lastInputRejection: String?=null
    internal fun inputRejected(reason: String,id: WindowId?,detail: String?=null) {
        val key=if(detail==null)reason else "$reason:$detail"
        if(lastInputRejection==key)return
        lastInputRejection=key
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.DEBUG,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "input_rejected",windowId=id?.raw,
            fields=buildMap {
                put("reason",reason)
                if(detail!=null)put("detail",detail)
                put("focus",focused?.raw ?: "none")
                put("capture",interactions.capture?.owner?.name ?: "none")
            })
    }
    /** Guest pacing tier: 0 hidden (callbacks held), 1 visible (paced), 2 focused. One sender rule. */
    internal fun guestTier(window: ModelWindow): Int =
        if(!active || window.minimized || window.onboardingSuspended) 0 else if(focused==window.id) 2 else 1
    internal fun syncGuestTier(window: ModelWindow) {
        if(window.hostContent==null)sink.onVisibility(window.id,guestTier(window))
    }
    fun activate(id: WindowId?)=activateTarget(id?.let(ShellTargetId::Window),id)
    fun activateRegion(inputWindow: WindowId?)=activateTarget(region.target,inputWindow)
    internal fun focusExpandedMenu(key: Any) {
        if (key == region.independentMenuKey && region.surfaceVisible(key)) activateRegion(focused)
    }
    private fun activateTarget(target: ShellTargetId?,id: WindowId?) {
        if(id!=null && drag?.window?.id?.let {it!=id}==true)return
        if(id!=null)shell.inputFocused(id)
        if(id!=null && pendingTranslation!=id) {pendingTranslation=null;translationTransition=null}
        focusedTarget=target
        windowSnap.focusChanged(id)
        // Leave the old foreground tier before promoting the new target, or a free window stays
        // ranked below the formerly focused container even after that temporary group is released.
        val foreground=updateForegroundGroup()
        when (target) {
            is ShellTargetId.Window -> if (windows.containsKey(target.id)) windowSnap.promoteOrder(target.id).forEach(occlusion::promote)
            is ShellTargetId.Region -> if (target == region.target && region.surfaceVisible(region.independentMenuKey)) {
                occlusion.containerPolicy?.expandedMenu?.let(occlusion::promote)
            } else occlusion.promote(target.id)
            null -> Unit
        }
        updateDrawOrder(activeGroup=foreground)
        if(focused==id) {focusHardwareKeyboard();return}
        val previous=focused
        host.inputShortcutKeys.cancel(previous)
        previous?.let {screenshots[it]?.controller?.focusLost()}
        previous?.let { old ->
            keys.toList().forEach { sink.onKey(old,it,false,android.os.SystemClock.uptimeMillis()) };keys.clear()
        }
        // Publish the new owner before clearing the old native focus. Editor callbacks may run
        // synchronously during clearFocus, and must see that the old window is already inactive.
        focused=id
        textInput.blur()
        clearNativeFocus()
        keyboard.retarget(id);ime.focus(id?.takeIf {windows[it]?.hostContent==null});focusHardwareKeyboard()
        // Tiers are derived after the focus change, so the old window drops to 1 and the new one gets 2.
        previous?.let { old -> windows[old]?.takeIf {it.hostContent==null}?.let {window ->
            sink.onFocus(old,false);syncGuestTier(window)
        } }
        id?.let { focusedWindow -> windows[focusedWindow]?.takeIf {it.hostContent==null}?.let {window ->
            sink.onFocus(focusedWindow,true);syncGuestTier(window)
        } }
        invalidateMasks()
    }
    internal fun overlaps(first: WindowId,second: WindowId): Boolean {
        val a=windows[first]?:return false;val b=windows[second]?:return false
        val eye=sortViewer?:return false
        val g=b.geometry
        fun point(x: Float,y: Float)=a.root.convertPositionFrom(b.root.convertPositionTo(Vector3(x,y,0f),owner),owner)
        val origin=point(-g.widthM/2,-g.heightM/2)
        val projection=ModelOcclusionProjection(a.root.convertPositionFrom(eye,owner),origin,
            point(g.widthM/2,-g.heightM/2)-origin,point(-g.widthM/2,g.heightM/2)-origin,a.geometry.widthM/2,a.geometry.heightM/2)
        return projection.region(true).area+projection.region(false).area>.0001f
    }
    fun releaseInput(window: ModelWindow) {
        uiInput.release(window.id)
        if(titleWheelResume?.grab?.hit?.window===window)titleWheelResume=null
        if(mouseTitlePress?.pendingGrab?.hit?.window===window && drag?.window!==window &&
            mouseTitlePress?.wheelOwnsDrag!=true)clearMouseTitlePress()
        controlPress?.takeIf {it.second.window===window}?.let {finishFramePress(it.first,cancelled=true)}
        if(capture?.second===window) releaseButtons()
        if(drag?.window===window)cancelDrag()
        // A frame press that never turned into a drag still owns the arbiter for this window.
        interactions.finish(ShellInputOwner.WINDOW_FRAME,window.id)
    }
    /**
     * One guest contact terminal. A normal release keeps the click classification; only an explicit
     * cancel, source switch or retirement discards it. The old early `releaseButtons` path cancelled
     * the tracker before the Up could ever confirm a click.
     */
    private val guestDragScroll=DragScrollGesture()
    private var guestScrollStream: DragScrollGesture.Stream?=null
    private var guestScrollPoint=androidx.compose.ui.geometry.Offset.Zero

    var handProtectionEnabled by mutableStateOf(false)
        private set

    fun defaultHandLock(id: WindowId): Boolean {
        val record = host.registry.windows.value[id] ?: return false
        return handProtectionEnabled && record.contentSource.hasSideControls &&
            record.contentSource != WindowContentSource.HOST_SETTINGS && !record.onboardingOwned
    }

    fun updateHandProtectionMode(enabled: Boolean) {
        if (handProtectionEnabled == enabled) return
        handProtectionEnabled = enabled
        windows.values.forEach { it.sideHandLocked = defaultHandLock(it.id) }
    }

    var dragScrollEnabled by mutableStateOf(false)
        private set

    fun updateDragScrollMode(enabled: Boolean) {
        if (!enabled && guestScrollStream != null) releaseButtons()
        dragScrollEnabled = enabled
    }

    private fun emitGuestDragScroll(window: ModelWindow, outputs: List<DragScrollGesture.Output>, time: Long) {
        val id=window.id
        for(output in outputs) when(output) {
            is DragScrollGesture.Output.Click -> {
                sink.onPointerMotion(id,output.x,output.y,time)
                sink.onPointerButton(id,LinuxEvdev.BTN_LEFT,true,time)
                sink.onPointerFrame(id,time)
                sink.onPointerButton(id,LinuxEvdev.BTN_LEFT,false,time)
                sink.onPointerFrame(id,time)
                ime.offer()
            }
            is DragScrollGesture.Output.Scroll -> {
                capture?.let {memberClick.cancel(ShellInputOwner.CONTENT_LINUX,it.first)}
                scrollGuest(window,androidx.compose.ui.geometry.Offset(output.x,output.y),
                    PointerAxisDelta(output.vertical,output.horizontal,PointerAxisSource.FINGER),time)
            }
            DragScrollGesture.Output.Stop -> {
                sink.onPointerAxis(id,0f,0f,PointerAxisSource.FINGER,time)
                sink.onPointerFrame(id,time)
            }
        }
    }

    override fun startGuestDrag(request: GuestDragRequest): Boolean {
        val held = capture ?: return false
        if (!acceptsInput || held.second.id.raw != request.sourceWindowId || request.button !in pressed) return false
        guestDrag = request
        memberClick.cancel(ShellInputOwner.CONTENT_LINUX,held.first)
        // Offer the target even when the mouse stops immediately after crossing the drag threshold.
        activity.window.decorView.post {
            if (guestDrag == request) sendGuestDrag(held.second,request,GuestDragAction.MOTION,android.os.SystemClock.uptimeMillis())
        }
        return true
    }

    override fun endGuestDrag(dragId: String) {
        if (guestDrag?.dragId != dragId) return
        guestDrag = null
        pressed.clear() // Smithay already released the grab.
        releaseButtons()
    }

    private fun sendGuestDrag(window: ModelWindow, request: GuestDragRequest, action: GuestDragAction, time: Long) {
        val position = guestContactPoint
        val target = if (action == GuestDragAction.CANCEL || position == null || !window.contentInteractive ||
            !shell.isInteractive(window.id) || panels.modal(window.id) || window.bodyFocusOnly) null else {
            val eye = head.latestData?.hmdPose?.position?.let { owner.convertPositionFrom(it,null) }
            val entity = eye?.let { entityOnRay(it,window.plane.convertPositionTo(position,owner)) }
            val hit = entity?.let { targets[hitPlanes.canonical(it)] }
            if (hit?.window === window && hit.control == ModelControl.CONTENT)
                window.surfacePixels(position)?.takeIf(window::visiblePixels)
            else null
        }
        sink.onGuestDragEvent(request.dragId,target?.let { window.id },action,target?.x ?: 0f,target?.y ?: 0f,time)
    }

    private fun finishGuestContact(pointer: Long,time: Long,cancelled: Boolean) {
        val held=capture?:return
        if(held.first!=pointer)return
        val id=held.second.id
        val focusOnly=guestFocusOnly
        guestDrag?.let { request ->
            guestDrag = null
            sendGuestDrag(held.second,request,if (cancelled) GuestDragAction.CANCEL else GuestDragAction.DROP,time)
            pressed.clear()
        }
        guestScrollStream?.let {stream ->
            guestScrollStream=null
            val outputs=if(cancelled)guestDragScroll.cancel()else guestDragScroll.end(stream,guestScrollPoint.x,guestScrollPoint.y)
            emitGuestDragScroll(held.second,outputs,time)
        }
        pressed.toList().forEach { sink.onPointerButton(id,it,false,time) }
        if(pressed.isNotEmpty())sink.onPointerFrame(id,time)
        pressed.clear();capture=null;guestFocusOnly=false
        guestMouseDevice=null
        guestContactPoint=null
        interactions.finish(ShellInputOwner.CONTENT_LINUX,id,pointer)
        if(cancelled || focusOnly)memberClick.cancel(ShellInputOwner.CONTENT_LINUX,pointer)
        else memberClick.up(ShellInputOwner.CONTENT_LINUX,pointer)?.let(shell::memberConfirmed)
        inputContact("guest","terminal",guestContact,pointer,id,
            mapOf("cancelled" to cancelled.toString(),"delivered" to (!focusOnly).toString()))
    }
    /** Forced cancel for every guest contact this scene owns; never confirms a click. */
    private fun releaseButtons() {
        val held=capture?:return
        finishGuestContact(held.first,android.os.SystemClock.uptimeMillis(),cancelled=true)
    }
    /**
     * A frame part retired its own input. Only the operation that part actually owns is ended;
     * another control, the body or a Guest contact keeps its capture.
     */
    internal fun releaseFramePart(window: ModelWindow,control: ModelControl,panel: ModelPanelResize? = null) {
        // A transient exposure change (frameReady can drop while a managed span draft is active)
        // must not revoke the physical gesture that already owns this exact control.
        if (panel==null && shell.ownsFrameGesture(window.id, control)) return
        val press=controlPress
        if(press!=null && press.second.window===window && press.second.control==control && press.second.panel===panel) {
            finishFramePress(press.first,cancelled=true)
        }
        val active=drag
        if(active!=null && active.window===window && active.control==control && active.panel===panel)cancelDrag()
    }
    private var approachMouse: Vector3?=null
    private val controlHover=ModelControlHover()
    internal val regionChromeNear get() = controlHover.selected?.owner == region.target
    internal var controlHoverActive=false;private set
    internal val pointerResizeDiscovery get() = host.workspace.inputSource==WorkspaceInputSource.POINTER &&
        (controlHover.clickedOwner!=null || approachMouse!=null && head.latestData?.hmdPose!=null)

    internal fun pointerResizeFrameClick(owner: Any) {
        controlHover.pointerClicked(owner)
    }

    internal fun pointerResizeControl(owner: Any): ModelControl? =
        controlHover.selected?.takeIf {it.owner==owner && it.control?.isResize==true}?.control

    internal fun allowsPointerResize(owner: Any,control: ModelControl): Boolean =
        !pointerResizeDiscovery || pointerResizeControl(owner)==control

    internal fun foregroundPointerResize(owner: Any,control: ModelControl,captured: ModelControl?): Boolean =
        control.isResize && host.workspace.inputSource==WorkspaceInputSource.POINTER &&
            (captured==control || pointerResizeDiscovery && pointerResizeControl(owner)==control)

    internal fun allowsWindowResize(id: WindowId,control: ModelControl,panel: ModelPanelResize?): Boolean =
        allowsPointerResize(panel?.entry?.key?:id,control) || confirmedControl(id,panel)==control

    private var mouseEventTimeMillis=0L
    private var managedWindowPointerTime=Long.MIN_VALUE
    /** Window metadata keeps an owned mouse drag moving after it leaves the original title hit path. */
    internal fun managedWindowPointer(point: Vector3, timeMillis: Long) {
        if (!mouseControl || !(shell.managedTitleDragActive || shell.spanEditActive) || timeMillis < managedWindowPointerTime) return
        managedWindowPointerTime=timeMillis
        if (shell.spanEditActive) shell.spanPointer(point) else shell.managedPointer(point)
    }
    internal fun clearMouseApproach() {
        approachMouse=null
        updateControlHover(null,null,WorkspaceInputSource.POINTER)
    }
    internal fun observeMouseApproach(point: Vector3) {
        approachMouse=point
        if(host.workspace.inputSource==WorkspaceInputSource.POINTER)
            updateControlHover(point,head.latestData?.hmdPose?.position,WorkspaceInputSource.POINTER)
    }
    internal fun continueMouseControlApproach(point: Vector3,hitOwner: Any?,missingLeaf: Boolean): Boolean {
        val owner=controlHover.clickedOwner?:controlHover.resizeApproach?:hitOwner
        // A proxy can retire before its successor is hit. Only retain the same projected title.
        val title=controlHover.selected?.takeIf { missingLeaf && it.isTitle }?.owner
        if(owner==null && title==null)return false
        val next=updateControlHover(point,head.latestData?.hmdPose?.position,WorkspaceInputSource.POINTER)
        val sameTitle=title!=null && next?.owner==title && next.isTitle
        if(!sameTitle && (owner==null || controlHover.clickedOwner!=owner && controlHover.resizeApproach!=owner))return false
        approachMouse=point
        return true
    }
    /** Observe the real left-button down without changing the SDK's normal click/drag dispatch. */
    internal fun observeTitlePress(event: MotionEvent,coordinates: ViewCoordinateSpace,position: () -> Offset3D?) {
        val primaryDown=when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)
            MotionEvent.ACTION_BUTTON_PRESS -> event.actionButton==MotionEvent.BUTTON_PRIMARY
            else -> false
        }
        if(!primaryDown || !acceptsInput || event.pointerCount==0 || HandInputPolicy.isHand(event))return
        if(!event.isFromSource(InputDevice.SOURCE_MOUSE) && event.getToolType(0)!=MotionEvent.TOOL_TYPE_MOUSE)return
        titleWheelResume=null
        placementWheelResume=null
        val pointer=event.getPointerId(0)
        val previous=mouseTitlePress
        if(previous!=null && previous.device==event.deviceId) {
            when {
                previous.contact.startsNewPress(event.actionMasked,event.downTime) ->
                    finishMouseTitlePress(previous,"next_primary_press")
                previous.contact.cancelled -> return
            }
        }
        if (modelPlacement.placementMouseDevice(event.deviceId)) return
        val press=mouseTitlePress?:MouseTitlePress(event.deviceId,pointer,event.downTime).also {mouseTitlePress=it}
        if(press.device!=event.deviceId || press.pointer!=pointer || press.pendingGrab!=null)return
        val view=content?:return
        val viewer=head.latestData?.hmdPose?.position?.let {owner.convertPositionFrom(it,null)}?:return
        val sample=position()?:return
        val point=view.convertPosition(Vector3(sample.x,sample.y,sample.z),coordinates,owner)
        val resolved=rayHit(viewer,point)?:return
        val target=resolved.entity?:return
        val hit=targets[target]
        val raster=rasterByRayHit(target,viewer,point)
        val grab=if(raster!=null && keyboard.isHandle(raster.key))
            TitleGrab(target,null,keyboard,point,keyboard.localPivot(point,viewer))
        else {
            if(hit==null || hit.panel!=null || !hit.control.isMove || !hit.window.canAdjustDepth || !isControl(target))return
            val grip=if(hit.window.isNavigationBar)resolved.point?:point else point
            TitleGrab(target,hit,hit.window,grip,hit.window.titlePivot(grip,viewer,hit.window.isCollapsedHandle(target)))
        }
        uiInput.selectInputSource(WorkspaceInputSource.POINTER)
        press.pendingGrab=grab
        mouseTitlePress=press
    }
    /** The host raster down is the same physical press if Window/Stage did not supply a hit. */
    internal fun observeKeyboardTitlePress(event: MotionEvent,raster: ModelHostRaster,point: Vector3) {
        if(!keyboard.isHandle(raster.key) || !event.isButtonPressed(MotionEvent.BUTTON_PRIMARY) &&
            event.actionButton!=MotionEvent.BUTTON_PRIMARY)return
        val viewer=placementPose()?.position?.let {owner.convertPositionFrom(it,null)}?:return
        val press=mouseTitlePress?:MouseTitlePress(event.deviceId,event.getPointerId(0),event.downTime).also {mouseTitlePress=it}
        if(press.device==event.deviceId && press.pendingGrab==null)
            press.pendingGrab=TitleGrab(raster.hitEntity,null,keyboard,point,keyboard.localPivot(point,viewer))
    }
    private fun activeMouseTitleDrag()=drag?.takeIf {mouseControl && it.panel==null && it.control.isMove && it.window.canAdjustDepth}

    private fun MouseTitlePress.ownsActiveTitle(): Boolean {
        if(pendingGrab?.depthTarget===keyboard)return keyboard.dragging
        val active=activeMouseTitleDrag()?:return false
        return if(wheelDrag!=null)wheelDrag===active.window
            else pendingGrab?.hit?.let {it==active}?:true
    }

    /** Mark transport cancellation before SDK callbacks can end the frame gesture. */
    internal fun observeTitleContactCancel(event: MotionEvent) {
        val press=mouseTitlePress?:return
        if(event.actionMasked!=MotionEvent.ACTION_CANCEL || event.deviceId!=press.device)return
        if(press.pendingGrab==null && !press.ownsActiveTitle() && !nativePlacementMousePress) {
            clearMouseTitlePress("unconfirmed_contact_cancel")
            return
        }
        val firstCancel=!press.contact.cancelled
        press.contact.cancel(event.eventTime)
        press.wheelDrag?.takeIf {firstCancel}?.clearProjectedTitlePointer()
        if (firstCancel && nativePlacementMousePress) modelPlacement.clearProjectedMousePointer()
    }

    private fun holdsMouseTitleThroughSdkGesture(): Boolean {
        val press=mouseTitlePress?:return false
        return press.wheelOwnsDrag || press.continuedDrag || press.contact.cancelled &&
            (press.ownsActiveTitle() || drag==null && press.pendingGrab!=null)
    }

    internal fun frameCursorRay(coordinates: ViewCoordinateSpace,position: () -> Offset3D?): ModelTitleCursorRay? {
        val view=content?:return null
        val pose=placementPose()?:return null
        val sample=position()?:return null
        val point=view.convertPosition(Vector3(sample.x,sample.y,sample.z),coordinates,owner)
        val viewer=owner.convertPositionFrom(pose.position,null)
        return ModelTitleCursorRay(viewer,point)
    }

    internal fun beginTitleDepthMotion(pose: ShellPose,pivot: Vector3,
        minimumDistance: Float=ModelWindowLimits.MIN_DISTANCE_M,
        maximumDistance: Float=ModelWindowLimits.MAX_DISTANCE_M): ModelTitleDepthMotion? {
        val head=placementPose()?:return null
        val viewer=owner.convertPositionFrom(head.position,null)
        val viewRotation=owner.convertRotationFrom(head.rotation,null)
        return ModelTitleDepthMotion.begin(pose,viewer,pivot,viewRotation,mousePlane(),minimumDistance,maximumDistance)
    }

    internal fun mousePlane(): ModelMousePlane {
        val view=checkNotNull(content)
        val origin=view.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Global,owner)
        fun metresPerPixel(span: Vector3)=(view.convertPosition(span,ViewCoordinateSpace.Global,owner)-origin)/1024f
        return ModelMousePlane(metresPerPixel(Vector3(1024f,0f,0f)),metresPerPixel(Vector3(0f,-1024f,0f)))
    }

    private fun beginKeyboardTitle(press: MouseTitlePress,grab: TitleGrab,time: Long): Boolean {
        if(!keyboard.visible || !interactions.begin(ShellInputOwner.CONTENT_HOST,null,press.pointer.toLong()))return false
        keyboard.beginMouseDrag(grab.start,grab.localPivot,time)
        return keyboard.dragging
    }

    internal fun ownsKeyboardTitlePacket(event: MotionEvent): Boolean {
        val press=mouseTitlePress?:return false
        return press.device==event.deviceId && press.pendingGrab?.depthTarget===keyboard &&
            (press.wheelOwnsDrag || press.continuedDrag) &&
            event.actionMasked !in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_BUTTON_PRESS)
    }

    internal fun retireKeyboardTitle() {
        if(titleWheelResume?.grab?.depthTarget===keyboard)titleWheelResume=null
        val press=mouseTitlePress?.takeIf {it.pendingGrab?.depthTarget===keyboard}?:return
        clearMouseTitlePress("keyboard_retired")
        if(press.wheelOwnsDrag || press.continuedDrag)uiInput.finishKeyboardTitleCapture(cancelled=true)
    }

    /** Observe physical mouse movement while leaving normal Android and SDK dispatch in place. */
    internal fun observeGripMove(event: MotionEvent,coordinates: ViewCoordinateSpace,position: () -> Offset3D?) {
        val action=event.actionMasked
        if(action!=MotionEvent.ACTION_MOVE && action!=MotionEvent.ACTION_HOVER_MOVE)return
        if(event.pointerCount==0 || HandInputPolicy.isHand(event) || event.hasTouchpadScroll())return
        resumePlacementMouse(event)
        fun cursor()=frameCursorRay(coordinates,position)
        if(modelPlacement.placementMouseDevice(event.deviceId)) {
            val button = event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)
            val contact = mouseTitlePress?.takeIf { it.device == event.deviceId }?.contact
            if (button) contact?.confirmPrimaryHeld(event.eventTime)
            if (contact?.allowsMotion(action, button, event.eventTime) ?: button) {
                modelPlacement.mousePacket(event.eventTimeNanos, 0f, { titleMouseDelta(event,it) }, { position()?.let { framePoint(it,coordinates) } })
            }
            return
        }
        val press=mouseTitlePress?:run {
            if(!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY) || titleWheelResume?.device!=event.deviceId)return
            val ray=cursor()?:return
            val resumed=resumeTitlePress(event)?:return
            val grab=checkNotNull(resumed.pendingGrab)
            if(grab.depthTarget===keyboard) {
                resumed.continuedDrag=beginKeyboardTitle(resumed,grab,event.eventTime)
                if(resumed.continuedDrag)keyboard.mousePoint(ray.point,event.eventTime)
            } else {
                beginFrameDrag(grab.start,InteractionKind.Pointer,grab.target,preservePose=true)
                resumed.continuedDrag=activeMouseTitleDrag()==grab.hit
                if(resumed.continuedDrag)grab.hit?.window?.mousePoint(ray.point,event.eventTime)
            }
            return
        }
        if(event.deviceId!=press.device)return
        val hit=press.wheelDrag
        if(hit!=null)applyTitleMotion(press,hit,event,cursor=::cursor)
        else if(press.continuedDrag && event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) {
            val current=cursor()?:return
            if(press.pendingGrab?.depthTarget===keyboard) {
                keyboard.mousePoint(current.point,event.eventTime)
                refreshTitleWheel(keyboard)
            } else activeMouseTitleDrag()?.window?.mousePoint(current.point,event.eventTime)
        }
    }

    /** Final Window pass also pairs an SDK-confirmed body press released outside its old Stage hit path. */
    internal fun finishGripPacket(event: MotionEvent) {
        finishTitleWheel(event)
        uiInput.finishRegionMouse(event)
        if (nativePlacementMousePress || !modelPlacement.placementMouseDevice(event.deviceId)) return
        when (event.actionMasked) {
            MotionEvent.ACTION_CANCEL -> modelPlacement.finish(commit = false)
            MotionEvent.ACTION_UP -> modelPlacement.finish(commit = true, releasedAt = event.eventTime)
            MotionEvent.ACTION_BUTTON_RELEASE -> if (event.actionButton == MotionEvent.BUTTON_PRIMARY)
                modelPlacement.finish(commit = true, releasedAt = event.eventTime)
        }
    }

    internal fun observeTitleMove(event: PointerEvent) {
        val press=mouseTitlePress?:return
        val hit=press.wheelDrag?:return
        val mouse=event.changes.firstOrNull {it.type==PointerType.Mouse && it.pressed && it.extra!=null}?:return
        if(event.type!=PointerEventType.Move || !event.buttons.isPrimaryPressed)return
        val ray=frameCursorRay(ViewCoordinateSpace.Local) {mouse.position3d()}?:return
        if(press.contact.takeMotion(MotionEvent.ACTION_MOVE,true,mouse.uptimeMillis,mouse.uptimeMillis*1_000_000L)) {
            press.contact.confirmPrimaryHeld(mouse.uptimeMillis)
            moveTitleWithPosition(press,hit,ray)
        }
    }

    private fun applyTitleMotion(press: MouseTitlePress,hit: ModelTitleDepthTarget,event: MotionEvent,
        wheelReport: Boolean=false,cursor: () -> ModelTitleCursorRay? = {null}) {
        if(event.pointerCount==0)return
        val previous=press.contact.motionTimeNanos
        if(event.eventTimeNanos<=previous)return
        val relative=titleMouseDelta(event,previous)
        val action=event.actionMasked
        val primary=event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)
        if(relative==null && wheelReport) {
            queueTitleWheelPosition(press,event.eventTimeNanos,cursor)
            return
        }
        val currentMove=action==MotionEvent.ACTION_MOVE &&
            (event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)!=0f || event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)!=0f)
        val ray=if(!wheelReport && (relative==null || currentMove))cursor() else null
        if(relative==null && ray==null) {
            press.missingMotionPositionPackets++
            return
        }
        if(!press.contact.takeMotion(action,primary,
            event.eventTime,event.eventTimeNanos)) {
            press.declinedRelativePackets++
        } else if(relative==null) {
            moveTitleWithPosition(press,hit,checkNotNull(ray))
        } else if(relative!=Offset.Zero && hit.moveTitleDepth(relative) {ray}) {
            press.dragPackets++
            press.relativeDragPackets++
            if(ray!=null)press.cursorFollowPackets++
            if(action==MotionEvent.ACTION_HOVER_MOVE)press.relativeHoverPackets++
            if(action==MotionEvent.ACTION_SCROLL)press.relativeScrollPackets++
            refreshTitleWheel(hit)
        }
    }

    private fun moveTitleWithPosition(press: MouseTitlePress,hit: ModelTitleDepthTarget,ray: ModelTitleCursorRay) {
        press.positionPackets++
        if(hit.moveTitleDepth(Offset.Zero) {ray}) {
            press.positionDragPackets++
            press.dragPackets++
        }
    }

    private fun queueTitleWheelPosition(press: MouseTitlePress,timeNanos: Long,cursor: () -> ModelTitleCursorRay?) {
        if(!press.contact.cancelled || timeNanos<=(press.wheelPosition?.timeNanos?:Long.MIN_VALUE))return
        val ray=cursor()
        if(ray==null)press.missingMotionPositionPackets++
        else {
            press.wheelPosition=TitleWheelPosition(timeNanos,ray)
            press.wheelPositionPackets++
        }
    }

    private fun presentTitleWheelPosition(press: MouseTitlePress) {
        val sample=press.wheelPosition?:return
        press.wheelPosition=null
        val hit=press.wheelDrag?:return
        // Wait for independent MOVE/HOVER from the same report before taking its wheel position.
        if(press.contact.takeWheelPosition(sample.timeNanos) {hit.moveTitleDepthFromWheel(sample.ray)}) {
            press.wheelPositionDragPackets++
            press.dragPackets++
        }
    }

    private fun titleMouseDelta(event: MotionEvent,lastMoveTimeNanos: Long): Offset? {
        val horizontal=MotionEvent.AXIS_RELATIVE_X
        val vertical=MotionEvent.AXIS_RELATIVE_Y
        var dx=event.getAxisValue(horizontal)
        var dy=event.getAxisValue(vertical)
        var moved=dx!=0f || dy!=0f
        for(index in 0 until event.historySize) {
            if(event.getHistoricalEventTimeNanos(index)<=lastMoveTimeNanos)continue
            val x=event.getHistoricalAxisValue(horizontal,index)
            val y=event.getHistoricalAxisValue(vertical,index)
            moved=moved || x!=0f || y!=0f
            dx+=x
            dy+=y
        }
        if(!moved)return null
        return if(dx==0f && dy==0f)Offset.Zero else Offset(dx,-dy)
    }

    /** Stage may already have decoded the same native packet's vertical axis. */
    internal fun titleWheel(event: PointerEvent): Boolean {
        val mouse=event.changes.firstOrNull {it.type==PointerType.Mouse && it.scrollDelta.y!=0f}
        val native=event.motionEvent
        val active=activeMouseTitleDrag()
        val frame=interactions.capture
        val capturedSample=mouse!=null && active!=null && frame?.owner==ShellInputOwner.WINDOW_FRAME &&
            frame.window==active.window.id && frame.pointer==mouse.id.value
        if(native!=null) {
            if(capturedSample && mouseTitlePress==null && native.pointerCount>0)
                mouseTitlePress=MouseTitlePress(native.deviceId,native.getPointerId(0),native.downTime)
            return titleWheel(native,mouse?.scrollDelta?.y?:0f,ViewCoordinateSpace.Local) {
                event.changes.firstOrNull {it.type==PointerType.Mouse && it.extra!=null}?.position3d()
            }
        }
        expireTitleWheelRelease(mouse?.uptimeMillis?:return false)
        val units = mouse.scrollDelta.y * host.mouseWheelMode.factor
        if (acceptsInput && modelPlacement.placementMousePointer(mouse.id.value)) {
            modelPlacement.mousePacket(mouse.uptimeMillis * 1_000_000L, ModelTitleDepthMotion.wheelUnits(units),
                { null }, { if (mouse.extra != null) framePoint(mouse.position3d()) else null })
            return true
        }
        val press=mouseTitlePress?:return false
        if((!capturedSample && press.pendingGrab?.depthTarget!==keyboard) || !acceptsInput)return false
        if(!queueTitleWheel(press,units,mouse.uptimeMillis,event.buttons.isPrimaryPressed))return false
        queueTitleWheelPosition(press,mouse.uptimeMillis*1_000_000L) {
            frameCursorRay(ViewCoordinateSpace.Local) {mouse.takeIf {it.extra!=null}?.position3d()}
        }
        return true
    }
    /** Generic scroll is associated with the held device; its packet has no touch-contact identity. */
    internal fun titleWheel(event: MotionEvent,stageUnits: Float=0f,
        coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Global,position: () -> Offset3D? = {null}): Boolean {
        if(!acceptsInput || event.actionMasked!=MotionEvent.ACTION_SCROLL && stageUnits==0f)return false
        expireTitleWheelRelease(event.eventTime)
        val primaryHeld=event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)
        val rawUnits=-event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        val units=(if(rawUnits==0f)stageUnits else rawUnits) * host.mouseWheelMode.factor
        if (placementWheelResume != null && units != 0f && event.pointerCount > 0 && !HandInputPolicy.isHand(event) && !event.hasTouchpadScroll()) resumePlacementMouse(event)
        if (modelPlacement.placementMouseDevice(event.deviceId)) {
            if (units == 0f || event.pointerCount == 0 || HandInputPolicy.isHand(event) || event.hasTouchpadScroll()) return false
            mouseTitlePress?.takeIf { it.device == event.deviceId }?.contact?.wheelAccepted(event.eventTime, primaryHeld)
            modelPlacement.mousePacket(event.eventTimeNanos, ModelTitleDepthMotion.wheelUnits(units),
                { titleMouseDelta(event,it) }, { position()?.let { framePoint(it,coordinates) } })
            return true
        }
        val title=mouseTitlePress?:run {
            if(!primaryHeld || units==0f || event.pointerCount==0 || HandInputPolicy.isHand(event) || event.hasTouchpadScroll())return false
            resumeTitlePress(event)?:return false
        }
        title.sawScroll=true
        if(event.deviceId!=title.device)return false
        title.sawDeviceScroll=true
        if(units==0f)return false
        title.sawVerticalScroll=true
        if(HandInputPolicy.isHand(event) || event.hasTouchpadScroll())return false
        if(!queueTitleWheel(title,units,event.eventTime,primaryHeld))return false
        title.wheelDrag?.let {
            applyTitleMotion(title,it,event,wheelReport=true) {frameCursorRay(coordinates,position)}
        }
        return true
    }
    private fun resumeTitlePress(event: MotionEvent): MouseTitlePress? {
        val resume=titleWheelResume?:return null
        if(!acceptsInput || resume.device!=event.deviceId || drag!=null)return null
        titleWheelResume=null
        val grab=resume.grab
        return MouseTitlePress(event.deviceId,event.getPointerId(0),event.downTime).also {press ->
            val pose=if(grab.depthTarget===keyboard)keyboard.pose else grab.hit?.window?.shellPose()
            val point=grab.localPivot?.let {pose?.compose(ShellPose(it))?.position}?:grab.start
            press.pendingGrab=grab.copy(start=point)
            mouseTitlePress=press
        }
    }
    private fun queueTitleWheel(title: MouseTitlePress,units: Float,time: Long,primaryHeld: Boolean): Boolean {
        val depthUnits=ModelTitleDepthMotion.wheelUnits(units)
        val grab=title.pendingGrab
        val keyboardGrab=grab?.takeIf {it.depthTarget===keyboard}
        val startsDrag=drag==null
        val target=if(keyboardGrab!=null) {
            if(!beginKeyboardTitle(title,keyboardGrab,time))return false
            keyboard
        } else {
            if(startsDrag) {
                val frameGrab=grab?:return false
                val hit=frameGrab.hit?:return false
                if(!hit.window.canAdjustDepth || controlPress?.second?.let {it!=hit}==true)return false
                beginFrameDrag(frameGrab.start,InteractionKind.Pointer,frameGrab.target,preservePose=true)
            }
            activeMouseTitleDrag()?.window?:return false
        }
        val queued=target.adjustDepth(depthUnits)
        if(queued==null) {
            title.motionUnavailable=true
            if(keyboardGrab!=null) {keyboard.cancelDrag();uiInput.finishKeyboardTitleCapture(cancelled=true)}
            else if(startsDrag)cancelDrag()
            return false
        }
        title.wheelDrag=target
        if(title.pendingGrab==null && target is ModelWindow)target.mouseTitlePivot?.let {pivot ->
            val point=target.shellPose().compose(ShellPose(pivot)).position
            title.pendingGrab=TitleGrab(target.dragHandleEntity,checkNotNull(activeMouseTitleDrag()),target,point,pivot)
        }
        title.contact.wheelAccepted(time,primaryHeld)
        refreshTitleWheel(target)
        title.acceptedPackets++
        if(queued)title.queuedPackets++
        return true
    }
    private fun refreshTitleWheel(target: ModelTitleDepthTarget) {
        interactions.capture?.let {
            if(target===keyboard)interactions.refresh(ShellInputOwner.CONTENT_HOST,null,it.pointer)
            else if(target is ModelWindow)interactions.refresh(ShellInputOwner.WINDOW_FRAME,target.id,it.pointer)
        }
    }
    internal fun finishTitleWheel(event: MotionEvent) {
        if (placementWheelResume?.press?.device == event.deviceId && event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE &&
            event.actionButton == MotionEvent.BUTTON_PRIMARY) placementWheelResume = null
        val title=mouseTitlePress?:return
        if(event.deviceId!=title.device)return
        val originalPointer=event.pointerCount>0 && event.getPointerId(0)==title.pointer
        val release=title.contact.release(event.actionMasked,event.actionButton,originalPointer,event.buttonState,event.eventTime)
        if(release!=null) {
            finishMouseTitlePress(title,release.tag,event.eventTime)
        } else if((event.actionMasked==MotionEvent.ACTION_MOVE || event.actionMasked==MotionEvent.ACTION_HOVER_MOVE) &&
            event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) {
            title.contact.confirmPrimaryHeld(event.eventTime)
            title.wheelDrag?.let(::refreshTitleWheel)
        }
    }
    private fun expireTitleWheelRelease(time: Long) {
        val title=mouseTitlePress?:return
        if(!title.contact.releaseExpired(time))return
        val resume=title.pendingGrab?.takeUnless { nativePlacementMousePress }?.let {TitleWheelResume(title.device,it)}
        placementWheelResume = if (nativePlacementMousePress) modelPlacement.mouseAnchor()?.let { PlacementWheelResume(title,it) } else null
        finishMouseTitlePress(title,"wheel_release_idle")
        titleWheelResume=resume
    }
    private fun resumePlacementMouse(event: MotionEvent) {
        val resume = placementWheelResume ?: return
        if (!acceptsInput || resume.press.device != event.deviceId || !event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) return
        placementWheelResume = null
        if (modelPlacement.resumeMouse(resume.anchor, event.deviceId, event.eventTime)) {
            resume.press.contact.confirmPrimaryHeld(event.eventTime)
            mouseTitlePress = resume.press
        }
    }
    private fun finishMouseTitlePress(title: MouseTitlePress,reason: String,releasedAt: Long?=null) {
        if (modelPlacement.placementMouseDevice(title.device)) {
            modelPlacement.finish(commit = true, releasedAt = releasedAt)
            clearMouseTitlePress(reason)
            return
        }
        presentTitleWheelPosition(title)
        if(title.pendingGrab?.depthTarget===keyboard) {
            clearMouseTitlePress(reason)
            if(title.wheelOwnsDrag || title.continuedDrag) {
                keyboard.endDrag()
                uiInput.finishKeyboardTitleCapture()
            }
        } else if(title.wheelOwnsDrag || title.continuedDrag || title.contact.cancelled && title.ownsActiveTitle())finishDrag(false,reason)
        else {
            // The SDK contact may have been cancelled while waiting for a possible wheel drag.
            // A physical release with no drag still ends that frame press, without a click.
            if(title.contact.cancelled && drag==null) {
                controlPress?.takeIf {it.second==title.pendingGrab?.hit}?.let {finishFramePress(it.first,cancelled=true)}
            }
            clearMouseTitlePress(reason)
        }
    }
    private fun clearMouseTitlePress(reason: String="input_cleared") {
        val title=mouseTitlePress?:return
        mouseTitlePress=null
        val hit=title.wheelDrag?:title.pendingGrab?.depthTarget?:return
        StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"title_wheel_summary",windowId=(hit as? ModelWindow)?.id?.raw,
            fields=mapOf("scroll" to title.sawScroll.toString(),"same_device" to title.sawDeviceScroll.toString(),
                "vertical" to title.sawVerticalScroll.toString(),"motion_unavailable" to title.motionUnavailable.toString(),
                "contact_cancelled" to title.contact.cancelled.toString(),"terminal" to reason,
                "deferred_releases" to title.contact.deferredReleaseCount.toString(),
                "wheel_to_release_ms" to (title.contact.wheelToButtonReleaseMs?.toString()?:"none"),
                "cancel_to_release_ms" to (title.contact.cancelToButtonReleaseMs?.toString()?:"none"),
                "accepted" to title.acceptedPackets.toString(),"queued" to title.queuedPackets.toString(),
                "dragged" to title.dragPackets.toString(),"relative_dragged" to title.relativeDragPackets.toString(),
                "cursor_follow" to title.cursorFollowPackets.toString(),
                "cursor_correction_limited" to hit.titleLimitedCursorCorrections.toString(),
                "relative_hover" to title.relativeHoverPackets.toString(),"relative_scroll" to title.relativeScrollPackets.toString(),
                "relative_declined" to title.declinedRelativePackets.toString(),
                "position_samples" to title.positionPackets.toString(),"position_dragged" to title.positionDragPackets.toString(),
                "wheel_position_samples" to title.wheelPositionPackets.toString(),
                "wheel_position_dragged" to title.wheelPositionDragPackets.toString(),
                "motion_without_position" to title.missingMotionPositionPackets.toString()))
    }
    /** Visual observation only: use the same nearest carved collider as input, never dispatch it. */
    private fun controllerChromeHit(pose: ControllerPose): ModelControlHover.Candidate? {
        val origin=owner.convertPositionFrom(pose.position,null)
        val point=owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(Vector3(0f,0f,-1f)),null)
        val hit=entityOnRay(origin,point)?:return null
        targets[hit]?.let {
            return if(it.panel==null && it.control==ModelControl.DRAG && it.window.hasExpandableChrome)
                ModelControlHover.Candidate(it.window.id,ModelControl.DRAG,0f) else null
        }
        val raster=rasterByNativeHit(hit.getUUID())?:return null
        if(region.isControlSurface(raster.key))return ModelControlHover.Candidate(region.target,null,0f)
        val id=raster.inputOwner?:return null
        return if(isChromeKey(raster.key,id))ModelControlHover.Candidate(id,null,0f) else null
    }
    private fun updateControlHover(point: Vector3?,origin: Vector3?,source: WorkspaceInputSource): ModelControlHover.Candidate? {
        val captured=drag?:controlPress?.second
        val busy=captured!=null || controlPress!=null || uiInput.hasCapture || guestPointerCaptured
        val controller=source==WorkspaceInputSource.SPATIAL && systemInputMode==WorkspaceInteractionMode.CONTROLLER
        val poses=if(controller && !busy)controllerHoverSession?.current() else null
        controlHoverActive=busy || if(controller)poses?.left!=null || poses?.right!=null else point!=null && origin!=null
        val selected=if(controller && !busy) {
            controlHover.updateController(poses?.left?.let(::controllerChromeHit),poses?.right?.let(::controllerChromeHit))
        }else if(point!=null && origin!=null && !busy) {
            val window=if(source==WorkspaceInputSource.POINTER)uiInput.titleGapOwner?.let(windows::get) else null
            val pointerTitle=window?.takeIf {it.pointerSupportVisible(ModelPointerSupport.TITLE_GAP)}
                ?.let {ModelControlHover.Candidate(it.id,null,0f)}
            val frontToBack=if(windows.size<=1)windows.values else {
                val order=inputOrderSnapshot().withIndex().associate {it.value to it.index}
                windows.values.sortedByDescending {order[it.id]?:-1}
            }
            val samples=buildList {
                val attachments=if(source==WorkspaceInputSource.POINTER && panels.entries.isNotEmpty())
                    panels.entries.values.mapNotNull {it.resizeController}
                        .sortedByDescending {it.entry.order}.groupBy {it.window.id} else emptyMap()
                for(window in frontToBack) {
                    attachments[window.id]?.forEach {it.controlSample(point,origin)?.let(::add)}
                    window.frame.controlSample(point,origin)?.let(::add)
                }
                if (regionState.isInitialized()) {
                    region.controlSample(point, origin, source == WorkspaceInputSource.POINTER)?.let { add(it) }
                }
            }
            controlHover.update(source,samples,pointerTitle,focused)
        }else {
            if(source==WorkspaceInputSource.POINTER)controlHover.suspendHover() else controlHover.clear()
            null
        }
        windows.values.forEach {window ->
            val control=if(captured?.window===window && captured.panel==null)captured.control else selected?.takeIf {it.owner==window.id}?.control
            window.hoverControl(control,source==WorkspaceInputSource.SPATIAL,
                selected?.let {it.owner==window.id && it.control==null}==true)
        }
        return selected
    }
    fun raw(event: PointerEvent,contentEvents: Boolean=true,coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Local) {
        if(onboarding.active && !onboarding.teachingPractice)return
        val native=event.motionEvent
        if (native?.actionMasked == MotionEvent.ACTION_CANCEL && !nativePlacementMousePress) modelPlacement.finish(commit = false)
        val mouse=event.changes.firstOrNull {it.type==PointerType.Mouse}
        // A valid pressed sample from the captured pointer is an owned input sample even when it
        // carries no movement; unrelated hover never renews the held operation's lease.
        capture?.let {held ->
            val sample=event.changes.firstOrNull {it.id.value==held.first}
            if(sample!=null && sample.pressed && interactions.owns(ShellInputOwner.CONTENT_LINUX))
                interactions.refresh(ShellInputOwner.CONTENT_LINUX,held.second.id,held.first)
        }
        val point=if(event.type==PointerEventType.Exit || mouse==null)null else content?.convertPosition(
            mouse.position3d().let {Vector3(it.x,it.y,it.z)},coordinates,owner)
        if(event.type==PointerEventType.Exit && event.isWorkspacePointerInput())approachMouse=null
        else if(mouse!=null && event.type in listOf(PointerEventType.Move,PointerEventType.Enter,PointerEventType.Scroll))approachMouse=point
        // Observe every accepted mouse sample, so an approach through a window between display frames is retained.
        if(mouse!=null && host.workspace.inputSource==WorkspaceInputSource.POINTER)
            updateControlHover(approachMouse,head.latestData?.hmdPose?.position,WorkspaceInputSource.POINTER)
        if(mouse!=null)mouseEventTimeMillis=mouse.uptimeMillis
        if(event.type in listOf(PointerEventType.Move,PointerEventType.Release) && mouse!=null && point!=null) {
            val released=event.type==PointerEventType.Release && !mouse.pressed
            if(native == null && !released && mouse.pressed && mouse.extra!=null && modelPlacement.placementMousePointer(mouse.id.value)) {
                modelPlacement.mousePacket(mouse.uptimeMillis*1_000_000L, 0f, {null}, {point})
            }
            if(mouseControl) {
                // A managed corner and title share the absolute pointer transport. The global
                // Window packet may already have delivered this physical sample.
                if(shell.spanEditActive) {
                    if(mouse.uptimeMillis>managedWindowPointerTime)managedWindowPointer(point,mouse.uptimeMillis)
                }
                else if(managedFreeResize)drag?.window?.mousePoint(point,mouse.uptimeMillis,released)
                else if(drag?.panel==null && drag?.window?.managed==true) {
                    // A global Window packet may already have carried this physical sample.
                    // Keep the SDK drag/release stream intact without adding its movement twice.
                    if(mouse.uptimeMillis>managedWindowPointerTime)shell.managedPointer(point)
                }
                else if(drag?.control?.isMove==true) {
                    if(mouseTitlePress==null && !released && native!=null && native.pointerCount>0 &&
                        event.buttons.isPrimaryPressed && activeMouseTitleDrag()!=null)
                        mouseTitlePress=MouseTitlePress(native.deviceId,native.getPointerId(0),native.downTime)
                    if(mouseTitlePress?.wheelOwnsDrag!=true && mouse.extra!=null) {
                        drag?.window?.mousePoint(point,mouse.uptimeMillis,released)
                    }
                }
            }
        }
        val buttons=linkedSetOf<Int>()
        if(event.buttons.isPrimaryPressed)buttons+=LinuxEvdev.BTN_LEFT
        if(event.buttons.isSecondaryPressed)buttons+=LinuxEvdev.BTN_RIGHT
        if(event.buttons.isTertiaryPressed)buttons+=LinuxEvdev.BTN_MIDDLE
        if(event.buttons.isBackPressed)buttons+=LinuxEvdev.BTN_SIDE
        if(event.buttons.isForwardPressed)buttons+=LinuxEvdev.BTN_EXTRA
        val pointerInput=event.isWorkspacePointerInput()
        if(contentEvents) {
            val hand=if(!pointerInput && event.changes.size==1)native?.let(HandInputPolicy::isHand)else null
            event.changes.forEach {change ->
                metadata[change.id.value]=Metadata(change.uptimeMillis,buttons,pointerInput,change.scrollDelta.x,change.scrollDelta.y,hand,native?.deviceId)
            }
        }
    }
    fun finishRaw(event: PointerEvent) {
        event.motionEvent?.let(::finishTitleWheel)
        val cancelled=event.motionEvent?.actionMasked==MotionEvent.ACTION_CANCEL
        if (cancelled) {
            if (!nativePlacementMousePress) modelPlacement.finish(commit = false)
        } else event.changes.filter { !it.pressed && it.previousPressed }.forEach {
            if (!nativePlacementMousePress || !modelPlacement.placementMousePointer(it.id.value))
                modelPlacement.release(it.id.value, it.uptimeMillis)
        }
        // A press can lose its SDK target before Up. Retire the same contact in Final;
        // releasing just the arbiter would leave controlPress blocking every window's hover.
        controlPress?.takeIf {!modelDragActive && directPinchPointer==null && !holdsMouseTitleThroughSdkGesture()}?.let { (pointer,_) ->
            if(cancelled || event.changes.any {it.id.value==pointer && it.previousPressed && !it.pressed})
                finishFramePress(pointer,cancelled)
        }
        directPinchPointer?.let {pointer ->
            if(cancelled)cancelDrag()
            else if(event.changes.any {it.id.value==pointer && !it.pressed}) {
                controlPress?.second?.takeIf {pendingOrbPinch!=null}?.let {confirmFrameClick(it,pointer)}
                endDrag()
            }
        }
        val heldCapture=capture
        if(heldCapture!=null && guestMouseDevice==null) {
            val released=event.changes.firstOrNull {it.id.value==heldCapture.first && !it.pressed}
            if(released!=null &&
                !event.buttons.isPrimaryPressed && !event.buttons.isSecondaryPressed && !event.buttons.isTertiaryPressed &&
                !event.buttons.isBackPressed && !event.buttons.isForwardPressed)
                finishGuestContact(heldCapture.first,released.uptimeMillis,
                    cancelled=event.motionEvent?.actionMasked==android.view.MotionEvent.ACTION_CANCEL)
        }
        event.changes.filter { !it.pressed && capture?.first!=it.id.value }.forEach {metadata.remove(it.id.value)}
    }
    fun pointer(infos: List<SpatialPointerInfo>): Boolean {
        if(!acceptsContentInput || guestMouseDevice!=null)return false
        if (passthroughDrawing != null && infos.any { it.kind != InteractionKind.Pointer }) return true
        if (acceptsInput || onboarding.environmentObjectInput) modelPlacement.pointer(infos)?.let { return it }
        var hostHandled=false
        for(info in infos) {
            if(uiInput.dispatchSpatial(info))hostHandled=true
        }
        if(hostHandled)return true
        if(onboarding.active)return if(onboarding.teachingPractice)controlPointer(infos) else false
        controlPointer(infos)
        if(interactions.owns(ShellInputOwner.CONTENT_HOST) || interactions.owns(ShellInputOwner.CONTENT_SCROLL) ||
            interactions.owns(ShellInputOwner.WINDOW_FRAME))return directPinchPointer!=null
        // A held control gesture never synthesizes a fresh Guest press on a crossed plane.
        if(modelDragActive)return false
        for(info in infos) {
            if(capture!=null && capture?.first!=info.pointerId.value)continue
            val role=resolvePointerHit(info).entity?.let(hitPlanes::canonical)?.let(targets::get)
            if(capture==null && role!=null && role.control!=ModelControl.CONTENT)continue
            var window=capture?.takeIf { it.first==info.pointerId.value }?.second?:role?.window
            if(window==null) {
                if(info.isDownEvent()) {
                    var entity=resolvePointerHit(info).entity
                    var ownerId: WindowId?=null
                    while(entity!=null) {
                        ownerId=hostPanelOwners[entity]
                        if(ownerId!=null)break
                        entity=entity.getParent()
                    }
                    if(ownerId!=null)activate(ownerId)
                }
                continue
            }
            if(window.hostContent!=null)continue
            if(capture==null && window.effectiveSideHandLocked && isHandContact(info))continue
            val pointerPacket=metadata[info.pointerId.value]?.takeIf { it.time==info.uptimeMillis }
            val mouseHeld=pointerPacket?.let { it.mouse && it.buttons.isNotEmpty() } == true
            if(capture?.first==info.pointerId.value && (info.isUpEvent() || !info.pressed) && !mouseHeld) {
                if(info.isUpEvent() && !guestFocusOnly) {
                    val terminal=guestPointerOnPlane(window,info)
                    guestContactPoint=terminal
                    window.surfacePixels(terminal)?.let { surface ->
                        if(guestScrollStream!=null) guestScrollPoint=surface
                        else if(guestDrag==null && pressed.isNotEmpty()) sink.onPointerMotion(window.id,surface.x,surface.y,info.uptimeMillis)
                    }
                }
                finishGuestContact(info.pointerId.value,info.uptimeMillis,
                    cancelled=!info.isUpEvent() && !info.pressed)
                continue
            }
            if(capture?.first==info.pointerId.value && guestFocusOnly) {
                interactions.refresh(ShellInputOwner.CONTENT_LINUX,window.id,info.pointerId.value)
                continue
            }
            if(capture==null && window.bodyFocusOnly && info.isDownEvent()) {
                if(!interactions.begin(ShellInputOwner.CONTENT_LINUX,window.id,info.pointerId.value))continue
                if(info.kind==InteractionKind.Pointer)pointerResizeFrameClick(window.id)
                capture=info.pointerId.value to window;guestFocusOnly=true;guestContact=nextContactId()
                activate(window.id)
                panels.dismissOutside(window.id,null)
                continue
            }
            if(info.isDownEvent()) {
                val modal=panels.modal(window.id)
                if(panels.dismissOutside(window.id,null) && modal)continue
            }
            if(window.minimized || !shell.isInteractive(window.id) || panels.modal(window.id))continue
            val metadata=pointerPacket?:continue
            val p=guestPointerOnPlane(window,info)
            deliverGuestPointer(window,info.pointerId.value,p,metadata,info.pressed)
        }
        return false
    }

    /** Physical buttons may arrive only as generic motion, without a spatial select gesture. */
    internal fun guestMouse(event: MotionEvent, point: Vector3?): Boolean {
        val action = event.actionMasked
        val pointer = event.getPointerId(0).toLong()
        val held = capture
        if (held == null && action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_BUTTON_PRESS) return false
        if (held != null && (guestMouseDevice != event.deviceId || held.first != pointer)) return false
        if (action == MotionEvent.ACTION_CANCEL) {
            if (held == null) return false
            releaseButtons()
            return true
        }
        val buttons = linkedSetOf<Int>()
        for (mask in mouseButtonMasks) {
            if (event.isButtonPressed(mask)) linuxPointerButton(mask)?.let(buttons::add)
        }
        when (action) {
            MotionEvent.ACTION_BUTTON_PRESS -> linuxPointerButton(event.actionButton)?.let(buttons::add)
            MotionEvent.ACTION_BUTTON_RELEASE -> linuxPointerButton(event.actionButton)?.let(buttons::remove)
            MotionEvent.ACTION_UP -> buttons.clear()
            MotionEvent.ACTION_MOVE -> if (held != null && buttons.isEmpty()) buttons.addAll(pressed)
        }
        val eye = head.latestData?.hmdPose?.position?.let { owner.convertPositionFrom(it,null) }
        val window = held?.second ?: run {
            if (buttons.isEmpty() || point == null || eye == null || !acceptsInput) return false
            val entity = entityOnRay(eye,point) ?: return false
            val hit = targets[hitPlanes.canonical(entity)] ?: return false
            if (hit.control != ModelControl.CONTENT || hit.window.hostContent != null ||
                !hit.window.contentInteractive || hit.window.bodyFocusOnly || !shell.isInteractive(hit.window.id) ||
                panels.modal(hit.window.id) || rasterByRayHit(entity,eye,point) != null) return false
            hit.window
        }
        val local = if (eye != null && point != null) guestPlanePoint(window,eye,point) else null
        val position = local ?: guestContactPoint ?: return false
        if (held == null) {
            val surface = window.surfacePixels(position) ?: return false
            if (!window.visiblePixels(surface)) return false
            uiInput.selectInputSource(WorkspaceInputSource.POINTER)
            panels.dismissOutside(window.id,null)
        }
        val sample = Metadata(event.eventTime,buttons,true,0f,0f,false,event.deviceId)
        deliverGuestPointer(window,pointer,position,sample,false)
        if (capture != null) guestMouseDevice = event.deviceId
        // Scroll mode defers its click until Up. A retired Surface also still owes a release.
        if (capture != null && buttons.isEmpty() && action != MotionEvent.ACTION_MOVE)
            finishGuestContact(pointer,event.eventTime,cancelled=false)
        return held != null || capture != null
    }

    private val mouseButtonMasks = intArrayOf(MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY,
        MotionEvent.BUTTON_TERTIARY, MotionEvent.BUTTON_BACK, MotionEvent.BUTTON_FORWARD)

    private fun deliverGuestPointer(window: ModelWindow, pointer: Long, p: Vector3, metadata: Metadata, contactPressed: Boolean) {
        val time = metadata.time
        val surface=window.surfacePixels(p) ?: return
        if(capture==null && !window.visiblePixels(surface))return
        val x=surface.x;val y=surface.y
        // Window-local metres for the physical click slop: the plane is the full texture,
        // the frame root is the visible body.
        val bodyX=p.x+window.viewportOffset.x
        val bodyY=p.y+window.viewportOffset.y
        if(!x.isFinite() || !y.isFinite())return
        if(capture?.first==pointer)interactions.refresh(ShellInputOwner.CONTENT_LINUX,window.id,pointer)
        val requested=metadata.buttons.toMutableSet()
        if(!metadata.mouse && contactPressed)requested+=LinuxEvdev.BTN_LEFT
        if(requested.isNotEmpty() && capture==null) {
            if (!interactions.begin(ShellInputOwner.CONTENT_LINUX, window.id, pointer)) return
            if(metadata.mouse && LinuxEvdev.BTN_LEFT in requested)pointerResizeFrameClick(window.id)
            // An attached Host editor can share the Guest's WindowId. A content press
            // explicitly returns keyboard ownership to the Guest even in that case.
            if(focused==window.id && textInput.session!=null) {
                textInput.blur()
                clearNativeFocus()
                sink.onFocus(window.id,true)
            }
            activate(window.id)
            capture=pointer to window;ime.offer()
            shell.pauseNavigationForPress()
            guestContact=nextContactId()
            if(dragScrollEnabled && requested==setOf(LinuxEvdev.BTN_LEFT)) {
                val stream=DragScrollGesture.Stream(0,DragScrollGesture.Channel.TOUCH,time)
                guestScrollStream=stream
                val slop=android.view.ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
                emitGuestDragScroll(window,guestDragScroll.begin(stream,x,y,slop),time)
            }
            memberClick.down(ShellInputOwner.CONTENT_LINUX,window.id,pointer,bodyX,bodyY)
            inputContact("guest","down",guestContact,pointer,window.id,
                mapOf("target" to "true","delivered" to "true"))
        } else if(capture?.first==pointer) memberClick.move(ShellInputOwner.CONTENT_LINUX,pointer,bodyX,bodyY)
        if (capture?.first == pointer) guestContactPoint = p
        guestDrag?.let { request ->
            if (request.button in requested) sendGuestDrag(window,request,GuestDragAction.MOTION,time)
            else finishGuestContact(pointer,time,cancelled=false)
            return
        }
        guestScrollStream?.let {stream ->
            guestScrollPoint=surface
            emitGuestDragScroll(window,guestDragScroll.move(stream,x,y),time)
        }
        if(guestScrollStream!=null)return
        val scroll=metadata.scrollX!=0f || metadata.scrollY!=0f
        if(pressed==requested) {
            if(scroll) {
                memberClick.cancel(ShellInputOwner.CONTENT_LINUX,pointer)
                sink.onPointerAt(window.id,x,y,time,androidScrollToWayland(-metadata.scrollY),androidScrollToWayland(metadata.scrollX),PointerAxisSource.WHEEL)
            } else sink.onPointerAt(window.id,x,y,time)
        } else {
            // A button transition must stay in the motion frame, before any axis.
            sink.onPointerMotion(window.id,x,y,time)
            if ((LinuxEvdev.BTN_SIDE in pressed) != (LinuxEvdev.BTN_SIDE in requested)) {
                host.backInputCoordinator.claimKeyDelivery(time, android.os.SystemClock.uptimeMillis())
            }
            (pressed-requested).forEach {sink.onPointerButton(window.id,it,false,time)}
            (requested-pressed).forEach {sink.onPointerButton(window.id,it,true,time)}
            pressed.clear();pressed.addAll(requested)
            sink.onPointerFrame(window.id,time)
            if(scroll) {
                memberClick.cancel(ShellInputOwner.CONTENT_LINUX,pointer)
                sink.onPointerAxis(window.id,androidScrollToWayland(-metadata.scrollY),androidScrollToWayland(metadata.scrollX),PointerAxisSource.WHEEL,time)
                sink.onPointerFrame(window.id,time)
            }
        }
        if(requested.isEmpty() && capture?.first==pointer)
            finishGuestContact(pointer,time,cancelled=false)
    }
    private fun guestPointerOnPlane(window: ModelWindow,info: SpatialPointerInfo): Vector3 {
        val point=resolvePointerHit(info).point ?: checkNotNull(content).convertPosition(Vector3(info.x,info.y,info.z),ViewCoordinateSpace.Local,owner)
        val local=window.plane.convertPositionFrom(point,owner)
        val viewer=head.latestData?.hmdPose?.position
        if(capture==null || viewer==null)return local
        val head=window.plane.convertPositionFrom(viewer,null)
        val dz=local.z-head.z
        val distance=if(abs(dz)>.00001f)-head.z/dz else 0f
        return if(distance>0f)head+(local-head)*distance else local
    }
    fun isControl(entity: Entity): Boolean {
        if(capture!=null ||
            interactions.owns(ShellInputOwner.CONTENT_HOST) || interactions.owns(ShellInputOwner.CONTENT_SCROLL))return false
        val target=hitPlanes.canonical(entity)
        val hit=targets[target]?:return false
        val window=hit.window
        if(onboarding.active && (!onboarding.permitsControl(window,hit.control) || window.isNavigationBar && target!=navigationBar.orb))return false
        return hit.control!=ModelControl.CONTENT && window.placed && window.root.enabledInHierarchy && !window.minimized &&
            shell.isInteractive(window.id) && (hit.control.isMove ||
                (hit.panel?.canResize ?: window.canResize) && allowsWindowResize(window.id,hit.control,hit.panel)) &&
            (hit.panel==null || !panels.modal(window.id))
    }
    fun controlPointer(infos: List<SpatialPointerInfo>): Boolean {
        if((!acceptsInput && !(onboarding.teachingPractice && acceptsContentInput)) || holdsMouseTitleThroughSdkGesture())return false
        for(info in infos) {
            val pointer=info.pointerId.value
            if(directPinchPointer==pointer) {
                // Final pass owns Up/Cancel, independently of the current target or kind.
                if(info.isUpEvent() || !info.pressed)continue
                if(info.kind!=InteractionKind.DirectPinch) {cancelDrag();continue}
                val point=info.position3D
                if(!point.x.isFinite() || !point.y.isFinite() || !point.z.isFinite())continue
                pendingOrbPinch?.let {start ->
                    val window=navigationBar.presentation?:return@let
                    val current=framePoint(point)?:return@let
                    val local=window.root.convertPositionFrom(current,owner)
                    val down=window.root.convertPositionFrom(start,owner)
                    if(memberClick.move(ShellInputOwner.WINDOW_FRAME,pointer,local.x,local.y,local.z-down.z)) {
                        beginFrameDrag(start,info.kind,navigationBar.orb)
                        if(modelDragActive)pendingOrbPinch=null
                    }
                }
                if(pendingOrbPinch!=null)continue
                drag?.window?.dragTrace?.let { trace ->
                    val eye=placementPose()?.position?.let { owner.convertPositionFrom(it,null) }
                    if(eye!=null)framePoint(point)?.let { trace.hit(eye,it,handPosition(info.inputDevicePose.rawPosition)) }
                }
                val previous=directPinchPoint;directPinchPoint=point
                // Near positions already contain Z; do not add far-ray depth reconstruction.
                dragControl(Vector3(point.x-previous.x,point.y-previous.y,point.z-previous.z),null,point)
                continue
            }
            if(info.isUpEvent() || !info.pressed) {
                finishFramePress(pointer,cancelled=false)
                continue
            }
            if(!isFrameGrabInput(info.kind))continue
            val resolved = resolvePointerHit(info)
            val entity=resolved.entity?:continue
            if(!isControl(entity))continue
            val target=hitPlanes.canonical(entity)
            val hit=targets[target]?:continue
            if(hit.window.isNavigationBar && controlPress?.first==pointer) {
                interactions.refresh(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer)
                continue
            }
                if(!interactions.begin(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer))continue
                var localMetres: Vector3?=null
                if(controlPress==null)content?.let {view ->
                    val point=view.convertPosition(Vector3(info.x,info.y,info.z),ViewCoordinateSpace.Local,owner)
                    val local=(hit.panel?.root?:hit.window.root).convertPositionFrom(point,owner)
                    localMetres=local
                    if(hit.panel!=null)hit.panel.targeted(hit.control,local)else hit.window.targeted(hit.control,local)
                }
                controlPress=pointer to hit
                onboardingOrbClickAtDown=!onboarding.active || onboarding.navigationClickEnabled
                if(info.kind==InteractionKind.Pointer && info.isDownEvent())
                    pointerResizeFrameClick(hit.panel?.entry?.key?:hit.window.id)
                if(!hit.window.isNavigationBar)shell.pauseNavigationForPress()
                val local=localMetres?:hit.window.root.convertPositionFrom(
                    resolved.point ?: checkNotNull(content).convertPosition(Vector3(info.x,info.y,info.z),ViewCoordinateSpace.Local,owner),owner)
                memberClick.down(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer,local.x,local.y)
                if(hit.window.isNavigationBar)navigationBar.framePressed=true else activate(hit.window.id)
            if(info.kind==InteractionKind.DirectPinch && !modelDragActive) {
                if(target==navigationBar.orb) {
                    pendingOrbPinch=framePoint(info.position3D)
                    if(pendingOrbPinch!=null) {directPinchPointer=pointer;directPinchPoint=info.position3D}
                    continue
                }
                beginFrameDrag(resolved.point,info.kind,entity)
                if(modelDragActive) {directPinchPointer=pointer;directPinchPoint=info.position3D}
            }
        }
        return directPinchPointer!=null
    }
    fun beginDrag(start: Offset3D,value: SpatialDragValue) {
        // Near pinch starts from confirmed Down, not this recognizer's movement threshold.
        val kind=value.interactionKind
        val resolved = resolveModelHit(value.targetEntity, framePoint(start), kind, value.inputDevicePose.rawPosition)
        val target=resolved.entity
        positionedDragSample=null
        if(target!=null && modelPlacement.isDragTarget(target)) {
            if(modelPlacement.beginGesture(target,resolved.point,kind,value.inputDevicePose.rawPosition))
                positionedDragSample=value.inputDevicePose
            return
        }
        if(kind==InteractionKind.DirectPinch || modelDragActive)return
        val point=resolved.point
        beginFrameDrag(point,kind,target,value.inputDevicePose.rawPosition)
        if(!mouseControl && drag?.let {it.control.isMove && it.panel==null && !it.window.managed}==true)
            positionedDragSample=value.inputDevicePose
    }
    internal fun framePoint(start: Offset3D,coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Local)=
        content?.convertPosition(Vector3(start.x,start.y,start.z),coordinates,owner)
    internal fun dragDisplacement(delta: Vector3): Vector3 {
        val view=checkNotNull(content)
        return view.convertPosition(delta,ViewCoordinateSpace.Local,owner)-view.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,owner)
    }
    private fun beginFrameDrag(point: Vector3?,kind: InteractionKind,entity: Entity?,rawHand: Offset3D?=null,preservePose: Boolean=false) {
        if(modelDragActive || !isFrameGrabInput(kind) || entity==null || point==null)return
        if(!isControl(entity))return
        val target=hitPlanes.canonical(entity)
        val mouse=kind==InteractionKind.Pointer
        val pointer=interactions.capture?.pointer?:-1L
        uiInput.selectInputSource(if(mouse)WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
        val hit = targets[target] ?: return
        if(!interactions.begin(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer))return
        fun abortFrameGrab() {
            if(controlPress!=null)finishFramePress(pointer,cancelled=true)
            else interactions.finish(ShellInputOwner.WINDOW_FRAME,hit.window.id,pointer)
        }
        if(hit.panel!=null) {
            val viewer=head.latestData?.hmdPose?.position?.let {owner.convertPositionFrom(it,null)}
            if(!hit.panel.begin(hit.control,point,mouse,viewer)) {abortFrameGrab();return}
            releaseButtons();activate(hit.window.id)
            drag=hit;mouseControl=mouse
            memberClick.cancel(ShellInputOwner.WINDOW_FRAME,pointer)
            return
        }
        val managedResize=hit.window.managed && hit.control.isResize
        // A boundless corner edits its integer span; it is not a rigid-body grab.
        if(managedResize && shell.desktop.state.value.mode in setOf(ShellDesktopMode.TILED,ShellDesktopMode.CANOPY)) {
            if(!shell.beginSpanEdit(hit)) {abortFrameGrab();return}
            if(mouse) {
                managedWindowPointerTime=Long.MIN_VALUE
                shell.beginSpanPointer(point)
            }
            memberClick.cancel(ShellInputOwner.WINDOW_FRAME,pointer)
            releaseButtons();activate(hit.window.id)
            drag=hit;mouseControl=mouse
            return
        }
        if(managedResize) {
            // Focus keeps continuous content sizes: reuse the mature free resize, which never writes
            // a free layout preference for a managed member.
            val started=hit.window.begin(hit.control,point,mouse,null,
                false,
                if(mouse)mouseEventTimeMillis.takeIf {it>0L}?:android.os.SystemClock.uptimeMillis()else android.os.SystemClock.uptimeMillis())
            if(!started) {abortFrameGrab();return}
            managedFreeResize=true;memberClick.cancel(ShellInputOwner.WINDOW_FRAME,pointer)
            releaseButtons();activate(hit.window.id)
            drag=hit;mouseControl=mouse
            return
        }
        // The Stage-owned navigation pose uses the free window driver without joining desktop layout.
        if(hit.window.isNavigationBar)hit.window.interruptMotion()
        else if(!shell.beginManipulation(hit)) {abortFrameGrab();return}
        releaseButtons()
        if(!hit.window.isNavigationBar)activate(hit.window.id)
        if(hit.window.managed) {
            managedWindowPointerTime=Long.MIN_VALUE
            shell.beginManagedPointer(point);drag=hit;mouseControl=mouse
        } else if(hit.window.begin(hit.control,point,mouse,
            if(hit.control.isMove) dragDepthSample(kind, rawHand?.let(::handPosition)) else null,
            hit.window.isCollapsedHandle(target),
            if(mouse)mouseEventTimeMillis.takeIf {it>0L}?:android.os.SystemClock.uptimeMillis()else android.os.SystemClock.uptimeMillis(),
            preservePose=preservePose,
            pressedTitlePivot=mouseTitlePress?.pendingGrab?.takeIf {mouse && it.hit==hit}?.localPivot,traceKind=kind)) {
            drag=hit;mouseControl=mouse
            if(hit.window.isNavigationBar) {
                navigationBar.framePressed=true
            }
            onboarding.beginGesture(hit.window,hit.control)
        } else {
            if(!hit.window.isNavigationBar)shell.endManipulation(cancelled=true)
            abortFrameGrab()
        }
        // A real drag is not a click, even when the SDK later delivers its release as an Up.
        if(drag!=null)memberClick.cancel(ShellInputOwner.WINDOW_FRAME,pointer)
    }
    internal fun handPosition(raw: Offset3D): Vector3? {
        if(!raw.x.isFinite() || !raw.y.isFinite() || !raw.z.isFinite() || (raw.x==0f && raw.y==0f && raw.z==0f))return null
        return content?.convertPosition(Vector3(raw.x,raw.y,raw.z),ViewCoordinateSpace.Global,owner)
    }
    internal fun dragDepthSample(kind: InteractionKind, hand: Vector3?) =
        dragDepthPivot(kind)?.let { ModelSpatialDepth.Sample(hand,it) }

    internal fun dragDepthPivot(kind: InteractionKind): Vector3? {
        if(kind==InteractionKind.Pointer || kind==InteractionKind.DirectPinch)return null
        val pose=placementPose()?:return null
        // Firmware math::ForwardVector is +Z (SDK visual forward is -Z).
        val pivot=owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(Vector3(0f,-.02f,.08f)),null)
        if(!pivot.x.isFinite() || !pivot.y.isFinite() || !pivot.z.isFinite())return null
        return pivot
    }
    fun drag(value: SpatialDragValue) {
        val delta=value.displacementAfter(positionedDragSample)
        positionedDragSample=null
        if(modelPlacement.dragGesture(value.targetEntity,delta,value.inputDevicePose.rawPosition,value.interactionKind))return
        if(directPinchPointer!=null || value.interactionKind==InteractionKind.DirectPinch || !isFrameGrabInput(value.interactionKind))return
        val depth=if(!mouseControl && drag?.control?.isMove==true)
            dragDepthSample(value.interactionKind,handPosition(value.inputDevicePose.rawPosition)) else null
        dragControl(delta,depth)
    }
    private fun dragControl(delta: Vector3,depth: ModelSpatialDepth.Sample?,contact: Offset3D?=null) {
        if(!modelDragActive)return
        val stageDelta=if(drag?.window?.managed==true)content?.let {
            it.convertPosition(delta,ViewCoordinateSpace.Local,owner)-it.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,owner)
        }else null
        val hit=drag?:return
        interactions.capture?.let {interactions.refresh(ShellInputOwner.WINDOW_FRAME,hit.window.id,it.pointer)}
        if(hit.panel!=null) {
            val content=checkNotNull(content)
            val movement=content.convertPosition(delta,ViewCoordinateSpace.Local,owner)-content.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,owner)
            hit.panel.drag(movement,head.latestData?.hmdPose?.position?.let {owner.convertPositionFrom(it,null)})
            return
        }
        if(shell.spanEditActive) {if(!mouseControl && stageDelta!=null)shell.spanDrag(stageDelta);return}
        if(hit.window.managed && !managedFreeResize) {if(!mouseControl && stageDelta!=null)shell.managedDrag(stageDelta)}
        else hit.window.drag(hit.control,delta,depth,if(hit.control.isMove)contact?.let(::framePoint) else null)
    }
    fun endGesture(value: SpatialDragValue) {
        if(modelPlacement.finishGesture(value.targetEntity,commit=true))return
        if(holdsMouseTitleThroughSdkGesture())return
        if(directPinchPointer==null && value.interactionKind!=InteractionKind.DirectPinch && isFrameGrabInput(value.interactionKind))endDrag()
    }
    fun cancelGesture(value: SpatialDragValue) {
        if(modelPlacement.finishGesture(value.targetEntity,commit=false))return
        if(holdsMouseTitleThroughSdkGesture())return
        if(directPinchPointer==null && value.interactionKind!=InteractionKind.DirectPinch && isFrameGrabInput(value.interactionKind))cancelDrag()
    }
    fun endDrag()=finishDrag(false)
    fun cancelDrag() {
        // Diagnostic-only, bounded: exactly one event per cancelled gesture. The caller stack
        // separates SDK final/cancel, pointer loss, exposure retirement and lifecycle pauses.
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "desktop_gesture_cancel",
            windowId=drag?.window?.id?.raw,
            fields=mapOf(
                "direct" to (directPinchPointer?.toString() ?: "none"),
                "stack" to Throwable().stackTrace.take(8).joinToString("|") { "${it.className}.${it.methodName}:${it.lineNumber}" },
            ))
        finishDrag(true)
    }
    private fun finishDrag(cancelled: Boolean,titleTerminal: String=if(cancelled)"gesture_cancel" else "gesture_end") {
        val keyboardTitle=mouseTitlePress?.takeIf {it.pendingGrab?.depthTarget===keyboard}
        clearMouseTitlePress(titleTerminal)
        if(keyboardTitle?.let {it.wheelOwnsDrag || it.continuedDrag}==true) {
            if(cancelled)keyboard.cancelDrag() else keyboard.endDrag()
            uiInput.finishKeyboardTitleCapture(cancelled)
        }
        titleWheelResume=null
        placementWheelResume=null
        directPinchPointer=null;directPinchPoint=Offset3D.Zero;pendingOrbPinch=null
        val framePointer=controlPress?.first
        releaseControlPress()
        if(framePointer!=null)memberClick.cancel(ShellInputOwner.WINDOW_FRAME,framePointer)
        val hit=drag
        if(hit?.window?.isNavigationBar==true)navigationBar.framePressed=false
        drag=null;mouseControl=false;managedWindowPointerTime=Long.MIN_VALUE
        interactions.finish(ShellInputOwner.WINDOW_FRAME)
        if(hit?.panel!=null)hit.panel.end(cancelled)
        else if(shell.spanEditActive) shell.endSpanEdit(cancelled)
        else if(managedFreeResize) {
            managedFreeResize=false
            if(cancelled)hit?.window?.cancel() else hit?.window?.end()
        }
        else {
            if(hit?.window?.managed!=true) {
                if(cancelled)hit?.window?.cancel() else hit?.window?.end()
            }
            if(hit?.window?.isNavigationBar!=true)shell.endManipulation(cancelled)
            if(onboarding.active && hit!=null)onboarding.finishGesture(hit.window,cancelled)
        }
    }
    fun isGestureControl(entity: Entity): Boolean =
        passthroughDrawing == null && ((modelPlacement.isDragTarget(entity)) || isControl(entity))

    /**
     * Ends every pointer/frame operation this scene owns. Shared by cancellation and explicit
     * source switching; keyboard state is deliberately not part of a pointer operation.
     */
    internal fun releasePointerOperations() {
        modelPlacement.stopContinuousTurn()
        modelPlacement.finish(commit = false)
        modelPlacement.clearAim()
        uiInput.cancel();releaseButtons();cancelDrag();interactions.cancel();memberClick.cancelAll()
    }
    fun cancelInput() {
        screenshots.values.forEach {it.controller.focusLost()}
        translationTools.values.forEach {it.cancelInput()}
        releasePointerOperations()
        releaseGuestKeys()
    }
    internal fun pauseInput() {
        // A visible Activity can pause for a system overlay. Stop held input, not its IME target.
        windowSnap.clearActivationFeedback()
        clearSideControlHint()
        cancelInput()
        passthroughApertures.forEach { it.pauseMeasurement() }
        roomSensing.pause()
        textInput.session?.release()
    }
    internal fun editorWindowFocus(hasFocus: Boolean) {
        // Native attachments share the Activity; their focus transfer does not end a captured key/grab.
        // Activity pause/stop and actual target retirement remain the terminal owners.
        if(hasFocus) {textInput.windowFocus(true);focusHardwareKeyboard()}
        else {textInput.session?.release();releaseGuestKeys()}
    }
    private fun releaseGuestKeys() {
        host.inputShortcutKeys.cancel()
        focused?.let {id ->
            val now=android.os.SystemClock.uptimeMillis()
            keys.forEach {sink.onKey(id,it,false,now)}
        }
        keys.clear()
    }
    fun backFromPlatform() {
        if(closed || host.workspace.state.value.switching)return
        val shot=screenshots[focused]
        if((shot?.controller?.active==true || shot?.save?.open==true) && shot.controller.platformBack())return
        if(!keyboard.visible && !panels.modal(focused) && focused?.let(windowSnap::rootId)?.let(translationTools::get)?.back()==true)return
        if(host.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis()))routeBack()
    }
    /** The pose scheduler must also own tutorial opacity. Its direct gesture submissions must
     * never restore a stale initial hidden alpha while the snap predicate evaluates the source. */
    private fun setOnboardingAlpha(window: ModelWindow,value: Float) {
        if(window.desktopAlpha!=value)scheduler.setAlpha(window.poseTarget,value)
    }

    private data class ManualOnboardingSnapshot(val navPose:ShellPose?,val focus:WindowId?,val regions:Set<Long>,val selectedRegion:Long?)
    private var manualOnboardingSnapshot:ManualOnboardingSnapshot?=null

    /** A replay is a presentation-only session inside the current Stage; no business
     * window is closed, minimized, or removed from its desktop membership. */
    override fun requestExit() {
        if (!navigationBar.expanded) navigationBar.open(pointer = false)
        navigationBar.openOperation(NavigationOperationPage.EXIT_WORKSPACE)
    }

    override fun openOnboarding() {
        if(!acceptsInput)return
        windowSnap.clearActivationFeedback()
        clearSideControlHint()
        releasePointerOperations()
        keyboard.close()
        val snapshot=ManualOnboardingSnapshot(navigationBar.presentation?.shellPose(),focused,environmentRegionIds(),selectedPassthroughRegionId)
        manualOnboardingSnapshot=snapshot
        onboarding.beginManualReplay()
        windows.values.filter {!it.isNavigationBar}.forEach {it.setOnboardingSuspended(true)}
        modelPlacement.setOnboardingSuspended(true)
        frozenFrames.setOnboardingSuspended(true)
        if(desktopPresentationState.isInitialized()) {
            desktopPresentation.pause()
            desktopPresentation.sync(null,null)
        }
        if(regionState.isInitialized())region.root.enabled=false
        activate(null)
        invalidateMasks()
    }

    internal fun clearOnboardingTask() {
        if(drag!=null || controlPress!=null)cancelDrag()
        if(uiInput.hasCapture)uiInput.cancel()
        val ids=onboarding.allDemoIds
        ids.forEach(windowExit::finish)
        windowFocus.environmentJoined(ids.toSet())
        ids.filter(windowSnap::enabled).forEach(windowSnap::toggle)
        ids.forEach {if(it in host.registry.windows.value)host.closeWindow(it)}
        clearOnboardingSnapFeedback()
        lessonShell?.let {lesson ->
            lesson.close()
            lessonShell=null
            if(regionState.isInitialized())region.sync(null,null)
            if(desktopPresentationState.isInitialized()) {
                desktopPresentation.pause()
                desktopPresentation.sync(null,null)
            }
        }
        hideOnboardingNavigation()
    }

    internal fun hideOnboardingNavigation() {
        navigationBar.resetOnboardingPanel()
        navigationBar.presentation?.let {setOnboardingAlpha(it,0f)}
    }

    private var onboardingNavigationCompact=false
    internal fun presentOnboardingNavigation(window:ModelWindow,pose:ShellPose) {
        if(window.presentImmediate(pose)) {
            onboardingNavigationCompact=true
            window.adoptDistanceBaseline()
        }
    }
    private fun onboardingGuideScale(page:FullOnboardingPage,objectScale:Float)=
        if(page.navigationLesson && onboardingNavigationCompact)objectScale/FullSpaceOnboarding.NavigationLessonScale else objectScale

    internal fun prepareOnboardingNavigation() {
        navigationBar.resetOnboardingPanel()
        onboardingNavigationFocusOffset=FullSpaceOnboarding.NavigationTitleOffset/2f
        navigationBar.presentation?.let {window ->
            onboarding.initialNavigationPose(NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint))?.let {
                presentOnboardingNavigation(window,it)
            }
            setOnboardingAlpha(window,0f)
        }
    }

    internal fun finishOnboarding() {
        if(host.workspace.state.value.switching)return
        val restoreSaved=onboarding.initialPassthrough
        if (restoreSaved) restoreEntryEnvironmentAfterOnboarding=true
        clearOnboardingTask()
        onboarding.dismiss()
        if (entryObjectsReady) modelPlacement.showEntryObjects()
        val replay=manualOnboardingSnapshot
        manualOnboardingSnapshot=null
        navigationBar.collapse()
        navigationBar.presentation?.let {nav ->
            val restore=replay?.navPose ?: if(onboardingNavigationCompact) {
                val current=nav.shellPose()
                onboardingNavigationRescale(current,NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint),
                    current.scale/FullSpaceOnboarding.NavigationLessonScale)
            } else null
            restore?.let {if(nav.presentImmediate(it))nav.adoptDistanceBaseline()}
            onboardingNavigationCompact=false
        }
        if (replay == null) navigationBar.beginEntryFade(this) else navigationBar.finishEntryFade(this)
        windows.values.forEach {it.setOnboardingSuspended(false)}
        if(replay!=null) {
            modelPlacement.setOnboardingSuspended(false)
            frozenFrames.setOnboardingSuspended(false)
            selectedPassthroughRegionId=replay.selectedRegion?.takeIf {it in environmentRegionIds()}
            publishPassthroughRegions()
            activate(replay.focus?.takeIf {windows[it]?.minimized==false})
            invalidateMasks()
        }
        unmountPanel(FullSpaceOnboardingKey)
        unmountPanel(FullOnboardingCueKey)
        unmountPanel(FullOnboardingSuccessKey)
        presentationReady=false
        host.workspace.markNotReady(this)
    }

    private fun routeBack(target: WindowId? = focused, dismissNavigation: Boolean = true) {
        if(onboarding.active) {
            if(onboarding.activeTask!=null)onboarding.returnToMenu() else finishOnboarding()
            return
        }
        if (finishPassthroughDrawing()) return
        if(keyboard.visible) {keyboard.close();return}
        if(dismissNavigation && navigationBar.operationOpen) {navigationBar.closeOperation();return}
        if(panels.dismiss(target))return
        val window=windows[target]
        if(window==null || window.persistent) {
            requestExit()
            return
        }
        if (window.hostContent != null) {
            if (!host.contentSessions.handleBack(window.id)) {
                val widget = host.registry.windows.value[window.id]?.widgetMenu
                if (widget != null) modelPlacement.collapseWidgetMenu(widget.widgetId)
                else host.closeWindow(window.id)
            }
            return
        }
        sink.sendBrowserBack(window.id, android.os.SystemClock.uptimeMillis())
    }
    /** Activity and attachment roots share this owner; a Host raw replay must reach its editor once. */
    internal fun dispatchKeyboardEvent(event: KeyEvent,platformBeforeShortcut: ((KeyEvent)->Boolean)?=null): Boolean {
        if (host.backInputCoordinator.consumePointerBackKey(event)) return true
        if(onboarding.active) {
            if(event.keyCode==KeyEvent.KEYCODE_BACK)return key(event)
            if(onboarding.demoId!=null && textInput.previewKey(event))return true
            return platformBeforeShortcut?.invoke(event)?:false
        }
        if(textInput.deliveringToEditor)return platformBeforeShortcut?.invoke(event)?:false
        val target = focused
        if (acceptsInput && !host.recordingShortcut && target != null && textInput.session == null &&
            !textInput.ownsFieldFocus && !panels.modal(target) && screenshots[target]?.controller?.active != true &&
            windows[target]?.let { it.hostContent == null && it.contentInteractive && !it.minimized } == true) {
            if (host.inputShortcutKeys.guest(event, target, sink, keys)) return true
        } else if (host.inputShortcutKeys.consumeExisting(event)) return true
        val binding=desktopShortcutCandidate(event)
        if(desktopKey(event,containerShortcut(event,binding)))return true
        if(screenshotKey(event))return true
        if(translationKey(event))return true
        val desktopAction=binding?.takeIf {desktopInputAllowed()}
        if(desktopAction!=null && platformBeforeShortcut?.invoke(event)==true)return true
        if(desktopAction!=null && desktopKey(event,desktopAction,container=false))return true
        val system=event.keyCode==KeyEvent.KEYCODE_BACK || LinuxKeycodes.isSystemKey(event.keyCode)
        if(!system && textInput.previewKey(event))return true
        if(key(event))return true
        return if(desktopAction==null)platformBeforeShortcut?.invoke(event)?:false else false
    }
    override fun key(event: KeyEvent): Boolean {
        if(closed || !active)return false
        if(event.keyCode==KeyEvent.KEYCODE_BACK) {
            if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0 &&
                host.backInputCoordinator.claimKeyDelivery(event.eventTime,android.os.SystemClock.uptimeMillis()))routeBack()
            return true
        }
        val id=focused?:return false
        if(closed || !active || windows[id]?.hostContent!=null)return false
        if(host.workspace.state.value.switching || panels.modal(id) || LinuxKeycodes.isSystemKey(event.keyCode))return false
        if(event.action!=KeyEvent.ACTION_DOWN && event.action!=KeyEvent.ACTION_UP)return false
        ime.observePhysicalKey(event)
        if (ClipboardBridge.handleKey(activity, sink, event, keys, activity::hasWindowFocus) { code, down ->
                sink.onKey(id, code, down, event.eventTime)
            }) return true
        val scan=LinuxKeycodes.resolve(event.scanCode,event.keyCode)
        if(scan==0)return false
        if(event.isPhysicalKeyboardPress())keyboard.physicalTyping(id)
        if(event.action==KeyEvent.ACTION_DOWN)keys+=scan else keys-=scan
        sink.onKey(id,scan,event.action==KeyEvent.ACTION_DOWN,event.eventTime);return true
    }
    fun visibility(visible: Boolean) {
        if(!visible) {keyboard.close();ime.close();textInput.blur()}
        if(!visible) {cancelInput();gazeOverlay?.hide()}
        if(closed)return
        active=visible
        if(visible)onboarding.startRecenterListening()
        if (!visible) {
            if (passthroughDrawing?.aperture == null) finishPassthroughDrawing()
            passthroughApertures.forEach { it.pauseMeasurement() }
            roomSensing.pause()
        }
        focusHardwareKeyboard()
        val now=java.lang.System.nanoTime()
        if(visible) {
            scheduler.resume(now)
            shell.resume(now)
        } else {
            scheduler.pause(now)
            if(desktopPresentationState.isInitialized())desktopPresentation.pause()
            shell.pause(now)
        }
        if(visible)inputModeObserver.start()else inputModeObserver.stop()
        if(!visible) {gestures.pause("stage_hidden");handTracking.stop()}
        if(visible)hostRasters.values.toList().forEach {it.requestFrame()}
        if(!visible) {onboarding.pause();drawLayers.pause();presentationReady=false;host.workspace.markNotReady(this)}
        modelPlacement.setStageVisible(visible)
        if(!visible) {
            modelPlacement.pauseMotion()
            navigationBar.presentation?.pauseMotion()
            navigationBar.clearOrbHover()
        }
        if(visible)startHeadTracking()else {approachMouse=null;controlHover.clear();controlHoverActive=false;releaseButtons();cancelDrag();windowExit.finishAll();windowFocus.pause();windows.values.forEach {it.hoverControl(null,false);it.pauseMotion()};stopHeadTracking()}
        syncControllerHover()
        syncEyeTracking()
        for(window in windows.values.filter {it.hostContent==null}) {
            sink.onFocus(window.id,visible && focused==window.id && !window.minimized)
            syncGuestTier(window)
        }
        if(visible)ime.focus(focused?.takeIf {windows[it]?.hostContent==null})
        if(!visible) {
            focused?.let {id ->keys.toList().forEach {sink.onKey(id,it,false,android.os.SystemClock.uptimeMillis())}}
            keys.clear()
        }
    }
    fun configureIme(mode: LinuxKeyboardMode, method: LinuxInputMethod) {
        keyboardMode=mode;inputMethod=method
        if(!mode.showsShortcut)keyboard.close()
        ime.configure(mode)
    }
    internal fun imeActive(id: WindowId)=ime.active(id) || textInput.session?.window==id
    internal fun imeCursor(window: ModelWindow)=ime.cursor(window.id,window.contentGeometry)
    internal fun guestKeyboardControl(id: WindowId)=ime.keyboardControl(id)
    fun openKeyboard() = keyboard.open()
    /** Display interaction focus is independent of the still-served business editor. */
    internal fun focusKeyboard() {
        focusedTarget=keyboard.displayTarget
        updateForegroundGroup()
        occlusion.promote(keyboard.family)
        focusHardwareKeyboard()
    }
    internal fun releaseKeyboardFocus() {
        if(focusedTarget==keyboard.displayTarget) {
            focusedTarget=focused?.let(ShellTargetId::Window)
            updateForegroundGroup()
            focused?.let(occlusion::promote)
            focusHardwareKeyboard()
        }
    }
    fun invalidateMasks() = occlusion.invalidate()
    fun tick(time: Long)=ModelRenderTrace.section("ss.stage.tick") {tickFrame(time)}
    private fun tickFrame(time: Long) {
        // Tracking can resume before the SDK attaches, and a retired Stage must never drive a new presenter.
        if(closed || !active || content==null || host.workspace.presenter!==this)return
        resumeAuthorizedDrawing()
        if(onboarding.active) {tickOnboarding(time);return}
        if (host.workspace.state.value.switching) finishPassthroughDrawing()
        keyboard.tick(time)
        mouseTitlePress?.let(::presentTitleWheelPosition)
        expireTitleWheelRelease(android.os.SystemClock.uptimeMillis())
        // A transport that never delivers Up/Cancel must not own the workspace forever. The
        // lease is conservative ("no owned sample for 30s"), not a claim that tracking was lost.
        // End the real operation so guest buttons and host views receive their terminal packet;
        // clearing the owner alone would leave them pressed.
        if(interactions.expired()) {
            if(mouseTitlePress?.wheelOwnsDrag==true)mouseTitlePress?.let {finishMouseTitlePress(it,"input_timeout")}
            cancelInput()
        }
        presentationFrame++
        modelPlacement.releaseRetiredShapes(presentationFrame)
        presentEntryObjects(time)
        modelPlacement.tick(time)
        notifications.tick(time)
        frameTimeNanos=time
        reportHeadReadiness()
        captureEnvironmentOrigin()
        if (!placementReady && environmentEyeHeight != null) placementReady=true
        // The Stage can take over while the saved environment is still loading over passthrough.
        if (entryBackdropPresented && !host.workspace.isReady() && placementPose() != null)
            host.workspace.markReady(this)
        windows.values.filter {!it.placed}.forEach {it.placeInitially()}
        scheduler.tick(time)
        windowExit.tick()
        if (presentationReady) ModelRenderTrace.section("ss.desktop.prepare") {shell.beforeFrame(time)}
        if (gestureEntryPrepared) {
            val gestureWindow=gestures.windowId?.let(windows::get)
            ModelRenderTrace.section("ss.gesture.tick") {
                gestures.tick(java.lang.System.nanoTime(),
                    gestureWindow?.let {!it.minimized && it.placed && it.root.enabledInHierarchy}==true,
                    shell.desktop.state.value.mode,
                    placementPose(),
                    passthroughDrawing != null || (modelDragActive || modelPlacement.hasGrab) && host.workspace.inputSource==WorkspaceInputSource.SPATIAL)
            }
        }
        // Transient pose is used only for proximity, never retained, logged or exported.
        val eye=if(eyes.state==com.pico.spatial.tracking.DataProvider.State.STARTED &&
            eyes.supportState==com.pico.spatial.tracking.DataProvider.SupportState.SUPPORTED)
            eyeSamples?.takeIf {it.receivedAt!=0L && java.lang.System.nanoTime()-it.receivedAt<=EYE_SAMPLE_TIMEOUT_NS}?.latest?.eyePose else null
        val gaze=eye?.takeIf {it.rotation.isFinite() && it.position.x.isFinite() && it.position.y.isFinite() && it.position.z.isFinite()}?.let {
            owner.convertPositionFrom(it.position+it.rotation.rotateVector(Vector3(0f,0f,-1f)),null)
        }
        val pointerSource=host.workspace.inputSource==WorkspaceInputSource.POINTER
        updateControlHover(if(pointerSource)approachMouse else if(gazeInteractionEnabled)gaze else null,
            if(pointerSource)head.latestData?.hmdPose?.position else eye?.position,
            if(pointerSource)WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
        ModelRenderTrace.section("ss.windows.tick") {
            windows.values.toList().forEach {it.tick(time)}
        }
        ModelRenderTrace.section("ss.desktop.after_frame") {shell.afterFrame(time)}
        finishTranslation()
        if (presentationReady) {
            ModelRenderTrace.section("ss.desktop.present") {desktopPresentation.sync(shell.currentPlan,shell.presentationPreview)}
            ModelRenderTrace.section("ss.region.sync") {region.sync(shell.currentPlan,shell.preview?.second)}
        }
        panelVisibility[region.barKey]=region.active
        panelVisibility[region.tooltipKey]=region.surfaceVisible(region.tooltipKey)
        panelVisibility[region.desktopBadgeKey]=region.surfaceVisible(region.desktopBadgeKey)
        panelVisibility[region.menuKey]=region.surfaceVisible(region.menuKey)
        for (key in region.operationsKeys) panelVisibility[key]=region.surfaceVisible(key)
        for(key in region.allEmptyKeys)panelVisibility[key]=region.surfaceVisible(key)
        if(android.os.Trace.isEnabled())
            ModelRenderTrace.counter("ss.chrome.animating",windows.values.count {it.chromeProgress>0f && it.chromeProgress<1f}.toLong())
        panels.entries.values.forEach {entry ->
            entry.contentFrameReady=hostRasters[entry.key]?.contentFrameCommitted==true
        }
        panels.tick(time)
        panels.entries.values.forEach {it.resizeController?.tick(time)}
        navigationBar.presentation?.tick(time)
        tickPassthroughPresentation(time)
        updateDrawOrder(time)
        // Chrome is already mounted at its fixed size. Visibility is an ECS presentation value,
        // not an input to the SpatialView attachment composition/layout transaction.
        windows.values.forEach(::syncChromeVisibility)
        syncNavigationCards()
        syncNavigationTitle()
        // Relocation is committed while fully transparent, before raster poses and opacity sync.
        notifications.entries.forEach { notice ->
            notice.pose?.let { pose ->
                mounted[notice.key]?.components?.get<TransformComponent>()?.let { transform ->
                    if(transform.position!=pose.position)transform.position=pose.position
                    if(transform.quaternion!=pose.rotation)transform.quaternion=pose.rotation
                }
            }
        }
        ModelRenderTrace.section("ss.attachments.poses") {
            hostRasters.values.forEach {it.bind(mounted[it.key]);it.syncPose()}
        }
        if (navigationAttachmentAllowed) {
            navigationBar.tickEntryFade(this, time, hostRasters[ShellNavigationBar.KEY]?.visible == true,
                (activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion)
        }
        hitPlanes.tick(head.latestData?.hmdPose?.position)
        syncDrawLeaves()
        val gazeOrigin=eye?.position?.let {owner.convertPositionFrom(it,null)}
        val gazeHit=updateShellOverlays(gazeOrigin,gaze,time,eyeSamples?.receivedAt?:0L)
        uiInput.gaze(gazeOrigin,gaze,gazeHit)
        updateSideControlHint(time)
        occlusion.tick(time,head.latestData?.hmdPose?.position,scheduler.windowMotionActive)
        windows.values.toList().forEach {it.presentOcclusion()}
        hostRasters.values.toList().forEach {it.presentEffects()}
        if(!presentationReady) {
            val navigation=navigationBar.presentation
            val reason=when {
                placementPose()==null -> "hmd_sample"
                !entryWorkspaceEnvironmentPresented -> "entry_environment"
                navigation==null || !navigation.placed || !navigation.root.enabledInHierarchy || navigationBar.orb==null -> "navigation_placement"
                hostRasters[ShellNavigationBar.KEY]?.visible!=true -> "navigation_frame"
                navigation.desktopAlpha < 1f -> "navigation_fade"
                else -> "ready"
            }
            if(presentationWaitReason!=reason) {presentationWaitReason=reason;reportPresentation(reason)}
            if(reason=="ready") {
                presentationReady=true
                host.workspace.markReady(this)
            }
        }
        prepareRendering()
    }
    private fun tickOnboarding(time: Long) {
        presentationFrame++
        frameTimeNanos=time
        reportHeadReadiness()
        captureEnvironmentOrigin()
        if (!placementReady && environmentEyeHeight != null) placementReady=true
        components.tick()
        val raster=hostRasters[FullSpaceOnboardingKey]
        val wasRecentering=onboarding.recentering
        onboarding.tick(time,raster?.framePrepared==true,uiInput.hasCapture || modelDragActive || modelPlacement.hasGrab || passthroughDrawing!=null || controlPress!=null ||
            onboarding.demoIds.any {id -> windows[id]?.let {it.hasPresentationMotion || scheduler.moving(it.poseTarget)}==true ||
                windowFocus.switching(id) || windowExit.running(id)} || onboardingObject(onboarding.page)?.hasPresentationMotion==true ||
            managedOnboardingActive && (shell.transitions.preparing || onboarding.page.managedModePage &&
                shell.desktop.state.value.mode==onboarding.page.managedMode && (scheduler.moving(region.target) || region.emptySurfaceKeys.none {key ->
                    region.surfaceVisible(key) && hostRasters[key]?.contentFrameCommitted==true
                })))
        if(gestureEntryPrepared && (onboarding.page.managedGestureMain || gestureLessonTicked)) {
            val tutorial=onboarding.managedGestureInput
            gestures.tick(java.lang.System.nanoTime(),false,if(tutorial)onboarding.page.managedMode else ShellDesktopMode.FREEFORM,
                placementPose(),modelDragActive || uiInput.hasCapture || modelPlacement.hasGrab,tutorialNavigation=tutorial)
            gestureLessonTicked=onboarding.page.managedGestureMain
        }
        onboarding.pose?.let {pose ->
            updateOnboardingPanel(FullSpaceOnboardingKey,pose,FullSpaceOnboarding.WidthMeters)
        }
        raster?.bind(mounted[FullSpaceOnboardingKey])
        raster?.syncPose()
        raster?.presentEffects()
        if(onboarding.page.environmentLesson) {
            modelPlacement.releaseRetiredShapes(presentationFrame)
            modelPlacement.tick(time)
        }
        // Never gate the physical brush/fade or the clean-up frame on the lesson page.
        tickPassthroughPresentation(time)
        notifications.tick(time)
        if(onboarding.page.environmentLesson)onboarding.observeEnvironmentLesson()
        val headPose=placementPose()
        val eye=if(eyes.state==com.pico.spatial.tracking.DataProvider.State.STARTED &&
            eyes.supportState==com.pico.spatial.tracking.DataProvider.SupportState.SUPPORTED)
            eyeSamples?.takeIf {it.receivedAt!=0L && java.lang.System.nanoTime()-it.receivedAt<=EYE_SAMPLE_TIMEOUT_NS}?.latest?.eyePose else null
        val origin=eye?.position ?: headPose?.position
        val gaze=eye?.let {owner.convertPositionFrom(it.position+it.rotation.rotateVector(Vector3(0f,0f,-1f)),null)}
            ?:headPose?.let {owner.convertPositionFrom(it.position+it.rotation.rotateVector(Vector3(0f,0f,-1f)),null)}
        val pointer=host.workspace.inputSource==WorkspaceInputSource.POINTER
        if(onboarding.teachingPractice) {
            scheduler.tick(time)
            windowExit.tick()
            if(managedOnboardingActive) shell.beforeFrame(time)
            if(onboarding.teachingNavigation)navigationBar.presentation?.let {window ->
                setOnboardingAlpha(window,onboarding.navigationAlpha*onboarding.groupAlpha)
                window.tick(time)
                onboarding.observeWindow(window)
            }
            var dragDestination: ShellLandingTarget?=null
            val practiceWindows=onboarding.demoIds.mapNotNull(windows::get)
            if(practiceWindows.isNotEmpty()) {
                updateControlHover(if(pointer)approachMouse else gaze,if(pointer)headPose?.position else origin,
                    if(pointer)WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
                practiceWindows.forEach {window ->
                    val placed=onboarding.placeDemo(window)
                    if(!placed) {
                        setOnboardingAlpha(window,0f)
                        return@forEach
                    }
                    if(!window.minimized && !windowExit.running(window.id) && (!onboarding.page.focusLesson || !windowFocus.switching(window.id) && !windowFocus.stored(window.id)))
                        if(onboarding.managedSeedHidden(window.id))setOnboardingAlpha(window,0f)
                        else if(managedOnboardingActive && window.managed) {
                            val activeMember=shell.currentPlan?.windows?.get(window.id)?.interactive==true
                            if(activeMember && (wasRecentering || onboarding.recentering || onboarding.leavingChapter))
                                setOnboardingAlpha(window,onboarding.groupAlpha)
                        } else setOnboardingAlpha(window,(if(onboarding.page>=FullOnboardingPage.MOVE || onboarding.page.appCenterLesson || onboarding.page.environmentLesson || onboarding.leavingChapter)onboarding.groupAlpha else 1f)*onboarding.environmentDrawingUiAlpha)
                    window.tick(time)
                    syncChromeVisibility(window)
                    onboarding.observeWindow(window)
                }
                if(onboarding.page.smallContainerLesson) {
                    shell.updateOnboardingSmallContainer()
                    if(onboarding.groupAlpha>.001f) {
                        windowSnap.tick()
                        if(onboarding.page.focusLesson)windowFocus.tick()
                    }
                    if(onboarding.page.snapLesson)onboarding.observeSnap() else onboarding.observeFocus()
                    dragDestination=onboardingDragDestination()
                    updateOnboardingSmallContainerFeedback(time,dragDestination)
                }
                panels.entries.values.forEach {it.contentFrameReady=hostRasters[it.key]?.contentFrameCommitted==true}
                panels.tick(time)
            }
            if(managedOnboardingActive) {
                shell.afterFrame(time)
                onboarding.observeManagedLesson()
                desktopPresentation.sync(shell.currentPlan,shell.presentationPreview)
                region.sync(shell.currentPlan,shell.preview?.second)
                for(key in region.allEmptyKeys)panelVisibility[key]=region.surfaceVisible(key)
                panelVisibility[region.barKey]=onboarding.managedRegionVisible && region.active
                panelVisibility[region.tooltipKey]=onboarding.managedRegionVisible && region.surfaceVisible(region.tooltipKey)
                panelVisibility[region.desktopBadgeKey]=onboarding.managedRegionVisible && region.surfaceVisible(region.desktopBadgeKey)
                for(key in region.operationsKeys)panelVisibility[key]=onboarding.managedRegionVisible && region.surfaceVisible(key)
                dragDestination=onboardingDragDestination()
                if(onboarding.page.trackLesson)updateOnboardingTrackFeedback(time,dragDestination)
                else updateOnboardingCanopyFeedback(time,dragDestination)
            }
            val localOrigin=origin?.let {owner.convertPositionFrom(it,null)}
            if(onboarding.teachingNavigation) {
                updateOnboardingNavigationFocus()
                syncNavigationCards()
                syncNavigationTitle()
            }
            onboarding.refreshBoundPose()
            onboarding.pose?.let {updateOnboardingPanel(FullSpaceOnboardingKey,it,FullSpaceOnboarding.WidthMeters)}
            onboarding.syncScrollGuide()
            val cue=onboardingCuePlacement(onboarding.page)
            onboarding.cueTargetReady=cue!=null && (!onboarding.page.movesToTarget || dragDestination!=null)
            cue?.let {updateOnboardingPanel(FullOnboardingCueKey,it.pose,FullSpaceOnboarding.CueWidthMeters)}
            updateOnboardingTargetHighlight(cue?.highlight,time)
            updateOnboardingDragArrow(time,dragDestination)
            hostRasters.values.toList().forEach {if(it.key!=FullOnboardingSuccessKey) {it.bind(mounted[it.key]);it.syncPose();it.presentEffects()}}
            hitPlanes.tick(headPose?.position)
            val gazeHit=updateShellOverlays(localOrigin,gaze,time,eyeSamples?.receivedAt?:0L)
            if(onboarding.teachingNavigation)onboarding.observeNavigationPanel()
            uiInput.gaze(localOrigin,gaze,gazeHit)
        } else {
            onboardingTargetHighlight?.show(null,0f)
            hitPlanes.tick(head.latestData?.hmdPose?.position)
            val localOrigin=origin?.let {owner.convertPositionFrom(it,null)}
            val gazeHit=if (!pointer && !modelDragActive && localOrigin!=null && gaze!=null) entityOnRay(localOrigin,gaze) else null
            uiInput.gaze(localOrigin,gaze,gazeHit)
        }
        onboardingSuccessPose()?.let {updateOnboardingPanel(FullOnboardingSuccessKey,it,FullSpaceOnboarding.SuccessWidthMeters)}
        hostRasters[FullOnboardingSuccessKey]?.let {success ->
            success.bind(mounted[FullOnboardingSuccessKey])
            success.syncPose()
            success.presentEffects()
        }
        updateDrawOrder(time)
        syncDrawLeaves()
        if(!presentationReady && entryEnvironmentPresented && placementPose()!=null && raster?.framePrepared==true && onboarding.alpha>0f) {
            presentationReady=true
            host.workspace.markReady(this)
            reportPresentation("onboarding_frame")
        }
        prepareRendering()
    }

    private fun onboardingDragDestination(): ShellLandingTarget? {
        val guide=onboarding
        if(guide.page.trackAddition)return guide.trackJoinTarget
        if(guide.page.canopyLesson) {
            val target=guide.canopyTarget?.member ?: return null
            val plan=shell.currentPlan ?: return null
            val surface=plan.preferences.canopySurface
            val pose=plan.reference.compose(surface.regionPose(target.x,target.y,target.width,target.height))
            return ShellLandingTarget(pose,(target.width*surface.step).toFloat(),(target.height*surface.step).toFloat())
        }
        val main=guide.demoId?:return null
        return when {
            guide.page in FullOnboardingPage.SNAP_RIGHT..FullOnboardingPage.SNAP_SWAP -> {
                val child=guide.snapPracticeId?:return null
                windowSnap.lessonTargets(main,child)[guide.snapTargetEdge]
            }
            guide.page==FullOnboardingPage.FOCUS_STORE -> windowFocus.lessonShelfTarget(main)
            else -> null
        }
    }

    private fun updateOnboardingDragArrow(time: Long,destination: ShellLandingTarget?) {
        val guide=onboarding
        val id=if(guide.page.managedLesson)guide.managedPracticeId else if(guide.page==FullOnboardingPage.FOCUS_STORE)guide.snapRightId else guide.snapPracticeId
        val window=id?.let(windows::get)?.takeIf {it.placed}
        val viewer=smallContainerViewer()
        val alpha=guide.cueAlpha*guide.currentTargetAlpha*guide.groupAlpha
        if(!guide.page.movesToTarget || guide.taskCompleted || destination==null || window==null || viewer==null) {
            onboardingDragArrow?.hide();return
        }
        val title=ShellFrameLayout.titleRect(window.geometry.heightM)
        val titleCenter=Vector3(title.centerX,title.centerY,0f)
        val start=window.root.convertPositionTo(titleCenter,owner)
        val reduced=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val phase=if(reduced)null else guide.pointerFrame.toFloat()/FullSpaceOnboarding.PointerFlowFrames
        val arrow=onboardingDragArrow?:OnboardingDragArrow(this).also {onboardingDragArrow=it}
        val normal=destination.pose.rotation.rotateVector(Vector3(0f,0f,1f))
        val up=destination.pose.rotation.rotateVector(Vector3(0f,1f,0f))
        arrow.show(start,destination.pose.position,normal,up,viewer,alpha,phase,if(reduced)null else time)
    }

    private fun updateOnboardingSmallContainerFeedback(time: Long,dragDestination: ShellLandingTarget?) {
        val guide=onboarding
        val reduced=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val main=guide.demoId
        val child=guide.snapPracticeId
        val targets=if(main!=null && child!=null && guide.page==FullOnboardingPage.SNAP_EXPLAIN && guide.snapHighlightAlpha>0f && !guide.taskCompleted)
            windowSnap.lessonTargets(main,child) else if(guide.page.snapLesson && dragDestination!=null)
            guide.snapTargetEdge?.let {mapOf(it to dragDestination)}?:emptyMap() else emptyMap()
        val pulse=if(reduced).80f else (.64f+.30f*kotlin.math.sin(time/1_000_000_000.0*2.0*Math.PI/1.25).toFloat())
        for(edge in ShellWindowSnapEdge.entries) {
            val desired=targets[edge]?.takeIf {guide.page==FullOnboardingPage.SNAP_EXPLAIN || guide.snapTargetEdge==edge}
            // The ordinary real landing preview takes precedence when the drag hits that slot.
            val shown=desired?.takeIf {windowSnap.landing==null && !guide.taskCompleted}
            if(shown!=null)onboardingSnapHighlights.getOrPut(edge) {ShellLandingPreview(this)}
                .showVisual(shown,pulse*guide.snapHighlightAlpha*guide.groupAlpha)
            else onboardingSnapHighlights[edge]?.showVisual(null,0f)
        }
        val shelf=if(main!=null && guide.focusShelfHighlightAlpha>0f && !guide.taskCompleted && windowFocus.landing==null)
            if(guide.page==FullOnboardingPage.FOCUS_STORE)dragDestination else windowFocus.lessonShelfTarget(main) else null
        if(shelf!=null) {
            val highlight=onboardingFocusHighlight?:ShellLandingPreview(this).also {onboardingFocusHighlight=it}
            highlight.showVisual(shelf,pulse*guide.focusShelfHighlightAlpha*guide.groupAlpha)
        } else onboardingFocusHighlight?.showVisual(null,0f)
        desktopPresentation.landingPreview.target(windowFocus.landing?:windowSnap.landing,time,reduced)
    }

    private fun updateOnboardingCanopyFeedback(time:Long,destination:ShellLandingTarget?) {
        val guide=onboarding
        val reduced=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val pulse=if(reduced).85f else (.65f+.30f*kotlin.math.sin(time/1_000_000_000.0*2.0*Math.PI/1.25).toFloat())
        val plan=shell.currentPlan
        val target=guide.canopyTarget?.member
        val liveTarget=guide.canopyTarget?.matches(shell.canopyLandingTarget?.member)==true
        if(destination!=null && plan!=null && target!=null && guide.page.movesToTarget && !guide.taskCompleted && !liveTarget) {
            val highlight=onboardingCanopyHighlight?:ShellCanopyOutlinePreview(this).also {onboardingCanopyHighlight=it}
            highlight.showLesson(ShellCanopyOutline(plan.reference,plan.preferences,target),pulse*guide.cueAlpha*guide.currentTargetAlpha*guide.groupAlpha)
        } else onboardingCanopyHighlight?.showLesson(null,0f)
    }

    private fun updateOnboardingTrackFeedback(time:Long,destination:ShellLandingTarget?) {
        val guide=onboarding
        val reduced=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val pulse=if(reduced).85f else (.65f+.30f*kotlin.math.sin(time/1_000_000_000.0*2.0*Math.PI/1.25).toFloat())
        if(destination!=null && guide.page.trackAddition && !guide.taskCompleted && shell.freeLandingTarget==null) {
            val highlight=onboardingTrackHighlight?:ShellLandingPreview(this).also {onboardingTrackHighlight=it}
            highlight.showVisual(destination,pulse*guide.cueAlpha*guide.currentTargetAlpha*guide.groupAlpha)
        } else onboardingTrackHighlight?.showVisual(null,0f)
    }

    private fun clearOnboardingSnapFeedback() {
        onboardingSnapHighlights.values.forEach {it.close()}
        onboardingSnapHighlights.clear()
        onboardingFocusHighlight?.close();onboardingFocusHighlight=null
        onboardingCanopyHighlight?.close();onboardingCanopyHighlight=null
        onboardingTrackHighlight?.close();onboardingTrackHighlight=null
        onboardingDragArrow?.close();onboardingDragArrow=null
        onboardingTargetHighlight?.close();onboardingTargetHighlight=null
        if(desktopPresentationState.isInitialized())desktopPresentation.landingPreview.clear()
    }

    private fun updateOnboardingPanel(key: Any,pose: ShellPose,widthM: Float) {
        val panel=mounted[key] ?: return
        // The guide keeps the declared layout envelope; a changed raster/cropped frame is
        // not a new physical width. Mount and frame updates use the same measurement.
        val size=onboardingCanvasSizes[key] ?: return
        val scale=fittedScale(panel,size.width,size.height,widthM)*pose.scale
        setPanelTransform(panel,pose.position,scale,pose.rotation)
    }

    private fun onboardingObject(page: FullOnboardingPage): ModelWindow? =
        when {
            page.navigationLesson -> navigationBar.presentation
            page.appCenterLesson || page.environmentLesson -> onboarding.demoId?.let(windows::get)
            page.focusLesson -> onboarding.demoId?.let {id ->windows[windowFocus.groupFor(id)?.main?:id]}
            page>=FullOnboardingPage.MOVE -> onboarding.demoId?.let(windows::get)
            else -> null
        }?.takeIf {it.placed}

    internal fun onboardingObjectPose(page: FullOnboardingPage): ShellPose? {
        val window=onboardingObject(page)?:return null
        val pose=window.shellPose()
        if(!page.navigationLesson)return pose
        val center=NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint)
        return pose.copy(position=pose.compose(ShellPose(center)).position)
    }

    /** Navigation's real orb remains the interaction target; the lesson's visual center is higher. */
    private fun onboardingNavigationTitleOffset(): Float {
        val collapsed=FullSpaceOnboarding.NavigationTitleOffset
        val panelTop=minOf(ShellNavigationBar.ShortcutBounds.top,NavigationUtilityLayout.bounds(navigationBar.quickActions.size).top)
        val panelTopY=NavigationCardGeometry.local(androidx.compose.ui.geometry.Offset(ShellNavigationBar.OrbCenterPoint.x,panelTop)).y
        val orbY=NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint).y
        val expanded=maxOf(collapsed,panelTopY-orbY+.15f)
        // The title travels across the full reveal curve. Panel pixels fade in later on that
        // same curve, so the title can move smoothly without crossing visible shortcut tiles.
        val t=navigationBar.revealProgress.coerceIn(0f,1f)
        return collapsed+(expanded-collapsed)*t*t*(3f-2f*t)
    }

    internal fun onboardingFocusPose(page: FullOnboardingPage): ShellPose? {
        if(page.managedLesson)shell.currentPlan?.takeIf {it.topology.mode==page.managedMode}?.let {return it.reference}
        if(page.environmentObjectLesson)(modelPlacement.lessonPose()
            ?: modelPlacement.lessonDeletedPose.takeIf {page==FullOnboardingPage.ENV_OBJECT_DELETE})?.let {model ->
            return onboardingObjectPose(page)?.copy(position=model.position)
        }
        if(page.focusLesson)onboarding.demoId?.let {windowFocus.groupFor(it)?.placedFrame}?.let {return it}
        val objectPose=onboardingObjectPose(page)?:return null
        return if(page.navigationLesson)objectPose.compose(ShellPose(Vector3(0f,onboardingNavigationTitleOffset()/2f,0f))) else objectPose
    }

    internal fun onboardingContextPose(page: FullOnboardingPage): ShellPose? {
        if(page.managedGestureMain || page.managedGestureRecord) {
            // The user has just looked at this panel: keep the full illustrated guide beside
            // its actual glass instead of moving the instruction above the desktop.
            val raster=hostRasters[region.operationsKey]
            val plane=raster?.presentationPlane
            val geometry=raster?.presentationGeometry
            val scale=region.pose.scale
            val rotation=plane?.convertRotationTo(Quat(),owner) ?: region.pose.rotation
            val edge=if(plane!=null && geometry!=null)
                plane.convertPositionTo(Vector3(geometry.widthM/2f,0f,0f),owner)
                else region.operationsAnchor.convertPositionTo(Vector3(region.menuWidthM/2f,0f,0f),owner)
            val y=if(page.managedGestureRecord).24f*scale else 0f
            return ShellPose(edge+rotation.rotateVector(Vector3(FullSpaceOnboarding.WidthMeters/2f*scale+.05f,y,.025f)),rotation,scale)
        }
        if(page.managedLesson)shell.currentPlan?.takeIf {it.topology.mode==page.managedMode}?.let {plan ->
            val y=if(page.trackLesson)ShellTrackLayout.HEIGHT_M.toFloat()*plan.preferences.trackSize.scale/2f+.18f
                else ((plan.topology.activeCanopyMembers.maxOfOrNull {it.y+it.height} ?: 5.0)*plan.preferences.canopySurface.step).toFloat()+.20f
            return plan.reference.compose(ShellPose(Vector3(0f,y,0f)))
        }
        if(page.environmentObjectLesson) {
            val focus=onboardingFocusPose(page)?:return null
            val radius=modelPlacement.lessonRadius()?:return null
            return focus.copy(position=focus.position+focus.rotation.rotateVector(Vector3(0f,radius+.18f*focus.scale,0f)))
        }
        if(page.focusLesson)onboarding.demoId?.let {windowFocus.groupFor(it)}?.let {group ->
            group.placedFrame?.let {return it.compose(ShellPose(Vector3(0f,group.layout.bounds.height/2f+.18f,0f)))}
        }
        val window=onboardingObject(page)?:return null
        val objectPose=onboardingObjectPose(page)?:return null
        val offset=when {
            page.navigationLesson -> onboardingNavigationTitleOffset()
            page.snapLesson -> {
                val child=listOfNotNull(onboarding.snapTopId,onboarding.snapRightId).firstNotNullOfOrNull {windows[it]?.takeIf {w ->w.placed}}
                val childHeight=child?.let {it.geometry.heightM*it.shellPose().scale/objectPose.scale} ?: window.geometry.heightM*.84f
                window.geometry.heightM/2f+childHeight+.20f
            }
            else -> window.geometry.heightM/2f+.18f
        }
        return objectPose.compose(ShellPose(Vector3(0f,offset,0f))).copy(scale=onboardingGuideScale(page,objectPose.scale))
    }

    private var onboardingNavigationFocusOffset=FullSpaceOnboarding.NavigationTitleOffset/2f

    /** The existing reveal motion changes the midpoint. Compensate only the real nav root's
     * layout displacement, not a user's captured drag, so opening cannot lift the entire lesson. */
    private fun updateOnboardingNavigationFocus() {
        if(!onboarding.page.navigationLesson)return
        val window=onboardingObject(onboarding.page)?:return
        val desired=onboardingNavigationTitleOffset()/2f
        val delta=desired-onboardingNavigationFocusOffset
        if(delta==0f || window.hasPresentationMotion || controlPress!=null || modelDragActive || uiInput.hasCapture)return
        val current=window.shellPose()
        val shift=current.rotation.rotateVector(Vector3(0f,-delta*current.scale,0f))
        if(window.presentImmediate(current.copy(position=current.position+shift))) {
            onboardingNavigationFocusOffset=desired
            setOnboardingAlpha(window,onboarding.navigationAlpha*onboarding.groupAlpha)
            window.adoptDistanceBaseline()
        }
    }

    /** The confirmation belongs to the lesson focus; opening an app confirms the new window. */
    private fun onboardingSuccessPose(): ShellPose? {
        val page=onboarding.page
        val launchedWindow=when(page) {
            FullOnboardingPage.APP_CENTER_OPEN -> onboarding.openedFileId
            FullOnboardingPage.APP_LAUNCH,FullOnboardingPage.NAV_RESTORE,FullOnboardingPage.APP_CENTER_ENTRY,FullOnboardingPage.ENV_ENTRY -> onboarding.demoId
            else -> null
        }?.let(windows::get)?.takeIf {it.placed}?.shellPose()
        val target=launchedWindow ?: onboardingFocusPose(page) ?: onboarding.pose ?: return null
        return target.compose(ShellPose(Vector3(0f,0f,.09f)))
    }

    /** Move the actual object along its current viewing sphere, keeping its apparent size. */
    internal fun recenterOnboardingObject(page: FullOnboardingPage,head: com.pico.spatial.tracking.hmd.HMDPose): Boolean {
        if(page.managedLesson && !page.managedNavigation) {
            val plan=shell.currentPlan ?: return false
            val old=plan.reference
            val eye=owner.convertPositionFrom(head.position,null)
            val forward=owner.convertPositionFrom(head.position+head.rotation.rotateVector(ModelWindowRecall.FRONT.frontOffset(1f)),null)-eye
            val position=ModelWindowRecall.recentered(old.position,eye,forward)
            val target=old.copy(position=position,rotation=spatialFacing(position,eye,head)?:old.rotation)
            val result=shell.request(ShellDesktopCommand.Configure(target))
            if(result !is ShellCommandResult.Preview || shell.applyPreview() !is ShellCommandResult.Accepted)return false
            onboarding.demoIds.mapNotNull(windows::get).filter {it.placed && !it.managed}.forEach {child ->
                if(child.presentImmediate(target.compose(old.relative(child.shellPose()))))child.adoptDistanceBaseline()
            }
            return true
        }
        val window=onboardingObject(page)?:return true
        val current=window.shellPose()
        val focus=onboardingFocusPose(page)?:return true
        val eye=owner.convertPositionFrom(head.position,null)
        val forward=owner.convertPositionFrom(head.position+head.rotation.rotateVector(ModelWindowRecall.FRONT.frontOffset(1f)),null)-eye
        // Same normalized owner-space direction and radius as ordinary window recall. In
        // particular, never keep a distant navigation ball's scale but move it to 1.65m.
        val position=ModelWindowRecall.recentered(focus.position,eye,forward)
        val rotation=spatialFacing(position,eye,head)?:current.rotation
        val centered=ShellPose(position,rotation,current.scale)
        val midpointOffset=if(page.navigationLesson)onboardingNavigationTitleOffset()/2f else 0f
        val pose=if(page.navigationLesson) {
            val offset=NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint)+Vector3(0f,midpointOffset,0f)
            centered.compose(ShellPose(offset*-1f))
        } else if(page.environmentObjectLesson)centered.compose(ShellPose(current.relative(focus).position*-1f)) else centered
        if(!window.presentImmediate(pose))return false
        if(page.environmentLesson && !page.environmentNavigation)modelPlacement.relocateLesson(current,pose)
        if(page.smallContainerLesson || page.navigationLesson || page.appCenterLesson || page.environmentLesson) {
            onboarding.demoIds.filter {it!=window.id && windowSnap.owner(it)==null && !windowFocus.contains(it)}.mapNotNull(windows::get).filter {it.placed && !it.minimized}.forEach {child ->
                if(child.presentImmediate(pose.compose(current.relative(child.shellPose()))))child.adoptDistanceBaseline()
            }
        }
        if(page.navigationLesson)onboardingNavigationFocusOffset=midpointOffset
        window.adoptDistanceBaseline()
        return true
    }

    private data class OnboardingCuePlacement(val pose: ShellPose,val highlight: OnboardingHighlightTarget?)
    private data class OnboardingControlTarget(val anchor: Vector3,val highlight: OnboardingHighlightTarget)

    private fun onboardingRing(entity: Entity,center: Vector3,diameter: Float): OnboardingHighlightTarget {
        val world=entity.convertPositionTo(center,owner)
        val extent=(entity.convertPositionTo(center+Vector3(diameter,0f,0f),owner)-world).length()
        return OnboardingHighlightTarget(ShellPose(world,entity.convertRotationTo(Quat(),owner)),extent*1.31f,extent*1.31f)
    }

    /** Click targets use a compact circle even when the actual hit rectangle is wide. */
    private fun onboardingClickRing(entity:Entity,center:Vector3,width:Float,height:Float):OnboardingHighlightTarget {
        val world=entity.convertPositionTo(center,owner)
        val w=(entity.convertPositionTo(center+Vector3(width,0f,0f),owner)-world).length()
        val h=(entity.convertPositionTo(center+Vector3(0f,height,0f),owner)-world).length()
        val extent=minOf(w,h)*1.04f
        return OnboardingHighlightTarget(ShellPose(world,entity.convertRotationTo(Quat(),owner)),extent,extent)
    }

    private fun onboardingFrame(entity: Entity,center: Vector3,width: Float,height: Float): OnboardingHighlightTarget {
        val world=entity.convertPositionTo(center,owner)
        val w=(entity.convertPositionTo(center+Vector3(width,0f,0f),owner)-world).length()
        val h=(entity.convertPositionTo(center+Vector3(0f,height,0f),owner)-world).length()
        val margin=minOf(w,h)*.16f
        return OnboardingHighlightTarget(ShellPose(world,entity.convertRotationTo(Quat(),owner)),w+2f*margin,h+2f*margin,region=true)
    }

    private fun updateOnboardingTargetHighlight(target: OnboardingHighlightTarget?,time: Long) {
        val guide=onboarding
        val reduced=(activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val pulse=if(reduced)1f else .84f+.16f*kotlin.math.sin(time/1_000_000_000.0*2.0*Math.PI/1.45).toFloat()
        val opacity=if(guide.taskCompleted || (guide.page==FullOnboardingPage.NAV_OPEN || guide.page==FullOnboardingPage.APP_CENTER_NAV_OPEN || guide.page==FullOnboardingPage.ENV_NAV_OPEN || guide.page.managedNavOpen) && navigationBar.expanded ||
            guide.page==FullOnboardingPage.APP_LAUNCH && guide.demoId!=null ||
            guide.page==FullOnboardingPage.NAV_RESTORE && navigationBar.extracting!=null ||
            (guide.page==FullOnboardingPage.APP_CENTER_ENTRY || guide.page==FullOnboardingPage.ENV_ENTRY) && guide.demoId!=null || guide.page==FullOnboardingPage.APP_CENTER_OPEN && guide.openedFileId!=null)0f
            else guide.cueAlpha*guide.currentTargetAlpha*guide.groupAlpha*guide.environmentDrawingUiAlpha*pulse
        if(target==null)onboardingTargetHighlight?.show(null,0f)
        else (onboardingTargetHighlight?:OnboardingTargetHighlight(this).also {onboardingTargetHighlight=it}).show(target,opacity,time,reduced)
    }

    /** Use the same geometry for the arrow anchor and the independent click marker. */
    private fun onboardingCuePlacement(page: FullOnboardingPage): OnboardingCuePlacement? {
        if(page==FullOnboardingPage.ENV_DRAW)return onboarding.drawingInstructionPose?.let {OnboardingCuePlacement(it,null)}
        if(page.managedRegionLesson && !page.managedGestureMain) {
            val key=if(page.managedRegionOpen)region.barKey else region.operationsKey
            val raster=hostRasters[key]?.takeIf {it.framePrepared} ?: return null
            val plane=raster.presentationPlane ?: return null
            val geometry=raster.presentationGeometry ?: return null
            val rotation=plane.convertRotationTo(Quat(),owner)
            val scale=shell.currentPlan?.reference?.scale ?: 1f
            if(page.managedRegionExplain) {
                if(region.operationsReveal!=1f)return null
                val anchor=plane.convertPositionTo(Vector3(geometry.widthM/2f,0f,0f),owner)
                return OnboardingCuePlacement(ShellPose(anchor+rotation.rotateVector(Vector3(FullSpaceOnboarding.CueWidthMeters/2f*scale+.08f,0f,.03f)),rotation,scale),null)
            }
            val bounds=onboarding.managedRegionBounds(page)?.translate(-raster.inputOrigin) ?: return null
            val size=raster.inputSize ?: return null
            if(key==region.operationsKey && region.operationsReveal!=1f)return null
            val x=(bounds.center.x/size.width-.5f)*geometry.widthM
            val y=(.5f-bounds.center.y/size.height)*geometry.heightM
            val target=Vector3(x,y,0f)
            val highlight=onboardingClickRing(plane,target,bounds.width/size.width*geometry.widthM,bounds.height/size.height*geometry.heightM)
            val anchor=plane.convertPositionTo(if(page.pointerUp)Vector3(x,y-bounds.height/size.height*geometry.heightM/2f,0f) else Vector3(geometry.widthM/2f,y,0f),owner)
            val offset=if(page.pointerUp)Vector3(0f,-FullSpaceOnboarding.CueHeightMeters/2f*scale-.025f,.025f)
                else Vector3(FullSpaceOnboarding.CueWidthMeters/2f*scale+.025f,0f,.025f)
            return OnboardingCuePlacement(ShellPose(anchor+rotation.rotateVector(offset),rotation,scale),highlight)
        }
        if(page.managedExplain)return shell.currentPlan?.reference?.let {
            OnboardingCuePlacement(it.compose(ShellPose(Vector3(0f,-(EMPTY_REGION_HEIGHT_M/2f+FullSpaceOnboarding.CueHeightMeters/2f+.08f),.03f))),null)
        }
        if(onboarding.scrollDirection!=null) {
            val window=onboardingObject(page)?:return null
            val pose=window.shellPose()
            return OnboardingCuePlacement(pose.compose(ShellPose(Vector3(window.geometry.widthM/2f+FullSpaceOnboarding.CueWidthMeters/2f+.025f,0f,.025f))),null)
        }
        val childCue=page in FullOnboardingPage.SNAP_RIGHT..FullOnboardingPage.SNAP_DETACH || page==FullOnboardingPage.FOCUS_STORE ||
            page.managedLesson && onboarding.managedPracticeId!=null
        val window=if(page.navigationWindowLesson)onboarding.minimizeTargetId?.let(windows::get)?.takeIf {it.placed && bodyRaster(it.id)?.contentFrameCommitted==true} ?: return null
            else if(childCue)
            (if(page.managedLesson)onboarding.managedPracticeId else if(page==FullOnboardingPage.FOCUS_STORE)onboarding.snapRightId else onboarding.snapPracticeId)?.let(windows::get)?.takeIf {it.placed}?:return null
            else onboardingObject(page)?:return null
        val objectPose=if(childCue || page.navigationWindowLesson)window.shellPose() else onboardingObjectPose(page)?:return null
        val rotation=objectPose.rotation
        val geometry=window.geometry
        var highlight: OnboardingHighlightTarget?=null
        val target=when(page) {
            FullOnboardingPage.NAVIGATION,FullOnboardingPage.NAV_OPEN,FullOnboardingPage.APP_CENTER_NAV_OPEN,FullOnboardingPage.ENV_NAV_OPEN,FullOnboardingPage.CANOPY_NAV_OPEN,FullOnboardingPage.TRACK_NAV_OPEN -> {
                val diameter=ShellNavigationBar.OrbDiameter.value*ShellNavigationBar.WidthMeters/ShellNavigationBar.Width.value
                if(page!=FullOnboardingPage.NAVIGATION)highlight=onboardingRing(window.root,NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint),diameter)
                objectPose.compose(ShellPose(Vector3(diameter/2f,0f,0f))).position
            }
            FullOnboardingPage.NAV_APPS,FullOnboardingPage.NAV_ENVIRONMENT,FullOnboardingPage.NAV_SETTINGS,FullOnboardingPage.APP_CENTER_ENTRY,FullOnboardingPage.ENV_ENTRY,FullOnboardingPage.CANOPY_MANAGEMENT,FullOnboardingPage.TRACK_MANAGEMENT -> {
                val raster=hostRasters[ShellNavigationBar.UTILITY_RAIL_KEY]?.takeIf {it.framePrepared}?:return null
                val slot=NavigationUtilityLayout.slots(navigationBar.quickActions.size)[page.navigationUtilityIndex]
                val point=Offset(NavigationUtilityLayout.Left+navigationBar.utilityOffsetX,NavigationUtilityLayout.globalY(slot.center.y))
                if(page==FullOnboardingPage.APP_CENTER_ENTRY || page==FullOnboardingPage.ENV_ENTRY || page.managedManagement) {
                    val plane=raster.presentationPlane?:return null
                    val g=raster.presentationGeometry?:return null
                    val center=Vector3((slot.center.x/NavigationUtilityLayout.Width-.5f)*g.widthM,
                        (.5f-slot.center.y/NavigationUtilityLayout.Height)*g.heightM,0f)
                    highlight=onboardingRing(plane,center,slot.width/NavigationUtilityLayout.Width*g.widthM)
                }
                window.root.convertPositionTo(NavigationCardGeometry.local(point)+navigationBar.backgroundOffset,owner)
            }
            FullOnboardingPage.CANOPY_MODE,FullOnboardingPage.TRACK_MODE -> {
                val raster=hostRasters[ShellNavigationBar.OPERATION_KEY]?.takeIf {it.framePrepared} ?: return null
                val bounds=onboarding.managedModeBounds()?.translate(-raster.inputOrigin) ?: return null
                val size=raster.inputSize ?: return null
                val g=raster.presentationGeometry ?: return null
                val plane=raster.presentationPlane ?: return null
                val x=(bounds.center.x/size.width-.5f)*g.widthM
                val y=(.5f-bounds.center.y/size.height)*g.heightM
                highlight=onboardingClickRing(plane,Vector3(x,y,0f),bounds.width/size.width*g.widthM,bounds.height/size.height*g.heightM)
                plane.convertPositionTo(Vector3(x,y-g.heightM*.45f,0f),owner)
            }
            FullOnboardingPage.NAV_SHORTCUTS -> {
                if(hostRasters[ShellNavigationBar.SHORTCUTS_KEY]?.framePrepared!=true)return null
                val bounds=ShellNavigationBar.ShortcutBounds
                val point=androidx.compose.ui.geometry.Offset(bounds.right,bounds.center.y)
                window.root.convertPositionTo(NavigationCardGeometry.local(point)+navigationBar.backgroundOffset,owner)
            }
            FullOnboardingPage.NAV_MINIMIZED_INFO -> {
                if(navigationBar.presentedCardFaces.none {it.id is NavigationCardKey.Window && it.id.id==onboarding.demoId})return null
                // The deck frame covers the actual four-card lesson fan, rather than the
                // old empty-state label. It remains clear of the navigation ball.
                val layout=NavigationFanLayout(4)
                val points=(0 until 4).flatMap {index ->NavigationCardGeometry.outline.map {layout.pose(index).project(it,navigationBar.fanEye)}}
                val empty=ShellNavigationBar.EmptyDeckBounds
                val left=minOf(empty.left,points.minOf {it.x})-7f
                val right=maxOf(empty.right,points.maxOf {it.x})+7f
                val top=minOf(empty.top,points.minOf {it.y})-7f
                val bottom=minOf(ShellNavigationBar.OrbCenterPoint.y-ShellNavigationBar.OrbDiameter.value/2f-7f,
                    maxOf(empty.bottom,points.maxOf {it.y})+7f)
                val center=Offset((left+right)/2f,(top+bottom)/2f)
                val root=window.shellPose()
                val meters=ShellNavigationBar.WidthMeters/ShellNavigationBar.Width.value
                highlight=OnboardingHighlightTarget(root.compose(ShellPose(NavigationCardGeometry.local(center)+navigationBar.backgroundOffset)),
                    (right-left)*meters,(bottom-top)*meters,region=true)
                window.root.convertPositionTo(NavigationCardGeometry.local(Offset(center.x,top))+navigationBar.backgroundOffset,owner)
            }
            FullOnboardingPage.NAV_MINIMIZE_ONE,FullOnboardingPage.NAV_MINIMIZE_MANY -> {
                val title=ShellFrameLayout.titleRect(geometry.heightM)
                val x=(ModelChromePart.LEFT.offsetDp-ModelChromePart.LEFT.widthDp/2f+8f+36f+4f+18f)*ModelWindowChrome.WIDTH_M/ModelWindowChrome.WIDTH_DP
                val diameter=ModelWindowChrome.ACTION_SIZE_DP*ModelWindowChrome.WIDTH_M/ModelWindowChrome.WIDTH_DP
                if(!window.minimized && !windowExit.running(window.id))
                    highlight=onboardingRing(window.root,Vector3(x,title.centerY,ModelWindowChrome.PLANE_Z_M),diameter)
                window.root.convertPositionTo(Vector3(x,title.bottom,ModelWindowChrome.PLANE_Z_M),owner)
            }
            FullOnboardingPage.NAV_RESTORE -> {
                val face=navigationBar.presentedCardFaces.firstOrNull {it.id is NavigationCardKey.Window && it.id.id==onboarding.demoId} ?: return null
                val icon=Offset(-NavigationCardGeometry.CardWidth/2f+17.5f,-NavigationCardGeometry.CardHeight/2f+17.5f)
                val root=window.shellPose()
                val width=27f*ShellNavigationBar.WidthMeters/ShellNavigationBar.Width.value*1.31f
                highlight=OnboardingHighlightTarget(root.compose(ShellPose(face.pose.world(icon),face.pose.rotation)),width,width)
                window.root.convertPositionTo(face.pose.world(Offset(0f,NavigationCardGeometry.CardHeight/2f)),owner)
            }
            FullOnboardingPage.APP_LAUNCH -> {
                val icon=onboardingShortcutTarget()
                onboarding.updateShortcutCueTarget(icon!=null)
                if(icon==null)return null
                highlight=icon.highlight
                icon.anchor
            }
            FullOnboardingPage.APP_CENTER_SCROLL,FullOnboardingPage.APP_CENTER_CATEGORY,
            FullOnboardingPage.APP_CENTER_INSTALLED,FullOnboardingPage.APP_CENTER_OPEN -> {
                val actual=onboarding.appCenterTarget()?:return null
                val raster=hostRasters[actual.key]?.takeIf {it.framePrepared}?:return null
                val size=raster.inputSize?:return null
                val g=raster.presentationGeometry?:return null
                val plane=raster.presentationPlane?:return null
                val bounds=actual.bounds.translate(-raster.inputOrigin)
                if(bounds.width<=0f || bounds.height<=0f)return null
                val x=(bounds.center.x/size.width-.5f)*g.widthM
                val y=(.5f-bounds.center.y/size.height)*g.heightM
                if(page!=FullOnboardingPage.APP_CENTER_SCROLL) {
                    highlight=onboardingClickRing(plane,Vector3(x,y,0f),
                        bounds.width/size.width*g.widthM,bounds.height/size.height*g.heightM)
                }
                // Keep caption outside the actual window/category panel; ring marks the precise control.
                val edge=if(page==FullOnboardingPage.APP_CENTER_CATEGORY)-g.widthM/2f else g.widthM/2f
                plane.convertPositionTo(Vector3(edge,y,0f),owner)
            }
            FullOnboardingPage.ENV_DEFAULT -> {
                // The explanatory step remains available if the user scrolls the row out of view.
                val actual=onboarding.environmentTarget()
                val raster=actual?.let {hostRasters[it.key]}?.takeIf {it.framePrepared}
                val size=raster?.inputSize
                val g=raster?.presentationGeometry
                val plane=raster?.presentationPlane
                val bounds=actual?.bounds?.let {raster?.let {r->it.translate(-r.inputOrigin)}}
                if(size!=null && g!=null && plane!=null && bounds!=null && bounds.width>0f && bounds.height>0f) {
                    val x=(bounds.center.x/size.width-.5f)*g.widthM
                    val y=(.5f-bounds.center.y/size.height)*g.heightM
                    highlight=onboardingFrame(plane,Vector3(x,y,0f),bounds.width/size.width*g.widthM,bounds.height/size.height*g.heightM)
                    plane.convertPositionTo(Vector3(g.widthM/2f,y,0f),owner)
                } else window.root.convertPositionTo(Vector3(geometry.widthM/2f,0f,0f),owner)
            }
            FullOnboardingPage.ENV_PANORAMA_ENTRY,FullOnboardingPage.ENV_PHOTO_ENTRY,FullOnboardingPage.ENV_OBJECT_PLACE,FullOnboardingPage.ENV_DRAW_ENTRY,
            FullOnboardingPage.ENV_REGION_SELECT,FullOnboardingPage.ENV_REGION_DELETE,FullOnboardingPage.ENV_SAVE -> {
                val actual=onboarding.environmentTarget()?:return null
                val raster=hostRasters[actual.key]?.takeIf {it.framePrepared}?:return null
                val size=raster.inputSize?:return null
                val g=raster.presentationGeometry?:return null
                val plane=raster.presentationPlane?:return null
                val bounds=actual.bounds.translate(-raster.inputOrigin)
                if(bounds.width<=0f || bounds.height<=0f)return null
                val x=(bounds.center.x/size.width-.5f)*g.widthM
                val y=(.5f-bounds.center.y/size.height)*g.heightM
                highlight=onboardingClickRing(plane,Vector3(x,y,0f),bounds.width/size.width*g.widthM,bounds.height/size.height*g.heightM)
                plane.convertPositionTo(Vector3(g.widthM/2f,y,0f),owner)
            }
            FullOnboardingPage.ENV_OBJECT_SELECT -> {
                val pose=modelPlacement.lessonPose()?:return null
                val radius=modelPlacement.lessonRadius()?:return null
                // Frame the volumetric object's silhouette, not an arbitrary UI proxy.
                highlight=OnboardingHighlightTarget(ShellPose(pose.position,rotation),radius*2.6f,radius*2.6f)
                pose.position+rotation.rotateVector(Vector3(0f,-radius-.025f,0f))
            }
            FullOnboardingPage.ENV_OBJECT_ROTATE,FullOnboardingPage.ENV_OBJECT_DELETE -> {
                val key=modelPlacement.toolbarKey?:return null
                val raster=hostRasters[key]?.takeIf {it.framePrepared}?:return null
                val plane=raster.presentationPlane?:return null
                val g=raster.presentationGeometry?:return null
                val deleting=page==FullOnboardingPage.ENV_OBJECT_DELETE
                val buttonY=ModelWindowChrome.ACTION_PADDING_DP+ModelWindowChrome.ACTION_SIZE_DP/2f+
                    if(deleting)ModelWindowChrome.ACTION_SIZE_DP+ModelPlacementToolbarLayout.rowGap.value else 0f
                val y=(.5f-buttonY/ModelPlacementToolbarLayout.height(false).value)*g.heightM
                val diameter=ModelWindowChrome.ACTION_SIZE_DP/ModelPlacementToolbarLayout.width(false).value*g.widthM
                val x=if(deleting)0f else (ModelWindowChrome.ACTION_SIZE_DP+ModelPlacementToolbarLayout.columnGap.value)/2f/ModelPlacementToolbarLayout.width(false).value*g.widthM
                highlight=onboardingRing(plane,Vector3(x,y,0f),diameter)
                plane.convertPositionTo(Vector3(x,-g.heightM/2f,0f),owner)
            }
            FullOnboardingPage.ENV_DRAW -> window.root.convertPositionTo(Vector3(geometry.widthM/2f,0f,0f),owner)
            FullOnboardingPage.MOVE,FullOnboardingPage.SNAP_RIGHT,FullOnboardingPage.SNAP_TOP,FullOnboardingPage.SNAP_SWAP,FullOnboardingPage.FOCUS_STORE,FullOnboardingPage.CANOPY_ADD_FIRST,FullOnboardingPage.CANOPY_ADD_SECOND,FullOnboardingPage.CANOPY_MOVE,FullOnboardingPage.TRACK_ADD_FIRST,FullOnboardingPage.TRACK_ADD_SECOND,FullOnboardingPage.TRACK_ADD_THIRD -> {
                val title=ShellFrameLayout.titleRect(geometry.heightM)
                window.root.convertPositionTo(Vector3(title.centerX,title.bottom,0f),owner)
            }
            FullOnboardingPage.SNAP_EXPLAIN -> {
                val child=onboarding.snapRightId?:return null
                if(windowSnap.lessonTargets(window.id,child).size!=ShellWindowSnapEdge.entries.size)return null
                window.root.convertPositionTo(Vector3(-geometry.widthM*.25f,-geometry.heightM/2f,0f),owner)
            }
            FullOnboardingPage.FOCUS_EXPLAIN -> {
                val group=onboarding.demoId?.let(windowFocus::groupFor)?:return null
                val entry=panels.entries.values.firstOrNull {it.semanticKey==WINDOW_FOCUS_SHELF_KEY && it.owner==group.main}?:return null
                if(hostRasters[entry.key]?.framePrepared!=true)return null
                val shelf=onboarding.demoId?.let(windowFocus::lessonShelfTarget)?:return null
                shelf.pose.compose(ShellPose(Vector3(-shelf.widthM/2f,0f,0f))).position
            }
            FullOnboardingPage.FOCUS_SWITCH,FullOnboardingPage.FOCUS_RESTORE -> {
                val icon=onboardingFocusIconTarget(onboarding.focusTargetId?:return null)?:return null
                highlight=icon.highlight
                icon.anchor
            }
            FullOnboardingPage.SNAP_DETACH,FullOnboardingPage.CANOPY_REMOVE,FullOnboardingPage.TRACK_REMOVE -> {
                val title=ShellFrameLayout.titleRect(geometry.heightM)
                val buttonX=(ModelChromePart.RIGHT.offsetDp-ModelChromePart.RIGHT.widthDp/2f+ModelWindowChrome.ACTION_PADDING_DP+ModelWindowChrome.ACTION_SIZE_DP/2f)*ModelWindowChrome.WIDTH_M/ModelWindowChrome.WIDTH_DP
                val diameter=ModelWindowChrome.ACTION_SIZE_DP*ModelWindowChrome.WIDTH_M/ModelWindowChrome.WIDTH_DP
                highlight=onboardingRing(window.root,Vector3(buttonX,title.centerY,ModelWindowChrome.PLANE_Z_M),diameter)
                window.root.convertPositionTo(Vector3(buttonX,title.bottom,ModelWindowChrome.PLANE_Z_M),owner)
            }
            FullOnboardingPage.RESIZE,FullOnboardingPage.CANOPY_RESIZE -> {
                val corner=ShellFrameLayout.metrics(geometry.widthM,geometry.heightM,false).corners.getValue(ModelControl.RESIZE_RIGHT)
                window.root.convertPositionTo(Vector3(corner.right,corner.centerY,0f),owner)
            }
            else -> {
                val entry=panels.entries.values.firstOrNull {it.owner==window.id && it.semanticKey==WINDOW_SIDE_CONTROLS_KEY} ?: return null
                val panel=mounted[entry.key] ?: return null
                val g=entry.occlusionGeometry ?: return null
                val slots=sidePanelGeometry(4)
                if((page==FullOnboardingPage.SNAP_ENABLE || page==FullOnboardingPage.FOCUS_ENABLE) &&
                    onboarding.snapRightId?.let {bodyRaster(it)?.contentFrameCommitted}!=true)return null
                val sideIndex=when(page) {FullOnboardingPage.SNAP_ENABLE->2;FullOnboardingPage.FOCUS_ENABLE,FullOnboardingPage.FOCUS_DISABLE->3;else->page.sideIndex}
                val x=if(sideIndex>=0)g.widthM/2f else (slots.handleWidth.toFloat()/slots.width-.5f)*g.widthM
                val y=if(sideIndex>=0)(.5f-(8f+24f+56f*sideIndex)/slots.height)*g.heightM else 0f
                if(page==FullOnboardingPage.SNAP_ENABLE || page==FullOnboardingPage.FOCUS_ENABLE || page==FullOnboardingPage.FOCUS_DISABLE) {
                    val raster=hostRasters[entry.key]
                    val plane=raster?.presentationPlane?:panel
                    val actual=raster?.presentationGeometry?:g
                    val buttonX=(32f/slots.width-.5f)*actual.widthM
                    val buttonY=(.5f-(8f+24f+56f*sideIndex)/slots.height)*actual.heightM
                    highlight=onboardingRing(plane,Vector3(buttonX,buttonY,0f),48f/slots.width*actual.widthM)
                }
                panel.convertPositionTo(Vector3(x,y,0f),owner)
            }
        }
        val scale=onboardingGuideScale(page,objectPose.scale)
        val offset=when {
            page.pointerDown -> Vector3(0f,FullSpaceOnboarding.CueHeightMeters/2f*scale+.015f,.025f)
            page.pointerUp -> Vector3(0f,-FullSpaceOnboarding.CueHeightMeters/2f*scale-.015f,.025f)
            else -> Vector3((FullSpaceOnboarding.CueWidthMeters/2f*scale+.015f)*(if(page.pointerRight)-1f else 1f),0f,.025f)
        }
        return OnboardingCuePlacement(ShellPose(target+rotation.rotateVector(offset),rotation,scale),highlight)
    }

    private fun onboardingFocusIconTarget(id: WindowId): OnboardingControlTarget? {
        val group=onboarding.demoId?.let(windowFocus::groupFor)?:return null
        val entry=panels.entries.values.firstOrNull {it.semanticKey==WINDOW_FOCUS_SHELF_KEY && it.owner==group.main}?:return null
        val raster=hostRasters[entry.key]?.takeIf {it.framePrepared}?:return null
        val size=raster.inputSize?:return null
        val geometry=raster.presentationGeometry?:return null
        val panel=raster.presentationPlane?:return null
        val bounds=onboarding.focusIcon(id)?:return null
        val x=((bounds.left-raster.inputOrigin.x)/size.width-.5f)*geometry.widthM
        val y=(.5f-(bounds.center.y-raster.inputOrigin.y)/size.height)*geometry.heightM
        val centerX=((bounds.center.x-raster.inputOrigin.x)/size.width-.5f)*geometry.widthM
        val diameter=maxOf(bounds.width/size.width*geometry.widthM,bounds.height/size.height*geometry.heightM)
        return OnboardingControlTarget(panel.convertPositionTo(Vector3(x,y,0f),owner),
            onboardingRing(panel,Vector3(centerX,y,0f),diameter))
    }

    private fun onboardingShortcutTarget(): OnboardingControlTarget? {
        if(!navigationBar.expanded || navigationBar.revealProgress<1f)return null
        val raster=hostRasters[ShellNavigationBar.SHORTCUTS_KEY]?.takeIf {it.framePrepared}?:return null
        val size=raster.inputSize?:return null
        val bounds=onboarding.shortcutIcon()?:return null
        val g=raster.presentationGeometry?:return null
        val plane=raster.presentationPlane?:return null
        val actual=bounds.translate(-raster.inputOrigin)
        val x=(actual.left/size.width-.5f)*g.widthM
        val y=(.5f-actual.center.y/size.height)*g.heightM
        val centerX=(actual.center.x/size.width-.5f)*g.widthM
        val diameter=maxOf(actual.width/size.width*g.widthM,actual.height/size.height*g.heightM)
        return OnboardingControlTarget(plane.convertPositionTo(Vector3(x,y,0f),owner),
            onboardingRing(plane,Vector3(centerX,y,0f),diameter))
    }

    /** Reuse only this visual sample. Pointer events and hand contacts still resolve their own rays. */
    private fun updateShellOverlays(gazeOrigin: Vector3?,gaze: Vector3?,time: Long,sampledAt: Long): Entity? {
        val pointer=host.workspace.inputSource==WorkspaceInputSource.POINTER
        val origin=if(pointer)head.latestData?.hmdPose?.position?.let {owner.convertPositionFrom(it,null)}else gazeOrigin
        val point=if(pointer)approachMouse else if(gazeInteractionEnabled || onboarding.active)gaze else null
        val entity=if(origin!=null && point!=null)entityOnRay(origin,point)else null
        if ((acceptsInput || onboarding.environmentObjectInput) && passthroughDrawing == null)
            modelPlacement.hoverCorner(entity, origin != null && point != null, pointer, time, headSamples?.receivedAt ?: 0L)
        else modelPlacement.clearAim()
        if(!onboarding.active || onboarding.teachingNavigation)navigationBar.tickOrb(time,pointer,entity,
            (activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion,
            head.latestData?.hmdPose?.position,onboarding.active && onboarding.page.navigationLesson)
        val raster=entity?.getUUID()?.let(::rasterByNativeHit)
        val target=entity?.let(hitPlanes::canonical)?.let(targets::get)
        // The proximity arbiter can find a corner before the ray intersects its real collider.
        // Actual corner hits and captured controls remain authoritative, and only a real hit can
        // start a gesture. A projected approach is a visual sample, never a dispatched target.
        val nearbyCorner=controlHover.selected?.takeIf {
            it.control?.isResize==true && target?.control?.isResize!=true
        }
        val held=interactions.capture?.window
        if(!onboarding.active && gazeCursorEnabled && gazeInteractionEnabled && !pointer) {
            val overlay=gazeOverlay?:ShellGazeOverlay(this).also {gazeOverlay=it}
            overlay.update(target,raster,origin,point,time,sampledAt)
        }else gazeOverlay?.hide()
        val now=java.lang.System.nanoTime()
        fun updateFrame(window: ModelWindow) {
            val hit=target?.takeIf {it.window===window && (held==null || held==window.id)}
            val hand=if(!pointer && window.placed && !window.minimized && window.root.enabledInHierarchy)
                handProximity.nearest(window.root,window.geometry.widthM,window.geometry.heightM,now)else null
            val bodyHit=hit?.takeIf {it.panel==null}
            val approach=nearbyCorner?.owner==window.id
            val local=if((approach || bodyHit!=null && nearbyCorner==null) && origin!=null && point!=null) {
                val a=window.root.convertPositionFrom(origin,owner);val b=window.root.convertPositionFrom(point,owner)
                val dz=b.z-a.z
                if(abs(dz)>.00001f) {val t=-a.z/dz;if(t>0f)a+(b-a)*t else null}else null
            }else null
            // A mouse hover is authoritative for the pointer; a hand sample must not move its corner.
            window.targeted(bodyHit?.control,if(hit?.panel!=null && !approach)null else if(pointer)local else hand?:local)
            window.setOverlayEnabled(true)
        }
        for (window in windows.values) if (!onboarding.active || onboarding.isDemo(window.id)) updateFrame(window)
        for (entry in panels.entries.values) {
            val panel=entry.resizeController ?: continue
            if (onboarding.active && !onboarding.isDemo(entry.owner)) continue
            val hit=target?.takeIf {it.panel===panel && (held==null || held==panel.window.id)}
            val hand=if(!pointer && panel.visible)handProximity.nearest(panel.root,panel.geometry.widthM,panel.geometry.heightM,now)else null
            val approach=nearbyCorner?.owner==entry.key
            val local=if((approach || hit!=null && nearbyCorner==null) && origin!=null && point!=null && panel.visible) {
                val a=panel.root.convertPositionFrom(origin,owner)
                val b=panel.root.convertPositionFrom(point,owner)
                val dz=b.z-a.z
                if(abs(dz)>.00001f) {val t=-a.z/dz;if(t>0f)a+(b-a)*t else null}else null
            }else null
            panel.targeted(hit?.control,if(pointer)local else hand?:local)
        }
        return if(pointer) null else entity
    }
    private fun syncChromeVisibility(window: ModelWindow) {
        val parts=if(window.chromeVisible)window.frame.chromeParts else emptyList()
        for(part in ModelChromePart.entries)setPanelVisibility(window.chromeKeys[part.ordinal],part in parts)
    }
    private var preparationFailed=false
    private val canPrepareRendering: Boolean get()=active && !closed && presentationReady && (acceptsInput || onboarding.active && !host.workspace.state.value.switching) &&
        !modelDragActive && !modelPlacement.hasGrab && !modelPlacement.animating && controlPress==null && !guestPointerCaptured && !uiInput.hasCapture && !occlusion.animating && drawLayers.stack.incoming==null &&
        !shell.transitions.preparing && !scheduler.windowMotionActive &&
        windows.values.none {it.hasPresentationMotion || it.chromeProgress>0f && it.chromeProgress<1f}
    private fun prepareRendering() {
        if(preparationFailed || !canPrepareRendering)return
        try {
            // One unit per existing display tick; never create a second timer or delay real rendering.
            if(desktopPresentationState.isInitialized() && desktopPresentation.uploadGrid())return
            if(resources.prepareResizePreviewStep() || resources.prepareControlStep() || hitPlanes.prepareStep() || occlusion.prepareStep())return
            if(occlusion.busy)return
            val mask=occlusion.preparationMask?:return
            for(raster in hostRasters.values)if(raster.prepareStep(mask))return
        } catch(error: Exception) {
            preparationFailed=true
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "render_preparation",result="disabled",fields=mapOf("reason" to error.javaClass.simpleName))
        }
    }
    private fun reportPresentation(step: String) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            com.zkwz.spatialstudio.diagnostics.Events.WORKSPACE_PRESENTATION,result=step)
    }
    internal fun visibleShellNotifications()=notifications.entries.filter {
        it.pose!=null && (!onboarding.active || passthroughDrawing?.aperture!=null)
    }

    fun mount(attachments: SpatialViewAttachments,chromeSize: androidx.compose.ui.unit.IntSize,
        navigationSize: androidx.compose.ui.unit.IntSize,guideSize: androidx.compose.ui.unit.IntSize,
        toolbarDensity: androidx.compose.ui.unit.Density, notificationSize: androidx.compose.ui.unit.IntSize, onboardingSize: androidx.compose.ui.unit.IntSize, onboardingCueSize: androidx.compose.ui.unit.IntSize, onboardingSuccessSize: androidx.compose.ui.unit.IntSize,sideHintSize: androidx.compose.ui.unit.IntSize) =
        ModelRenderTrace.section("ss.attachments.mount") {mountAttachments(attachments,chromeSize,navigationSize,guideSize,toolbarDensity,notificationSize,onboardingSize,onboardingCueSize,onboardingSuccessSize,sideHintSize)}
    private fun mountAttachments(attachments: SpatialViewAttachments,chromeSize: androidx.compose.ui.unit.IntSize,
        navigationSize: androidx.compose.ui.unit.IntSize,guideSize: androidx.compose.ui.unit.IntSize,
        toolbarDensity: androidx.compose.ui.unit.Density, notificationSize: androidx.compose.ui.unit.IntSize, onboardingSize: androidx.compose.ui.unit.IntSize, onboardingCueSize: androidx.compose.ui.unit.IntSize, onboardingSuccessSize: androidx.compose.ui.unit.IntSize,sideHintSize: androidx.compose.ui.unit.IntSize) {
        val content=content?:return
        sideHintCanvasSize=sideHintSize
        if(onboarding.active) {
            onboardingCanvasSizes[FullSpaceOnboardingKey]=onboardingSize
            onboardingCanvasSizes[FullOnboardingCueKey]=onboardingCueSize
            onboardingCanvasSizes[FullOnboardingSuccessKey]=onboardingSuccessSize
            val key=FullSpaceOnboardingKey
            if(!onboarding.positioned)return
            val pose=onboarding.pose ?: return
            attachments.entity(key)?.let {panel ->
                mountPanel(key,panel,owner,null)
                updateOnboardingPanel(key,pose,FullSpaceOnboarding.WidthMeters)
                setPanelVisibility(key,true)
                hostRasters[key]?.bind(panel)
            }
            val successKey=FullOnboardingSuccessKey
            attachments.entity(successKey)?.let {panel ->
                val successPose=onboardingSuccessPose() ?: pose
                mountPanel(successKey,panel,owner,null)
                updateOnboardingPanel(successKey,successPose,FullSpaceOnboarding.SuccessWidthMeters)
                setPanelVisibility(successKey,true)
                hostRasters[successKey]?.bind(panel)
            }
            if(onboarding.page.hasCue) {
                val cueKey=FullOnboardingCueKey
                attachments.entity(cueKey)?.let {panel ->
                    val cuePose=onboardingCuePlacement(onboarding.page)?.pose ?: pose
                    mountPanel(cueKey,panel,owner,null)
                    updateOnboardingPanel(cueKey,cuePose,FullSpaceOnboarding.CueWidthMeters)
                    setPanelVisibility(cueKey,true)
                    hostRasters[cueKey]?.bind(panel)
                }
            }
        }
        // SDK update observes these values without invalidating the attachment declaration/composition.
        // Read every dependency on each update: no cached geometry may hide resize, popup or proxy changes.
        val navAllowed=navigationAttachmentAllowed
        val windowLayouts=windows.values.mapNotNull { window ->
            if(onboarding.active && !onboarding.isDemo(window.id))null
            else ModelWindowLayout(window,window.geometry,window.minimized,
                window.frame.chromeParts)
        }
        val panelLayouts=panels.entries.values.filter {(!onboarding.active || onboarding.isDemo(it.owner)) && componentExposure(it.key,it.owner)!=ShellComponentExposure.NONE}
            .sortedBy {it.order}.map {entry ->ModelPanelLayout(entry,entry.size,entry.alpha,
                windows[entry.owner]?.contentAlpha?:1f,entry.popup?.anchor?:androidx.compose.ui.unit.IntRect.Zero,
                entry.popup?.viewport?:androidx.compose.ui.unit.IntSize.Zero,entry.visualProgress)}
        val changed=mutableSetOf<Any>()
        val current=windowLayouts.filter {windows[it.window.id]===it.window}
        val navigationCards=if(navAllowed)buildList<Any> {
            addAll(navigationBar.cardRecords.keys)
            if(navigationBar.hasOverflowCardSurface)add(ShellNavigationBar.OVERFLOW_CARD_KEY)
        }else emptyList()
        val drawing=passthroughDrawing
        val modelToolbar=modelPlacement.toolbarKey.takeUnless {onboarding.active && !onboarding.environmentObjectVisible}
        val systemNotifications=visibleShellNotifications()
        val liveNavigation=when {
            !navAllowed -> emptySet()
            onboarding.active -> setOf(ShellNavigationBar.KEY)+(if(onboarding.teachingPanel)setOf(ShellNavigationBar.UTILITY_GLASS_KEY,
                ShellNavigationBar.UTILITY_RAIL_KEY,ShellNavigationBar.SHORTCUTS_KEY,ShellNavigationBar.SHORTCUTS_GLASS_KEY,ShellNavigationBar.TITLE_KEY)else emptySet())+
                (if(onboarding.page.managedNavigation)setOf(ShellNavigationBar.OPERATION_KEY)else emptySet())
            else -> setOf(ShellNavigationBar.KEY,ShellNavigationBar.UTILITY_GLASS_KEY,ShellNavigationBar.UTILITY_TOOLTIP_KEY,
                ShellNavigationBar.SHORTCUTS_KEY,ShellNavigationBar.SHORTCUTS_GLASS_KEY,ShellNavigationBar.TITLE_KEY,ShellNavigationBar.OPERATION_KEY,ShellNavigationBar.UTILITY_RAIL_KEY)
        }
        val live=buildSet<Any> {
            if(onboarding.active) {
                add(FullSpaceOnboardingKey)
                add(FullOnboardingSuccessKey)
                if(onboarding.page.hasCue)add(FullOnboardingCueKey)
            }
            for(layout in panelLayouts)add(layout.entry.key)
            for(layout in current) {
                val window=layout.window
                if(window.hostContent!=null)add(contentKey(window.id))
                for(part in layout.chrome)add(chromeKey(window.id,part))
            }
            if(!onboarding.active || onboarding.managedRegionVisible) {
                if(region.active) {add(region.barKey);add(region.tooltipKey)}
                if(region.surfaceVisible(region.desktopBadgeKey))add(region.desktopBadgeKey)
                if(region.surfaceVisible(region.operationsKey))add(region.operationsKey)
            }
            if(!onboarding.active && region.surfaceVisible(region.menuKey))add(region.menuKey)
            if(!onboarding.active || managedOnboardingActive)addAll(region.emptySurfaceKeys)
            if(!onboarding.active) {
                for(card in desktopPresentation.cards)add(card.key)
                if(sideControlHint!=null)add(FullSideControlHintKey)
            }
            addAll(liveNavigation)
            addAll(navigationCards)
            if(drawing!=null)add(drawing)
            if(modelToolbar!=null)add(modelToolbar)
            for(notification in systemNotifications)add(notification.key)
        }
        mounted.keys.filter {it !in live}.forEach(::unmountPanel)
        if(!onboarding.active && sideControlHint!=null)attachments.entity(FullSideControlHintKey)?.let {panel ->
            if(mountPanel(FullSideControlHintKey,panel,owner,null))changed+=FullSideControlHintKey
            syncSideControlHint()
        }
        for(notification in systemNotifications) {
            val pose=notification.pose ?: continue
            attachments.entity(notification.key)?.let {panel ->
                if(mountPanel(notification.key,panel,owner,null))changed+=notification.key
                val scale=fittedScale(panel,notificationSize.width,notificationSize.height,ShellNotificationLayout.widthM)
                if(setPanelTransform(panel,pose.position,scale,pose.rotation))changed+=notification.key
                if(setPanelVisibility(notification.key,true))changed+=notification.key
            }
        }
        if(modelToolbar!=null)attachments.entity(modelToolbar)?.let {panel ->
            val modelToolbarSize=ModelPlacementToolbarLayout.pixelSize(modelToolbar,toolbarDensity)
            if(mountPanel(modelToolbar,panel,modelPlacement.toolbarAnchor,null))changed+=modelToolbar
            if(setPanelTransform(panel,Vector3.ZERO,fittedScale(panel,modelToolbarSize.width,modelToolbarSize.height,
                    ModelPlacementToolbarLayout.widthM(modelToolbar.locked, modelToolbar.widgetId != null))))changed+=modelToolbar
            if(setPanelVisibility(modelToolbar,true))changed+=modelToolbar
        }
        if(drawing!=null)attachments.entity(drawing)?.let {panel ->
            if(mountPanel(drawing,panel,owner,null))changed+=drawing
            val transform=checkNotNull(panel.components.get<TransformComponent>())
            val scale=fittedScale(panel,guideSize.width,guideSize.height,PassthroughGuideLayout.widthM)
            if(setPanelTransform(panel,transform.position,scale))changed+=drawing
            if(positionDrawingGuide(drawing,panel))changed+=drawing
        }
        if(navAllowed)attachments.entity(ShellNavigationBar.KEY)?.let {panel ->
            val key=ShellNavigationBar.KEY
            val navigation=navigationBar.mount(this,navigationSize.width,navigationSize.height)
            if(onboarding.active)setOnboardingAlpha(navigation,onboarding.navigationAlpha*onboarding.groupAlpha)
            if(!navigation.placed)navigation.placeInitially()
            if(mountPanel(key,panel,navigation.root,null))changed+=key
            val scale=fittedScale(panel,navigationSize.width,navigationSize.height,ShellNavigationBar.WidthMeters)
            if(setPanelTransform(panel,navigationBar.utilityPosition,scale))changed+=key
            if(setPanelVisibility(key,navigation.placed))changed+=key
            navigationCards.forEach {cardKey -> attachments.entity(cardKey)?.let {card ->
                if(mountPanel(cardKey,card,navigation.root,null))changed+=cardKey
                val transform=card.components.get<TransformComponent>()!!
                if(transform.scaleVector!=scale) {
                    transform.scaleVector=scale
                    changed+=cardKey
                }
            }}
            for((surfaceKey,position) in listOf(
                ShellNavigationBar.UTILITY_GLASS_KEY to navigationBar.utilityGlassPosition,
                ShellNavigationBar.UTILITY_RAIL_KEY to navigationBar.utilityRailPosition,
                ShellNavigationBar.UTILITY_TOOLTIP_KEY to navigationBar.utilityTooltipPosition,
                ShellNavigationBar.SHORTCUTS_GLASS_KEY to ShellNavigationBar.ShortcutGlassPosition + navigationBar.backgroundOffset,
                ShellNavigationBar.SHORTCUTS_KEY to ShellNavigationBar.ShortcutPosition + navigationBar.backgroundOffset,
            )) attachments.entity(surfaceKey)?.let {surface ->
                if(mountPanel(surfaceKey,surface,navigation.root,null))changed+=surfaceKey
                if(setPanelTransform(surface,position,scale))changed+=surfaceKey
                val shown=navigation.placed && navigationBar.revealProgress>0f &&
                    (surfaceKey!=ShellNavigationBar.UTILITY_TOOLTIP_KEY || navigationBar.utilityTooltipAlpha>0f)
                if(setPanelVisibility(surfaceKey,shown))changed+=surfaceKey
            }
            attachments.entity(ShellNavigationBar.OPERATION_KEY)?.let {menu ->
                val menuKey=ShellNavigationBar.OPERATION_KEY
                if(mountPanel(menuKey,menu,navigation.root,null))changed+=menuKey
                if(setPanelTransform(menu,navigationBar.operationPosition,scale))changed+=menuKey
                if(setPanelVisibility(menuKey,navigation.placed && navigationBar.operationProgress>0f))changed+=menuKey
            }
            syncNavigationCards()
            attachments.entity(ShellNavigationBar.TITLE_KEY)?.let {title ->
                if(mountPanel(ShellNavigationBar.TITLE_KEY,title,navigation.root,null))changed+=ShellNavigationBar.TITLE_KEY
                if(setPanelTransform(title,navigationBar.titlePosition+navigationBar.backgroundOffset,scale)) {
                    changed+=ShellNavigationBar.TITLE_KEY
                }
                syncNavigationTitle()
            }
        }
        for(layout in current) {
            val window=layout.window
            if(window.hostContent!=null && window.placed) {
                val key=contentKey(window.id)
                attachments.entity(key)?.let { panel ->
                    if(mountPanel(key,panel,window.root,window.id))changed+=key
                    if(setPanelVisibility(key,!layout.minimized))changed+=key
                    if(placeHostBody(window,panel)) {
                        changed+=key;invalidateMasks()
                    }
                }
            }
            if(layout.chrome.isEmpty())continue
            val title=ShellFrameLayout.titleRect(layout.geometry.heightM)
            for(part in layout.chrome) {
                val key=chromeKey(window.id,part)
                val partWidth=chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP
                attachments.entity(key)?.let {panel ->
                    if(mountPanel(key,panel,window.root,window.id))changed+=key
                    if(setPanelVisibility(key,window.chromeVisible))changed+=key
                    val position=Vector3(ModelWindowChrome.WIDTH_M*part.offsetDp/ModelWindowChrome.WIDTH_DP,title.centerY,ModelWindowChrome.PLANE_Z_M)
                    if(setPanelTransform(panel,position,fittedScale(panel,partWidth,chromeSize.height,
                        ModelWindowChrome.WIDTH_M*part.widthDp/ModelWindowChrome.WIDTH_DP))) {
                        changed+=key;invalidateMasks()
                    }
                    if(panelOcclusion[key]?.entity!==panel) {
                        val local=content.convertSize(Vector3(partWidth.toFloat(),chromeSize.height.toFloat(),0f),ViewCoordinateSpace.Local,owner)
                        val visual=window.chromeOcclusions.getValue(part)
                        panelOcclusion.remove(key)?.lease?.close()
                        val g=ModelGeometry(partWidth,chromeSize.height,1,abs(local.x),abs(local.y))
                        val lease=occlusion.register(key,window.id,window.id,panel,{g},
                            {panelVisible(key) && window.placed && !window.minimized && window.root.enabledInHierarchy},visual)
                        panelOcclusion[key]=PanelOcclusion(panel,visual,lease)
                    }
                }
            }
        }
        if(region.active)for(surface in region.surfaces())if(!onboarding.active || region.isEmptyKey(surface.key) || onboarding.managedRegionVisible && (surface.key==region.barKey || surface.key==region.tooltipKey || surface.key==region.desktopBadgeKey || surface.key==region.operationsKey))attachments.entity(surface.key)?.let {panel ->
            val key=surface.key
            if(mountPanel(key,panel,surface.anchor,null))changed+=key
            val size=surface.size
            if(setPanelTransform(panel,Vector3.ZERO,fittedScale(panel,size.width,size.height,surface.widthM))) {
                changed+=key;invalidateMasks()
            }
            // As with window titles, the presentation tick owns the tooltip's live visibility.
            if(key!=region.tooltipKey && setPanelVisibility(key,region.surfaceVisible(key)))changed+=key
            if(key!=region.tooltipKey && key!=region.desktopBadgeKey && panelOcclusion[key]?.entity!==panel) {
                panelOcclusion.remove(key)?.lease?.close()
                val local=content.convertSize(Vector3(size.width.toFloat(),size.height.toFloat(),0f),ViewCoordinateSpace.Local,owner)
                val geometry=ModelGeometry(size.width,size.height,1,abs(local.x),abs(local.y))
                val visual=when {
                    key==region.barKey -> region.barOcclusion
                    key==region.operationsKey -> region.operationsOcclusion
                    region.isEmptyKey(key) -> region.emptyOcclusion(key)
                    else -> region.menuOcclusion
                }
                val lease=occlusion.register(key,region.surfaceFamily(key),null,panel,{
                        region.occlusionGeometry(key, hostRasters[key]?.presentationGeometry?.let { presented ->
                            presented.copy(revision = (presented.widthPx.toLong() shl 32) or presented.heightPx.toLong())
                        } ?: geometry)
                    }, {region.surfaceVisible(key) && panelVisible(key) && hostRasters[key]?.visible == true},visual)
                panelOcclusion[key]=PanelOcclusion(panel,visual,lease)
            }
        }
        for(card in desktopPresentation.cards)attachments.entity(card.key)?.let {panel ->
            val key=card.key
            if(mountPanel(key,panel,card.anchor,null))changed+=key
            if(setPanelTransform(panel,Vector3.ZERO,fittedScale(panel,card.size.width,card.size.height,card.widthM))) {
                changed+=key;invalidateMasks()
            }
            if(setPanelVisibility(key,true))changed+=key
            if(card.interactive && panelOcclusion[key]?.entity!==card.anchor) {
                panelOcclusion.remove(key)?.lease?.close()
                val lease=occlusion.register(key,card.id,card.target,card.anchor,{card.geometry},
                    {panelVisible(key)},card.occlusion)
                panelOcclusion[key]=PanelOcclusion(card.anchor,card.occlusion,lease)
            }
        }
        // Resolve the translation attachment before locating its side controls on the real folded edge.
        val sidePanels=panelLayouts.partition {it.entry.semanticKey==WINDOW_SIDE_CONTROLS_KEY}
        val sideControlsPixelsPerMeter by lazy(::defaultPixelsPerMeter)
        for(layout in sidePanels.second+sidePanels.first) {
            val entry=layout.entry
            if(panels.entries[entry.key]!==entry)continue
            val focusGroup=entry.key as? ShellWindowFocus.Group
            if(focusGroup!=null && focusGroup !in windowFocus.shelfGroups)continue
            val parent=focusGroup?.shelfAnchor ?: if(keyboard.owns(entry.key))keyboard.root
                else entry.owner?.let {windows[it]?.root}?:owner
            val window=entry.owner?.let {windows[it]}
            if(entry.owner!=null && window==null)continue
            val panel=attachments.entity(entry.key)?:continue
            if(mountPanel(entry.key,panel,parent,entry.owner))changed+=entry.key
            if(layout.size.width<=0 || layout.size.height<=0) {
                if(setPanelVisibility(entry.key,false))changed+=entry.key
                continue
            }
            // Window chrome is a Stage control, not a child of the body's raster density.
            val meterPerPixel=if(entry.semanticKey==WINDOW_SIDE_CONTROLS_KEY) 1f/sideControlsPixelsPerMeter
                else window?.let {it.contentGeometry.widthM/it.contentGeometry.widthPx}?:.0005f
            val width=entry.widthM?: (layout.size.width*meterPerPixel)
            var baseScale=fittedScale(panel,layout.size.width,layout.size.height,width)
            var visible=entry.presented && window?.minimized!=true && window?.placed!=false && layout.alpha*layout.ownerAlpha>0f
            val height=width*layout.size.height/layout.size.width
            val parentWidth=window?.geometry?.widthM?:1.15f
            val parentHeight=window?.geometry?.heightM?:.73f
            var p=when(entry.anchor) {
                ModelPanelAnchor.LEFT -> if(focusGroup!=null)Vector3.ZERO
                    else Vector3(-parentWidth/2-width/2-.025f,0f,.015f)
                ModelPanelAnchor.RIGHT -> Vector3(parentWidth/2+width/2+.025f,0f,.015f)
                ModelPanelAnchor.TOP -> Vector3(0f,parentHeight/2+height/2+.03f,.015f)
                ModelPanelAnchor.BOTTOM -> Vector3(0f,-parentHeight/2-height/2-entry.bottomGapM,.015f)
                ModelPanelAnchor.CENTER -> Vector3(0f,0f,.025f+panels.entries.values.count {it.owner==entry.owner && it.modal && !it.retiring && it.order<entry.order}*.008f)
            }
            entry.placement?.let {place ->
                p=Vector3((place.anchor.x-.5f)*parentWidth+(.5f-place.alignment.x)*width+place.offsetPx.x*meterPerPixel,
                    (.5f-place.anchor.y)*parentHeight+(place.alignment.y-.5f)*height-place.offsetPx.y*meterPerPixel,
                    .015f+place.offsetPx.z*meterPerPixel)
            }
            var sourceRotation: com.pico.spatial.core.math.Quat?=null
            entry.popup?.let {popup ->
                val viewport=layout.popupViewport
                if(viewport.width<=0 || viewport.height<=0) {visible=false;return@let}
                val source=mounted[popup.sourceKey?:"content-${entry.owner?.raw}"]
                val guestSource=window?.takeIf {it.hostContent==null && popup.sourceKey==contentKey(it.id)}
                if(source==null && guestSource==null) {visible=false;return@let}
                var top=popup.provider.calculatePosition(layout.popupAnchor,viewport,popup.direction,layout.size)
                if(popup.clipping)top=androidx.compose.ui.unit.IntOffset(
                    top.x.coerceIn(0,(viewport.width-layout.size.width).coerceAtLeast(0)),
                    top.y.coerceIn(0,(viewport.height-layout.size.height).coerceAtLeast(0)))
                if(source==null && guestSource!=null) {
                    val g=guestSource.contentGeometry
                    p=guestSource.contentOffset+Vector3((top.x+layout.size.width/2f-viewport.width/2f)*g.widthM/viewport.width,
                        (viewport.height/2f-top.y-layout.size.height/2f)*g.heightM/viewport.height,.015f)
                    baseScale=fittedScale(panel,layout.size.width,layout.size.height,layout.size.width*g.widthM/viewport.width)
                    return@let
                }
                if(source==null) {visible=false;return@let}
                val unit=abs(content.convertSize(Vector3(1f,1f,0f),ViewCoordinateSpace.Local,owner).x)
                val local=Vector3((top.x+layout.size.width/2f-viewport.width/2f)*unit,
                    (viewport.height/2f-top.y-layout.size.height/2f)*unit,.015f)
                p=parent.convertPositionFrom(local,source)
                val a=parent.convertPositionFrom(Vector3.ZERO,source)
                val b=parent.convertPositionFrom(Vector3(layout.size.width*unit,0f,0f),source)-a
                val sourceWidth=kotlin.math.sqrt(b.x*b.x+b.y*b.y+b.z*b.z)
                baseScale=fittedScale(panel,layout.size.width,layout.size.height,sourceWidth)
                sourceRotation=source.convertRotationTo(com.pico.spatial.core.math.Quat(),parent)
            }
            val rotation=entry.placement?.rotation
            var quaternion=sourceRotation?:rotation?.toQuaternion()?:com.pico.spatial.core.math.Quat()
            if(rotation!=null) {
                val pivot=Vector3((rotation.pivot.x-.5f)*width,(.5f-rotation.pivot.y)*height,0f)
                p=p+pivot-quaternion.rotateVector(pivot)
            }
            if(window!=null && entry.semanticKey==TRANSLATION_ACCESSORY_PANEL_KEY) {
                (windowSnap.rightAnchor(window) ?: windowFocus.rightAnchor(window))?.let { anchor ->
                    val foldOffset = Vector3(.025f, 0f, .015f)
                    quaternion = anchor.rotation.times(quaternion).normalize()
                    p = anchor.position + anchor.rotation.rotateVector(foldOffset) +
                        quaternion.rotateVector(Vector3(width / 2f, 0f, 0f))
                }
            }
            if(entry.semanticKey==WINDOW_SIDE_CONTROLS_KEY && window!=null) {
                val gap=SIDE_CONTROL_GAP_DP*entry.pixelsPerDp*meterPerPixel
                val translation=panels.attachedTranslation(window.id)
                val attachment=translation?.takeIf {panelVisible(it.key)}?.let {mounted[it.key]}
                if(entry.sideControlsAnchor!==attachment) {
                    entry.sideControlsAnchor=attachment
                    hostRasters[entry.key]?.let(uiInput::retire)
                }
                if(attachment!=null) {
                    val geometry=checkNotNull(translation.occlusionGeometry)
                    quaternion=attachment.convertRotationTo(com.pico.spatial.core.math.Quat(),parent)
                    val edge=parent.convertPositionFrom(Vector3(geometry.widthM/2f,0f,0f),attachment)
                    p=edge+quaternion.rotateVector(Vector3(gap+width/2f,0f,0f))
                } else {
                    val anchor = windowSnap.rightAnchor(window) ?: windowFocus.rightAnchor(window)
                    quaternion = anchor?.rotation ?: quaternion
                    val edge = anchor?.position ?: Vector3(parentWidth/2f,0f,0f)
                    p = edge + quaternion.rotateVector(Vector3(gap+width/2f,0f,.015f))
                }
                if(translation?.attachmentResizing==true)visible=false
            }
            entry.pose?.let {pose ->p=pose.position;quaternion=pose.rotation;baseScale*=pose.scale}
            entry.resizeController?.place(p,quaternion,width,visible)
            val scale=entry.motion.initialScale+(1f-entry.motion.initialScale)*layout.visualProgress
            if(setPanelTransform(panel,p+Vector3(0f,-entry.motion.slideDp*entry.pixelsPerDp*meterPerPixel*(1f-layout.visualProgress),0f),
                baseScale*scale,quaternion)) {
                changed+=entry.key;invalidateMasks()
            }
            if(setPanelVisibility(entry.key,visible))changed+=entry.key
            val localSize=content.convertSize(Vector3(layout.size.width.toFloat(),layout.size.height.toFloat(),0f),ViewCoordinateSpace.Local,owner)
            val previousGeometry=entry.occlusionGeometry
            if(previousGeometry==null || previousGeometry.widthPx!=layout.size.width || previousGeometry.heightPx!=layout.size.height ||
                previousGeometry.widthM!=abs(localSize.x) || previousGeometry.heightM!=abs(localSize.y)) {
                invalidateMasks()
                entry.occlusionGeometry=ModelGeometry(layout.size.width,layout.size.height,(previousGeometry?.revision?:0)+1,
                    abs(localSize.x).coerceAtLeast(.0001f),abs(localSize.y).coerceAtLeast(.0001f))
            }
            if(entry.presented && focusGroup==null && componentKind(entry.key,entry.owner)!=ShellComponentKind.WINDOW_ACTIONS &&
                entry.envelope.update(checkNotNull(entry.occlusionGeometry),p,baseScale,quaternion))
                entry.owner?.let(shell::geometryChanged)
            val registration=panelOcclusion[entry.key]
            val keyboardPart=keyboard.owns(entry.key)
            val family=if(keyboardPart)keyboard.family else entry.owner?:entry.key
            if(registration?.entity!==panel || registration?.visual!==entry.occlusion || registration.family!=family) {
                registration?.lease?.close()
                val rootKey=if(keyboardPart && entry.semanticKey==ModelKeyboard.BODY)keyboard.family else entry.key
                val lease=occlusion.register(rootKey,family,entry.parentKey?:entry.owner,panel,
                    {checkNotNull(entry.occlusionGeometry)},
                    {panelVisible(entry.key) && !entry.retiring && entry.resizeController?.busy!=true && entry.alpha>.15f && entry.owner?.let {windows[it]?.let {w -> !w.minimized && w.root.enabledInHierarchy && w.contentInteractive}}!=false},entry.occlusion,
                    // Like ordinary window handles, the transparent grab plane receives effects but never casts them.
                    caster=focusGroup==null && componentKind(entry.key,entry.owner)!=ShellComponentKind.WINDOW_ACTIONS &&
                        entry.semanticKey!=ModelKeyboard.HANDLE)
                if(keyboardPart)occlusion.setPinned(family,keyboard.pinned)
                panelOcclusion[entry.key]=PanelOcclusion(panel,entry.occlusion,lease,family)
            }
        }
        if(changed.isNotEmpty()) {
            changed.forEach {hostRasters[it]?.syncPose()}
            // SDK attachment layout can update after the Stage tick. Publish sorting and ray
            // apertures against these same transforms before the frame is presented.
            ModelRenderTrace.section("ss.attachments.late_hit") {hitPlanes.tick(head.latestData?.hmdPose?.position)}
            syncDrawLeaves()
        }
        ModelRenderTrace.counter("ss.attachments.changed",changed.size.toLong())
    }
    private inline fun syncNavigationPart(key: Any, visible: Boolean, position: () -> Vector3) {
        val panel=mounted[key] ?: return
        setPanelVisibility(key,visible)
        if(!visible)return
        val transform=panel.components.get<TransformComponent>() ?: return
        val target=position()
        if(transform.position!=target)transform.position=target
    }

    private fun syncNavigationCards() {
        mounted[ShellNavigationBar.KEY]?.components?.get<TransformComponent>()?.let {transform ->
            val position=navigationBar.utilityPosition
            if(transform.position!=position)transform.position=position
        }
        val visible=panelVisible(ShellNavigationBar.KEY)
        val expandedVisual=visible && navigationBar.revealProgress>0f
        syncNavigationPart(ShellNavigationBar.UTILITY_GLASS_KEY,expandedVisual) {navigationBar.utilityGlassPosition}
        syncNavigationPart(ShellNavigationBar.UTILITY_RAIL_KEY,expandedVisual) {navigationBar.utilityRailPosition}
        syncNavigationPart(ShellNavigationBar.UTILITY_TOOLTIP_KEY,expandedVisual && navigationBar.utilityTooltipAlpha>0f) {
            navigationBar.utilityTooltipPosition
        }
        syncNavigationPart(ShellNavigationBar.SHORTCUTS_GLASS_KEY,expandedVisual) {
            ShellNavigationBar.ShortcutGlassPosition + navigationBar.backgroundOffset
        }
        syncNavigationPart(ShellNavigationBar.SHORTCUTS_KEY,expandedVisual) {
            ShellNavigationBar.ShortcutPosition + navigationBar.backgroundOffset
        }
        syncNavigationPart(ShellNavigationBar.OPERATION_KEY,expandedVisual && navigationBar.operationProgress>0f) {
            navigationBar.operationPosition
        }
        val faces=navigationBar.cardFaces
        fun positionCard(panel: Entity,pose: NavigationCardPose) {
            val transform=panel.components.get<TransformComponent>()!!
            if(transform.position!=pose.position)transform.position=pose.position
            if(transform.quaternion!=pose.rotation)transform.quaternion=pose.rotation
        }
        navigationBar.readyCards=buildSet {
            mounted.forEach { (key,panel) ->
                if(key !is NavigationCardKey)return@forEach
                val face=faces.firstOrNull {it.id==key}
                setPanelVisibility(key,visible && face!=null && face.alpha>0f)
                if(face==null)return@forEach
                positionCard(panel,face.pose)
                // Incoming cards commit their raster at zero alpha before starting the slide and fade.
                if(visible && hostRasters[key]?.contentFrameCommitted==true)add(key)
            }
        }
        navigationBar.presentedCardFaces = faces.filter { it.alpha > 0f && it.id in navigationBar.readyCards }
        val overflowKey=ShellNavigationBar.OVERFLOW_CARD_KEY
        val overflowPanel=mounted[overflowKey]
        navigationBar.overflowCardReady=visible && overflowPanel!=null && hostRasters[overflowKey]?.contentFrameCommitted==true
        if(overflowPanel!=null) {
            val feedback=navigationBar.overflowCard
            setPanelVisibility(overflowKey,visible && feedback!=null && feedback.alpha>0f)
            if(feedback!=null)positionCard(overflowPanel,feedback.pose)
        }
        val orderedFaces=buildList {
            navigationBar.presentedCardFaces.forEach {add(NavigationOcclusionFace(it.id,it.pose))}
            navigationBar.overflowCard?.takeIf {navigationBar.overflowCardReady && it.alpha>0f}?.let {
                add(NavigationOcclusionFace(overflowKey,it.pose))
            }
        }
        val root=navigationBar.presentation?.root
        val headPose=head.latestData?.hmdPose
        val eyes=if(orderedFaces.size>=2 && root!=null && headPose!=null) {
            val center=root.convertPositionFrom(headPose.position,null)
            // A single mono texture must cover both eyes; use an 80mm conservative eye baseline.
            val halfBaseline=root.convertRotationFrom(headPose.rotation,null).rotateVector(Vector3(.04f,0f,0f))
            listOf(center-halfBaseline,center,center+halfBaseline)
        } else if(orderedFaces.size>=2) listOf(navigationBar.fanEye) else emptyList()
        navigationBar.updateCardOcclusion(orderedFaces,eyes)
    }
    private fun syncNavigationTitle() {
        val key=ShellNavigationBar.TITLE_KEY
        val panel=mounted[key]?:return
        setPanelVisibility(key,navigationBar.titleAlpha>0f && panelVisible(ShellNavigationBar.KEY))
        val transform=panel.components.get<TransformComponent>()!!
        val position=navigationBar.titlePosition + navigationBar.backgroundOffset
        if(transform.position!=position)transform.position=position
    }
    private val panelMounts = LongArray(ShellComponentKind.entries.size)
    private fun mountPanel(key: Any,panel: Entity,parent: Entity,window: WindowId?): Boolean {
        var changed=false
        val newPanel=mounted[key]!==panel
        if(newPanel) {
            if(android.os.Trace.isEnabled()) {
                val role = componentKind(key,window)
                ModelRenderTrace.counter("ss.mount.$role", ++panelMounts[role.ordinal])
            }
            mounted.remove(key)?.let {old ->hostPanelOwners.remove(old);old.enabled=false;old.removeFromParent()}
            mounted[key]=panel
            changed=true
        }
        if(window==null)hostPanelOwners.remove(panel)
        else if(hostPanelOwners[panel]!=window){hostPanelOwners[panel]=window;changed=true}
        if(newPanel || mountedParents[key]!==parent) {
            parent.addChild(panel);mountedParents[key]=parent;changed=true
        }
        hostRasters[key]?.bind(panel)
        // The SDK proxy retains measurement/recording; only Stage hit planes participate in native picking.
        if(panel.selfEnabled){panel.enabled=false;changed=true}
        return changed
    }
    private fun unmountPanel(key: Any) {
        hostRasters[key]?.bind(null)
        panelVisibility.remove(key)
        mountedParents.remove(key)
        panelOcclusion.remove(key)?.lease?.close()
        mounted.remove(key)?.let {panel ->hostPanelOwners.remove(panel);panel.enabled=false;panel.removeFromParent()}
    }

    internal fun retireFocusShelf(group: ShellWindowFocus.Group) {
        panels.entries[group]?.let(panels::retire)
        unmountPanel(group)
        group.shelfAnchor.destroy()
    }
    /** Seed an independent tool from its measured attachment, including its parent's visual scale. */
    internal fun accessorySeed(id: WindowId, semanticKey: String, targetWidthPx: Int): TranslationDetachSeed? {
        if (targetWidthPx <= 0) return null
        val entry = panels.entries.values.firstOrNull {
            it.owner == id && it.semanticKey == semanticKey && !it.retiring && it.alpha > .15f
        } ?: return null
        val panel = mounted[entry.key] ?: return null
        if (entry.size.width <= 0 || entry.size.height <= 0 || !panelVisible(entry.key)) return null
        val content = content ?: return null
        val half = abs(content.convertSize(Vector3(entry.size.width.toFloat(),0f,0f),ViewCoordinateSpace.Local,owner).x)/2f
        val left = panel.convertPositionTo(Vector3(-half, 0f, 0f), owner)
        val right = panel.convertPositionTo(Vector3(half, 0f, 0f), owner)
        val delta = right - left
        val width = kotlin.math.sqrt(delta.x*delta.x + delta.y*delta.y + delta.z*delta.z)
        if (!width.isFinite() || width <= .0001f) return null
        // Keep the owner's root scale separate from the measured body size, so the standard
        // title and corner controls inherit the same scale as the source window.
        val visualScale=checkNotNull(windows[id]).shellPose().scale
        val widthPx=targetWidthPx.coerceAtLeast(640)
        val heightPx=(widthPx.toDouble()*entry.size.height/entry.size.width).toInt().coerceAtLeast(1)
        val placement=ShellPresentationMemory(
            panel.convertPositionTo(Vector3.ZERO, owner),
            panel.convertRotationTo(com.pico.spatial.core.math.Quat(), owner).toEulerAngles(),
            widthPx * visualScale / width,ShellStageReference(owner.convertPositionTo(Vector3.ZERO,null),
                owner.convertRotationTo(com.pico.spatial.core.math.Quat(),null),owner.convertScaleTo(Vector3(1f),null).x),visualScale=visualScale)
        return TranslationDetachSeed(placement,ShellPose(placement.position,placement.rotation.toQuat(),visualScale),widthPx,heightPx)
    }
    // A body commit arrives between Stage ticks. Switch only its own proxy and visible leaf
    // together, before input can use the new texture dimensions with the previous transform.
    internal fun hostGeometryCommitted(window: ModelWindow) {
        val key=contentKey(window.id)
        val panel=mounted[key]?:return
        if(placeHostBody(window,panel)) {
            hostRasters[key]?.syncPose()
            invalidateMasks()
        }
    }
    private fun placeHostBody(window: ModelWindow,panel: Entity): Boolean {
        val g=window.contentGeometry
        val scale=fittedScale(panel,g.widthPx,g.heightPx,g.widthM)
        val rasterHeight=g.widthM*g.heightPx/g.widthPx
        return setPanelTransform(panel,window.contentOffset,Vector3(scale.x,scale.y*g.heightM/rasterHeight,scale.z))
    }
    private fun fittedScale(entity: Entity,widthPx: Int,heightPx: Int,widthM: Float): Vector3 {
        val actual=abs(checkNotNull(content).convertSize(Vector3(widthPx.toFloat(),heightPx.toFloat(),0f),ViewCoordinateSpace.Local,owner).x)
        return if(actual>.00001f)Vector3(widthM/actual) else entity.components.get<TransformComponent>()!!.scaleVector
    }
    internal fun setPanelVisibility(key: Any,value: Boolean): Boolean {
        if(panelVisibility[key]==value)return false
        panelVisibility[key]=value
        return true
    }
    internal fun setPanelTransform(entity: Entity,position: Vector3,scale: Vector3,
        rotation: com.pico.spatial.core.math.Quat?=null): Boolean {
        val transform=entity.components.get<TransformComponent>()!!
        var changed=false
        if(transform.position!=position){transform.position=position;changed=true}
        if(transform.scaleVector!=scale){transform.scaleVector=scale;changed=true}
        if(rotation!=null && transform.quaternion!=rotation){transform.quaternion=rotation;changed=true}
        return changed
    }
    fun detachPanels(id: WindowId) {
        mounted.filterValues {hostPanelOwners[it]==id}.keys.forEach(::unmountPanel)
    }
    override fun close() {
        if(closed)return
        drawingPermissionRequest=null
        finishPassthroughDrawing()
        closed=true
        onboarding.stopRecenterListening()
        hardwareKeyboardView?.releaseInputFocus();hardwareKeyboardView=null
        controlHover.clear();controlHoverActive=false
        inputModeObserver.close()
        syncControllerHover()
        gestures.pause("stage_closed");handTracking.close()
        keyboard.close();textInput.close();uiInput.close();releaseButtons();cancelDrag();activate(null);ime.close()
        gazeOverlay?.close();gazeOverlay=null
        windowExit.finishAll()
        clearOnboardingSnapFeedback()
        windowSnap.close()
        windowFocus.close()
        modelPlacement.toolbarKey?.let(::unmountPanel)
        modelPlacement.close()
        notifications.close()
        lessonShell?.close();lessonShell=null
        normalShell.close()
        if(desktopPresentationState.isInitialized())desktopPresentation.close()
        if(regionState.isInitialized())region.close()
        frozenFrames.close()
        captures.clear();interactions.cancel()
        translationTools.forEach {(id,tool) ->tool.cancelInput();host.translationSessions.forgetEndpoint(id)}
        translationTools.clear()
        screenshots.values.forEach {it.close()};screenshots.clear()
        hostRasters.values.toList().forEach {it.close()};hostRasters.clear()
        mounted.values.toList().forEach {panel ->panel.enabled=false;panel.removeFromParent()}
        navigationBar.close()
        panelOcclusion.values.forEach {it.lease.close()};panelOcclusion.clear()
        mounted.clear();mountedParents.clear();hostPanelOwners.clear();panelVisibility.clear()
        panels.entries.values.forEach {it.resizeController?.close();it.resizeController=null}
        passthroughApertures.toList().forEach(::closePassthroughRegion)
        roomSensing.close()
        windows.values.toList().forEach {it.close()};windows.clear();onboarding.allDemoIds.forEach {if(it in host.registry.windows.value)host.onHostWindowDestroyed(it)};hitPlanes.close();occlusion.clear();panels.entries.clear()
        scheduler.close()
        components.close()
        binding?.close();stopEyeTracking();stopHeadTracking();backdrop?.close();backdrop=null;defaultLighting.close();keyboard.dispose();owner.destroy();resources.close();content=null
    }
    companion object {
        const val EYE_PERMISSION="com.picovr.permission.EYE_TRACKING"
        private const val EYE_SAMPLE_TIMEOUT_NS=250_000_000L
    }
}
