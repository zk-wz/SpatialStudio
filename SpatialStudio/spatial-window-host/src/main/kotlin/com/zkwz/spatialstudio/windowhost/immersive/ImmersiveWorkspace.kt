package com.zkwz.spatialstudio.windowhost

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.core.content.ContextCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.pico.spatial.ui.foundation.gesture.*
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

const val IMMERSIVE_WORKSPACE_ID="immersive-workspace"

/** Only declaration membership belongs to the SpatialView composition, never live layout values. */
private data class ChromeAttachments(val window: ModelWindow, val parts: List<ModelChromePart>)

/** Existing SDK attachment IDs retain the very same content function across membership changes. */
private class ModelAttachmentContents(private val scene: ImmersiveScene) {
    private class AttachmentContent(scene: ImmersiveScene,content: @Composable ()->Unit,receivesKeyboardInput: ()->Boolean, owner: ()->WindowId?) {
        var keyboardOwner by mutableStateOf(owner)
        var content by mutableStateOf(content,referentialEqualityPolicy())
        var receivesKeyboardInput by mutableStateOf(receivesKeyboardInput)
        val render: @Composable ()->Unit = {
            ModelAttachmentKeyboard(scene,this.receivesKeyboardInput(),keyboardOwner())
            this.content()
        }
    }
    private val attachments=mutableMapOf<Any,AttachmentContent>()
    private val declared=mutableSetOf<Any>()
    fun begin() {declared.clear()}
    /** Every native attachment declares keyboard capability here; non-editor models default to deny. */
    fun attach(builder: AttachmentPanelBuilder,key: Any,size: IntSize?=null,receivesKeyboardInput: ()->Boolean={false}, owner: ()->WindowId?={null},
        content: @Composable ()->Unit) {
        declared+=key
        val entry=attachments.getOrPut(key) {AttachmentContent(scene,content,receivesKeyboardInput,owner)}
        entry.keyboardOwner=owner
        entry.content=content;entry.receivesKeyboardInput=receivesKeyboardInput
        builder.AttachmentPanel(key,size=size,alignment=AttachmentPanelComponent.Alignment.CENTER,content=entry.render)
    }
    fun finish() {
        attachments.keys.retainAll(declared)
        navigationCards.keys.removeAll { it !in declared }
        // The SDK can refresh membership without recomposing the surrounding workspace.
        windows.keys.removeAll {scene.windows[it.id]!==it}
        panels.keys.removeAll {scene.panels.entries[it.key]!==it}
    }
    private val navigationCards = mutableMapOf<NavigationCardKey, @Composable () -> Unit>()
    fun navigationCard(key: NavigationCardKey, content: @Composable (NavigationCardKey) -> Unit): @Composable () -> Unit =
        navigationCards.getOrPut(key) {{ content(key) }}
    private class WindowContents(scene: ImmersiveScene,window: ModelWindow) {
        val owner: ()->WindowId? = {window.id}
        val body: @Composable ()->Unit = {ModelHostedSurface(scene,window)}
        val chrome=ModelChromePart.entries.associateWith {part ->
            val content: @Composable ()->Unit={ModelWindowToolbar(scene,window,part)}
            content
        }
    }
    private val windows=mutableMapOf<ModelWindow,WindowContents>()
    private class PanelContents(scene: ImmersiveScene,entry: ModelPanelEntry) {
        val keyboard: ()->Boolean = {entry.receivesKeyboardInput}
        val owner: ()->WindowId? = {entry.owner}
        val body: @Composable ()->Unit = {ModelPanelSurface(scene,entry,scene.panels)}
    }
    private val panels=mutableMapOf<ModelPanelEntry,PanelContents>()
    fun attachBody(builder: AttachmentPanelBuilder,window: ModelWindow) {
        val body=windows.getOrPut(window) {WindowContents(scene,window)}
        attach(builder,scene.contentKey(window.id),receivesKeyboardInput={true},owner=body.owner,content=body.body)
    }
    fun chrome(window: ModelWindow,part: ModelChromePart): @Composable ()->Unit=
        windows.getOrPut(window) {WindowContents(scene,window)}.chrome.getValue(part)
    fun attachPanel(builder: AttachmentPanelBuilder,entry: ModelPanelEntry) {
        val panel=panels.getOrPut(entry) {PanelContents(scene,entry)}
        attach(builder,entry.key,receivesKeyboardInput=panel.keyboard,owner=panel.owner,content=panel.body)
    }
}

