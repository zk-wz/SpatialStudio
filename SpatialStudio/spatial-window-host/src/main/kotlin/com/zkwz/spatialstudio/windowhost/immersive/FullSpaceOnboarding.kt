package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.pico.spatial.ui.platform.SpatialSoundEffect
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import kotlinx.coroutines.launch

internal object FullSpaceOnboardingKey
internal object FullOnboardingCueKey
internal object FullOnboardingSuccessKey
internal enum class FullOnboardingPage {
    WELCOME, RECENTER_INTRO, INPUT_INTRO, ENVIRONMENT, TASK_MENU, NAVIGATION, NAV_OPEN, NAV_APPS, NAV_ENVIRONMENT, NAV_SETTINGS, NAV_SHORTCUTS, APP_LAUNCH, NAV_MINIMIZE_ONE, NAV_MINIMIZED_INFO, NAV_MINIMIZE_MANY, NAV_RESTORE, APP_CENTER_NAV_OPEN, APP_CENTER_ENTRY, APP_CENTER_SCROLL, APP_CENTER_CATEGORY, APP_CENTER_INSTALLED, APP_CENTER_OPEN, ENV_NAV_OPEN, ENV_ENTRY, ENV_DEFAULT, ENV_PANORAMA_ENTRY, ENV_PHOTO_ENTRY, ENV_OBJECT_PLACE, ENV_OBJECT_SELECT, ENV_OBJECT_ROTATE, ENV_OBJECT_DELETE, ENV_DRAW_ENTRY, ENV_DRAW, ENV_REGION_SELECT, ENV_REGION_DELETE, ENV_SAVE, MOVE, RESIZE, SIDE_REVEAL,
    SIDE_KEYBOARD, SIDE_TRANSLATION, SIDE_SNAP, SIDE_AGGREGATE,
    SNAP_ENABLE, SNAP_EXPLAIN, SNAP_RIGHT, SNAP_TOP, SNAP_SWAP, SNAP_DETACH,
    FOCUS_ENABLE, FOCUS_EXPLAIN, FOCUS_STORE, FOCUS_SWITCH, FOCUS_RESTORE, FOCUS_DISABLE,
    CANOPY_NAV_OPEN, CANOPY_MANAGEMENT, CANOPY_MODE, CANOPY_EXPLAIN, CANOPY_ADD_FIRST, CANOPY_ADD_SECOND, CANOPY_MOVE, CANOPY_RESIZE, CANOPY_REMOVE, CANOPY_SWITCH_PANEL, CANOPY_SWITCH_EXPLAIN, CANOPY_SWITCH_SECOND, CANOPY_GESTURE_CHOICE, CANOPY_GESTURE_RIGHT, CANOPY_GESTURE_LEFT, CANOPY_GESTURE_RECORD,
    TRACK_NAV_OPEN, TRACK_MANAGEMENT, TRACK_MODE, TRACK_EXPLAIN, TRACK_ADD_FIRST, TRACK_ADD_SECOND, TRACK_ADD_THIRD, TRACK_REMOVE, TRACK_FILL, TRACK_SWITCH_PANEL, TRACK_SWITCH_EXPLAIN, TRACK_ROTATE, TRACK_SWITCH, TRACK_GESTURE_CHOICE, TRACK_GESTURE_LEFT, TRACK_GESTURE_RIGHT, TRACK_GESTURE_UP, TRACK_GESTURE_DOWN, TRACK_GESTURE_RECORD;
    val sideIndex get()=when(this) { SIDE_KEYBOARD->0;SIDE_TRANSLATION->1;SIDE_SNAP->2;SIDE_AGGREGATE->3;else->-1 }
    val navigationExplanation get()=this in NAV_APPS..NAV_SHORTCUTS || this==NAV_MINIMIZED_INFO
    val navigationWindowLesson get()=this==NAV_MINIMIZE_ONE || this==NAV_MINIMIZE_MANY
    val navigationUtilityIndex get()=if(managedManagement)NavigationPanelAction.entries.size+NavigationQuickAction.defaultPinned.indexOf(NavigationQuickAction.SPACE_MANAGEMENT) else if(this==APP_CENTER_ENTRY)0 else if(this==ENV_ENTRY)1 else if(this in NAV_APPS..NAV_SETTINGS)ordinal-NAV_APPS.ordinal else -1
    val hasCueNext get()=navigationExplanation || sideIndex>=0 || this==SNAP_EXPLAIN || this==FOCUS_EXPLAIN || this==CANOPY_EXPLAIN || this==CANOPY_SWITCH_EXPLAIN || this==CANOPY_GESTURE_RECORD || this==TRACK_EXPLAIN || this==TRACK_SWITCH_EXPLAIN || this==TRACK_GESTURE_RECORD || this in ENV_DEFAULT..ENV_PHOTO_ENTRY || this==ENV_SAVE
    val hasCue get()=this>=NAVIGATION && !managedGestureMain && this!=TRACK_FILL
    val appCenterLesson get()=this in APP_CENTER_NAV_OPEN..APP_CENTER_OPEN
    val appCenterNavigation get()=this in APP_CENTER_NAV_OPEN..APP_CENTER_ENTRY
    val environmentLesson get()=this in ENV_NAV_OPEN..ENV_SAVE
    val environmentNavigation get()=this in ENV_NAV_OPEN..ENV_ENTRY
    val environmentObjectLesson get()=this in ENV_OBJECT_SELECT..ENV_OBJECT_DELETE
    val environmentTextOnly get()=this==ENV_DRAW || this==ENV_SAVE
    val environmentStep get()=if(this in ENV_DEFAULT..ENV_SAVE)EnvironmentLessonStep.entries[ordinal-ENV_DEFAULT.ordinal]else null
    val canopyNavigation get()=this in CANOPY_NAV_OPEN..CANOPY_MODE
    val entryNavigation get()=appCenterNavigation || environmentNavigation || managedNavigation
    val navigationLesson get()=this in NAVIGATION..NAV_RESTORE || entryNavigation
    val sideLesson get()=this in SIDE_REVEAL..SIDE_AGGREGATE
    val snapLesson get()=this in SNAP_ENABLE..SNAP_DETACH
    val focusLesson get()=this in FOCUS_ENABLE..FOCUS_DISABLE
    val canopyLesson get()=this in CANOPY_NAV_OPEN..CANOPY_GESTURE_RECORD
    val canopySwitchLesson get()=this in CANOPY_SWITCH_PANEL..CANOPY_GESTURE_RECORD
    val canopyGestureMain get()=this in CANOPY_GESTURE_CHOICE..CANOPY_GESTURE_LEFT
    val trackLesson get()=this in TRACK_NAV_OPEN..TRACK_GESTURE_RECORD
    val managedLesson get()=canopyLesson || trackLesson
    val managedMode get()=if(trackLesson)ShellDesktopMode.TILED else ShellDesktopMode.CANOPY
    val managedNavigation get()=canopyNavigation || this in TRACK_NAV_OPEN..TRACK_MODE
    val managedNavOpen get()=this==CANOPY_NAV_OPEN || this==TRACK_NAV_OPEN
    val managedManagement get()=this==CANOPY_MANAGEMENT || this==TRACK_MANAGEMENT
    val managedModePage get()=this==CANOPY_MODE || this==TRACK_MODE
    val managedExplain get()=this==CANOPY_EXPLAIN || this==TRACK_EXPLAIN
    val managedRegionLesson get()=canopySwitchLesson || this in TRACK_SWITCH_PANEL..TRACK_GESTURE_RECORD
    val managedRegionOpen get()=this==CANOPY_SWITCH_PANEL || this==TRACK_SWITCH_PANEL
    val managedRegionExplain get()=this==CANOPY_SWITCH_EXPLAIN || this==TRACK_SWITCH_EXPLAIN
    val managedGestureChoice get()=this==CANOPY_GESTURE_CHOICE || this==TRACK_GESTURE_CHOICE
    val managedGestureRecord get()=this==CANOPY_GESTURE_RECORD || this==TRACK_GESTURE_RECORD
    val managedGestureMain get()=canopyGestureMain || this in TRACK_GESTURE_CHOICE..TRACK_GESTURE_DOWN
    val gestureDirection get()=when(this) {
        CANOPY_GESTURE_RIGHT,TRACK_GESTURE_RIGHT -> GestureDirection.RIGHT
        CANOPY_GESTURE_LEFT,TRACK_GESTURE_LEFT -> GestureDirection.LEFT
        TRACK_GESTURE_UP -> GestureDirection.UP
        TRACK_GESTURE_DOWN -> GestureDirection.DOWN
        else -> null
    }
    val trackAddition get()=this in TRACK_ADD_FIRST..TRACK_ADD_THIRD
    val managedRemove get()=this==CANOPY_REMOVE || this==TRACK_REMOVE
    val smallContainerLesson get()=snapLesson || focusLesson
    val movesToTarget get()=this in SNAP_RIGHT..SNAP_SWAP || this==FOCUS_STORE || this in CANOPY_ADD_FIRST..CANOPY_MOVE || trackAddition
    val pointerDown get()=this==NAV_MINIMIZED_INFO
    val pointerUp get()=managedRegionOpen || managedModePage || this in CANOPY_EXPLAIN..CANOPY_MOVE || trackAddition || managedRemove || environmentObjectLesson || navigationWindowLesson || this==NAV_RESTORE || this==MOVE || this in SNAP_EXPLAIN..SNAP_DETACH || this==FOCUS_STORE
    val pointerRight get()=managedManagement || this==APP_CENTER_CATEGORY || navigationUtilityIndex>=0 || this==APP_LAUNCH || this in FOCUS_EXPLAIN..FOCUS_RESTORE && this!=FOCUS_STORE
    val readingMillis get()=when {
        this==ENV_DRAW -> 0L
        !hasCue || navigationLesson || appCenterLesson || environmentLesson || sideIndex>=0 || smallContainerLesson || managedLesson -> 300L
        else -> 1600L
    }
    fun sharesTitle(other: FullOnboardingPage)=if(managedGestureMain || other.managedGestureMain || this==TRACK_FILL || other==TRACK_FILL)false else managedLesson && other.managedLesson && managedMode==other.managedMode && managedNavigation==other.managedNavigation || movesToTarget==other.movesToTarget &&
        (environmentLesson && other.environmentLesson && environmentNavigation==other.environmentNavigation && environmentObjectLesson==other.environmentObjectLesson || appCenterLesson && other.appCenterLesson && appCenterNavigation==other.appCenterNavigation || navigationLesson && other.navigationLesson || sideLesson && other.sideLesson || snapLesson && other.snapLesson || focusLesson && other.focusLesson)
}

internal enum class FullOnboardingCategory(val label: Int) {
    BASIC(R.string.full_onboarding_category_basic),
    OPERATION(R.string.full_onboarding_category_operation),
    MANAGEMENT(R.string.full_onboarding_category_management)
}

internal enum class FullOnboardingTask(val id: String, val label: Int, val category: FullOnboardingCategory, val start: FullOnboardingPage) {
    NAVIGATION("navigation", R.string.full_onboarding_task_navigation, FullOnboardingCategory.BASIC, FullOnboardingPage.NAVIGATION),
    WINDOW_USE("window-use", R.string.full_onboarding_task_window, FullOnboardingCategory.BASIC, FullOnboardingPage.MOVE),
    APP_USE("app-use", R.string.full_onboarding_task_app_use, FullOnboardingCategory.BASIC,FullOnboardingPage.APP_CENTER_NAV_OPEN),
    ENVIRONMENT_CONFIGURATION("environment-configuration", R.string.full_onboarding_task_environment_configuration, FullOnboardingCategory.BASIC,FullOnboardingPage.ENV_NAV_OPEN),
    SNAP("snap", R.string.full_onboarding_task_snap, FullOnboardingCategory.OPERATION, FullOnboardingPage.SNAP_ENABLE),
    FOCUS("focus", R.string.full_onboarding_task_focus, FullOnboardingCategory.OPERATION, FullOnboardingPage.FOCUS_ENABLE),
    CANOPY("canopy", R.string.full_onboarding_task_canopy, FullOnboardingCategory.MANAGEMENT,FullOnboardingPage.CANOPY_NAV_OPEN),
    TRACKS("tracks", R.string.full_onboarding_task_tracks, FullOnboardingCategory.MANAGEMENT,FullOnboardingPage.TRACK_NAV_OPEN)
}

/** One display clock owns page changes, first frames and world-space relocation. */
internal class FullSpaceOnboarding(private val scene: ImmersiveScene, enabled: Boolean) {
    companion object {
        val Width = 720.dp
        val Height = 520.dp
        const val WidthMeters = .72f
        val CueWidth = 390.dp
        val CueHeight = 210.dp
        const val CueWidthMeters = .39f
        const val CueHeightMeters = .21f
        val SuccessSize = 180.dp
        const val SuccessWidthMeters = .24f
        private const val CueFadeMillis = 500L
        private const val ControlReadingMillis = 250L
        private const val ControlFadeMillis = 350L
        private const val TaskEntryOutMillis=180L
        private const val TaskEntryInMillis=260L
        private const val TaskEntryReadingMillis=120L
        private const val TaskEntryCueFadeMillis=220L
        private const val TaskEntryControlReadingMillis=100L
        private const val TaskEntryControlFadeMillis=180L
        const val PointerFlowFrames = 42
        private const val PointerFrameNanos = 40_000_000L
        private val CompletionEasing=CubicBezierEasing(.18f,.76f,.22f,1f)
        const val NavigationTitleOffset = .52f
        const val NavigationLessonScale = .78f
        private val CenterOffset = Vector3(0f, 0f, -1.65f)
        // Observed in the system guide on Swan OS 6.3.0; independent of ordinary head tracking.
        private const val SystemRecenterComplete = "worldspace.intent.action.RECENTER_COMPLETE"
    }
    private enum class Phase { WAITING, ENTERING, VISIBLE, SETTLING_RESULT, COMPLETING, PAGE_OUT, PAGE_WAIT, PAGE_IN, RECENTER_OUT, RECENTER_MOVE, RECENTER_IN, EXITING }

    var active by mutableStateOf(enabled)
        private set
    var page by mutableStateOf(FullOnboardingPage.WELCOME)
        private set
    private var phase by mutableStateOf(Phase.WAITING)
    private var pendingPage: FullOnboardingPage? = null
    var activeTask by mutableStateOf<FullOnboardingTask?>(null)
        private set
    private var enteringTaskPage=false
    private var manualReplay=false
    private var pendingTask: FullOnboardingTask? = null
    val completedTasks get() = scene.host.workspace.completedOnboardingTasks
    val recentering get()=phase in Phase.RECENTER_OUT..Phase.RECENTER_IN
    val leavingChapter get() = activeTask!=null && phase==Phase.PAGE_OUT && pendingPage==FullOnboardingPage.TASK_MENU
    var pageRevision by mutableIntStateOf(0)
        private set
    private var committedRevision = -1
    private var lastFrameRequestNanos:Long?=null
    val controlsReady get() = phase == Phase.VISIBLE
    var actionsAlpha by mutableFloatStateOf(0f)
        private set
    var demoId by mutableStateOf<WindowId?>(null)
        private set
    /** Panel glass and all icon leaves follow the latter part of the same physical reveal. */
    fun navigationPanelRevealProgress(progress: Float): Float =
        if(active && page.navigationLesson)((progress-.72f)/.28f).coerceIn(0f,1f) else progress
    var snapRightId by mutableStateOf<WindowId?>(null)
        private set
    var snapTopId by mutableStateOf<WindowId?>(null)
        private set
    private var navPracticeIds by mutableStateOf<List<WindowId>>(emptyList())
    private var navMinimizeIndex by mutableIntStateOf(0)
    private var appCenterFileId by mutableStateOf<WindowId?>(null)
    val openedFileId get()=appCenterFileId
    val demoIds get()=listOfNotNull(demoId,snapRightId,snapTopId,appCenterFileId)+navPracticeIds+managedPracticeIds+canopySeedIds.keys+trackSeedIds.keys
    internal data class AppCenterTarget(val key:Any,val bounds:Rect)
    private val appCenterTargets=mutableStateMapOf<AppCenterLessonStep,AppCenterTarget>()
    private var appCenterScrollDirection by mutableStateOf<LessonScrollDirection?>(null)
    val appCenterStep get()=when(page) {
        FullOnboardingPage.APP_CENTER_SCROLL -> AppCenterLessonStep.SCROLL
        FullOnboardingPage.APP_CENTER_CATEGORY -> AppCenterLessonStep.CATEGORY
        FullOnboardingPage.APP_CENTER_INSTALLED -> AppCenterLessonStep.INSTALLED
        FullOnboardingPage.APP_CENTER_OPEN -> AppCenterLessonStep.OPEN
        else -> null
    }
    fun appCenterTarget()=appCenterStep?.let(appCenterTargets::get)
    val appCenterLesson:AppCenterOnboarding=object:AppCenterOnboarding {
        override val step get()=appCenterStep
        override val ready get()=lessonReady && appCenterStep!=null && appCenterFileId==null
        override fun recordTarget(step:AppCenterLessonStep,rasterKey:Any,bounds:Rect) {
            appCenterTargets[step]=AppCenterTarget(rasterKey,bounds)
        }
        override fun clearTarget(step:AppCenterLessonStep,rasterKey:Any) {
            if(appCenterTargets[step]?.key==rasterKey)appCenterTargets.remove(step)
        }
        override fun reportScrollDirection(direction:LessonScrollDirection?) {appCenterScrollDirection=direction}
        override fun scrolled() {if(ready && step==AppCenterLessonStep.SCROLL)completeStep(FullOnboardingPage.APP_CENTER_CATEGORY)}
        override fun categorySelected() {if(ready && step==AppCenterLessonStep.CATEGORY)completeStep(FullOnboardingPage.APP_CENTER_INSTALLED)}
        override fun installedSelected() {if(ready && step==AppCenterLessonStep.INSTALLED)completeStep(FullOnboardingPage.APP_CENTER_OPEN)}
        override fun openFiles(title:String) {
            if(ready && step==AppCenterLessonStep.OPEN)appCenterFileId=scene.host.openFileManager(title=title,onboardingOwned=true)
        }
    }
    val appCenterEntryEnabled get()=active && page==FullOnboardingPage.APP_CENTER_ENTRY && demoId==null && lessonReady
    fun openAppCenterLesson() {
        if(appCenterEntryEnabled)demoId=scene.host.openImmersiveAppCenter(onboardingOwned=true)
    }
    fun appCenterRasterEnabled(key:Any,owner:WindowId):Boolean {
        if(!active || !page.appCenterLesson || owner!=demoId || appCenterFileId!=null)return false
        return when(appCenterStep) {
            AppCenterLessonStep.SCROLL -> key==scene.contentKey(owner) && lessonReady
            AppCenterLessonStep.CATEGORY -> key==appCenterTargets[AppCenterLessonStep.CATEGORY]?.key && lessonReady || key==scene.contentKey(owner) && controlsReady
            AppCenterLessonStep.INSTALLED,AppCenterLessonStep.OPEN -> key==scene.contentKey(owner) && controlsReady
            else -> false
        }
    }

