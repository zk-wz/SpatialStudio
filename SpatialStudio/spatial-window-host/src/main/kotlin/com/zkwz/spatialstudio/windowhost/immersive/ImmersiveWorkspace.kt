package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.*
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import kotlinx.coroutines.isActive

const val IMMERSIVE_WORKSPACE_ID="immersive-workspace"

/** Only declaration membership belongs to the SpatialView composition, never live layout values. */
private data class ModelWindowAttachments(val window: ModelWindow,val body: Boolean)

/** Existing SDK attachment IDs retain the very same content function across membership changes. */
private class ModelAttachmentContents(private val scene: ImmersiveScene) {
    private class WindowContents(scene: ImmersiveScene,window: ModelWindow) {
        val body: @Composable ()->Unit = {ModelHostedSurface(scene,window)}
        val chrome=ModelChromePart.entries.associateWith {part ->
            val content: @Composable ()->Unit={ModelWindowToolbar(scene,window,part)}
            content
        }
    }
    private val windows=mutableMapOf<ModelWindow,WindowContents>()
    private val panels=mutableMapOf<ModelPanelEntry,@Composable ()->Unit>()
    fun body(window: ModelWindow): @Composable ()->Unit=windows.getOrPut(window) {WindowContents(scene,window)}.body
    fun chrome(window: ModelWindow,part: ModelChromePart): @Composable ()->Unit=
        windows.getOrPut(window) {WindowContents(scene,window)}.chrome.getValue(part)
    fun panel(entry: ModelPanelEntry): @Composable ()->Unit=panels.getOrPut(entry) {{ModelPanelSurface(scene,entry,scene.panels)}}
    fun retain() {
        val liveWindows=scene.windows.values.toSet()
        val livePanels=scene.panels.entries.values.toSet()
        windows.keys.retainAll(liveWindows);panels.keys.retainAll(livePanels)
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
    private var cornerEyeResult: (() -> Unit)?=null
    private val eyePermission=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {cornerEyeResult?.invoke()}
    internal fun requestCornerEyeTracking(result: () -> Unit) {
        cornerEyeResult=result
        val prefs=getSharedPreferences("workspace-interaction",android.content.Context.MODE_PRIVATE)
        val granted=androidx.core.content.ContextCompat.checkSelfPermission(this,ImmersiveScene.EYE_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED
        if(!granted && !prefs.getBoolean("corner-eye-permission-requested",false)) {
            prefs.edit().putBoolean("corner-eye-permission-requested",true).apply()
            eyePermission.launch(ImmersiveScene.EYE_PERMISSION)
        } else result()
    }
    internal fun detachCornerEyeTracking() {cornerEyeResult=null}
    override fun onCreate(savedInstanceState: Bundle?) {super.onCreate(savedInstanceState);spatialDelegate.setSpatialContent()}
}

@Composable
fun ImmersiveWorkspace(host: SpatialWindowHost, onOpenApplications: () -> Unit = {}, management: @Composable () -> Unit) {
    val activity=LocalContext.current as ComponentActivity
    val provider=activity.applicationContext as SpatialWindowHostProvider
    val environments=provider.immersiveEnvironments
    val density=androidx.compose.ui.platform.LocalDensity.current
    val size=with(density) {IntSize(WindowContainerSpecs.LAUNCHER.widthDp.dp.roundToPx(),WindowContainerSpecs.LAUNCHER.heightDp.dp.roundToPx())}
    val chromeSize=with(density) {IntSize(ModelWindowChrome.WIDTH_DP.dp.roundToPx(),ModelWindowChrome.HEIGHT_DP.dp.roundToPx())}
    val dockSize=with(density) {IntSize(340.dp.roundToPx(),360.dp.roundToPx())}
    val latestManagement by rememberUpdatedState(management)
    val scene=remember(host,activity) {ImmersiveScene(host,activity,size,dockSize) {
        Box(Modifier.fillMaxSize().workspacePanelBackground(RoundedCornerShape(20.dp))) {latestManagement()}
    }}
    val workspace by host.workspace.state.collectAsStateWithLifecycle()
    LaunchedEffect(scene,scene.presentationReady,workspace.mode,workspace.switching) {
        if(scene.presentationReady && workspace.mode==WorkspaceMode.IMMERSIVE && !workspace.switching)
            (activity as? ImmersiveWorkspaceActivity)?.requestCornerEyeTracking(scene::syncEyeTracking)
    }
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    DisposableEffect(scene,focusManager) {
        scene.clearNativeFocus={focusManager.clearFocus(force=true)}
        onDispose {scene.clearNativeFocus={}}
    }
    val touchpadSpeed by provider.linuxTouchpadScrollPercent.collectAsState(TouchpadScrollSpeed.DEFAULT)
    LaunchedEffect(scene,touchpadSpeed) {scene.touchpadScrollPercent=touchpadSpeed}
    environments?.let { ImmersiveEnvironment(scene, it) }
    val keyboard by provider.linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
    val method by provider.linuxInputMethod.collectAsState(LinuxInputMethod.SYSTEM)
    val soft by provider.linuxSoftKeyboardOnClick.collectAsState(false)
    LaunchedEffect(scene,keyboard,method,soft) {scene.configureIme(keyboard,method,soft)}
    DisposableEffect(scene) {
        val previous=activity.window.callback
        val callback=object: Window.Callback by previous {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if(scene.uiInput.dispatchWindowPointer(event))return true
                return previous.dispatchTouchEvent(event)
            }
            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                if(scene.modelApplications.inputOwnerId!=null && event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK))return true
                if(scene.uiInput.dispatchWindowPointer(event))return true
                return previous.dispatchGenericMotionEvent(event)
            }
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if(!hasFocus){scene.modelApplications.pauseAll();scene.uiInput.cancel();scene.releaseControlPress()}
                previous.onWindowFocusChanged(hasFocus)
            }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val editor=activity.currentFocus
                if((editor?.onCheckIsTextEditor()!=true || scene.ownsImeFocus(editor)) && scene.key(event))return true
                return previous.dispatchKeyEvent(event)
            }
        }
        activity.window.callback=callback
        val back=object: androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {scene.backFromPlatform()}
        }
        activity.onBackPressedDispatcher.addCallback(activity,back)
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)scene.visibility(true)
            else if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE)scene.visibility(false)
        }
        activity.lifecycle.addObserver(observer)
        onDispose {(activity as? ImmersiveWorkspaceActivity)?.detachCornerEyeTracking();back.remove();activity.lifecycle.removeObserver(observer);if(activity.window.callback===callback)activity.window.callback=previous;scene.close()}
    }
    LaunchedEffect(scene) {
        while(isActive)withFrameNanos {scene.tick(it)}
    }
    ModelWindowActionPanels(scene)
    SideEffect {scene.recordComposition()}
    val windowAttachments by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.windows.values.filter {it.hostContent!=null && it.placed && !it.persistent}.map {window ->ModelWindowAttachments(window,true)}
    }}
    val chromeWindows by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {
        scene.windows.values.filter {it.placed && !it.minimized && !it.persistent}
    }}
    val panelAttachments by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {scene.panels.entries.values.sortedBy {it.order}}}
    val contents=remember(scene) {ModelAttachmentContents(scene)}
    SideEffect {contents.retain()}
    val latestOpenApplications=rememberUpdatedState(onOpenApplications)
    val dockContent: @Composable ()->Unit=remember(scene) {{ModelWindowList(scene) {latestOpenApplications.value()}}}
    val mount: (com.pico.spatial.core.container.SpatialViewContent,com.pico.spatial.ui.foundation.content.SpatialViewAttachments)->Unit=
        remember(scene,chromeSize,dockSize) {{_,attachments ->scene.mount(attachments,chromeSize,dockSize)}}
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
                            if(!handled)scene.finishRaw(event)
                        }
                    }
                }
                .pointerInput(scene) {
                    detectSpatialTapGesture(activity,TargetEntity.any(scene.modelApplications::ownsEntity)) {tap ->
                        scene.modelApplications.captureHit(tap.targetEntity)
                    }
                }
                .pointerInput(scene) {
                    detectSpatialDragGesture(activity,TargetEntity.any(scene.modelApplications::isDragTarget),
                        onDragStart={_,value ->scene.modelApplications.beginDrag(value)},
                        onDragEnd={scene.modelApplications.endDrag()},
                        onDragCancel={scene.modelApplications.endDrag(cancelled=true)},
                        onDrag=scene.modelApplications::drag)
                }
                .pointerInput(scene) {
                    detectSpatialPointerEvent(activity,TargetEntity.any(scene::isLinuxContent),scene::pointer)
                }
                .pointerInput(scene) {
                    detectSpatialPointerEvent(activity,TargetEntity.any(scene::isControl),scene::controlPointer)
                }
                .pointerInput(scene) {
                    detectSpatialDragGesture(activity,TargetEntity.any(scene::isControl),
                        onDragStart=scene::beginDrag,onDragEnd={scene.endDrag()},onDragCancel={scene.cancelDrag()},onDrag=scene::drag)
                },
            attachments={
                windowAttachments.filter {it.body}.forEach {item ->
                    AttachmentPanel("content-${item.window.id.raw}",alignment=AttachmentPanelComponent.Alignment.CENTER,
                        content=contents.body(item.window))
                }
                chromeWindows.forEach {window ->
                    ModelChromePart.entries.forEach {part ->
                        val partSize=IntSize(chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP,chromeSize.height)
                        AttachmentPanel(scene.chromeKey(window.id,part),size=partSize,
                            alignment=AttachmentPanelComponent.Alignment.CENTER,content=contents.chrome(window,part))
                    }
                }
                if(scene.placementReady)AttachmentPanel(ImmersiveScene.DOCK_KEY,size=dockSize,
                    alignment=AttachmentPanelComponent.Alignment.CENTER,content=dockContent)
                panelAttachments.forEach {entry ->
                    AttachmentPanel(entry.key,alignment=AttachmentPanelComponent.Alignment.CENTER,content=contents.panel(entry))
                }
            },
            initial={content,_ ->scene.attach(content)},
            update=mount,
        )
    }
}

@Composable
private fun ModelWindowActionPanels(scene: ImmersiveScene) {
    scene.windows.values.filter {it.id!=ImmersiveScene.MANAGEMENT_ID && !it.persistent && !it.minimized}.forEach {window ->
        key(window.id.raw) {
            CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,window.id)) {
                WindowModelActions(scene,window)
            }
        }
    }
}

@Composable
private fun WindowModelActions(scene: ImmersiveScene,window: ModelWindow) {
    val focused by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.focused==window.id}}
    if(!focused)return
    // Full Stage left actions are temporarily absent, including their hit plane and caster.
    val model=remember(window.id) {scene.host.translationSessions.model(window.id)}
    val state by model.state.collectAsStateWithLifecycle()
    if(state.visible) {
        ModelPanel(ModelPanelAnchor.RIGHT,widthM=.46f) {
            Column(Modifier.width(380.dp)) {
                Button(onClick=model::close) {Text(stringResource(R.string.model_close))}
                val input=remember {TranslationInputController()}
                TranslationPanelBody(model,state,560.dp,shortcut={false},modifier=Modifier.fillMaxWidth(),reserveResizeSpace=false,inputController=input)
            }
        }
    }
}
