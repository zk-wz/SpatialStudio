package com.zkwz.spatialstudio.windowhost

import android.graphics.SurfaceTexture
import android.graphics.Matrix
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.media.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File

private val translationPolicyOrder=listOf(
    ShellAccessoryPolicy.FLEX,ShellAccessoryPolicy.DETACHED,ShellAccessoryPolicy.ANCHORED,ShellAccessoryPolicy.FIXED,
)

@Composable
internal fun HostedFileManager(id: WindowId,directory: String) {
    val context=LocalContext.current
    val provider=context.applicationContext as SpatialWindowHostProvider
    val model=remember(id,provider) {provider.windowHost.contentSessions.files(id,directory)}
    FileManagerBody(model,id,provider)
}

@Composable
internal fun HostedTranslation(host: SpatialWindowHost,id: WindowId) {
    val context=LocalContext.current
    val sessions=host.translationSessions
    val accessories=host.workspace.accessories
    // Ownership is re-queried on every binding change; never keep a transferred ViewModel alive.
    val revision=accessories.revision
    val model=remember(id,revision) {sessions.existing(id)?.takeIf {sessions.owns(id,it)}}
    if(model==null) {Box(Modifier.fillMaxSize());return}
    val state by model.state.collectAsStateWithLifecycle()
    val input=remember(id) {TranslationInputController()}
    // Live binding: its removal (source closed) must disable follow/reattach immediately.
    val binding=accessories.binding(id)
    val owner=binding?.owner
    val policy=binding?.policy
    val windows by host.registry.windows.collectAsStateWithLifecycle()
    val ownerOpen=owner?.let {windows[it]?.state}?.let {it==WindowState.OPEN || it==WindowState.OPENING}==true
    val full=host.workspace.state.value.mode==WorkspaceMode.IMMERSIVE
    fun changePolicy(value: ShellAccessoryPolicy) {
        if(value==policy)return
        if(!host.setAccessoryPolicy(id,value))
            android.widget.Toast.makeText(context,R.string.translation_policy_failed,android.widget.Toast.LENGTH_SHORT).show()
    }
    val colors=workspaceComponentColors()
    // design-style: opaque-root — one app-owned light surface, not a system glass window.
    PicoTheme {Column(Modifier.fillMaxSize().clip(RoundedCornerShape(ShellControlAppearance.RootCorner)).background(shellControlSurfaceColor())) {
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),
            verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.translation_title),style=PicoTheme.typography.bodyMedium,
                color=colors.labelPrimary,modifier=Modifier.padding(horizontal=4.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                translationPolicyOrder.forEach {choice ->
                    val label=when(choice) {
                        ShellAccessoryPolicy.FLEX -> R.string.translation_accessory_flex
                        ShellAccessoryPolicy.DETACHED -> R.string.translation_accessory_detached
                        ShellAccessoryPolicy.ANCHORED -> R.string.translation_accessory_anchored
                        ShellAccessoryPolicy.FIXED -> R.string.translation_accessory_fixed
                    }
                    val needsOwner=choice==ShellAccessoryPolicy.FLEX || choice==ShellAccessoryPolicy.FIXED
                    val tag=when(choice) {
                        ShellAccessoryPolicy.FLEX -> "translation-policy-flex"
                        ShellAccessoryPolicy.DETACHED -> "translation-policy-detached"
                        ShellAccessoryPolicy.ANCHORED -> "translation-policy-anchored"
                        ShellAccessoryPolicy.FIXED -> "translation-attach"
                    }
                    WorkspaceButton(onClick={changePolicy(choice)},enabled=full && (!needsOwner || ownerOpen) &&
                        (choice!=ShellAccessoryPolicy.FIXED || state.visible),
                        colors=shellControlSelectedColors(policy==choice),size=ButtonDefaults.Small,
                        contentPadding=PaddingValues(horizontal=6.dp),
                        modifier=Modifier.weight(1f).semantics {testTag=tag}) {
                        Text(stringResource(label),style=PicoTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            TranslationPanelBody(model,state,maxHeight,shortcut={false},modifier=Modifier.fillMaxSize(),reserveResizeSpace=false,inputController=input)
        }
    }}
}

@Composable
internal fun HostedImage(file: File) {
    var zoom by androidx.compose.runtime.saveable.rememberSaveable(file.name) {mutableFloatStateOf(1f)}
    AndroidView(factory={context ->
        val image=ImageView(context).apply {scaleType=ImageView.ScaleType.MATRIX;setImageURI(android.net.Uri.fromFile(file))}
        fun fit() {
            val source=image.drawable?:return
            if(image.width<=0 || image.height<=0)return
            val scale=minOf(image.width.toFloat()/source.intrinsicWidth,image.height.toFloat()/source.intrinsicHeight)*zoom
            image.imageMatrix=Matrix().apply {
                postScale(scale,scale)
                postTranslate((image.width-source.intrinsicWidth*scale)/2,(image.height-source.intrinsicHeight*scale)/2)
            }
        }
        val pinch=android.view.ScaleGestureDetector(context,object: android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                zoom=(zoom*detector.scaleFactor).coerceIn(.25f,1f);fit();return true
            }
        })
        image.setOnTouchListener {_,event ->pinch.onTouchEvent(event);true}
        image.setOnGenericMotionListener {_,event ->
            if(event.actionMasked==android.view.MotionEvent.ACTION_SCROLL) {
                val delta=event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                if(delta.isFinite() && delta!=0f) {zoom=(zoom*if(delta>0)1.1f else 1/1.1f).coerceIn(.25f,1f);fit()}
                true
            } else false
        }
        image.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_ ->fit()}
        image
    },modifier=Modifier.fillMaxSize())
}