    internal data class EnvironmentTarget(val key:Any,val bounds:Rect,val unclippedBounds:Rect)
    private val environmentTargets=mutableStateMapOf<EnvironmentLessonStep,EnvironmentTarget>()
    private val environmentViewports=mutableStateMapOf<Any,Rect>()
    var scrollDirection by mutableStateOf<LessonScrollDirection?>(null)
        private set
    fun syncScrollGuide() {
        val target=environmentTarget()
        val requested=when {
            page.environmentStep!=null && target!=null && (target.bounds.width<=0f || target.bounds.height<=0f) -> {
                val viewport=environmentViewports[target.key]
                when {
                    viewport==null -> null
                    target.unclippedBounds.center.y<viewport.center.y -> LessonScrollDirection.UP
                    else -> LessonScrollDirection.DOWN
                }
            }
            page==FullOnboardingPage.APP_CENTER_OPEN && appCenterTarget()?.bounds?.let {it.width>0f && it.height>0f}!=true -> appCenterScrollDirection
            else -> null
        }
        if(scrollDirection==requested)return
        scrollDirection=requested
        // The scroll prompt is a distinct real cue frame, not completion of the hidden target.
        cueRevision++;readingElapsed=0L;cueRevealElapsed=0L;cueAlpha=0f;cueReady=false
        lessonControlReveal=0f;cueActionBounds=null;pointerElapsed=0L;pointerFrame=0
    }
    private var environmentSession=false
    private var regionBaseline=emptySet<Long>()
    private var lessonRegionId:Long?=null
    val environmentEntryEnabled get()=active && page==FullOnboardingPage.ENV_ENTRY && demoId==null && lessonReady
    val tutorialUtilityIndex get()=when {
        appCenterEntryEnabled -> 0
        environmentEntryEnabled -> 1
        managedManagementInput -> page.navigationUtilityIndex
        else -> -1
    }
    fun openEnvironmentLesson() {
        if(environmentEntryEnabled)demoId=scene.host.openImmersiveModelPlacement(onboardingOwned=true)
    }
    fun environmentTarget()=page.environmentStep?.let(environmentTargets::get)
    val environmentLesson:EnvironmentOnboarding=object:EnvironmentOnboarding {
        override val step get()=page.environmentStep
        override val ready get()=lessonReady && step!=null
        override fun recordTarget(step:EnvironmentLessonStep,rasterKey:Any,bounds:Rect,unclippedBounds:Rect) {
            environmentTargets[step]=EnvironmentTarget(rasterKey,bounds,unclippedBounds)
        }
        override fun recordViewport(rasterKey:Any,bounds:Rect) {environmentViewports[rasterKey]=bounds}
        override fun clearViewport(rasterKey:Any) {environmentViewports.remove(rasterKey)}
        override fun clearTarget(step:EnvironmentLessonStep,rasterKey:Any) {
            if(environmentTargets[step]?.key==rasterKey)environmentTargets.remove(step)
        }
        override fun ownsRegion(id:Long)=id !in regionBaseline

    }
    var drawingInstructionPose:ShellPose?=null
        private set
    private fun drawingInstructionAt(head:com.pico.spatial.tracking.hmd.HMDPose):ShellPose =
        anchorAt(head).compose(ShellPose(Vector3(0f,.32f,0f)))
    fun environmentDrawingStarted() {
        if(active && page==FullOnboardingPage.ENV_DRAW_ENTRY) {
            drawingInstructionPose=scene.placementPose()?.let(::drawingInstructionAt)
            advanceWithoutCheck(FullOnboardingPage.ENV_DRAW)
        }
    }
    fun environmentRasterEnabled(key:Any,owner:WindowId)=active && page.environmentLesson && !page.environmentNavigation &&
        owner==demoId && key==scene.contentKey(owner) && controlsReady && scene.passthroughDrawing==null
    val environmentObjectInput get()=active && page in FullOnboardingPage.ENV_OBJECT_PLACE..FullOnboardingPage.ENV_OBJECT_DELETE &&
        scene.modelPlacement.lessonPose()!=null
    val environmentTurnInput get()=active && page==FullOnboardingPage.ENV_OBJECT_ROTATE && lessonReady
    val environmentDeleteInput get()=active && page==FullOnboardingPage.ENV_OBJECT_DELETE && lessonReady
    val environmentDrawingInput get()=active && page==FullOnboardingPage.ENV_DRAW_ENTRY && lessonReady
    val environmentObjectVisible get()=active && page in FullOnboardingPage.ENV_OBJECT_PLACE..FullOnboardingPage.ENV_SAVE && scene.passthroughDrawing==null
    private val drawingUiMotion=ShellScalarMotion(1f)
    val environmentDrawingUiAlpha get()=drawingUiMotion.value.coerceIn(0f,1f)
    fun captureEnvironmentLesson() {
        environmentSession=true
        regionBaseline=scene.environmentRegionIds()
        lessonRegionId=null
    }
    private fun releaseEnvironmentLesson() {
        if(!environmentSession)return
        environmentSession=false
        scene.clearEnvironmentOnboarding(regionBaseline)
        environmentTargets.clear();environmentViewports.clear();scrollDirection=null
        regionBaseline=emptySet()
        lessonRegionId=null
        drawingInstructionPose=null
    }
    fun observeEnvironmentLesson() {
        if(!page.environmentLesson || page.environmentNavigation)return
        if(page==FullOnboardingPage.ENV_DRAW) {
            if(controlsReady && scene.passthroughDrawing==null) {
                lessonRegionId=scene.passthroughRegionUpdates.value.entries.firstOrNull {it.id !in regionBaseline}?.id
                if(lessonRegionId!=null)completeStep(FullOnboardingPage.ENV_REGION_SELECT)
                else advanceWithoutCheck(FullOnboardingPage.ENV_DRAW_ENTRY)
            }
            return
        }
        // Its delete button disappears as soon as removal begins; wait for the real
        // aperture to retire rather than requiring its now-absent cue target.
        if(page==FullOnboardingPage.ENV_REGION_DELETE) {
            if(controlsReady && lessonRegionId?.let {it !in scene.environmentRegionIds()}==true)
                completeStep(FullOnboardingPage.ENV_SAVE)
            return
        }
        if(page==FullOnboardingPage.ENV_OBJECT_DELETE) {
            if(controlsReady && scene.modelPlacement.lessonDeletedPose!=null)
                completeStep(FullOnboardingPage.ENV_DRAW_ENTRY)
            return
        }
        if(!lessonReady)return
        when(page) {
            FullOnboardingPage.ENV_REGION_SELECT -> if(lessonRegionId!=null && scene.passthroughRegionUpdates.value.selectedId==lessonRegionId)
                completeStep(FullOnboardingPage.ENV_REGION_DELETE)
            FullOnboardingPage.ENV_OBJECT_PLACE -> if(scene.modelPlacement.lessonPose()!=null)completeStep(FullOnboardingPage.ENV_OBJECT_SELECT)
            FullOnboardingPage.ENV_OBJECT_SELECT -> if(scene.modelPlacement.lessonSelected && !scene.modelPlacement.hasGrab)completeStep(FullOnboardingPage.ENV_OBJECT_ROTATE)
            FullOnboardingPage.ENV_OBJECT_ROTATE -> if(scene.modelPlacement.lessonTurned)completeStep(FullOnboardingPage.ENV_OBJECT_DELETE)
            else -> Unit
        }
    }
    val minimizeTargetId get()=when(page) {
        FullOnboardingPage.NAV_MINIMIZE_ONE -> demoId
        FullOnboardingPage.NAV_MINIMIZE_MANY -> navPracticeIds.getOrNull(navMinimizeIndex)
        else -> null
    }
    fun canMinimizeDemo(id: WindowId)=active && id==minimizeTargetId && lessonReady && scene.windows[id]?.minimized==false && !scene.windowExit.running(id)
    // Passive card targeting is shared with the regular fan; only the action has a lesson gate.
    fun canPreviewNavigationCard(id: WindowId)=teachingNavigation && isDemo(id)
    fun canRestoreDemo(id: WindowId)=active && page==FullOnboardingPage.NAV_RESTORE && id==demoId && (lessonReady || scene.navigationBar.extracting==id) && scene.windows[id]?.minimized==true
    fun forceMinimizeChrome(id: WindowId)=active && id==minimizeTargetId && currentTargetAlpha>0f
    private var managedPracticeIds by mutableStateOf<List<WindowId>>(emptyList())
    private var canopySeedIds by mutableStateOf<Map<WindowId,ShellCanopyWorkspace>>(emptyMap())
    private data class ManagedNavigation(val mode:ShellDesktopMode,val canopy:ShellCanopyWorkspace,
        val row:ShellWorkspaceId?,val selection:WindowId?,val skipped:Boolean)
    private var pendingManagedNavigation by mutableStateOf<ManagedNavigation?>(null)
    private var managedSwitchPanelOpened by mutableStateOf(false)
    private var managedBarBounds:Rect?=null
    private val managedDirectionBounds=mutableMapOf<ShellOperation,Rect>()
    private var managedRecordBounds:Rect?=null
    fun recordManagedBarBounds(bounds:Rect) {managedBarBounds=bounds}
    fun recordManagedDirectionBounds(op:ShellOperation,bounds:Rect) {managedDirectionBounds[op]=bounds}
    fun recordManagedRecordBounds(bounds:Rect) {managedRecordBounds=bounds}
    private fun operationForPage(page:FullOnboardingPage)=when(page) {
        FullOnboardingPage.CANOPY_SWITCH_SECOND -> ShellOperation.ROTATE_RIGHT
        FullOnboardingPage.TRACK_ROTATE -> ShellOperation.ROTATE_LEFT
        FullOnboardingPage.TRACK_SWITCH -> ShellOperation.MOVE_DOWN
        else -> null
    }
    fun managedRegionBounds(page:FullOnboardingPage)=when {
        page.managedRegionOpen -> managedBarBounds
        page.managedGestureRecord -> managedRecordBounds
        else -> operationForPage(page)?.let(managedDirectionBounds::get)
    }
    val managedRegionVisible get()=active && page.managedRegionLesson
    val managedBarInput get()=page.managedRegionOpen && lessonReady && !managedSwitchPanelOpened
    private val canopySeedsReady get()=canopySeedIds.size==4 && canopySeedIds.all {(id,workspace) ->
        scene.shell.desktop.state.value.membership[id]==ShellMembership.Canopy(workspace)}
    val managedDirectionInput get()=operationForPage(page)!=null && lessonReady && pendingManagedNavigation==null &&
        (if(page.canopyLesson)canopySeedsReady else trackFillReady)
    fun managedOperationInput(operation:ShellOperation)=managedDirectionInput && operation==operationForPage(page)
    val managedGestureInput get()=page.gestureDirection!=null && lessonReady && pendingManagedNavigation==null
    fun managedSeedHidden(id:WindowId)=(id in canopySeedIds || id in trackSeedIds) && id !in scene.shell.desktop.state.value.membership
    fun openManagedSwitchPanel() {
        if(!managedBarInput)return
        scene.region.togglePage(ShellRegionPage.OPERATIONS)
        managedSwitchPanelOpened=true
    }
    private fun seedCanopyWorkspaces() {
        val shell=scene.shell
        if(shell.transitions.preparing || shell.canopySlideActive)return
        val existing=canopySeedIds.entries.firstOrNull {it.key !in shell.desktop.state.value.membership}
        if(existing!=null) {
            val window=scene.windows[existing.key]?.takeIf {it.placed} ?: return
            val result=shell.request(ShellDesktopCommand.Join(listOf(window.id),
                ShellDestination.Canopy(workspace=existing.value),keepViewport=true))
            if(result is ShellCommandResult.Preview)shell.applyPreview()
        } else if(canopySeedIds.size<4) {
            val workspace=if(canopySeedIds.size<2)ShellCanopyWorkspace.SECOND else ShellCanopyWorkspace.THIRD
            val kind=if(workspace==ShellCanopyWorkspace.SECOND)OnboardingDemoKind.CANOPY_DESKTOP_TWO else OnboardingDemoKind.CANOPY_DESKTOP_THREE
            canopySeedIds=canopySeedIds+(scene.host.openOnboardingDemo(kind) to workspace)
        }
    }
    private fun requestManagedNavigation(action:DesktopAction,skipped:Boolean=false) {
        val result=scene.shell.request(ShellDesktopCommand.Navigate(action))
        if(result is ShellCommandResult.Accepted) {
            val state=result.plan?.topology ?: scene.shell.desktop.state.value
            pendingManagedNavigation=ManagedNavigation(state.mode,state.activeCanopy,state.activeRow,state.selected,skipped)
        }
    }
    fun clickManagedOperation(operation:ShellOperation) {
        if(!managedOperationInput(operation))return
        val action=if(page.canopyLesson)DesktopAction.NEXT_CONTEXT else operation.action
        requestManagedNavigation(action)
    }
    fun managedGestureRecognized(direction:GestureDirection) {
        if(!managedGestureInput || direction!=page.gestureDirection)return
        direction.navigationAction(page.managedMode)?.let {requestManagedNavigation(it)}
    }
    fun chooseManagedGesture(learn:Boolean) {
        if(!page.managedGestureChoice || !showGuideInput)return
        if(learn)advanceWithoutCheck(FullOnboardingPage.entries[page.ordinal+1]) else completeChapter()
    }
    fun skipManagedGesture() {
        if(!managedGestureInput)return
        val direction=page.gestureDirection ?: return
        // Prepare the opposite gesture's valid start, not a fabricated recognition.
        if(page==FullOnboardingPage.CANOPY_GESTURE_RIGHT || page==FullOnboardingPage.TRACK_GESTURE_LEFT ||
            page==FullOnboardingPage.TRACK_GESTURE_UP)
            direction.navigationAction(page.managedMode)?.let {requestManagedNavigation(it,skipped=true)}
        else advanceWithoutCheck(FullOnboardingPage.entries[page.ordinal+1])
    }
    private fun observeManagedSwitch() {
        if(page.canopyLesson && !canopySeedsReady && (!page.managedRegionOpen || managedSwitchPanelOpened))seedCanopyWorkspaces()
        if(page.managedRegionOpen && managedSwitchPanelOpened && scene.region.operationsReveal==1f &&
            scene.hostRasters[scene.region.operationsKey]?.framePrepared==true)
            completeStep(FullOnboardingPage.entries[page.ordinal+1])
        val expected=pendingManagedNavigation ?: return
        val shell=scene.shell
        if(shell.transitions.preparing || shell.canopySlideActive || scene.scheduler.rowMoving || scene.scheduler.trackState()!=null)return
        val state=shell.desktop.state.value
        val matched=if(expected.mode==ShellDesktopMode.CANOPY)state.activeCanopy==expected.canopy
            else state.activeRow==expected.row && state.selected==expected.selection
        if(!matched) {
            if(shell.transitions.phase==ShellTransitionPhase.FAILED)pendingManagedNavigation=null
            return
        }
        pendingManagedNavigation=null
        val next=FullOnboardingPage.entries[page.ordinal+1]
        if(expected.skipped)advanceWithoutCheck(next) else completeStep(next)
    }

