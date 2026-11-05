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
    val scene=remember(host,activity) {ImmersiveScene(host,activity,size,dockSize,entryEnvironmentRequired=environments?.state?.value?.selectedId!=null) {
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
                if(scene.uiInput.dispatchWindowPointer(event))return true
                return previous.dispatchGenericMotionEvent(event)
            }
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if(!hasFocus){scene.uiInput.cancel();scene.releaseControlPress()}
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
    scene.windows.values.filter {it.id!=ImmersiveScene.MANAGEMENT_ID && !it.persistent && !it.minimized}.forEach {window ->
        key(window.id.raw) {
            CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,window.id)) {
                WindowModelActions(scene,window)
            }
        }
    }
    SideEffect {scene.recordComposition()}
    // Observe geometry and visibility in composition, not only in the SDK's retained callbacks.
    val windowLayouts=scene.windows.values.map {ModelWindowLayout(it,it.geometry,it.minimized,it.contentGeometry,it.contentAlpha)}
    val visibleWindows=windowLayouts.filter {!it.minimized && it.window.placed && !it.window.persistent}
    val hostWindows=windowLayouts.filter {it.window.hostContent!=null && it.window.placed && !it.window.persistent}
    val panelLayouts=scene.panels.entries.values.sortedBy {it.order}.map {ModelPanelLayout(it,it.size,it.alpha,scene.windows[it.owner]?.contentAlpha?:1f,it.popup?.anchor?:androidx.compose.ui.unit.IntRect.Zero,it.popup?.viewport?:IntSize.Zero,scene.windows[it.owner]?.let {window -> !window.minimized && window.resizePhase==ModelResizeMotion.Phase.IDLE}?:true,it.visualProgress)}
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
                hostWindows.forEach {layout ->
                    val window=layout.window
                    AttachmentPanel("content-${window.id.raw}",alignment=AttachmentPanelComponent.Alignment.CENTER) {
                        ModelHostedSurface(scene,window)
                    }
                }
                visibleWindows.forEach {layout ->
                    val window=layout.window
                    ModelChromePart.entries.forEach {part ->
                        val partSize=IntSize(chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP,chromeSize.height)
                        AttachmentPanel(ImmersiveScene.chromeKey(window.id,part),size=partSize,alignment=AttachmentPanelComponent.Alignment.CENTER) {
                            ModelWindowToolbar(scene,window,part)
                        }
                    }
                }
                if(scene.placementReady)AttachmentPanel(ImmersiveScene.DOCK_KEY,size=dockSize,alignment=AttachmentPanelComponent.Alignment.CENTER) {
                    ModelWindowList(scene,onOpenApplications)
                }
                panelLayouts.forEach {layout ->
                    val entry=layout.entry
                    val alpha=layout.ownerAlpha
                    val interactive=layout.ownerInteractive
                    AttachmentPanel(entry.key,alignment=AttachmentPanelComponent.Alignment.CENTER) {ModelPanelSurface(scene,entry,scene.panels,alpha,interactive,scene.windows[entry.owner]?.occlusion)}
                }
            },
            initial={content,_ ->scene.attach(content)},
            update={_,attachments ->scene.mount(attachments,chromeSize,dockSize,windowLayouts,panelLayouts)},
        )
    }
}

@Composable
private fun WindowModelActions(scene: ImmersiveScene,window: ModelWindow) {
    if(scene.focused!=window.id)return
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