/** Keep cursor state reads out of the SpatialView/attachment composition. */
private fun Modifier.modelDragPointerIcon(scene: ImmersiveScene,activity: ComponentActivity): Modifier=composed {
    val dragging=scene.mouseControl
    val icon=remember(activity,dragging) {PointerIcon(android.view.PointerIcon.getSystemIcon(activity,
        if(dragging)android.view.PointerIcon.TYPE_NULL else android.view.PointerIcon.TYPE_ARROW))}
    pointerHoverIcon(icon,overrideDescendants=dragging)
}

/** Independent Stage Activity, with no source WindowContainer and no Linux Activity forwarding. */
class ImmersiveWorkspaceActivity : ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    private val interaction by lazy { getSharedPreferences("workspace-interaction", MODE_PRIVATE) }
    private var askedForRoomData = false
    private var roomPermissionResult by mutableStateOf<((Boolean) -> Unit)?>(null)
    private var requesting by mutableStateOf<String?>(null)
    private var permissionResult: ((Boolean) -> Unit)? = null
    private val permission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        finishPermission(it)
    }

    private fun granted(name: String) = ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED

    private fun finishPermission(granted: Boolean) {
        val callback = permissionResult
        requesting = null
        permissionResult = null
        callback?.invoke(granted)
    }

    /** Optional room data for an explicit opening or furniture grab; denial leaves placement free. */
    internal fun requestRoomData(result: (Boolean) -> Unit) {
        when {
            granted(RoomSensing.PERMISSION) -> result(true)
            askedForRoomData -> result(false)
            else -> {
                askedForRoomData = true
                roomPermissionResult = result
            }
        }
    }

    /** Android only supports one active permission dialog. Dispatch on demand, never from a frame tick. */
    @Composable
    internal fun TrackingPermissions(scene: ImmersiveScene, ready: Boolean) {
        val lifecycleState by lifecycle.currentStateAsState()
        val desktop = scene.shell.desktop.state
        val mode by remember(desktop) { desktop.map { it.mode }.distinctUntilChanged() }
            .collectAsStateWithLifecycle(initialValue = desktop.value.mode)
        val profile by scene.gestures.profiles.state.collectAsStateWithLifecycle()
        val onboarding = scene.onboarding.active
        val practicing = onboarding && scene.onboarding.managedGestureInput
        val explicit = scene.handPermissionRequested
        val room = roomPermissionResult != null
        DisposableEffect(scene) {
            onDispose {
                permissionResult = null
                roomPermissionResult = null
            }
        }
        LaunchedEffect(scene, lifecycleState, ready, mode, profile.enabled, profile.phase, onboarding, practicing,
            explicit, room, requesting) {
            if (lifecycle.currentState != Lifecycle.State.RESUMED || requesting != null) return@LaunchedEffect
            val name = when {
                room -> RoomSensing.PERMISSION
                !ready && !explicit -> return@LaunchedEffect
                !explicit && !onboarding && !interaction.getBoolean("corner-eye-permission-requested", false) &&
                    !granted(ImmersiveScene.EYE_PERMISSION) -> {
                    interaction.edit().putBoolean("corner-eye-permission-requested", true).apply()
                    ImmersiveScene.EYE_PERMISSION
                }
                (explicit || scene.handPermissionRequired) && shouldRequestHandTracking(mode, profile, onboarding, practicing,
                    interaction.getBoolean("hand-tracking-permission-requested", false), explicit) -> ShellHandTracking.PERMISSION
                else -> return@LaunchedEffect
            }
            permissionResult = when (name) {
                RoomSensing.PERMISSION -> roomPermissionResult.also { roomPermissionResult = null }
                ShellHandTracking.PERMISSION -> scene.handTrackingCallback()
                else -> { _ -> scene.syncEyeTracking() }
            }
            if (name == ShellHandTracking.PERMISSION) {
                if (granted(name)) {
                    finishPermission(true)
                    return@LaunchedEffect
                }
                interaction.edit().putBoolean("hand-tracking-permission-requested", true).apply()
            }
            requesting = name
            try { permission.launch(name) }
            catch (_: IllegalStateException) { finishPermission(false) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("workspace-permission", requesting)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requesting = savedInstanceState?.getString("workspace-permission")
        askedForRoomData = requesting == RoomSensing.PERMISSION
        spatialDelegate.setSpatialContent()
    }
}

/** Application-owned switch action; the Stage provides its existing navigation confirmation surface. */
data class WorkspaceExitPrompt(val title: String, val enabled: Boolean, val onConfirm: (Set<WindowId>) -> Unit)

@Composable
fun ImmersiveWorkspace(host: SpatialWindowHost,
    navigationIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,
    exitPrompt: WorkspaceExitPrompt) {
    val activity=LocalContext.current as ComponentActivity
    val provider=activity.applicationContext as SpatialWindowHostProvider
    val environments=provider.immersiveEnvironments
    val scene=remember(host,activity) { ImmersiveScene(host,activity) }
    val latestExitPrompt=rememberUpdatedState(exitPrompt)
    val latestNavigationIcon=rememberUpdatedState(navigationIcon)
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    DisposableEffect(scene,focusManager) {
        scene.clearNativeFocus={focusManager.clearFocus(force=true)}
        onDispose {scene.clearNativeFocus={}}
    }
    val touchpadSpeed by provider.linuxTouchpadScrollPercent.collectAsState(TouchpadScrollSpeed.DEFAULT)
    LaunchedEffect(scene,touchpadSpeed) {scene.touchpadScrollPercent=touchpadSpeed}
    val gazeCursor by provider.immersiveGazeCursorEnabled.collectAsState(false)
    LaunchedEffect(scene,gazeCursor) {scene.gazeCursorEnabled=gazeCursor}
    LaunchedEffect(scene,provider) {
        provider.windowDragScroll.collect {scene.updateDragScrollMode(it)}
    }
    LaunchedEffect(scene,provider) {
        provider.windowHandProtection.collect {scene.updateHandProtectionMode(it)}
    }
    environments?.let { ImmersiveEnvironment(scene, it) }
    LaunchedEffect(scene) {
        awaitSceneFrameWithBackdrop(scene)
        scene.markEntryBackdropPresented()
    }
    LaunchedEffect(scene, environments) {
        if (environments == null) awaitEntryBackdropFrame(scene)
        snapshotFlow { scene.entryEnvironmentPresented }.first { it }
        scene.prepareGestureEntry()
    }
    val keyboard by provider.linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
    val method by provider.linuxInputMethod.collectAsState(LinuxInputMethod.SYSTEM)
    DisposableEffect(activity) {
        val previous=activity.window.attributes.softInputMode
        activity.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        onDispose {activity.window.setSoftInputMode(previous)}
    }
    LaunchedEffect(scene,keyboard,method) {scene.configureIme(keyboard,method)}
    DisposableEffect(scene) {
        val previous=activity.window.callback
        val callback=object: Window.Callback by previous {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                val handled=scene.uiInput.dispatchWindowPointer(event) || previous.dispatchTouchEvent(event)
                scene.finishGripPacket(event)
                if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)
                    activity.window.decorView.post {scene.focusHardwareKeyboard()}
                return handled
            }
            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                val handled=scene.uiInput.dispatchWindowPointer(event) || previous.dispatchGenericMotionEvent(event)
                scene.finishGripPacket(event)
                if(event.actionMasked==MotionEvent.ACTION_BUTTON_RELEASE || event.actionMasked==MotionEvent.ACTION_CANCEL)
                    activity.window.decorView.post {scene.focusHardwareKeyboard()}
                return handled
            }
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                // Attachment focus changes are not a terminal for a held spatial gesture.
                if(hasFocus || !scene.modelDragActive && !scene.shell.spanEditActive) {
                    scene.editorWindowFocus(hasFocus)
                }
                previous.onWindowFocusChanged(hasFocus)
            }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                return scene.dispatchKeyboardEvent(event,previous::dispatchKeyEvent)
            }
        }
        activity.window.callback=callback
        val back=object: androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {scene.backFromPlatform()}
        }
        activity.onBackPressedDispatcher.addCallback(activity,back)
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event ->
            when(event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> scene.visibility(true)
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> scene.resumeHandTracking()
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> scene.pauseInput()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> scene.visibility(false)
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {back.remove();activity.lifecycle.removeObserver(observer);if(activity.window.callback===callback)activity.window.callback=previous;scene.close()}
    }
    LaunchedEffect(scene) {
        while(isActive)withFrameNanos {scene.tick(it)}
    }
    ModelHardwareKeyboard(scene)
    ModelKeyboardPanel(scene)
    SideEffect {scene.recordComposition()}
    if(activity is ImmersiveWorkspaceActivity)WorkspacePermissions(activity,scene)
    // The Stage caller can update its exit prompt or icon provider independently of all SDK hosts.
    val surfaces: @Composable ()->Unit=remember(scene) {{
        val icon: @Composable (WindowRecord?, ()->Unit)->Unit = {record,requestFrame ->
            latestNavigationIcon.value(record,requestFrame)
        }
        ModelWindowActionPanels(scene,icon)
        WorkspaceSpatialView(scene,icon,latestExitPrompt)
    }}
    surfaces()
}