/** Existing decoder/controller and browser, mounted into a model attachment without any system window. */
@Composable
internal fun HostedMedia(host: SpatialWindowHost,id: WindowId,path: String?,benchmark: MediaBenchmarkDecode?) {
    val context=LocalContext.current
    val state=remember(host,id) {host.contentSessions.media(id,path,benchmark)}
    val binding=remember(state,context) {HostedMediaBinding(context,state)}
    val requestFrame=LocalModelHostFrameRequest.current
    DisposableEffect(binding,requestFrame) {binding.requestFrame=requestFrame;onDispose {binding.close()}}
    SideEffect {binding.update(state.snapshot)}
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Only a real Stage/Activity pause pauses playback; park/unbind never does and never loses resume
    // intent. The binding's epoch keeps a stale Activity from driving the newer producer.
    DisposableEffect(binding,lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE)binding.pauseForLifecycle()
            else if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)binding.resumeFromLifecycle()
        }
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer)}
    }
    MediaPlayerContent(context.filesDir,state.source,state.snapshot,videoView={binding.view},
        chooseFile={entry,subtitle ->state.choose(entry,subtitle)},command={state.command(it)},visibleFiles={},edgePx=0,cornerPx=8)
}

/** Presentation binding only. The controller and business snapshot stay in HostContentSessions. */
private class HostedMediaBinding(context: android.content.Context,private val session: HostedMediaSession) : AutoCloseable {
    val view=TextureView(context).apply {isOpaque=false}
    var requestFrame: ()->Unit = {}
    private val epoch=session.bind()
    private var surface: Surface?=null
    private var texture: SurfaceTexture?=null
    private var output=0L
    private var closed=false
    private var snapshot=session.snapshot
    init {
        view.surfaceTextureListener=object: TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(value: SurfaceTexture,width: Int,height: Int) {
                if(closed)return
                texture=value
                if(snapshot.width>0 && snapshot.height>0)value.setDefaultBufferSize(snapshot.width,snapshot.height)
                val created=Surface(value);surface=created
                output=session.attach(epoch,created)
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture,width: Int,height: Int) {layoutVideo()}
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {if(!closed)requestFrame()}
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                if(output==0L)return true
                detach()
                return false
            }
        }
    }
    /** This exact binding's producer epoch owns any lifecycle pause it observed. */
    fun pauseForLifecycle() {session.pauseForLifecycle(epoch)}
    fun resumeFromLifecycle() {session.resumeFromLifecycle(epoch)}
    fun update(value: MediaPlaybackSnapshot) {
        if(closed)return
        val resized=snapshot.width!=value.width || snapshot.height!=value.height
        snapshot=value
        if(resized && value.width>0 && value.height>0)texture?.setDefaultBufferSize(value.width,value.height)
        layoutVideo()
    }
    private fun layoutVideo() {
        if(view.width<=0 || view.height<=0 || snapshot.width<=0 || snapshot.height<=0)return
        val videoRatio=snapshot.width.toFloat()/snapshot.height
        val viewRatio=view.width.toFloat()/view.height
        val sx=if(videoRatio<viewRatio)videoRatio/viewRatio else 1f
        val sy=if(videoRatio>viewRatio)viewRatio/videoRatio else 1f
        view.setTransform(Matrix().apply {setScale(sx,sy,view.width/2f,view.height/2f)})
    }
    private fun detach() {
        val oldSurface=surface;val oldTexture=texture;val token=output
        surface=null;texture=null;output=0L
        if(token!=0L)session.detach(token) {oldSurface?.release();oldTexture?.release()}
        else {oldSurface?.release();oldTexture?.release()}
    }
    override fun close() {if(closed)return;closed=true;requestFrame={};detach()}
}