    private var trackBaseRow:ShellWorkspaceId?=null
    private var trackJoinIntent:ShellDestination?=null
    var trackJoinTarget:ShellLandingTarget?=null;private set
    private var trackSeedIds by mutableStateOf<Map<WindowId,Int>>(emptyMap())
    private var trackSeedGroup=0
    private var trackFillReady by mutableStateOf(false)
    var trackPreparedCount by mutableIntStateOf(0);private set
    private fun seedTrackWorkspaces() {
        val shell=scene.shell
        if(shell.transitions.preparing)return
        val state=shell.desktop.state.value
        trackPreparedCount=state.membership.size
        val base=trackBaseRow ?: return
        val groups = listOf(base to 2, base to 1, state.rows.first().id to 5, state.rows.last().id to 5)
        if(trackSeedGroup>=groups.size) {
            if(state.rows.all {it.columns.size==5} &&
                demoIds.none {id->scene.windows[id]?.let {scene.scheduler.moving(it.poseTarget)}==true}) {
                val focus=state.rows.first {it.id==base}.columns[2].slot.id
                shell.request(ShellDesktopCommand.Select(focus))
                trackFillReady=true
                advanceWithoutCheck(FullOnboardingPage.TRACK_SWITCH_PANEL)
            }
            return
        }
        val (track, count) = groups[trackSeedGroup]
        val group=trackSeedIds.filterValues {it==trackSeedGroup}.keys.toList()
        if(group.isNotEmpty() && group.all {it in state.membership}) {trackSeedGroup++;return}
        if(group.size<count) {
            if(group.lastOrNull()?.let {scene.windows[it]?.placed!=true}==true)return
            val title=scene.activity.getString(R.string.full_onboarding_tracks_demo_title,track.raw.toInt(),if(trackSeedGroup==1)5 else group.size+1)
            trackSeedIds=trackSeedIds+(scene.host.openOnboardingDemo(OnboardingDemoKind.TRACK_DEMO,title) to trackSeedGroup)
            return
        }
        if(group.any {scene.windows[it]?.placed!=true})return
        val destination=ShellDestination.Workspace(track,index=if(trackSeedGroup==0)0 else Int.MAX_VALUE)
        val result=shell.request(ShellDesktopCommand.Join(group,destination,keepViewport=true))
        if(result is ShellCommandResult.Preview)shell.applyPreview()
    }
    fun trackJoinDestination(id:WindowId,candidate:ShellDestination?,body:ShellPose):ShellDestination? {
        if(!page.trackAddition || id!=managedPracticeId || !lessonReady || candidate!=trackJoinIntent)return null
        val target=trackJoinTarget ?: return null
        val relative=target.pose.relative(body).position
        return trackJoinIntent.takeIf {kotlin.math.abs(relative.x)<=target.widthM*.55f &&
            kotlin.math.abs(relative.y)<=target.heightM*.55f}
    }
    private fun observeTracks() {
        if(page==FullOnboardingPage.TRACK_FILL) {
            if(!trackFillReady)seedTrackWorkspaces()
            return
        }
        if(page.managedRegionLesson) {observeManagedSwitch();return}
        val id=managedPracticeId ?: return
        val window=scene.windows[id]?.takeIf {it.placed} ?: return
        val shell=scene.shell
        val plan=shell.currentPlan ?: return
        val state=plan.topology
        if(trackBaseRow==null)trackBaseRow=state.activeRow
        val base=trackBaseRow ?: return
        if(page.trackAddition && trackJoinTarget==null) {
            val destination=when(page) {
                FullOnboardingPage.TRACK_ADD_FIRST -> ShellDestination.Workspace(base,0)
                FullOnboardingPage.TRACK_ADD_SECOND -> ShellDestination.Workspace(base,1)
                else -> ShellDestination.Workspace(state.rows.first().id)
            }
            val predicted=shell.controller.lessonTiledJoinPlan(id,destination,plan) ?: return
            trackJoinTarget=shellDesktopLandingTarget(predicted,id,window.pixelsPerMeter)?.copy(cornerRadiusM=window.previewCornerRadiusM)
            trackJoinIntent=destination
        }
        if(!controlsReady || shell.transitions.preparing || scene.modelDragActive)return
        val owner=state.membership[id] as? ShellMembership.Tiled
        val row=owner?.let {state.rows.firstOrNull {row->row.id==it.workspace}}
        val column=row?.columns?.indexOfFirst {it.slot.id==id}
        val correct=when(page) {
            FullOnboardingPage.TRACK_ADD_FIRST -> owner?.workspace==base && column==0
            FullOnboardingPage.TRACK_ADD_SECOND -> owner?.workspace==base && column==1
            FullOnboardingPage.TRACK_ADD_THIRD -> owner!=null && state.topology.rowPositions[owner.workspace]==
                state.topology.rowPositions.getValue(base)-1 && column==0
            FullOnboardingPage.TRACK_REMOVE -> owner==null
            else -> false
        }
        if(correct)completeStep(FullOnboardingPage.entries[page.ordinal+1])
    }
    private var managedStarting by mutableStateOf(false)
    private var managedModeRequested=false
    var canopyTarget by mutableStateOf<OnboardingCanopyTarget?>(null)
        private set
    private var canopyResizeBaseline: ShellContentSize?=null
    private var managedModeBounds: Rect?=null
    fun recordManagedModeBounds(bounds: Rect) {managedModeBounds=bounds}
    fun managedModeBounds()=managedModeBounds
    val managedModeInput get()=page.managedModePage && lessonReady && !managedStarting
    val managedManagementInput get()=page.managedManagement && lessonReady
    val managedPracticeId get()=when(page) {
        FullOnboardingPage.CANOPY_ADD_FIRST,FullOnboardingPage.TRACK_ADD_FIRST -> managedPracticeIds.getOrNull(0)
        FullOnboardingPage.CANOPY_ADD_SECOND,FullOnboardingPage.TRACK_ADD_SECOND -> managedPracticeIds.getOrNull(1)
        FullOnboardingPage.TRACK_ADD_THIRD,FullOnboardingPage.TRACK_REMOVE -> managedPracticeIds.getOrNull(2)
        FullOnboardingPage.CANOPY_MOVE,FullOnboardingPage.CANOPY_RESIZE,FullOnboardingPage.CANOPY_REMOVE -> managedPracticeIds.firstOrNull()
        else -> null
    }
    fun openManagedManagement() {
        if(!managedManagementInput)return
        scene.navigationBar.openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
        completeStep(FullOnboardingPage.entries[page.ordinal+1])
    }
    fun enterManagedLesson() {
        if(!managedModeInput)return
        scene.beginManagedOnboarding(page.managedMode)
        if(!scene.managedOnboardingActive)return
        managedStarting=true
        scene.hideOnboardingNavigation()
    }
    fun canopyJoinDestination(id:WindowId,candidate:ShellDestination?):ShellDestination? {
        if(id!=managedPracticeId || !lessonReady)return null
        val target=canopyTarget ?: return null
        val centre=(candidate as? ShellDestination.Canopy)?.center ?: return null
        return if(page in FullOnboardingPage.CANOPY_ADD_FIRST..FullOnboardingPage.CANOPY_ADD_SECOND && target.nearCentre(centre))
            ShellDestination.Canopy(target.centre) else null
    }
    fun canopyMoveTarget(id:WindowId,x:Double,y:Double):ShellCanopyMember? =
        canopyTarget?.member?.takeIf {page==FullOnboardingPage.CANOPY_MOVE && id==managedPracticeId &&
            canopyTarget?.nearOrigin(x,y)==true}
    fun canopyMoveCommitAllowed(id:WindowId,plan:ShellDesktopPlan?,x:Double,y:Double) =
        page==FullOnboardingPage.CANOPY_MOVE && id==managedPracticeId &&
            canopyTarget?.nearOrigin(x,y)==true && canopyTarget?.matches(plan?.topology?.canopy?.firstOrNull {it.id==id})==true
    fun canRemoveManaged(id:WindowId)=page.managedRemove && id==managedPracticeId && lessonReady
    fun observeManagedLesson() {
        if(!page.managedLesson || !scene.managedOnboardingActive)return
        val shell=scene.shell
        if(page.managedModePage && managedStarting) {
            if(!managedModeRequested) {
                val result=shell.request(ShellDesktopCommand.SwitchMode(page.managedMode))
                if(result is ShellCommandResult.Preview && shell.applyPreview() is ShellCommandResult.Accepted)
                    managedModeRequested=true
            }
            if(managedModeRequested && shell.desktop.state.value.mode==page.managedMode && !shell.transitions.preparing) {
                completeStep(FullOnboardingPage.entries[page.ordinal+1])
            } else if(managedModeRequested && shell.transitions.phase==ShellTransitionPhase.FAILED)managedModeRequested=false
            return
        }
        if(page.trackLesson) {observeTracks();return}
        if(page.canopySwitchLesson) {observeManagedSwitch();return}
        val id=managedPracticeId ?: return
        val window=scene.windows[id]?.takeIf {it.placed} ?: return
        val plan=shell.currentPlan ?: return
        val members=plan.topology.activeCanopyMembers
        val slot=members.firstOrNull {it.id==id}
        if(canopyTarget==null)when(page) {
            FullOnboardingPage.CANOPY_ADD_FIRST,FullOnboardingPage.CANOPY_ADD_SECOND -> {
                val fact=shell.facts(id) ?: return
                canopyTarget=onboardingCanopyJoinTarget(ShellCanopyLayout.member(id,fact),members,right=true)
            }
            FullOnboardingPage.CANOPY_MOVE -> if(slot!=null)canopyTarget=onboardingCanopyMoveTarget(slot,members)
            else -> Unit
        }
        if(!controlsReady || shell.transitions.preparing || scene.modelDragActive)return
        when(page) {
            FullOnboardingPage.CANOPY_ADD_FIRST,FullOnboardingPage.CANOPY_ADD_SECOND,FullOnboardingPage.CANOPY_MOVE ->
                if(canopyTarget?.matches(slot)==true)completeStep(FullOnboardingPage.entries[page.ordinal+1])
            FullOnboardingPage.CANOPY_RESIZE -> {
                val size=window.committedPresentationSize ?: return
                val baseline=canopyResizeBaseline
                if(baseline==null)canopyResizeBaseline=size
                else if(!shell.spanEditActive && window.resizePhase==ModelResizeMotion.Phase.IDLE && size!=baseline)
                    completeStep(FullOnboardingPage.CANOPY_REMOVE)
            }
            FullOnboardingPage.CANOPY_REMOVE -> if(slot==null)completeStep(FullOnboardingPage.CANOPY_SWITCH_PANEL)
            else -> Unit
        }
    }
    private val placedDemoIds=mutableSetOf<WindowId>()
    private val plannedDemoPoses=mutableMapOf<WindowId,ShellPose>()

    /** One initial-pose owner for every automatic tutorial window, including late spawns. */
    fun placeDemo(window: ModelWindow): Boolean {
        if(window.id in placedDemoIds && window.placed)return true
        val target=plannedDemoPoses[window.id] ?: run {
            val head=scene.placementPose() ?: return false
            val eye=scene.owner.convertPositionFrom(head.position,null)
            when {
                page.navigationLesson && !page.entryNavigation -> {
                    val nav=scene.navigationBar.presentation ?: return false
                    val reference=nav.shellPose()
                    val ids=if(window.id in navPracticeIds)navPracticeIds else listOf(window.id)
                    // Snapshot the whole batch and its actual geometry before revealing any member.
                    val row=ids.map {scene.windows[it] ?: return false}
                    val top=minOf(ShellNavigationBar.ShortcutBounds.top,NavigationUtilityLayout.bounds(scene.navigationBar.quickActions.size).top)
                    val panelTop=reference.compose(ShellPose(NavigationCardGeometry.local(Offset(ShellNavigationBar.OrbCenterPoint.x,top))))
                    val bottom=panelTop.position.y+.48f*reference.scale
                    plannedDemoPoses.putAll(ids.zip(OnboardingWindowPlacement.row(eye,reference.position,bottom,row.map {it.geometry})))
                    plannedDemoPoses.getValue(window.id)
                }
                page.managedLesson -> {
                    val reference=scene.shell.currentPlan?.reference ?: return false
                    if(window.id in canopySeedIds)return@run reference
                    if(window.id in trackSeedIds) {
                        val index=trackSeedIds.filterValues {it==trackSeedIds[window.id]}.keys.indexOf(window.id)
                        return@run reference.compose(ShellPose(Vector3(index*.18f,0f,.25f)))
                    }
                    val occupied=demoIds.mapNotNull {scene.windows[it]}
                        .filter {it.id in placedDemoIds && it.placed && !it.minimized}
                        .map {it.shellPose() to it.geometry}
                    if(occupied.isEmpty()) {
                        val position=reference.compose(ShellPose(Vector3(-.75f,-.18f,.30f))).position
                        OnboardingWindowPlacement.facingPose(position,eye)
                    } else OnboardingWindowPlacement.beside(eye,occupied.first().first,window.geometry,occupied,left=false)
                }
                window.id==demoId -> {
                    val world=ModelWindowPlacement.position(head.position,head.rotation.rotateVector(Vector3(0f,0f,-1f)))
                    OnboardingWindowPlacement.facingPose(scene.owner.convertPositionFrom(world,null),eye)
                }
                else -> {
                    val main=demoId?.let(scene.windows::get)?.takeIf {it.id in placedDemoIds && it.placed} ?: return false
                    val occupied=demoIds.mapNotNull {scene.windows[it]}
                        .filter {it.id in placedDemoIds && it.placed && !it.minimized}
                        .map {it.shellPose() to it.geometry}
                    OnboardingWindowPlacement.beside(eye,main.shellPose(),window.geometry,occupied,left=!page.focusLesson && !page.appCenterLesson && !page.environmentLesson)
                }
            }
        }
        if(!window.placeInitiallyAt(target))return false
        if(page.trackLesson && window.id !in placedDemoIds)window.rememberPresentation()
        plannedDemoPoses.remove(window.id)
        placedDemoIds+=window.id
        return true
    }
    private val retiredDemoIds=mutableSetOf<WindowId>()
    val allDemoIds get()=demoIds+retiredDemoIds
    fun isDemo(id: WindowId?)=id!=null && id in demoIds
    val snapPracticeId get()=when(page) {
        FullOnboardingPage.SNAP_TOP -> snapTopId
        FullOnboardingPage.SNAP_RIGHT,FullOnboardingPage.SNAP_SWAP,FullOnboardingPage.SNAP_DETACH,FullOnboardingPage.SNAP_EXPLAIN -> snapRightId
        else -> null
    }
    val snapTargetEdge get()=when(page) {
        FullOnboardingPage.SNAP_RIGHT -> ShellWindowSnapEdge.RIGHT
        FullOnboardingPage.SNAP_TOP -> ShellWindowSnapEdge.TOP
        FullOnboardingPage.SNAP_SWAP -> ShellWindowSnapEdge.LEFT
        else -> null
    }
    val snapHighlightAlpha get()=if(page.snapLesson)currentTargetAlpha*cueAlpha else 0f
    fun canToggleSnap(id: WindowId)=active && id==demoId && page==FullOnboardingPage.SNAP_ENABLE && lessonReady
    fun canDetachSnap(id: WindowId)=active && id==snapRightId && page==FullOnboardingPage.SNAP_DETACH && lessonReady
    fun detachControlAlpha(id: WindowId)=if(!active)1f else if(id==snapRightId && page==FullOnboardingPage.SNAP_DETACH)currentTargetAlpha else 0f
    fun forceDetachChrome(id: WindowId)=active && (detachControlAlpha(id)>0f || page.managedRemove && id==managedPracticeId && currentTargetAlpha>0f)
    fun detachPractice(id: WindowId) {
        if(!canDetachSnap(id) || scene.windowSnap.owner(id)!=demoId)return
        scene.windowSnap.detach(id)
        if(scene.windowSnap.owner(id)==null)completeChapter()
    }
    fun snapCandidateAllowed(child: WindowId,main: WindowId,edge: ShellWindowSnapEdge): Boolean =
        !active || main==demoId && child==snapPracticeId && lessonReady && edge==snapTargetEdge
    fun observeSnap() {
        val main=demoId?:return
        if(!lessonReady)return
        when(page) {
            FullOnboardingPage.SNAP_ENABLE -> if(scene.windowSnap.enabled(main))completeStep(FullOnboardingPage.SNAP_EXPLAIN)
            FullOnboardingPage.SNAP_RIGHT -> if(snapRightId?.let {scene.windowSnap.owner(it)==main && scene.windowSnap.edge(it)==ShellWindowSnapEdge.RIGHT}==true)completeStep(FullOnboardingPage.SNAP_TOP)
            FullOnboardingPage.SNAP_TOP -> if(snapTopId?.let {scene.windowSnap.owner(it)==main && scene.windowSnap.edge(it)==ShellWindowSnapEdge.TOP}==true)completeStep(FullOnboardingPage.SNAP_SWAP)
            FullOnboardingPage.SNAP_SWAP -> if(snapRightId?.let {scene.windowSnap.owner(it)==main && scene.windowSnap.edge(it)==ShellWindowSnapEdge.LEFT}==true)completeStep(FullOnboardingPage.SNAP_DETACH)
            else -> Unit
        }
    }
    val focusTargetId get()=when(page) {
        FullOnboardingPage.FOCUS_SWITCH -> snapRightId
        FullOnboardingPage.FOCUS_RESTORE -> demoId
        else -> null
    }
    val focusShelfHighlightAlpha get()=if(page in FullOnboardingPage.FOCUS_EXPLAIN..FullOnboardingPage.FOCUS_STORE)currentTargetAlpha*cueAlpha else 0f
    fun canToggleFocus(id: WindowId)=active && id==demoId && (page==FullOnboardingPage.FOCUS_ENABLE || page==FullOnboardingPage.FOCUS_DISABLE) && lessonReady
    fun toggleFocus(window: ModelWindow) {
        if(!canToggleFocus(window.id))return
        scene.windowFocus.toggle(window)
        if(page==FullOnboardingPage.FOCUS_DISABLE && scene.windowFocus.groupFor(window.id)==null)completeChapter()
    }
    fun canSelectFocus(id: WindowId)=!active || page.focusLesson && lessonReady && id==focusTargetId
    val focusShelfInputEnabled get()=active && page in FullOnboardingPage.FOCUS_SWITCH..FullOnboardingPage.FOCUS_RESTORE && lessonReady
    fun focusCandidateAllowed(child: WindowId,main: WindowId)=!active ||
        page==FullOnboardingPage.FOCUS_STORE && lessonReady && child==snapRightId && main==demoId
    private val focusIconBounds=mutableMapOf<WindowId,Rect>()
    fun recordFocusIcon(id: WindowId,bounds: Rect) {focusIconBounds[id]=bounds}
    fun focusIcon(id: WindowId)=focusIconBounds[id]
    fun observeFocus() {
        val main=demoId?:return
        if(!lessonReady)return
        val group=scene.windowFocus.groupFor(main)
        when(page) {
            FullOnboardingPage.FOCUS_ENABLE -> if(group!=null)completeStep(FullOnboardingPage.FOCUS_EXPLAIN)
            FullOnboardingPage.FOCUS_STORE -> if(snapRightId?.let {scene.windowFocus.stored(it)}==true)completeStep(FullOnboardingPage.FOCUS_SWITCH)
            FullOnboardingPage.FOCUS_SWITCH -> if(group!=null && group.main==snapRightId)completeStep(FullOnboardingPage.FOCUS_RESTORE)
            FullOnboardingPage.FOCUS_RESTORE -> if(group?.main==main)completeStep(FullOnboardingPage.FOCUS_DISABLE)
            else -> Unit
        }
    }
    private fun advanceWithoutCheck(next: FullOnboardingPage) {
        keepTitle=page.sharesTitle(next);pendingPage=next;begin(Phase.PAGE_OUT)
    }
    private fun completeChapter() {
        if(taskCompleted)return
        activeTask?.let {scene.host.workspace.markOnboardingCompleted(it.id)}
        confirmCompletion(FullOnboardingPage.TASK_MENU,chapter=true)
    }