@Composable
private fun WorkspacePermissions(activity: ImmersiveWorkspaceActivity,scene: ImmersiveScene) {
    val workspace=scene.host.workspace.state.collectAsStateWithLifecycle()
    val ready by remember(scene,workspace) {derivedStateOf(structuralEqualityPolicy()) {
        scene.presentationReady && workspace.value.mode==WorkspaceMode.IMMERSIVE && !workspace.value.switching
    }}
    activity.TrackingPermissions(scene,ready)
}

@Composable
private fun WorkspaceSpatialView(scene: ImmersiveScene,navigationIcon: @Composable (WindowRecord?, ()->Unit)->Unit,
    latestExitPrompt: State<WorkspaceExitPrompt>) {
    val activity=scene.activity
    val density=androidx.compose.ui.platform.LocalDensity.current
    val chromeSize=with(density) {IntSize(ModelWindowChrome.WIDTH_DP.dp.roundToPx(),ModelWindowChrome.HEIGHT_DP.dp.roundToPx())}
    val navigationSize=with(density) {IntSize(ShellNavigationBar.Width.roundToPx(),ShellNavigationBar.Height.roundToPx())}
    val navigationCardSize=with(density) {IntSize(NavigationCardGeometry.CardWidth.dp.roundToPx(),
        NavigationCardGeometry.CardHeight.dp.roundToPx())}
    val navigationUtilityGlassSize=with(density) {IntSize(ShellNavigationBar.UtilityGlassWidth.roundToPx(),ShellNavigationBar.UtilityGlassHeight.roundToPx())}
    val navigationUtilityTooltipSize=with(density) {IntSize(ShellNavigationBar.UtilityTooltipWidth.roundToPx(),ShellNavigationBar.UtilityTooltipHeight.roundToPx())}
    val navigationShortcutSize=with(density) {IntSize(ShellNavigationBar.ShortcutWidth.roundToPx(),ShellNavigationBar.ShortcutHeight.roundToPx())}
    val navigationOperationSize=with(density) {IntSize(ShellNavigationBar.OperationWidth.roundToPx(),ShellNavigationBar.OperationHeight.roundToPx())}
    val navigationTitleSize=with(density) {IntSize(ShellNavigationBar.TitleWidth.roundToPx(),ShellNavigationBar.TitleHeight.roundToPx())}
    val guideSize=with(density) {IntSize(PassthroughGuideLayout.width.roundToPx(),PassthroughGuideLayout.height.roundToPx())}
    val notificationSize=with(density) {IntSize(ShellNotificationLayout.width.roundToPx(),ShellNotificationLayout.height.roundToPx())}
    val onboardingSize=with(density) {IntSize(FullSpaceOnboarding.Width.roundToPx(),FullSpaceOnboarding.Height.roundToPx())}
    val onboardingCueSize=with(density) {IntSize(FullSpaceOnboarding.CueWidth.roundToPx(),FullSpaceOnboarding.CueHeight.roundToPx())}
    val onboardingSuccessSize=with(density) {IntSize(FullSpaceOnboarding.SuccessSize.roundToPx(),FullSpaceOnboarding.SuccessSize.roundToPx())}
    val sideHintSize=with(density) {IntSize(SIDE_HINT_WIDTH_DP.dp.roundToPx(),SIDE_HINT_HEIGHT_DP.dp.roundToPx())}
    val desktop = scene.shell.desktop.state.collectAsStateWithLifecycle()
    val windowAttachments by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.windows.values.filter {it.hostContent!=null && it.placed}
    }}
    // Observe commits inside the membership calculation. A revision alone must not
    // invalidate SpatialView or redeclare the same native attachments.
    val chromeWindows by remember(scene, desktop) {derivedStateOf(structuralEqualityPolicy()) {
        desktop.value
        scene.windows.values.mapNotNull { window ->
            if (!window.placed || window.minimized) null
            else scene.shell.chromeParts(window).takeIf { it.isNotEmpty() }?.let { ChromeAttachments(window, it) }
        }
    }}
    val panelAttachments by remember(scene, desktop) {derivedStateOf(structuralEqualityPolicy()) {
        desktop.value
        scene.panels.entries.values.filter {scene.componentExposure(it.key,it.owner)!=ShellComponentExposure.NONE}.sortedBy {it.order}
    }}
    val navigationKeys by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.navigationBar.cardRecords.keys.map(::NavigationCardKey)
    }}
    val badgeVisible by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.region.surfaceVisible(scene.region.desktopBadgeKey)
    }}
    val tooltipVisible by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.region.surfaceVisible(scene.region.tooltipKey)
    }}
    val sideHintVisible by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {scene.sideControlHint!=null}}
    val contents=remember(scene) {ModelAttachmentContents(scene)}
    val navigationContent: @Composable ()->Unit=remember(scene) {{ShellNavigationSurface(scene)}}
    val navigationCard: @Composable (NavigationCardKey)->Unit=remember(scene) {{ key ->
        ShellNavigationCardSurface(scene,key,navigationIcon)
    }}
    val navigationUtilityGlass: @Composable ()->Unit=remember(scene) {{ShellNavigationUtilityGlass(scene)}}
    val navigationUtilityRail: @Composable ()->Unit=remember(scene) {{ShellNavigationUtilityRail(scene)}}
    val navigationUtilityTooltip: @Composable ()->Unit=remember(scene) {{ShellNavigationUtilityTooltip(scene)}}
    val navigationShortcutsGlass: @Composable ()->Unit=remember(scene) {{ShellNavigationShortcutsGlass(scene)}}
    val navigationShortcuts: @Composable ()->Unit=remember(scene) {{ShellNavigationShortcuts(scene)}}
    val navigationOperation: @Composable ()->Unit=remember(scene) {{ShellNavigationOperation(scene, latestExitPrompt.value)}}
    val navigationTitle: @Composable ()->Unit=remember(scene) {{ShellNavigationTitle(scene)}}
    val navigationOverflowCard: @Composable ()->Unit=remember(scene) {{ShellNavigationOverflowCardSurface(scene)}}
    val regionBarContent: @Composable ()->Unit=remember(scene) {{ShellRegionBar(scene,scene.region)}}
    val regionTooltipContent: @Composable ()->Unit=remember(scene) {{ShellRegionTooltip(scene,scene.region)}}
    val regionDesktopBadgeContent: @Composable ()->Unit=remember(scene) {{ShellRegionDesktopBadge(scene,scene.region)}}
    val menuSurfaceKey = scene.region.menuKey
    val regionMenuContent: @Composable () -> Unit = remember(scene, menuSurfaceKey) {
        { ShellRegionMenu(scene, scene.region, menuSurfaceKey, navigationIcon) }
    }
    val regionOperationsContent: @Composable ()->Unit=remember(scene) {{ShellRegionOperations(scene,scene.region)}}
    val regionEmptyContents: Map<String,@Composable ()->Unit> = remember(scene) {
        scene.region.allEmptyKeys.associateWith {key -> @Composable {ShellEmptyRegion(scene,scene.region,key)}}
    }
    val mount: (com.pico.spatial.core.container.SpatialViewContent,com.pico.spatial.ui.foundation.content.SpatialViewAttachments)->Unit=
        remember(scene,chromeSize,navigationSize,guideSize,density,notificationSize,onboardingSize,onboardingCueSize,onboardingSuccessSize,sideHintSize) {{_,attachments ->
            scene.mount(attachments,chromeSize,navigationSize,guideSize,density,notificationSize,onboardingSize,onboardingCueSize,onboardingSuccessSize,sideHintSize)}}
    PicoTheme {
        SideEffect {scene.recordSpatialContentComposition()}
        SpatialView(
            modifier=Modifier.fillMaxSize()
                .modelDragPointerIcon(scene,activity)
                .pointerInput(scene) {
                    awaitPointerEventScope {
                        while(true) {
                            val event=awaitPointerEvent(PointerEventPass.Initial)
                            val handled=scene.uiInput.dispatchSource(event)
                            if(!scene.uiInput.ignoresSourceSample)scene.raw(event,contentEvents=!handled)
                            if(handled)event.changes.forEach {it.consume()}
                            awaitPointerEvent(PointerEventPass.Final)
                            // A terminal event always reaches the owner that accepted its Down; the
                            // Initial pass only decides whether a new capture may start.
                            scene.finishRaw(event);scene.uiInput.finishSpatial(event)
                        }
                    }
                }
                .pointerInput(scene) {
                    detectSpatialPointerEvent(activity,targetedToEntity=null,onEvent=scene::pointer)
                }
                .pointerInput(scene) {
                    detectSpatialDragGesture(activity,TargetEntity.any(scene::isGestureControl),
                        onDragStart=scene::beginDrag,onDragEnd=scene::endGesture,onDragCancel=scene::cancelGesture,onDrag=scene::drag)
                },
            attachments={
                contents.begin()
                if(scene.onboarding.active) {
                    if(scene.onboarding.positioned) {
                        contents.attach(this,FullSpaceOnboardingKey,size=onboardingSize) {FullSpaceOnboardingSurface(scene)}
                        contents.attach(this,FullOnboardingSuccessKey,size=onboardingSuccessSize) {FullOnboardingSuccessSurface(scene)}
                    }
                    if(scene.onboarding.page.hasCue)contents.attach(this,FullOnboardingCueKey,size=onboardingCueSize) {FullOnboardingCueSurface(scene)}
                    if(scene.navigationAttachmentAllowed) {
                        contents.attach(this,ShellNavigationBar.KEY,size=navigationSize,content=navigationContent)
                        if(scene.onboarding.teachingPanel) {
                            navigationKeys.forEach {key ->
                                contents.attach(this,key,size=navigationCardSize,content=contents.navigationCard(key,navigationCard))
                            }
                            contents.attach(this,ShellNavigationBar.UTILITY_GLASS_KEY,size=navigationUtilityGlassSize,content=navigationUtilityGlass)
                            contents.attach(this,ShellNavigationBar.UTILITY_RAIL_KEY,size=navigationUtilityGlassSize,content=navigationUtilityRail)
                            contents.attach(this,ShellNavigationBar.SHORTCUTS_GLASS_KEY,size=navigationShortcutSize,content=navigationShortcutsGlass)
                            contents.attach(this,ShellNavigationBar.SHORTCUTS_KEY,size=navigationShortcutSize,content=navigationShortcuts)
                            contents.attach(this,ShellNavigationBar.TITLE_KEY,size=navigationTitleSize,content=navigationTitle)
                            if(scene.onboarding.page.managedNavigation)
                                contents.attach(this,ShellNavigationBar.OPERATION_KEY,size=navigationOperationSize,content=navigationOperation)
                        }
                    }
                    windowAttachments.filter {scene.onboarding.isDemo(it.id)}.forEach {window ->
                        contents.attachBody(this,window)
                    }
                    chromeWindows.filter {scene.onboarding.isDemo(it.window.id)}.forEach {(window,parts) ->
                        parts.forEach {part ->
                            val partSize=IntSize(chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP,chromeSize.height)
                            contents.attach(this,scene.chromeKey(window.id,part),size=partSize,content=contents.chrome(window,part))
                        }
                    }
                    panelAttachments.filter {scene.onboarding.isDemo(it.owner)}.forEach {entry ->
                        contents.attachPanel(this,entry)
                    }
                    if(scene.managedOnboardingActive && scene.region.active) {
                        if(scene.onboarding.managedRegionVisible) {
                            contents.attach(this,scene.region.barKey,size=scene.region.barSize,content=regionBarContent)
                            if(badgeVisible)contents.attach(this,scene.region.desktopBadgeKey,size=scene.region.desktopBadgeSize,content=regionDesktopBadgeContent)
                            if(tooltipVisible)contents.attach(this,scene.region.tooltipKey,size=scene.region.tooltipSize,content=regionTooltipContent)
                            if(scene.region.surfaceVisible(scene.region.operationsKey))contents.attach(this,scene.region.operationsKey,size=scene.region.operationsSize,content=regionOperationsContent)
                        }
                        scene.region.emptySurfaceKeys.forEach {key ->
                            contents.attach(this,key,size=scene.region.emptySize,content=regionEmptyContents.getValue(key))
                        }
                    }
                    if(scene.onboarding.page.environmentLesson) {
                        if(scene.onboarding.environmentObjectVisible)scene.modelPlacement.toolbarKey?.let {key ->
                            contents.attach(this,key,size=ModelPlacementToolbarLayout.pixelSize(key,density)) {ModelPlacementToolbar(scene,key)}
                        }
                    }
                } else {
                    if(scene.navigationAttachmentAllowed) {
                        contents.attach(this,ShellNavigationBar.KEY,size=navigationSize,content=navigationContent)
                        navigationKeys.forEach {key ->
                            contents.attach(this,key,size=navigationCardSize,content=contents.navigationCard(key,navigationCard))
                        }
                        if(navigationKeys.size==NavigationFanLayout.VisibleCards)contents.attach(this,ShellNavigationBar.OVERFLOW_CARD_KEY,
                            size=navigationCardSize,content=navigationOverflowCard)
                        contents.attach(this,ShellNavigationBar.UTILITY_GLASS_KEY,size=navigationUtilityGlassSize,content=navigationUtilityGlass)
                        contents.attach(this,ShellNavigationBar.UTILITY_RAIL_KEY,size=navigationUtilityGlassSize,content=navigationUtilityRail)
                        contents.attach(this,ShellNavigationBar.UTILITY_TOOLTIP_KEY,size=navigationUtilityTooltipSize,content=navigationUtilityTooltip)
                        contents.attach(this,ShellNavigationBar.SHORTCUTS_GLASS_KEY,size=navigationShortcutSize,content=navigationShortcutsGlass)
                        contents.attach(this,ShellNavigationBar.SHORTCUTS_KEY,size=navigationShortcutSize,content=navigationShortcuts)
                        contents.attach(this,ShellNavigationBar.TITLE_KEY,size=navigationTitleSize,content=navigationTitle)
                        contents.attach(this,ShellNavigationBar.OPERATION_KEY,size=navigationOperationSize,content=navigationOperation)
                    }
                    windowAttachments.forEach {window ->
                        contents.attachBody(this,window)
                    }
                    chromeWindows.forEach {(window,parts) ->
                        parts.forEach {part ->
                            val partSize=IntSize(chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP,chromeSize.height)
                            contents.attach(this,scene.chromeKey(window.id,part),size=partSize,content=contents.chrome(window,part))
                        }
                    }
                    scene.modelPlacement.toolbarKey?.let {key ->
                        contents.attach(this,key,size=ModelPlacementToolbarLayout.pixelSize(key,density)) {ModelPlacementToolbar(scene,key)}
                    }
                    if(scene.placementReady && scene.region.active) {
                        contents.attach(this,scene.region.barKey,size=scene.region.barSize,content=regionBarContent)
                        if(badgeVisible)contents.attach(this,scene.region.desktopBadgeKey,
                            size=scene.region.desktopBadgeSize,content=regionDesktopBadgeContent)
                        if(tooltipVisible)contents.attach(this,scene.region.tooltipKey,size=scene.region.tooltipSize,content=regionTooltipContent)
                        if(scene.region.surfaceVisible(menuSurfaceKey))contents.attach(this,menuSurfaceKey,size=scene.region.menuSize,content=regionMenuContent)
                        if(scene.region.surfaceVisible(scene.region.operationsKey))contents.attach(this,scene.region.operationsKey,size=scene.region.operationsSize,content=regionOperationsContent)
                        scene.region.emptySurfaceKeys.forEach {key ->
                            contents.attach(this,key,size=scene.region.emptySize,content=regionEmptyContents.getValue(key))
                        }
                    }
                    if(scene.placementReady)scene.desktopPresentation.cards.forEach {card ->
                        contents.attach(this,card.key,content=card.content)
                    }
                    panelAttachments.forEach {entry ->
                        contents.attachPanel(this,entry)
                    }
                }
                if(!scene.onboarding.active && sideHintVisible)
                    contents.attach(this,FullSideControlHintKey,size=sideHintSize) {FullSideControlHintSurface(scene)}
                // The real brush's hand guide and creation notice have the same attachment owner
                // regardless of whether a tutorial is currently running.
                scene.passthroughDrawing?.let {drawing ->
                    contents.attach(this,drawing,size=guideSize) {PassthroughDrawingGuide(scene,drawing)}
                }
                scene.visibleShellNotifications().forEach {notification ->
                    contents.attach(this,notification.key,size=notificationSize) {ShellNotificationSurface(scene,notification)}
                }
                contents.finish()
            },
            initial={content,_ ->scene.attach(content)},
            update=mount,
        )
    }
}

