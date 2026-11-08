package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.isActive

/** Fixed diagnostic scene, shared by the normal Shared container and the existing Host model path. */
internal object ComparisonColors {
    val Background=Color(0xfff3f5f8); val Panel=Color(0xff10263a) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
    val Grid=Color(0xff284154); val Blue=Color(0xff368dff); val Mint=Color(0xff62dfbc) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
    val Orange=Color(0xffffb968); val White=Color.White // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
    val Ink=Color(0xff19334a) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
}

@Composable
fun RenderComparisonBody() {
    val phase=remember {mutableFloatStateOf(0f)}
    val pulse=remember {mutableFloatStateOf(0f)}
    var paused by rememberSaveable {mutableStateOf(false)}
    var fast by rememberSaveable {mutableStateOf(false)}
    val currentPaused by rememberUpdatedState(paused)
    val currentFast by rememberUpdatedState(fast)
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val raster=LocalModelHoverRaster.current
    val visible=raster?.owner?.let {raster.scene.windows[it]?.minimized!=true}?:true
    LaunchedEffect(lifecycle,visible) {
        if(!visible)return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last=0L
            while(isActive)withFrameNanos {now ->
                val dt=if(last==0L)0f else ((now-last)/1_000_000_000f).coerceIn(0f,.1f)
                last=now
                if(!currentPaused)phase.floatValue=(phase.floatValue+dt*if(currentFast)2f else 1f)%400f
                pulse.floatValue=(pulse.floatValue-dt/.65f).coerceAtLeast(0f)
            }
        }
    }
    // Explicitly use the established content-frame hook; no alternate source/renderer.
    ModelPresentationFrame(phase.floatValue,pulse.floatValue)
    RenderComparisonDashboard(phase,pulse,paused,fast,
        onPulse={pulse.floatValue=1f},onPause={paused=!paused},onSpeed={fast=!fast})
}

class RenderComparisonActivity : ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    private var id: WindowId?=null
    private val host get()=(applicationContext as SpatialWindowHostProvider).windowHost
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw=intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID)
        if(raw.isNullOrBlank()){finish();return}
        id=WindowId(raw);bindWindowLabel(host.registry,checkNotNull(id))
        host.registry.onContainerOpened(checkNotNull(id));spatialDelegate.setSpatialContent()
    }
    @Composable fun DemoContent() {id?.let {window ->host.contentSessions.Content(window) {PicoTheme {RenderComparisonBody()}}}}
    override fun onDestroy() {if(!isChangingConfigurations)id?.let(host::onHostWindowDestroyed);super.onDestroy()}
}