    fun selectTask(task: FullOnboardingTask) {
        if(page!=FullOnboardingPage.TASK_MENU || !showGuideInput)return
        pendingTask=task
        advanceWithoutCheck(task.start)
    }

    fun returnToMenu() {
        pendingTask=null
        advanceWithoutCheck(FullOnboardingPage.TASK_MENU)
    }

    fun finishMenu() {
        if(page==FullOnboardingPage.TASK_MENU && showGuideInput)requestExit()
    }

    private fun clearChapter() {
        releaseEnvironmentLesson()
        scene.clearOnboardingTask()
        retiredDemoIds+=demoIds
        retiredDemoIds.retainAll(scene.host.registry.windows.value.keys)
        demoId=null;snapRightId=null;snapTopId=null;navPracticeIds=emptyList();navMinimizeIndex=0;appCenterFileId=null;appCenterTargets.clear();appCenterScrollDirection=null;scrollDirection=null
        managedPracticeIds=emptyList();canopySeedIds=emptyMap();trackSeedIds=emptyMap();trackSeedGroup=0;trackFillReady=false;trackPreparedCount=0;trackBaseRow=null;trackJoinIntent=null;trackJoinTarget=null;pendingManagedNavigation=null;managedSwitchPanelOpened=false;managedBarBounds=null;managedDirectionBounds.clear();managedRecordBounds=null;managedStarting=false;managedModeRequested=false;canopyTarget=null;canopyResizeBaseline=null;managedModeBounds=null
        shortcutCueReady=false;shortcutIconBounds=null;focusIconBounds.clear()
        placedDemoIds.clear();plannedDemoPoses.clear()
        cueActionBounds=null;cueTargetReady=false;groupAlpha=1f
        activeTask=null
    }
    val teachingPanel get()=teachingNavigation && page>=FullOnboardingPage.NAV_OPEN
    val navigationMoveEnabled get()=teachingNavigation && !(page.managedModePage && managedStarting) && lessonAvailable(when {page.managedNavigation->if(page.canopyLesson)FullOnboardingPage.CANOPY_NAV_OPEN else FullOnboardingPage.TRACK_NAV_OPEN;page.environmentNavigation->FullOnboardingPage.ENV_NAV_OPEN;page.appCenterNavigation->FullOnboardingPage.APP_CENTER_NAV_OPEN;else->FullOnboardingPage.NAVIGATION})
    val navigationClickEnabled get()=teachingNavigation && (page==FullOnboardingPage.NAV_OPEN || page==FullOnboardingPage.APP_CENTER_NAV_OPEN || page==FullOnboardingPage.ENV_NAV_OPEN || page.managedNavOpen) && lessonReady && !scene.navigationBar.expanded
    val launchEnabled get()=active && page==FullOnboardingPage.APP_LAUNCH && lessonReady && shortcutCueReady && scene.navigationBar.expanded && demoId==null
    val shortcutAlpha get()=if(page.environmentNavigation)targetAlpha(FullOnboardingPage.ENV_ENTRY) else if(page.appCenterNavigation)targetAlpha(FullOnboardingPage.APP_CENTER_ENTRY) else if(teachingNavigation)targetAlpha(FullOnboardingPage.NAV_SHORTCUTS) else 0f
    val showDemoSideControls get()=active && !page.managedLesson && page>=FullOnboardingPage.SIDE_REVEAL
    val sideExplaining get()=active && (page.sideIndex>=0 || page==FullOnboardingPage.SIDE_REVEAL && taskCompleted || page==FullOnboardingPage.SNAP_ENABLE || page==FullOnboardingPage.FOCUS_ENABLE || page==FullOnboardingPage.FOCUS_DISABLE)
    val showGuideInput get()=lessonReady && !page.hasCue
    val showCueInput get()=lessonReady && page.hasCueNext
    val currentTargetAlpha get()=lessonControlReveal
    private val lessonReady get()=controlsReady && lessonControlReveal==1f && (!page.hasCue || cueReady) && scrollDirection==null
    private fun lessonAvailable(lesson: FullOnboardingPage)=page>lesson || page==lesson && (taskCompleted || lessonReady)
    private fun targetAlpha(lesson: FullOnboardingPage)=when {
        page>lesson -> 1f
        page==lesson -> lessonControlReveal
        else -> 0f
    }
    private var cueReady by mutableStateOf(false)
    private var cueCommittedRevision = -1
    var cueRevision by mutableIntStateOf(0)
        private set
    private var readingElapsed = 0L
    private var cueRevealElapsed = 0L
    private var pointerElapsed=0L
    var pointerFrame by mutableIntStateOf(0)
        private set
    private var lessonControlReveal by mutableFloatStateOf(0f)
    var cueTargetReady = false
    var cueAlpha = 0f
        private set
    fun recordCueFrame(revision: Int) {if(revision==cueRevision)cueCommittedRevision=revision}
    private var cueActionBounds: Rect?=null
    fun recordCueActionBounds(revision: Int,bounds: Rect) {
        if(revision==cueRevision)cueActionBounds=bounds
    }
    /** The clear space beyond a caption must never block the real practice window or orb. */
    fun cueInputMask(size: IntSize?,origin: Offset): ModelHitMask {
        if(!page.hasCueNext)return ModelHitMask.EMPTY
        val bounds=cueActionBounds ?: return ModelHitMask.EMPTY
        val pixels=size ?: return ModelHitMask.EMPTY
        val local=bounds.translate(-origin)
        return ModelHitMask(local.left/pixels.width,1f-local.bottom/pixels.height,
            local.right/pixels.width,1f-local.top/pixels.height)
    }
    /** Shared lesson presentation: learned controls keep ordinary discovery and gestures. */
    private fun revealFor(id: WindowId?,lesson: FullOnboardingPage): Float =
        if(!active || !isDemo(id))1f else targetAlpha(lesson)
    fun frameControlAlpha(id: WindowId,control: ModelControl): Float = when {
        active && page.managedLesson && isDemo(id) && control.isResize ->
            if(page==FullOnboardingPage.CANOPY_RESIZE && id==managedPracticeId)currentTargetAlpha else 0f
        active && page.managedLesson && isDemo(id) && control.isMove ->
            if(id==managedPracticeId)currentTargetAlpha else 0f
        control.isMove && active && page.appCenterLesson && isDemo(id) -> if(page>=FullOnboardingPage.APP_CENTER_SCROLL)1f else 0f
        control.isMove && active && page.environmentLesson && isDemo(id) -> if(page.environmentNavigation)0f else 1f
        control.isMove && active && page.navigationLesson && isDemo(id) -> if(id==minimizeTargetId)currentTargetAlpha else targetAlpha(FullOnboardingPage.NAV_MINIMIZE_ONE)
        control.isMove -> revealFor(id,FullOnboardingPage.MOVE)
        control.isResize -> revealFor(id,FullOnboardingPage.RESIZE)
        else -> 1f
    }
    fun sideControlsAlpha(id: WindowId?)=revealFor(id,FullOnboardingPage.SIDE_REVEAL)
    fun sideControlsEnabled(id: WindowId?)=!active || !isDemo(id) || lessonAvailable(FullOnboardingPage.SIDE_REVEAL)
    fun cornerLessonStrength(id: WindowId,control: ModelControl): Float =
        if(active && (id==demoId && page==FullOnboardingPage.RESIZE || id==managedPracticeId && page==FullOnboardingPage.CANOPY_RESIZE) && control==ModelControl.RESIZE_RIGHT).68f else 0f
    // Mount early to obtain actual cue geometry; the shared reveal owns visible alpha and input.
    val teachingPractice get()=active && (page.hasCue || page.managedLesson)
    val teachingNavigation get()=active && page.navigationLesson
    val navigationAlpha get()=if(teachingNavigation && !(page.managedModePage && managedStarting))targetAlpha(when {page.managedNavigation->if(page.canopyLesson)FullOnboardingPage.CANOPY_NAV_OPEN else FullOnboardingPage.TRACK_NAV_OPEN;page.environmentNavigation->FullOnboardingPage.ENV_NAV_OPEN;page.appCenterNavigation->FullOnboardingPage.APP_CENTER_NAV_OPEN;else->FullOnboardingPage.NAVIGATION}) else 0f
    var initialPassthrough by mutableStateOf(enabled)
        private set
    var environmentBusy by mutableStateOf(false)
        private set
    var environmentFailed by mutableStateOf(false)
        private set
    var taskCompleted by mutableStateOf(false)
        private set
    val showEnvironmentCheck get()=page==FullOnboardingPage.ENVIRONMENT && taskCompleted
    private var chapterCompletion=false
    var successProgress by mutableFloatStateOf(0f)
        private set
    var successAlpha=0f
        private set
    var completionSerial by mutableIntStateOf(0)
        private set
    private var playedSerial = 0
    private data class Gesture(val id: WindowId,val page: FullOnboardingPage,val position: Vector3,val width: Int,val height: Int)
    private var gestureStart: Gesture? = null
    private var released: Gesture? = null
    var positioned by mutableStateOf(false)
        private set
    var pose: ShellPose? = null
        private set
    var alpha = 0f
        private set
    private var anchor: ShellPose? = null
    private var elapsed = 0L
    private var previousFrame: Long? = null
    private var recenterRequested=false
    private var recenterListening=false
    private val recenterReceiver=object : BroadcastReceiver() {
        override fun onReceive(context: Context,intent: Intent) {
            if(intent.action!=SystemRecenterComplete || !active)return
            StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_recenter_received",
                fields=mapOf("page" to page.name))
            if(phase!=Phase.EXITING && phase!=Phase.RECENTER_OUT && phase!=Phase.RECENTER_MOVE && phase!=Phase.RECENTER_IN)
                recenterRequested=true
        }
    }

    /** Keep the subscription across transient Stage visibility loss caused by the system action. */
    fun startRecenterListening() {
        if(!active || recenterListening)return
        scene.activity.registerReceiver(recenterReceiver,IntentFilter(SystemRecenterComplete),Context.RECEIVER_EXPORTED)
        recenterListening=true
    }

    fun stopRecenterListening() {
        if(!recenterListening)return
        scene.activity.unregisterReceiver(recenterReceiver)
        recenterListening=false
        recenterRequested=false
    }
    private var keepTitle=false
    var groupAlpha=1f
        private set
    var shortcutCueReady by mutableStateOf(false)
        private set
    fun updateShortcutCueTarget(available: Boolean) {
        if(shortcutCueReady==available)return
        shortcutCueReady=available
        if(page==FullOnboardingPage.APP_LAUNCH && demoId==null) {
            cueRevision++
            cueRevealElapsed=0L;cueAlpha=0f;cueReady=false;lessonControlReveal=0f
            pointerElapsed=0L;pointerFrame=0
        }
    }
    private var shortcutIconBounds: Rect?=null
    fun recordShortcutIcon(bounds: Rect) {shortcutIconBounds=bounds}
    fun shortcutIcon()=shortcutIconBounds
    private var phaseFrom = 0f

    private fun anchorAt(head: com.pico.spatial.tracking.hmd.HMDPose): ShellPose {
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val center = scene.owner.convertPositionFrom(head.position + head.rotation.rotateVector(CenterOffset), null)
        val rotation = scene.spatialFacing(center, eye, head) ?: scene.owner.convertRotationFrom(head.rotation, null)
        return ShellPose(center, rotation,ModelWindowPlacement.poseScale(-CenterOffset.z))
    }

    fun initialNavigationPose(orbCenter: Vector3): ShellPose? = anchor?.takeIf {page.navigationLesson}?.let {target ->
        onboardingNavigationRoot(target,orbCenter,NavigationTitleOffset,NavigationLessonScale)
    }

    private fun begin(value: Phase) {
        phase = value
        elapsed = 0L
        phaseFrom = alpha
    }

    fun recordPageFrame(revision: Int) {
        if(revision!=pageRevision || committedRevision==revision)return
        committedRevision=revision
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_page_frame",
            fields=mapOf("page" to page.name,"revision" to revision.toString()))
    }

    /** A one-shot Compose invalidation can be lost during attachment replacement or a dropped
     * GPU submission. Keep requesting the current revision until its real callback arrives.
     * The original first-frame gate remains authoritative; a retry never advances the clock. */
    private fun requestUncommittedFrames(time:Long) {
        val mainPending=(phase==Phase.WAITING || phase==Phase.PAGE_WAIT) && committedRevision!=pageRevision
        val cuePending=page.hasCue && cueCommittedRevision!=cueRevision &&
            (phase==Phase.PAGE_WAIT || phase==Phase.PAGE_IN || phase==Phase.VISIBLE)
        if(!mainPending && !cuePending) {
            lastFrameRequestNanos=null
            return
        }
        if(lastFrameRequestNanos?.let {time-it<100_000_000L}==true)return
        lastFrameRequestNanos=time
        if(mainPending)scene.hostRasters[FullSpaceOnboardingKey]?.requestFrame()
        if(cuePending)scene.hostRasters[FullOnboardingCueKey]?.requestFrame()
    }

    private fun progress(millis: Long) = (elapsed / (millis * 1_000_000f)).coerceIn(0f, 1f)
    private fun smooth(t: Float) = t*t*(3f-2f*t)

    /** Current page is swapped only while fully transparent and revealed on its actual GPU frame. */
    fun tick(time: Long, framePrepared: Boolean, interactionBusy: Boolean) {
        val head = scene.placementPose()
        if(page==FullOnboardingPage.ENV_DRAW && drawingInstructionPose==null && head!=null)
            drawingInstructionPose=drawingInstructionAt(head)
        if (anchor == null) {
            anchor = head?.let(::anchorAt) ?: return
            pose = anchor
            positioned = true
        }
        if (framePrepared) {
            previousFrame?.let {
                val delta=(time-it).coerceIn(0L,50_000_000L)
                elapsed+=delta
                if(phase==Phase.VISIBLE) {
                    readingElapsed+=delta
                    if(readingElapsed>=(if(enteringTaskPage)TaskEntryReadingMillis else page.readingMillis)*1_000_000L && cueCommittedRevision==cueRevision && cueTargetReady)cueRevealElapsed+=delta
                    if(page.hasCue && cueAlpha>0f && !interactionBusy &&
                        (page!=FullOnboardingPage.NAV_OPEN || !scene.navigationBar.expanded) &&
                        (page!=FullOnboardingPage.APP_LAUNCH || demoId==null))pointerElapsed+=delta
                }
            }
            previousFrame = time
        } else previousFrame = null
        val reduced = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        drawingUiMotion.target(if(scene.passthroughDrawing!=null)0f else 1f,time,reduced)
        drawingUiMotion.tick(time)
        pointerFrame=if(reduced)0 else ((pointerElapsed/PointerFrameNanos)%PointerFlowFrames).toInt()
        // Contextual lessons stay beside the real practice object instead of covering its controls.
        val lessonAnchor = scene.onboardingContextPose(page)
        if(lessonAnchor!=null) {
            anchor=lessonAnchor
            if(phase!=Phase.ENTERING && phase!=Phase.PAGE_IN)pose=lessonAnchor
        }
        val target = checkNotNull(anchor)
        fun rise(t: Float, distance: Float, depth: Float) {
            val travel = if(reduced) 0f else (1f-t)*(1f-t)*(1f-t)
            pose = target.copy(position=target.position+target.rotation.rotateVector(Vector3(0f,-distance*travel,-depth*travel)))
        }
        fun fadeToZero(ms: Long): Boolean {
            alpha = ShellNotificationMotion.fade(phaseFrom,0f,elapsed,ms)
            return alpha == 0f
        }
        when(phase) {
            Phase.WAITING -> if(framePrepared && committedRevision==pageRevision) begin(Phase.ENTERING)
            Phase.ENTERING, Phase.PAGE_IN -> {
                val first=phase==Phase.ENTERING
                val t=progress(if(reduced || keepTitle) 90L else if(first) 1650L else if(enteringTaskPage)TaskEntryInMillis else 540L)
                alpha=if(keepTitle)1f else smooth(t)
                actionsAlpha=if(keepTitle)actionsAlpha else 0f
                if(lessonAnchor!=null || keepTitle)pose=target else rise(t,if(first).065f else .035f,if(first).12f else .055f)
                if(t==1f)begin(Phase.VISIBLE)
            }
            Phase.VISIBLE -> {
                if(page.hasCue && cueCommittedRevision==cueRevision && cueTargetReady) {
                    val cueFade=if(enteringTaskPage)TaskEntryCueFadeMillis else CueFadeMillis
                    val controlReading=if(enteringTaskPage)TaskEntryControlReadingMillis else ControlReadingMillis
                    val controlFade=if(enteringTaskPage)TaskEntryControlFadeMillis else ControlFadeMillis
                    cueAlpha=smooth((cueRevealElapsed/(cueFade*1_000_000f)).coerceIn(0f,1f))
                    cueReady=cueAlpha==1f
                    // Keep a prompt-first reveal and the same real input gate, with a brisk first orb entrance.
                    val controlProgress=((cueRevealElapsed/1_000_000f-cueFade-controlReading)/controlFade).coerceIn(0f,1f)
                    lessonControlReveal=maxOf(lessonControlReveal,smooth(controlProgress))
                } else if(!page.hasCue) {
                    val targetProgress=((readingElapsed/1_000_000f-page.readingMillis)/ControlFadeMillis).coerceIn(0f,1f)
                    lessonControlReveal=maxOf(lessonControlReveal,smooth(targetProgress))
                    actionsAlpha=lessonControlReveal
                } else {cueAlpha=0f;cueReady=false}
                if(recenterRequested && !interactionBusy && head!=null) {
                    recenterRequested=false
                    begin(Phase.RECENTER_OUT)
                }
            }
            Phase.SETTLING_RESULT -> {
                // Respond on the first prepared frame after the real operation has settled.
                val managementOpening=page.managedManagement &&
                    (scene.navigationBar.operationProgress<1f || scene.hostRasters[ShellNavigationBar.OPERATION_KEY]?.framePrepared!=true)
                val apertureOpening=page==FullOnboardingPage.ENV_DRAW && scene.environmentRegionOpening(lessonRegionId)
                if(framePrepared && !interactionBusy && !managementOpening && !apertureOpening) {
                    successAlpha=1f
                    completionSerial++
                    begin(Phase.COMPLETING)
                }
            }
            Phase.COMPLETING -> {
                val animationMillis=if(reduced)90L else if(chapterCompletion)520L else 290L
                val confirmationMillis=if(chapterCompletion)3000L else if(reduced)240L else 500L
                if(chapterCompletion && elapsed>=850_000_000L)successAlpha=(1f-(elapsed-850_000_000L)/250_000_000f).coerceIn(0f,1f)
                successProgress=CompletionEasing.transform(progress(animationMillis))
                if(progress(confirmationMillis)==1f)begin(if(pendingPage==null)Phase.EXITING else Phase.PAGE_OUT)
            }
            Phase.PAGE_OUT -> if(if(keepTitle)progress(if(reduced)90L else 280L)==1f else fadeToZero(if(reduced)90L else if(pendingTask!=null)TaskEntryOutMillis else 280L)) {
                val next=checkNotNull(pendingPage)
                enteringTaskPage=pendingTask!=null
                if(next==FullOnboardingPage.TASK_MENU) {
                    clearChapter()
                    head?.let {anchor=anchorAt(it);pose=anchor}
                }
                page=next
                scrollDirection=null
                if(next==FullOnboardingPage.APP_CENTER_SCROLL || next==FullOnboardingPage.ENV_DEFAULT || next.managedExplain)scene.hideOnboardingNavigation()
                canopyTarget=null;canopyResizeBaseline=null;trackJoinTarget=null;trackJoinIntent=null
                pendingPage=null
                pendingTask?.let {task ->
                    activeTask=task
                    pendingTask=null
                    if(task==FullOnboardingTask.ENVIRONMENT_CONFIGURATION)captureEnvironmentLesson()
                    if(task==FullOnboardingTask.CANOPY || task==FullOnboardingTask.TRACKS)scene.beginManagedOnboarding(page.managedMode)
                    if(task!=FullOnboardingTask.NAVIGATION && task!=FullOnboardingTask.APP_USE && task!=FullOnboardingTask.ENVIRONMENT_CONFIGURATION && task!=FullOnboardingTask.CANOPY && task!=FullOnboardingTask.TRACKS)demoId=scene.host.openOnboardingDemo()
                    if(task==FullOnboardingTask.SNAP || task==FullOnboardingTask.FOCUS)
                        snapRightId=scene.host.openOnboardingDemo(OnboardingDemoKind.PRACTICE_ONE)
                }
                if(page==FullOnboardingPage.NAV_MINIMIZE_MANY && navPracticeIds.isEmpty()) {
                    navPracticeIds=listOf(OnboardingDemoKind.PRACTICE_ONE,OnboardingDemoKind.PRACTICE_TWO,OnboardingDemoKind.PRACTICE_THREE).map {scene.host.openOnboardingDemo(it)}
                    navMinimizeIndex=0
                }
                if(page==FullOnboardingPage.CANOPY_SWITCH_PANEL || page==FullOnboardingPage.TRACK_FILL) {
                    (if(page.trackLesson)managedPracticeIds.getOrNull(2) else managedPracticeIds.firstOrNull())?.let {id ->
                        retiredDemoIds+=id
                        managedPracticeIds=managedPracticeIds.filterNot {it==id}
                        scene.host.closeWindow(id)
                    }
                }
                if((page==FullOnboardingPage.CANOPY_ADD_FIRST || page==FullOnboardingPage.TRACK_ADD_FIRST) && managedPracticeIds.isEmpty())
                    managedPracticeIds=listOf(scene.host.openOnboardingDemo(OnboardingDemoKind.PRACTICE_ONE))
                if((page==FullOnboardingPage.CANOPY_ADD_SECOND || page==FullOnboardingPage.TRACK_ADD_SECOND) && managedPracticeIds.size==1)
                    managedPracticeIds=managedPracticeIds+scene.host.openOnboardingDemo(OnboardingDemoKind.PRACTICE_TWO)
                if(page==FullOnboardingPage.TRACK_ADD_THIRD && managedPracticeIds.size==2)
                    managedPracticeIds=managedPracticeIds+scene.host.openOnboardingDemo(OnboardingDemoKind.PRACTICE_THREE)
                if(page==FullOnboardingPage.SNAP_TOP && snapTopId==null)snapTopId=scene.host.openOnboardingDemo(OnboardingDemoKind.PRACTICE_TWO)
                taskCompleted=false;chapterCompletion=false
                successAlpha=0f;successProgress=0f
                readingElapsed=0L;cueRevealElapsed=0L;cueAlpha=0f;cueReady=false;lessonControlReveal=0f
                pointerElapsed=0L;pointerFrame=0
                gestureStart=null;released=null
                if(page==FullOnboardingPage.NAVIGATION || page==FullOnboardingPage.APP_CENTER_NAV_OPEN || page==FullOnboardingPage.ENV_NAV_OPEN || page.managedNavOpen) {
                    val centered=head?.let(::anchorAt) ?: target
                    anchor=centered.copy(position=centered.position+centered.rotation.rotateVector(Vector3(0f,NavigationTitleOffset*NavigationLessonScale/2f,0f)))
                    pose=anchor
                    scene.prepareOnboardingNavigation()
                }
                scene.onboardingContextPose(page)?.let {anchor=it;pose=it}
                pageRevision++
                cueRevision++
                lastFrameRequestNanos=null
                StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_page_changed",
                    fields=mapOf("page" to page.name,"revision" to pageRevision.toString()))
                cueActionBounds=null
                actionsAlpha=0f
                begin(Phase.PAGE_WAIT)
            }
            Phase.PAGE_WAIT -> if(framePrepared && committedRevision==pageRevision)begin(Phase.PAGE_IN)
            Phase.RECENTER_OUT -> {
                if(interactionBusy) {recenterRequested=true;alpha=1f;groupAlpha=1f;begin(Phase.VISIBLE)}
                else {
                    val finished=fadeToZero(if(reduced)90L else 180L)
                    groupAlpha=alpha
                    if(finished)begin(Phase.RECENTER_MOVE)
                }
            }
            Phase.RECENTER_MOVE -> {
                if(interactionBusy) {recenterRequested=true;alpha=1f;groupAlpha=1f;begin(Phase.VISIBLE)}
                else if(head!=null) {
                    val centered=anchorAt(head)
                    if(scene.recenterOnboardingObject(page,head)) {
                        anchor=scene.onboardingContextPose(page) ?: centered
                        pose=anchor
                        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_recenter_applied",
                            fields=mapOf("page" to page.name))
                        begin(Phase.RECENTER_IN)
                    }
                }
            }
            Phase.RECENTER_IN -> {
                alpha=ShellNotificationMotion.fade(0f,1f,elapsed,if(reduced)90L else 240L)
                groupAlpha=alpha
                if(alpha==1f)begin(Phase.VISIBLE)
            }
            Phase.EXITING -> if(fadeToZero(if(reduced)90L else 280L))scene.finishOnboarding()
        }
        requestUncommittedFrames(time)
        if(leavingChapter)groupAlpha=alpha
        if(taskCompleted && (phase==Phase.PAGE_OUT || phase==Phase.EXITING))
            successAlpha=minOf(successAlpha,1f-progress(if(reduced)90L else 280L))
        if(phase==Phase.SETTLING_RESULT || phase==Phase.COMPLETING || phase==Phase.PAGE_OUT || phase==Phase.EXITING) {
            cueAlpha=minOf(cueAlpha,1f-progress(280L))
            cueReady=false
        }
    }

    fun refreshBoundPose() {
        scene.onboardingContextPose(page)?.let {anchor=it;pose=it}
    }

    fun skipWelcome() {if(showGuideInput && page==FullOnboardingPage.WELCOME)requestExit()}

    fun nextWelcome() {
        if(!showGuideInput || page!=FullOnboardingPage.WELCOME)return
        keepTitle=false
        pendingPage=FullOnboardingPage.RECENTER_INTRO
        begin(Phase.PAGE_OUT)
    }

    /** Each confirmed operation uses the same feedback owner; chapter completion holds it longer. */
    private fun confirmCompletion(next: FullOnboardingPage,chapter: Boolean) {
        if(taskCompleted)return
        taskCompleted=true
        chapterCompletion=chapter
        successProgress=0f;successAlpha=0f
        keepTitle=page.sharesTitle(next)
        pendingPage=next
        begin(Phase.SETTLING_RESULT)
    }
    private fun completeStep(next: FullOnboardingPage)=confirmCompletion(next,chapter=false)
    private fun completeEnvironment()=completeStep(FullOnboardingPage.TASK_MENU)

    fun nextRecenterIntro() {
        if(page==FullOnboardingPage.RECENTER_INTRO && showGuideInput)advanceWithoutCheck(FullOnboardingPage.INPUT_INTRO)
    }

    fun nextInputIntro() {
        if(page==FullOnboardingPage.INPUT_INTRO && showGuideInput)
            advanceWithoutCheck(if(manualReplay)FullOnboardingPage.TASK_MENU else FullOnboardingPage.ENVIRONMENT)
    }

    fun openDemo() {
        if(!launchEnabled)return
        demoId=scene.host.openOnboardingDemo()
    }

    fun observeNavigationPanel() {
        if((page==FullOnboardingPage.NAV_OPEN || page==FullOnboardingPage.APP_CENTER_NAV_OPEN || page==FullOnboardingPage.ENV_NAV_OPEN || page.managedNavOpen) && lessonReady && scene.navigationBar.expanded &&
            scene.navigationBar.revealProgress==1f && scene.hostRasters[ShellNavigationBar.SHORTCUTS_KEY]?.framePrepared==true)
            completeStep(when {page.managedNavOpen->FullOnboardingPage.entries[page.ordinal+1];page.environmentNavigation->FullOnboardingPage.ENV_ENTRY;page.appCenterNavigation->FullOnboardingPage.APP_CENTER_ENTRY;else->FullOnboardingPage.NAV_APPS})
        // A completed real action may hide its own cue before the card animation commits.
        if(phase!=Phase.VISIBLE)return
        val bar=scene.navigationBar
        val target=minimizeTargetId
        if(target!=null && scene.windows[target]?.minimized==true && bar.cardInputEnabled(target)) {
            if(page==FullOnboardingPage.NAV_MINIMIZE_ONE)completeStep(FullOnboardingPage.NAV_MINIMIZED_INFO)
            else if(navMinimizeIndex+1==navPracticeIds.size)completeStep(FullOnboardingPage.NAV_RESTORE)
            else {
                navMinimizeIndex++
                cueRevision++;readingElapsed=0L;cueRevealElapsed=0L;cueAlpha=0f;cueReady=false;lessonControlReveal=0f
                pointerElapsed=0L;pointerFrame=0;cueTargetReady=false;cueActionBounds=null
            }
        }
        if(page==FullOnboardingPage.NAV_RESTORE && demoId?.let {id ->
                scene.windows[id]?.let {it.placed && !it.minimized && it.contentInteractive}==true &&
                    scene.bodyRaster(id)?.contentFrameCommitted==true && bar.extracting==null && id !in bar.cardRecords
            }==true)completeChapter()
    }

    fun sideExpanded(id: WindowId) {
        if(id==demoId && page==FullOnboardingPage.SIDE_REVEAL && lessonReady)completeStep(FullOnboardingPage.SIDE_KEYBOARD)
    }

    fun nextCue() {
        if(!showCueInput)return
        when(page) {
            FullOnboardingPage.NAV_SETTINGS -> completeStep(FullOnboardingPage.NAV_SHORTCUTS)
            FullOnboardingPage.SNAP_EXPLAIN -> advanceWithoutCheck(FullOnboardingPage.SNAP_RIGHT)
            FullOnboardingPage.FOCUS_EXPLAIN -> advanceWithoutCheck(FullOnboardingPage.FOCUS_STORE)
            FullOnboardingPage.ENV_SAVE,FullOnboardingPage.SIDE_AGGREGATE,FullOnboardingPage.CANOPY_GESTURE_RECORD,FullOnboardingPage.TRACK_GESTURE_RECORD -> completeChapter()
            else -> advanceWithoutCheck(FullOnboardingPage.entries[page.ordinal+1])
        }
    }

    /** Current lesson targets admit input only after their instructions and reveal; learned
     * basic operations remain available independently of the task being measured. */
    fun permitsControl(window: ModelWindow,control: ModelControl): Boolean = when {
        !active -> true
        window.isNavigationBar -> navigationMoveEnabled
        page.managedLesson -> isDemo(window.id) && window.id==managedPracticeId && lessonReady &&
            (control.isMove && (page in FullOnboardingPage.CANOPY_ADD_FIRST..FullOnboardingPage.CANOPY_MOVE || page.trackAddition) ||
                control.isResize && page==FullOnboardingPage.CANOPY_RESIZE && control==ModelControl.RESIZE_RIGHT)
        isDemo(window.id) && control.isMove && page.appCenterLesson -> page>=FullOnboardingPage.APP_CENTER_SCROLL
        isDemo(window.id) && control.isMove && page.environmentLesson -> !page.environmentNavigation
        isDemo(window.id) && control.isMove && page.navigationLesson -> lessonAvailable(FullOnboardingPage.NAV_MINIMIZE_ONE)
        isDemo(window.id) && control.isMove -> if(window.id==demoId)lessonAvailable(FullOnboardingPage.MOVE) else page.smallContainerLesson
        isDemo(window.id) && control.isResize -> lessonAvailable(FullOnboardingPage.RESIZE)
        else -> false
    }

    private fun matchesTask(window: ModelWindow,control: ModelControl): Boolean = when(page) {
        FullOnboardingPage.NAVIGATION -> window.isNavigationBar && control.isMove
        FullOnboardingPage.RESIZE -> window.id==demoId && control.isResize
        FullOnboardingPage.MOVE -> window.id==demoId && control.isMove
        else -> false
    }

    fun beginGesture(window: ModelWindow,control: ModelControl) {
        // Other legitimate gestures neither complete this step nor replace a released task's pending commit.
        gestureStart=null
        if(!active || !lessonReady || !matchesTask(window,control))return
        gestureStart=Gesture(window.id,page,window.shellPose().position,window.contentGeometry.widthPx,window.contentGeometry.heightPx)
        released=null
    }

    fun finishGesture(window: ModelWindow,cancelled: Boolean) {
        val start=gestureStart
        gestureStart=null
        if(start?.id==window.id)released=start.takeUnless {cancelled}
    }

    fun observeWindow(window: ModelWindow) {
        if(page==FullOnboardingPage.ENV_ENTRY && window.id==demoId && window.placed && window.contentInteractive &&
            scene.bodyRaster(window.id)?.contentFrameCommitted==true)completeStep(FullOnboardingPage.ENV_DEFAULT)
        if(page==FullOnboardingPage.APP_CENTER_ENTRY && window.id==demoId && window.placed && window.contentInteractive &&
            scene.bodyRaster(window.id)?.contentFrameCommitted==true)completeStep(FullOnboardingPage.APP_CENTER_SCROLL)
        if(page==FullOnboardingPage.APP_CENTER_OPEN && window.id==appCenterFileId && window.placed && window.contentInteractive &&
            scene.bodyRaster(window.id)?.contentFrameCommitted==true)completeChapter()
        if(window.id==demoId && page==FullOnboardingPage.APP_LAUNCH && window.placed && window.contentInteractive &&
            scene.bodyRaster(window.id)?.contentFrameCommitted==true) {
            completeStep(FullOnboardingPage.NAV_MINIMIZE_ONE)
        }
        val start=released?.takeIf {it.id==window.id && it.page==page}?:return
        when(page) {
            FullOnboardingPage.NAVIGATION,FullOnboardingPage.MOVE -> {
                if(window.shellPose().position!=start.position) {
                    released=null
                    completeStep(if(page==FullOnboardingPage.NAVIGATION)FullOnboardingPage.NAV_OPEN else FullOnboardingPage.RESIZE)
                } else if(!window.hasPresentationMotion)released=null
            }
            FullOnboardingPage.RESIZE -> if(window.resizePhase==ModelResizeMotion.Phase.IDLE && window.contentInteractive) {
                released=null
                if(window.contentGeometry.widthPx!=start.width || window.contentGeometry.heightPx!=start.height)
                    completeStep(FullOnboardingPage.SIDE_REVEAL)
            }
            else -> released=null
        }
    }

    fun takeCompletionSound(serial: Int): Boolean {
        if(serial<=playedSerial)return false
        playedSerial=serial
        return true
    }

    /** The existing environment source owns downloading, applying and saving the selection. */
    suspend fun changeEnvironment(source: WorkspaceEnvironmentSource, id: String?, advance: Boolean = false) {
        if (!showGuideInput || page!=FullOnboardingPage.ENVIRONMENT || environmentBusy) return
        environmentBusy = true
        environmentFailed = false
        try {
            // Confirming the already visible startup passthrough only needs to save the selection.
            val confirmingInitialPassthrough=initialPassthrough && id==null
            if(!confirmingInitialPassthrough)initialPassthrough=false
            val selected=source.restoreSelection(id)
            if(!selected) {
                environmentFailed=true
                return
            }
            initialPassthrough=false
            environmentFailed=!scene.awaitEnvironmentPresentation(id,source)
            if(advance && !environmentFailed)completeEnvironment()
        } finally { environmentBusy = false }
    }

    suspend fun nextEnvironment(source: WorkspaceEnvironmentSource?) {
        if (!showGuideInput || page!=FullOnboardingPage.ENVIRONMENT || environmentBusy) return
        if(source!=null) {
            changeEnvironment(source,if(initialPassthrough)null else source.state.value.activeId,advance=true)
        } else {
            initialPassthrough = false
            completeEnvironment()
        }
    }

    fun beginManualReplay() {
        clearChapter()
        manualReplay=true
        initialPassthrough=false
        page=FullOnboardingPage.WELCOME
        pageRevision++;committedRevision=-1;cueRevision++;cueCommittedRevision=-1;lastFrameRequestNanos=null
        pendingPage=null;pendingTask=null;activeTask=null
        phase=Phase.WAITING;elapsed=0L;previousFrame=null;phaseFrom=0f
        anchor=null;pose=null;positioned=false;alpha=0f;actionsAlpha=0f
        groupAlpha=1f;keepTitle=false;enteringTaskPage=false
        taskCompleted=false;chapterCompletion=false;successAlpha=0f;successProgress=0f
        cueAlpha=0f;cueReady=false;cueTargetReady=false;lessonControlReveal=0f
        cueRevealElapsed=0L;readingElapsed=0L;pointerElapsed=0L;pointerFrame=0
        environmentBusy=false;environmentFailed=false;gestureStart=null;released=null
        recenterRequested=false
        active=true
        startRecenterListening()
    }

    fun requestExit() { begin(Phase.EXITING) }
    fun pause() { previousFrame = null }
    fun dismiss() { active = false; initialPassthrough = false; stopRecenterListening(); pause() }
}