@Composable
private fun ModelWindowActionPanels(scene: ImmersiveScene, appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit) {
    for(window in scene.windows.values) {
        if(window.persistent || window.minimized || scene.onboarding.active && !scene.onboarding.isDemo(window.id))continue
        key(window) {
            // Stable per presentation, not per business ID: a restored window gets fresh endpoints.
            val actions: @Composable ()->Unit=remember(scene,window) {{
                CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,window.id)) {
                    WindowModelActions(scene,window)
                }
            }}
            actions()
        }
    }
    for(group in scene.windowFocus.shelfGroups) {
        if(scene.onboarding.active && (!scene.onboarding.page.focusLesson || !scene.onboarding.isDemo(group.main)))continue
        if(scene.windows[group.main]?.minimized!=false)continue
        key(group) {
            CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,group.main)) {
                WindowFocusShelf(scene, group, appIcon)
            }
        }
    }
}

@Composable
private fun WindowModelActions(scene: ImmersiveScene,window: ModelWindow) {
    remember(scene,window) {scene.screenshot(window.id)}?.Content()
    val guestFocused by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {
        window.hostContent==null && scene.focused==window.id
    }}
    if(guestFocused)ModelGuestCandidates(scene,window)
    val attached by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.windowSnap.owner(window.id)!=null}}
    if(attached)return
    val record by remember(scene,window) {
        scene.host.registry.windows.map {it[window.id]}.distinctUntilChanged {a,b ->
            a?.contentSource==b?.contentSource && a?.onboardingOwned==b?.onboardingOwned
        }
    }.collectAsStateWithLifecycle(initialValue=scene.host.registry.windows.value[window.id])
    val source=record?.contentSource
    if(source?.hasSideControls==true && (record?.onboardingOwned!=true || source==WindowContentSource.HOST_ONBOARDING_DEMO && scene.onboarding.showDemoSideControls && window.id==scene.onboarding.demoId))FullWindowSideControls(scene,window,source)
    if(source==WindowContentSource.HOST_TRANSLATION)return
    val tool=remember(scene,window,source) {scene.translationTool(window.id)}?:return
    WindowTranslation(scene,window,tool)
}

@Composable
private fun WindowTranslation(scene: ImmersiveScene,window: ModelWindow,tool: TranslationWindow) {
    val density=androidx.compose.ui.platform.LocalDensity.current
    val model=tool.existingModel?:return
    val state by model.state.collectAsStateWithLifecycle()
    if(state.visible) FullTranslationPanel(scene,window,tool,model,state,density)
}
