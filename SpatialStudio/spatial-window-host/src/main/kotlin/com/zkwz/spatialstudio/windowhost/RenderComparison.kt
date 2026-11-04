package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.isActive
import kotlin.math.sin

/** Fixed diagnostic scene, shared by the normal Shared container and the existing Host model path. */
private object ComparisonColors {
    val Background=Color(0xfff3f5f8); val Panel=Color(0xff10263a) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
    val Grid=Color(0xff284154); val Blue=Color(0xff368dff); val Mint=Color(0xff62dfbc) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
    val Ink=Color(0xff19334a) // design-style: fixed-figma-color app-owned comparison palette shared with render_demo.c; no Figma input
}

@Composable
fun RenderComparisonBody() {
    var phase by remember {mutableFloatStateOf(0f)}
    var pulse by remember {mutableFloatStateOf(0f)}
    var paused by remember {mutableStateOf(false)}
    var fast by remember {mutableStateOf(false)}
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
                if(!currentPaused)phase=(phase+dt*if(currentFast)2f else 1f)%400f
                pulse=(pulse-dt/.65f).coerceAtLeast(0f)
            }
        }
    }
    // Explicitly use the established content-frame hook; no alternate source/renderer.
    ModelPresentationFrame(phase,pulse)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sx=maxWidth.value/960f;val sy=maxHeight.value/640f
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width/960f,size.height/640f,pivot=Offset.Zero) {
                drawRect(ComparisonColors.Background,size=androidx.compose.ui.geometry.Size(960f,640f))
                drawRect(ComparisonColors.Panel,Offset(48f,144f),androidx.compose.ui.geometry.Size(864f,256f))
                repeat(13) {i ->
                    drawLine(ComparisonColors.Grid,Offset(80f+i*64f,160f),Offset(80f+i*64f,384f),1f)
                    val height=24f+72f*(.5f+.5f*sin(phase*1.4f+i*.6f))
                    drawRect(ComparisonColors.Blue.copy(alpha=.55f),Offset(80f+i*64f,384f-height),androidx.compose.ui.geometry.Size(24f,height))
                }
                val sweep=48f+(phase%4f)/4f*864f
                drawLine(ComparisonColors.Mint,Offset(sweep,144f),Offset(sweep,400f),2f)
                drawCircle(ComparisonColors.Mint,18f,Offset(480f+350f*sin(phase*1.5707963f),260f+64f*sin(phase*3.1415926f)))
                if(pulse>0f)drawCircle(ComparisonColors.Blue.copy(alpha=pulse),24f+(1f-pulse)*120f,Offset(480f,260f),style=androidx.compose.ui.graphics.drawscope.Stroke(4f))
            }
        }
        Text("HOST UI",Modifier.offset((48*sx).dp,(48*sy).dp),color=ComparisonColors.Ink,fontSize=(32*sx).sp)
        Text("RENDER COMPARISON",Modifier.offset((48*sx).dp,(96*sy).dp),color=ComparisonColors.Ink,fontSize=(16*sx).sp)
        listOf("PULSE",if(paused)"PLAY" else "PAUSE",if(fast)"SPEED 2X" else "SPEED 1X").forEachIndexed {i,label ->
            WorkspaceButton(onClick={when(i){0->pulse=1f;1->paused=!paused;else->fast=!fast}},
                modifier=Modifier.offset(((48+i*304)*sx).dp,(460*sy).dp).size((256*sx).dp,(72*sy).dp),
                colors=com.pico.spatial.ui.design.ButtonDefaults.buttonColors(containerColor=ComparisonColors.Blue,contentColor=Color.White)) {Text(label,fontSize=(20*sx).sp)}
        }
    }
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
    @Composable fun DemoContent() {PicoTheme {RenderComparisonBody()}}
    override fun onDestroy() {if(!isChangingConfigurations)id?.let(host::onHostWindowDestroyed);super.onDestroy()}
}