@Composable
internal fun FullSpaceOnboardingSurface(scene: ImmersiveScene) {
    val guide = scene.onboarding
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val source = provider.immersiveEnvironments
    val environment = source?.state?.collectAsStateWithLifecycle()?.value ?: WorkspaceEnvironmentState(ready = true)
    val raster = rememberModelHostRaster(scene, FullSpaceOnboardingKey, null)
    val visual = remember { ModelOcclusionVisual() }
    val scope = rememberCoroutineScope()
    val reducedMotion = provider.desktopPreferences.reducedMotion
    val pageRevision = guide.pageRevision
    val completionSerial = guide.completionSerial
    val player = LocalAudioEffectPlayer.current
    LaunchedEffect(completionSerial) {
        if(completionSerial!=0 && guide.takeCompletionSound(completionSerial))player.playSystem(SpatialSoundEffect.StateSuccess)
    }
    val checkProgress=if(guide.showEnvironmentCheck)guide.successProgress else 0f
    val controlsReady = guide.controlsReady
    val busy = guide.environmentBusy || environment.stage != "Idle" || environment.pendingId != null
    ModelRasterScope(raster) {
        ModelPresentationFrame(pageRevision, guide.actionsAlpha, controlsReady, scene.host.workspace.playOnboardingEveryEntry, environment, busy,
            guide.environmentFailed, guide.taskCompleted, guide.showEnvironmentCheck, checkProgress, guide.completedTasks,guide.managedGestureInput,guide.trackPreparedCount)
        // design-style: transparent-root Floating glyphs, controls and image previews only.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster,onCommit={guide.recordPageFrame(pageRevision)}) { guide.alpha*guide.environmentDrawingUiAlpha },
            contentAlignment=Alignment.Center) {
            Column(Modifier.fillMaxSize().graphicsLayer {
                alpha=if(guide.showEnvironmentCheck) (1f-checkProgress*2f).coerceIn(0f,1f) else 1f
            }.padding(12.dp), horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(14.dp,Alignment.CenterVertically)) {
                when (guide.page) {
                    FullOnboardingPage.WELCOME -> {
                        GuideHeading(stringResource(R.string.full_onboarding_welcome))
                        GuideCaption(stringResource(R.string.full_onboarding_subtitle), 22)
                        Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion), verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            GuideCaption(stringResource(R.string.full_onboarding_replay), 18)
                            WorkspaceSwitch(scene.host.workspace.playOnboardingEveryEntry,scene.host.workspace::updateOnboardingReplay,enabled=guide.showGuideInput)
                        }
                        Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion),horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                            GuideAction(R.string.full_onboarding_skip,R.drawable.ic_workspace_close,guide.showGuideInput,reducedMotion,false,onClick=guide::skipWelcome)
                            GuideAction(R.string.full_onboarding_next,R.drawable.ic_window_side_arrow,guide.showGuideInput,reducedMotion,true,onClick=guide::nextWelcome)
                        }
                    }
                    FullOnboardingPage.RECENTER_INTRO -> {
                        GuideHeading(stringResource(R.string.full_onboarding_recenter_title))
                        GuideCaption(stringResource(R.string.full_onboarding_recenter_hint),22)
                        Image(painterResource(R.drawable.onboarding_recenter_button),contentDescription=null,
                            modifier=Modifier.size(width=400.dp,height=230.dp).guideActionsReveal(guide.actionsAlpha,reducedMotion),
                            contentScale=ContentScale.Fit)
                        Box(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion)) {
                            GuideAction(R.string.full_onboarding_next,R.drawable.ic_window_side_arrow,guide.showGuideInput,reducedMotion,true,onClick=guide::nextRecenterIntro)
                        }
                    }
                    FullOnboardingPage.INPUT_INTRO -> {
                        GuideHeading(stringResource(R.string.full_onboarding_input_title))
                        GuideCaption(stringResource(R.string.full_onboarding_input_hint),22)
                        Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion),
                            horizontalArrangement=Arrangement.spacedBy(18.dp),verticalAlignment=Alignment.Top) {
                            GuideInputIllustration(R.drawable.onboarding_input_keyboard_mouse,R.string.full_onboarding_input_keyboard_mouse)
                            GuideInputIllustration(R.drawable.onboarding_input_gesture,R.string.full_onboarding_input_gesture,handOverlay=true)
                        }
                        Box(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion)) {
                            GuideAction(R.string.full_onboarding_next,R.drawable.ic_window_side_arrow,guide.showGuideInput,reducedMotion,true,onClick=guide::nextInputIntro)
                        }
                    }
                    FullOnboardingPage.ENVIRONMENT -> {
                        GuideHeading(stringResource(R.string.full_onboarding_environment))
                        GuideCaption(stringResource(R.string.full_onboarding_environment_hint),20)
                        val chinese=androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language=="zh"
                        val choices=listOf(null)+environment.choices.filter {it.photoDirectory==null}.take(5)
                        choices.chunked(3).forEach {row ->
                            Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                row.forEach {choice ->
                                    val id=choice?.id
                                    val selected=id==(if(guide.initialPassthrough)null else environment.activeId)
                                    val label=if(choice==null)stringResource(R.string.model_environment_passthrough) else if(chinese)choice.nameZh else choice.nameEn
                                    GuideEnvironmentTile(label,id,selected,guide.showGuideInput && environment.ready && !busy && source!=null,reducedMotion) {
                                        source?.let {scope.launch {guide.changeEnvironment(it,id)}}
                                    }
                                }
                            }
                        }
                        val download=environment.downloadFraction
                        if(download!=null) {
                            Column(Modifier.width(420.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                GuideCaption(stringResource(R.string.system_scene_downloading,(download*100).toInt()),16)
                                LinearProgressIndicator(progress={download},modifier=Modifier.fillMaxWidth())
                            }
                        } else GuideCaption(stringResource(when {
                            busy -> R.string.full_onboarding_environment_busy
                            guide.environmentFailed && environment.error=="network" -> R.string.model_environment_network_error
                            guide.environmentFailed -> R.string.full_onboarding_environment_failed
                            else -> R.string.full_onboarding_environment_ready
                        }),16)
                        Box(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion)) {
                            GuideAction(R.string.full_onboarding_next,R.drawable.ic_window_side_arrow,guide.showGuideInput && !busy && (environment.ready || guide.initialPassthrough),reducedMotion,true) {
                                scope.launch {guide.nextEnvironment(source)}
                            }
                        }
                    }
                    FullOnboardingPage.CANOPY_GESTURE_CHOICE,FullOnboardingPage.TRACK_GESTURE_CHOICE -> {
                        GuideHeading(stringResource(R.string.full_onboarding_canopy_gesture_title))
                        GuideCaption(stringResource(if(guide.page.trackLesson)R.string.full_onboarding_tracks_gesture_choice else R.string.full_onboarding_canopy_gesture_choice),22)
                        Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            GuideAction(R.string.full_onboarding_canopy_gesture_learn,R.drawable.ic_window_side_arrow,guide.showGuideInput,reducedMotion,true) {guide.chooseManagedGesture(true)}
                            GuideAction(R.string.full_onboarding_canopy_gesture_skip,R.drawable.ic_workspace_close,guide.showGuideInput,reducedMotion,false) {guide.chooseManagedGesture(false)}
                        }
                    }
                    FullOnboardingPage.CANOPY_GESTURE_RIGHT,FullOnboardingPage.CANOPY_GESTURE_LEFT,
                    FullOnboardingPage.TRACK_GESTURE_LEFT,FullOnboardingPage.TRACK_GESTURE_RIGHT,FullOnboardingPage.TRACK_GESTURE_UP,FullOnboardingPage.TRACK_GESTURE_DOWN -> {
                        val direction=checkNotNull(guide.page.gestureDirection)
                        val heading=when(direction) {
                            GestureDirection.RIGHT->R.string.full_onboarding_canopy_swipe_right
                            GestureDirection.LEFT->R.string.full_onboarding_canopy_swipe_left
                            GestureDirection.UP->R.string.full_onboarding_tracks_swipe_up
                            GestureDirection.DOWN->R.string.full_onboarding_tracks_swipe_down
                        }
                        val hint=if(guide.page.canopyLesson) {
                            if(direction==GestureDirection.RIGHT)R.string.full_onboarding_canopy_swipe_right_hint else R.string.full_onboarding_canopy_swipe_left_hint
                        } else when(direction) {
                            GestureDirection.LEFT->R.string.full_onboarding_tracks_swipe_left_hint
                            GestureDirection.RIGHT->R.string.full_onboarding_tracks_swipe_right_hint
                            GestureDirection.UP->R.string.full_onboarding_tracks_swipe_up_hint
                            GestureDirection.DOWN->R.string.full_onboarding_tracks_swipe_down_hint
                        }
                        GuideHeading(stringResource(heading))
                        GuideCaption(stringResource(hint),20)
                        ManagedSwipeIllustrations(direction)
                        val permissionNeeded = scene.handPermissionRequired
                        ModelPresentationFrame(permissionNeeded)
                        Row(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            if (permissionNeeded) {
                                GuideCaption(stringResource(R.string.hand_gesture_permission), 16)
                                GuideAction(R.string.hand_gesture_permission_request,R.drawable.ic_window_side_arrow,
                                    guide.managedGestureInput,reducedMotion,true,onClick=scene::requestGesturePermission)
                            }
                            GuideAction(R.string.full_onboarding_canopy_gesture_skip,R.drawable.ic_workspace_close,guide.managedGestureInput,reducedMotion,false,onClick=guide::skipManagedGesture)
                        }
                    }
                    FullOnboardingPage.TRACK_FILL -> {
                        GuideHeading(stringResource(R.string.full_onboarding_tracks_title))
                        GuideCaption(stringResource(R.string.full_onboarding_tracks_preparing,guide.trackPreparedCount),22)
                        LinearProgressIndicator(progress={guide.trackPreparedCount/25f},modifier=Modifier.width(300.dp))
                    }
                    FullOnboardingPage.TASK_MENU -> {
                        GuideHeading(stringResource(R.string.full_onboarding_tasks))
                        GuideCaption(stringResource(R.string.full_onboarding_tasks_hint),18)
                        GuideTaskMenu(guide,reducedMotion)
                        Box(Modifier.guideActionsReveal(guide.actionsAlpha,reducedMotion)) {
                            GuideAction(R.string.full_onboarding_enter_space,R.drawable.ic_window_side_arrow,guide.showGuideInput,reducedMotion,true,onClick=guide::finishMenu)
                        }
                    }
                    else -> if(!guide.page.movesToTarget) {
                        val title=when(guide.page) {
                            FullOnboardingPage.NAVIGATION,FullOnboardingPage.NAV_OPEN,FullOnboardingPage.NAV_APPS,FullOnboardingPage.NAV_ENVIRONMENT,FullOnboardingPage.NAV_SETTINGS,FullOnboardingPage.NAV_SHORTCUTS,FullOnboardingPage.APP_LAUNCH,FullOnboardingPage.NAV_MINIMIZED_INFO,FullOnboardingPage.NAV_MINIMIZE_ONE,FullOnboardingPage.NAV_MINIMIZE_MANY,FullOnboardingPage.NAV_RESTORE -> R.string.full_onboarding_navigation
                            FullOnboardingPage.APP_CENTER_NAV_OPEN,FullOnboardingPage.APP_CENTER_ENTRY,FullOnboardingPage.APP_CENTER_SCROLL,FullOnboardingPage.APP_CENTER_CATEGORY,FullOnboardingPage.APP_CENTER_INSTALLED,FullOnboardingPage.APP_CENTER_OPEN -> R.string.full_onboarding_app_center_title
                            in FullOnboardingPage.ENV_NAV_OPEN..FullOnboardingPage.ENV_SAVE -> R.string.full_onboarding_environment_title
                            in FullOnboardingPage.CANOPY_NAV_OPEN..FullOnboardingPage.CANOPY_GESTURE_RECORD -> R.string.full_onboarding_canopy_title
                            in FullOnboardingPage.TRACK_NAV_OPEN..FullOnboardingPage.TRACK_GESTURE_RECORD -> R.string.full_onboarding_tracks_title
                            FullOnboardingPage.RESIZE -> R.string.full_onboarding_resize
                            FullOnboardingPage.MOVE -> R.string.full_onboarding_move
                            FullOnboardingPage.SNAP_ENABLE,FullOnboardingPage.SNAP_EXPLAIN,FullOnboardingPage.SNAP_RIGHT,FullOnboardingPage.SNAP_TOP,FullOnboardingPage.SNAP_SWAP,FullOnboardingPage.SNAP_DETACH -> R.string.full_onboarding_snap_title
                            FullOnboardingPage.FOCUS_ENABLE,FullOnboardingPage.FOCUS_EXPLAIN,FullOnboardingPage.FOCUS_STORE,FullOnboardingPage.FOCUS_SWITCH,FullOnboardingPage.FOCUS_RESTORE,FullOnboardingPage.FOCUS_DISABLE -> R.string.full_onboarding_focus_title
                            else -> R.string.full_onboarding_side_reveal
                        }
                        GuideHeading(stringResource(title))
                    } else Unit
                }
            }
        }
    }
}

/** Independent, pre-mounted presentation of genuine task success, centered on its real object. */
@Composable
internal fun FullOnboardingSuccessSurface(scene: ImmersiveScene) {
    val guide=scene.onboarding
    val raster=rememberModelHostRaster(scene,FullOnboardingSuccessKey,null,inputEnabled=false)
    val visual=remember {ModelOcclusionVisual()}
    val reducedMotion=(scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val progress=guide.successProgress
    ModelRasterScope(raster) {
        ModelPresentationFrame(progress)
        // design-style: transparent-root Floating completion glyph only.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster) {guide.successAlpha},contentAlignment=Alignment.Center) {
            GuideSuccessMark(progress,reducedMotion)
        }
    }
}

/** Transparent contextual instruction, independent of the main learning title. */
@Composable
internal fun FullOnboardingCueSurface(scene: ImmersiveScene) {
    val guide=scene.onboarding
    val page=guide.page
    val revision=guide.cueRevision
    val raster=rememberModelHostRaster(scene,FullOnboardingCueKey,null)
    val visual=remember {ModelOcclusionVisual()}
    val reducedMotion=(scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val title=when(page) {
        FullOnboardingPage.SIDE_KEYBOARD -> R.string.full_onboarding_side_keyboard
        FullOnboardingPage.SIDE_TRANSLATION -> R.string.full_onboarding_side_translation
        FullOnboardingPage.SIDE_SNAP -> R.string.full_onboarding_side_snap
        FullOnboardingPage.SIDE_AGGREGATE -> R.string.full_onboarding_side_aggregate
        else -> null
    }
    val hint=when(page) {
        FullOnboardingPage.NAVIGATION -> R.string.full_onboarding_navigation_hint
        FullOnboardingPage.NAV_OPEN,FullOnboardingPage.APP_CENTER_NAV_OPEN,FullOnboardingPage.ENV_NAV_OPEN,FullOnboardingPage.CANOPY_NAV_OPEN,FullOnboardingPage.TRACK_NAV_OPEN -> R.string.full_onboarding_nav_open_hint
        FullOnboardingPage.APP_CENTER_ENTRY -> R.string.full_onboarding_app_center_entry_hint
        FullOnboardingPage.APP_CENTER_SCROLL -> R.string.full_onboarding_app_center_scroll_hint
        FullOnboardingPage.APP_CENTER_CATEGORY -> R.string.full_onboarding_app_center_category_hint
        FullOnboardingPage.APP_CENTER_INSTALLED -> R.string.full_onboarding_app_center_installed_hint
        FullOnboardingPage.APP_CENTER_OPEN -> R.string.full_onboarding_app_center_open_hint
        FullOnboardingPage.ENV_ENTRY -> R.string.full_onboarding_env_entry_hint
        FullOnboardingPage.ENV_DEFAULT -> R.string.full_onboarding_env_default_hint
        FullOnboardingPage.ENV_PANORAMA_ENTRY -> R.string.full_onboarding_env_panorama_entry_hint
        FullOnboardingPage.ENV_PHOTO_ENTRY -> R.string.full_onboarding_env_photo_entry_hint
        FullOnboardingPage.ENV_OBJECT_PLACE -> R.string.full_onboarding_env_object_place_hint
        FullOnboardingPage.ENV_OBJECT_SELECT -> R.string.full_onboarding_env_object_select_hint
        FullOnboardingPage.ENV_OBJECT_ROTATE -> R.string.full_onboarding_env_object_rotate_hint
        FullOnboardingPage.ENV_OBJECT_DELETE -> R.string.full_onboarding_env_object_delete_hint
        FullOnboardingPage.ENV_DRAW_ENTRY -> R.string.full_onboarding_env_draw_entry_hint
        FullOnboardingPage.ENV_DRAW -> R.string.full_onboarding_env_draw_hint
        FullOnboardingPage.ENV_REGION_SELECT -> R.string.full_onboarding_env_region_select_hint
        FullOnboardingPage.ENV_REGION_DELETE -> R.string.full_onboarding_env_region_delete_hint
        FullOnboardingPage.ENV_SAVE -> R.string.full_onboarding_env_save_hint
        FullOnboardingPage.NAV_APPS -> R.string.full_onboarding_nav_apps_hint
        FullOnboardingPage.NAV_ENVIRONMENT -> R.string.full_onboarding_nav_environment_hint
        FullOnboardingPage.NAV_SETTINGS -> R.string.full_onboarding_nav_settings_hint
        FullOnboardingPage.NAV_SHORTCUTS -> R.string.full_onboarding_nav_shortcuts_hint
        FullOnboardingPage.NAV_MINIMIZED_INFO -> R.string.full_onboarding_nav_minimized_hint
        FullOnboardingPage.NAV_MINIMIZE_ONE -> R.string.full_onboarding_nav_minimize_one_hint
        FullOnboardingPage.NAV_MINIMIZE_MANY -> R.string.full_onboarding_nav_minimize_many_hint
        FullOnboardingPage.NAV_RESTORE -> R.string.full_onboarding_nav_restore_hint
        FullOnboardingPage.APP_LAUNCH -> R.string.full_onboarding_demo_launch_hint
        FullOnboardingPage.MOVE -> R.string.full_onboarding_move_hint
        FullOnboardingPage.RESIZE -> R.string.full_onboarding_resize_hint
        FullOnboardingPage.SIDE_REVEAL -> R.string.full_onboarding_side_reveal_hint
        FullOnboardingPage.SIDE_KEYBOARD -> R.string.full_onboarding_side_keyboard_hint
        FullOnboardingPage.SIDE_TRANSLATION -> R.string.full_onboarding_side_translation_hint
        FullOnboardingPage.SIDE_SNAP -> R.string.full_onboarding_side_snap_hint
        FullOnboardingPage.SIDE_AGGREGATE -> R.string.full_onboarding_side_aggregate_hint
        FullOnboardingPage.SNAP_ENABLE -> R.string.full_onboarding_snap_enable_hint
        FullOnboardingPage.SNAP_EXPLAIN -> R.string.full_onboarding_snap_explain_hint
        FullOnboardingPage.SNAP_RIGHT -> R.string.full_onboarding_snap_right_hint
        FullOnboardingPage.SNAP_TOP -> R.string.full_onboarding_snap_top_hint
        FullOnboardingPage.SNAP_SWAP -> R.string.full_onboarding_snap_swap_hint
        FullOnboardingPage.SNAP_DETACH -> R.string.full_onboarding_snap_detach_hint
        FullOnboardingPage.FOCUS_ENABLE -> R.string.full_onboarding_focus_enable_hint
        FullOnboardingPage.FOCUS_EXPLAIN -> R.string.full_onboarding_focus_explain_hint
        FullOnboardingPage.FOCUS_STORE -> R.string.full_onboarding_focus_store_hint
        FullOnboardingPage.FOCUS_SWITCH -> R.string.full_onboarding_focus_switch_hint
        FullOnboardingPage.FOCUS_RESTORE -> R.string.full_onboarding_focus_restore_hint
        FullOnboardingPage.FOCUS_DISABLE -> R.string.full_onboarding_focus_disable_hint
        FullOnboardingPage.CANOPY_MANAGEMENT,FullOnboardingPage.TRACK_MANAGEMENT -> R.string.full_onboarding_canopy_management_hint
        FullOnboardingPage.CANOPY_MODE -> R.string.full_onboarding_canopy_mode_hint
        FullOnboardingPage.CANOPY_EXPLAIN -> R.string.full_onboarding_canopy_explain_hint
        FullOnboardingPage.CANOPY_ADD_FIRST,FullOnboardingPage.CANOPY_ADD_SECOND -> R.string.full_onboarding_canopy_add_hint
        FullOnboardingPage.CANOPY_MOVE -> R.string.full_onboarding_canopy_move_hint
        FullOnboardingPage.CANOPY_RESIZE -> R.string.full_onboarding_canopy_resize_hint
        FullOnboardingPage.CANOPY_REMOVE -> R.string.full_onboarding_canopy_remove_hint
        FullOnboardingPage.CANOPY_SWITCH_PANEL -> R.string.full_onboarding_canopy_switch_panel_hint
        FullOnboardingPage.CANOPY_SWITCH_EXPLAIN -> R.string.full_onboarding_canopy_switch_explain_hint
        FullOnboardingPage.CANOPY_SWITCH_SECOND -> R.string.full_onboarding_canopy_switch_second_hint
        FullOnboardingPage.CANOPY_GESTURE_RECORD,FullOnboardingPage.TRACK_GESTURE_RECORD -> R.string.full_onboarding_canopy_gesture_record_hint
        FullOnboardingPage.TRACK_MODE -> R.string.full_onboarding_tracks_mode_hint
        FullOnboardingPage.TRACK_EXPLAIN -> R.string.full_onboarding_tracks_explain_hint
        FullOnboardingPage.TRACK_ADD_FIRST,FullOnboardingPage.TRACK_ADD_SECOND,FullOnboardingPage.TRACK_ADD_THIRD -> R.string.full_onboarding_tracks_add_hint
        FullOnboardingPage.TRACK_REMOVE -> R.string.full_onboarding_tracks_remove
        FullOnboardingPage.TRACK_SWITCH_PANEL -> R.string.full_onboarding_tracks_switch_panel
        FullOnboardingPage.TRACK_SWITCH_EXPLAIN -> R.string.full_onboarding_tracks_switch_explain
        FullOnboardingPage.TRACK_ROTATE -> R.string.full_onboarding_tracks_rotate
        FullOnboardingPage.TRACK_SWITCH -> R.string.full_onboarding_tracks_switch
        else -> R.string.full_onboarding_move_hint
    }
    ModelRasterScope(raster) {
        ModelPresentationFrame(revision,guide.showCueInput,guide.currentTargetAlpha,guide.scrollDirection)
        // design-style: transparent-root Floating arrow and contextual text only.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster,onCommit={guide.recordCueFrame(revision)}) {
            guide.cueAlpha*guide.groupAlpha*(if(page==FullOnboardingPage.ENV_DRAW)1f else guide.environmentDrawingUiAlpha)*when {
                page==FullOnboardingPage.NAV_OPEN || page==FullOnboardingPage.APP_CENTER_NAV_OPEN || page==FullOnboardingPage.ENV_NAV_OPEN || page.managedNavOpen -> 1f-scene.navigationBar.revealProgress
                (page==FullOnboardingPage.APP_CENTER_ENTRY || page==FullOnboardingPage.ENV_ENTRY) && guide.demoId!=null -> 0f
                page==FullOnboardingPage.APP_CENTER_OPEN && guide.openedFileId!=null -> 0f
                page==FullOnboardingPage.APP_LAUNCH && guide.demoId!=null -> 0f
                else -> 1f
            }
        }) {
            val scrollDirection=guide.scrollDirection
            if(scrollDirection!=null) {
                Column(Modifier.fillMaxWidth().align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(scrollDirection==LessonScrollDirection.UP)GuidePointer(true,guide=guide,reducedMotion=reducedMotion)
                    GuideCaption(stringResource(if(scrollDirection==LessonScrollDirection.UP)R.string.full_onboarding_scroll_up else R.string.full_onboarding_scroll_down),22)
                    if(scrollDirection==LessonScrollDirection.DOWN)GuidePointer(false,guide=guide,reducedMotion=reducedMotion,down=true)
                }
            } else if(page.environmentTextOnly || page.managedExplain || page.managedRegionExplain) {
                Column(Modifier.fillMaxWidth().align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    GuideCaption(stringResource(hint),22)
                    if(page.hasCueNext)GuideCueNext(guide,revision,reducedMotion)
                }
            } else if(page.pointerDown) {
                Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    GuideCaption(stringResource(hint),22)
                    if(page.hasCueNext)GuideCueNext(guide,revision,reducedMotion)
                    GuidePointer(false,guide=guide,reducedMotion=reducedMotion,down=true)
                }
            } else if(page.pointerUp) {
                Column(Modifier.fillMaxWidth().align(Alignment.TopCenter),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(!page.movesToTarget)GuidePointer(true,guide=guide,reducedMotion=reducedMotion)
                    GuideCaption(stringResource(hint),23)
                    if(page.hasCueNext)GuideCueNext(guide,revision,reducedMotion)
                }
            } else {
                Row(Modifier.align(if(page.pointerRight)Alignment.CenterEnd else Alignment.CenterStart),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(!page.pointerRight)GuidePointer(false,guide=guide,reducedMotion=reducedMotion)
                    Column(Modifier.width(326.dp),horizontalAlignment=if(page.pointerRight)Alignment.End else Alignment.Start,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(title!=null)GuideCaption(stringResource(title),26,TextAlign.Start)
                        GuideCaption(stringResource(hint),22,if(page.pointerRight)TextAlign.End else TextAlign.Start)
                        if(page.hasCueNext)GuideCueNext(guide,revision,reducedMotion)
                    }
                    if(page.pointerRight)GuidePointer(false,true,guide,reducedMotion)
                }
            }
        }
    }
}

/** Two actual first-person frames; only the position and arrow reverse, never the right hand. */
@Composable
private fun ManagedSwipeIllustrations(direction:GestureDirection) {
    val vertical=direction==GestureDirection.UP || direction==GestureDirection.DOWN
    val positive=direction==GestureDirection.RIGHT || direction==GestureDirection.DOWN
    val sheet=ImageBitmap.imageResource(if(vertical)R.drawable.onboarding_tracks_swipe_hands else R.drawable.onboarding_canopy_swipe_hands)
    Row(horizontalArrangement=Arrangement.spacedBy(18.dp),verticalAlignment=Alignment.CenterVertically) {
        repeat(2) {frame ->
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(282.dp,204.dp).clip(RoundedCornerShape(16.dp)).workspaceClearGlassBackground(16.dp)) {
                    val atStart=(frame==0)==positive
                    val half=sheet.width/2
                    val painter=remember(sheet,frame) {BitmapPainter(sheet,IntOffset(frame*half,0),IntSize(half,sheet.height))}
                    val alignment=if(vertical) {
                        if(atStart)Alignment.TopStart else Alignment.BottomStart
                    } else if(atStart)Alignment.BottomStart else Alignment.BottomEnd
                    Image(painter,null,Modifier.align(alignment).size(if(vertical)142.dp else 172.dp),contentScale=ContentScale.Fit)
                    Canvas(Modifier.fillMaxSize()) {
                        val start=if(vertical)Offset(size.width*.73f,size.height*(if(positive).17f else .83f))
                            else Offset(size.width*(if(positive).18f else .82f),size.height*.38f)
                        val end=if(vertical)Offset(size.width*.73f,size.height*(if(positive).83f else .17f))
                            else Offset(size.width*(if(positive).82f else .18f),size.height*.38f)
                        val first=if(vertical)Offset(size.width*.94f,start.y+(end.y-start.y)*.25f)
                            else Offset(start.x+(end.x-start.x)*.25f,size.height*.06f)
                        val second=if(vertical)Offset(size.width*.94f,start.y+(end.y-start.y)*.75f)
                            else Offset(start.x+(end.x-start.x)*.75f,size.height*.06f)
                        val arc=Path().apply {moveTo(start.x,start.y);cubicTo(first.x,first.y,second.x,second.y,end.x,end.y)}
                        drawPath(arc,guidePointerAccent.copy(alpha=.22f),style=Stroke(8.dp.toPx(),cap=StrokeCap.Round))
                        drawPath(arc,guidePointerAccent,style=Stroke(2.5.dp.toPx(),cap=StrokeCap.Round))
                        val tangent=end-second
                        val length=tangent.getDistance()
                        val unit=tangent/length
                        val cross=Offset(-unit.y,unit.x)
                        val back=end-unit*14.dp.toPx()
                        drawLine(guidePointerAccent,end,back+cross*6.dp.toPx(),2.5.dp.toPx(),StrokeCap.Round)
                        drawLine(guidePointerAccent,end,back-cross*6.dp.toPx(),2.5.dp.toPx(),StrokeCap.Round)
                    }
                }
                GuideCaption(stringResource(if(frame==0)R.string.full_onboarding_canopy_fist else R.string.full_onboarding_canopy_open_hand),18)
            }
        }
    }
}

/** Reuse the actual clipped input rectangle and reveal clock for every explanatory cue. */
@Composable
private fun GuideCueNext(guide: FullSpaceOnboarding,revision: Int,reducedMotion: Boolean) {
    key(revision) {
        Box(Modifier.graphicsLayer {alpha=guide.currentTargetAlpha}.onGloballyPositioned {coordinates ->
            guide.recordCueActionBounds(revision,Rect(coordinates.positionInRoot(),Size(coordinates.size.width.toFloat(),coordinates.size.height.toFloat())))
        }) {
            GuideAction(R.string.full_onboarding_next,R.drawable.ic_window_side_arrow,guide.showCueInput,reducedMotion,true,onClick=guide::nextCue)
        }
    }
}

internal val guidePointerAccent=Color(0xFF9CDFFF) // design-style: fixed-figma-color guidePointerAccent
internal data class GuideChevron(val tip: Float,val shoulder: Float,val halfSpan: Float,val stroke: Float)
internal val guideRearChevron=GuideChevron(.48f,.74f,.18f,2.1f)
internal val guideLeadChevron=GuideChevron(.10f,.42f,.26f,2.8f)

/** Fixed direction, with the existing Stage clock moving soft light from tail to target. */
@Composable
private fun GuidePointer(up: Boolean,right: Boolean=false,guide: FullSpaceOnboarding,reducedMotion: Boolean,down: Boolean=false) {
    val frame=if(reducedMotion)0 else guide.pointerFrame
    val reveal=guide.currentTargetAlpha
    ModelPresentationFrame(frame,reveal)
    Canvas(Modifier.size(42.dp)) {
        fun point(x: Float,y: Float)=when {
            up -> Offset(y*size.width,x*size.height)
            down -> Offset(y*size.width,(1f-x)*size.height)
            else -> Offset((if(right)1f-x else x)*size.width,y*size.height)
        }
        val focus=if(reducedMotion)1f else reveal
        val phase=frame.toFloat()/FullSpaceOnboarding.PointerFlowFrames
        val wave=if(reducedMotion)0f else minOf((phase/.12f).coerceIn(0f,1f),((1f-phase)/.16f).coerceIn(0f,1f))
        val crest=.79f-.67f*phase
        fun pulse(at: Float): Float {
            val t=(1f-kotlin.math.abs(crest-at)/.29f).coerceIn(0f,1f)
            return t*t*wave
        }
        val rearPulse=pulse(.58f)
        val leadPulse=pulse(.20f)
        val haloCenter=point(.24f,.5f)
        val haloRadius=size.minDimension*.40f
        drawCircle(Brush.radialGradient(listOf(guidePointerAccent.copy(alpha=.20f+.08f*focus+.22f*leadPulse),Color.Transparent),
            center=haloCenter,radius=haloRadius),radius=haloRadius,center=haloCenter)
        if(wave>0f) {
            val glowCenter=point(crest,.5f)
            val radius=size.minDimension*.23f
            drawCircle(Brush.radialGradient(listOf(guidePointerAccent.copy(alpha=.30f*wave),Color.Transparent),
                center=glowCenter,radius=radius),radius=radius,center=glowCenter)
        }
        fun chevron(spec: GuideChevron,color: Color,light: Float) {
            val (tip,shoulder,halfSpan,width)=spec
            val path=Path().apply {
                val a=point(shoulder,.5f-halfSpan)
                val b=point(tip,.5f)
                val c=point(shoulder,.5f+halfSpan)
                moveTo(a.x,a.y);lineTo(b.x,b.y);lineTo(c.x,c.y)
            }
            drawPath(path,Color.Black.copy(alpha=.28f),style=Stroke((width+2.4f).dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            drawPath(path,guidePointerAccent.copy(alpha=.14f+.26f*light),style=Stroke((width+3.2f+light).dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            drawPath(path,color,style=Stroke(width.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
        chevron(guideRearChevron,guidePointerAccent.copy(alpha=.53f+.40f*rearPulse),rearPulse)
        chevron(guideLeadChevron,Color.White.copy(alpha=(.84f+.10f*focus+.16f*leadPulse).coerceAtMost(1f)),leadPulse)
    }
}

private fun Modifier.guideActionsReveal(progress: Float,reducedMotion: Boolean)=graphicsLayer {
    alpha=progress
    translationY=if(reducedMotion)0f else (1f-progress)*9.dp.toPx()
}

/** Static reference illustrations: both input methods are available without a selection. */
@Composable
private fun GuideInputIllustration(image: Int,label: Int,handOverlay: Boolean=false) {
    Column(Modifier.width(310.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(178.dp)) {
            Image(painterResource(image),contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
            if(handOverlay) {
                // Same 400×230 illustration coordinate frame; keep the dorsal hand's
                // native aspect ratio and align the pinch to the existing target.
                Image(painterResource(R.drawable.onboarding_input_hand_dorsal),contentDescription=null,
                    modifier=Modifier.offset(x=137.4.dp,y=45.3.dp).size(width=158.1.dp,height=105.4.dp),
                    contentScale=ContentScale.Fit)
            }
        }
        GuideCaption(stringResource(label),20)
    }
}

/** Same clear-glass surface and press/hover motion as the desktop navigation controls. */
@Composable
private fun GuideTaskMenu(guide: FullSpaceOnboarding,reducedMotion: Boolean) {
    val completed=guide.completedTasks
    val player=LocalAudioEffectPlayer.current
    Column(Modifier.fillMaxWidth().guideActionsReveal(guide.actionsAlpha,reducedMotion),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        FullOnboardingCategory.entries.forEach {category ->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(104.dp),contentAlignment=Alignment.CenterStart) {
                    GuideCaption(stringResource(category.label),18,TextAlign.Start)
                }
                val tasks=FullOnboardingTask.entries.filter {it.category==category}
                tasks.forEach {task ->
                    val done=task.id in completed
                    val enabled=guide.showGuideInput
                    GuideInteractiveSurface(Modifier.weight(1f).height(64.dp),enabled,reducedMotion,
                        onClick={player.playSystem(SpatialSoundEffect.OpClick);guide.selectTask(task)}) {
                        Column(Modifier.fillMaxSize().workspaceClearGlassBackground(14.dp).padding(horizontal=4.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            GuideCaption(stringResource(task.label),17)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                if(done)Icon(painterResource(R.drawable.ic_environment_done),contentDescription=null,
                                    tint=guideSuccessAccent,modifier=Modifier.size(14.dp))
                                if(done)Text(stringResource(R.string.full_onboarding_task_complete),color=guideSuccessAccent,
                                    style=PicoTheme.typography.bodyMedium,fontSize=14.sp)
                                else GuideCaption(stringResource(R.string.full_onboarding_task_incomplete),14)
                            }
                        }
                    }
                }
                repeat(4-tasks.size) {Spacer(Modifier.weight(1f))}
            }
        }
    }
}

/** Stable input region, animated whole control; no ripple or rectangular press tint. */
@Composable
private fun GuideInteractiveSurface(modifier: Modifier,enabled: Boolean,reducedMotion: Boolean,onClick: ()->Unit,content: @Composable ()->Unit) {
    val interaction=remember {MutableInteractionSource()}
    val motion=rememberWorkspaceCardMotion(interaction,enabled)
    Box(modifier.then(motion.hitRegion).clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center) {
        Box(Modifier.fillMaxSize().then(motion.transform(hoverScale=if(reducedMotion).02f else .06f,
            hoverLift=if(reducedMotion)0.dp else 2.dp,pressScale=.06f)),contentAlignment=Alignment.Center) {content()}
    }
}

@Composable
private fun GuideAction(label: Int,icon: Int,enabled: Boolean,reducedMotion: Boolean,primary: Boolean,onClick: ()->Unit) {
    val player=LocalAudioEffectPlayer.current
    GuideInteractiveSurface(Modifier.width(164.dp).height(44.dp),enabled,reducedMotion,
        onClick={player.playSystem(SpatialSoundEffect.OpClick);onClick()}) {
        val base=Modifier.fillMaxSize().graphicsLayer {alpha=if(enabled)1f else .55f}
        val surface=if(primary)base.workspaceClearGlassBackground(22.dp) else base
        Row(surface,horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
            Icon(painterResource(icon),contentDescription=null,tint=Color.White,modifier=Modifier.size(20.dp))
            GuideCaption(stringResource(label),18)
        }
    }
}

private val guideSuccessAccent = Color(0xFF4CF39B) // design-style: fixed-figma-color guideSuccessAccent

/** A single high-contrast green visual acknowledgement, with a drawn check and soft halo. */
@Composable
private fun GuideSuccessMark(progress: Float,reducedMotion: Boolean) {
    Canvas(Modifier.size(164.dp).graphicsLayer {
        alpha=progress
        val spring=if(reducedMotion)1f else .72f+.28f*progress+.14f*kotlin.math.sin(progress*Math.PI).toFloat()
        scaleX=spring;scaleY=spring
    }) {
        val radius=size.minDimension*.39f
        drawCircle(Brush.radialGradient(listOf(guideSuccessAccent.copy(alpha=.35f),guideSuccessAccent.copy(alpha=.10f),Color.Transparent),radius=size.minDimension*.5f))
        drawCircle(guideSuccessAccent.copy(alpha=.12f),radius=radius)
        drawCircle(guideSuccessAccent,radius=radius,style=Stroke(3.dp.toPx()))
        val a=Offset(size.width*.28f,size.height*.50f)
        val b=Offset(size.width*.44f,size.height*.65f)
        val c=Offset(size.width*.72f,size.height*.36f)
        val length=(progress*1.6f).coerceIn(0f,1f)
        val first=(length/.38f).coerceIn(0f,1f)
        val second=((length-.38f)/.62f).coerceIn(0f,1f)
        val stroke=8.dp.toPx()
        drawLine(guideSuccessAccent,a,a+(b-a)*first,stroke,StrokeCap.Round)
        if(second>0f)drawLine(guideSuccessAccent,b,b+(c-b)*second,stroke,StrokeCap.Round)
    }
}

@Composable
private fun GuideHeading(text: String) {
    Text(text, color = Color.White,
        style = PicoTheme.typography.titleLarge.copy(shadow = Shadow(Color.Black.copy(alpha = .42f), Offset(0f, 2f), 6f)),
        fontSize = 40.sp, lineHeight = 50.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
}

@Composable
private fun GuideCaption(text: String, size: Int, alignment: TextAlign=TextAlign.Center) {
    Text(text, color = Color.White.copy(alpha = .88f),
        style = PicoTheme.typography.bodyMedium.copy(lineBreak=LineBreak.Heading,shadow = Shadow(Color.Black.copy(alpha = .42f), Offset(0f, 1f), 4f)),
        fontSize = size.sp, lineHeight = (size + 6).sp, textAlign = alignment)
}

@Composable
private fun GuideEnvironmentTile(label: String, id: String?, selected: Boolean, enabled: Boolean, reducedMotion: Boolean, onClick: () -> Unit) {
    val player=LocalAudioEffectPlayer.current
    val corner=12.dp
    val shape=RoundedCornerShape(corner)
    Column(Modifier.width(202.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GuideInteractiveSurface(Modifier.fillMaxWidth().height(103.dp),enabled,reducedMotion,
            onClick={player.playSystem(SpatialSoundEffect.OpClick);onClick()}) {
            Box(Modifier.fillMaxSize().clip(shape)) {
            Image(painterResource(workspaceEnvironmentThumbnail(id)), contentDescription = label,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if(selected) {
                // The approved selection outline is drawn inward from the exact same clip contour.
                Canvas(Modifier.matchParentSize()) {
                    val stroke=3.dp.toPx()
                    drawRoundRect(guideSuccessAccent,topLeft=Offset(stroke/2f,stroke/2f),
                        size=Size(size.width-stroke,size.height-stroke),
                        cornerRadius=CornerRadius(corner.toPx()-stroke/2f),style=Stroke(stroke))
                }
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(28.dp).background(guideSuccessAccent,RoundedCornerShape(50)),contentAlignment=Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_environment_done),contentDescription=stringResource(R.string.full_onboarding_selected),tint=Color.Black,modifier=Modifier.size(22.dp))
                }
            }
        }
        }
        GuideCaption(if(selected)"$label · ${stringResource(R.string.full_onboarding_selected)}" else label,16)
    }
}
