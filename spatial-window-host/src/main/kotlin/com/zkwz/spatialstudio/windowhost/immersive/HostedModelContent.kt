package com.zkwz.spatialstudio.windowhost

import android.graphics.SurfaceTexture
import android.graphics.Matrix
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.zkwz.spatialstudio.media.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File

@Composable
internal fun HostedFileManager(id: WindowId,directory: String) {
    val context=LocalContext.current
    val provider=context.applicationContext as SpatialWindowHostProvider
    val model=remember(id,provider) {provider.windowHost.contentSessions.files(id,directory)}
    FileManagerBody(model,id,provider)
}

@Composable
internal fun HostedTranslation(host: SpatialWindowHost,id: WindowId) {
    val model=host.translationSessions.existing(id) ?: return
    val state by model.state.collectAsStateWithLifecycle()
    val input=remember(id) {TranslationInputController()}
    BoxWithConstraints(Modifier.fillMaxSize()) {
        TranslationPanelBody(model,state,maxHeight,shortcut={false},modifier=Modifier.fillMaxSize(),reserveResizeSpace=false,inputController=input)
    }
}

@Composable
internal fun HostedImage(file: File) {
    var zoom by androidx.compose.runtime.saveable.rememberSaveable(file.name) {mutableFloatStateOf(1f)}
    AndroidView(factory={context ->
        val image=ImageView(context).apply {scaleType=ImageView.ScaleType.MATRIX;setImageURI(android.net.Uri.fromFile(file))}
        val transform=Matrix()
        fun fit() {
            val source=image.drawable?:return
            if(image.width<=0 || image.height<=0)return
            val scale=minOf(image.width.toFloat()/source.intrinsicWidth,image.height.toFloat()/source.intrinsicHeight)*zoom
            transform.setScale(scale,scale)
            transform.postTranslate((image.width-source.intrinsicWidth*scale)/2,(image.height-source.intrinsicHeight*scale)/2)
            image.imageMatrix=transform
        }
        fun zoomBy(factor: Float) {
            val next=(zoom*factor).coerceIn(.25f,1f)
            if(next==zoom)return
            zoom=next
            fit()
        }
        val pinch=android.view.ScaleGestureDetector(context,object: android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                zoomBy(detector.scaleFactor);return true
            }
        })
        image.setOnTouchListener {_,event ->pinch.onTouchEvent(event);true}
        image.setOnGenericMotionListener {_,event ->
            if(event.actionMasked==android.view.MotionEvent.ACTION_SCROLL) {
                val delta=event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                if(delta.isFinite() && delta!=0f)zoomBy(if(delta>0)1.1f else 1/1.1f)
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
    private var videoSize=IntSize(session.snapshot.width,session.snapshot.height)
    private val transform=Matrix()
    init {
        view.surfaceTextureListener=object: TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(value: SurfaceTexture,width: Int,height: Int) {
                if(closed)return
                texture=value
                if(videoSize.width>0 && videoSize.height>0)value.setDefaultBufferSize(videoSize.width,videoSize.height)
                layoutVideo()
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
        val size=IntSize(value.width,value.height)
        // View resizes and Surface reattachment have their own callbacks; progress is not geometry.
        if(closed || size==videoSize)return
        videoSize=size
        val active=texture?:return
        if(value.width>0 && value.height>0)active.setDefaultBufferSize(value.width,value.height)
        layoutVideo()
    }
    private fun layoutVideo() {
        if(view.width<=0 || view.height<=0 || videoSize.width<=0 || videoSize.height<=0)return
        val videoRatio=videoSize.width.toFloat()/videoSize.height
        val viewRatio=view.width.toFloat()/view.height
        val sx=if(videoRatio<viewRatio)videoRatio/viewRatio else 1f
        val sy=if(videoRatio>viewRatio)viewRatio/videoRatio else 1f
        transform.setScale(sx,sy,view.width/2f,view.height/2f)
        view.setTransform(transform)
    }
    private fun detach() {
        val oldSurface=surface;val oldTexture=texture;val token=output
        surface=null;texture=null;output=0L
        if(token!=0L)session.detach(token) {oldSurface?.release();oldTexture?.release()}
        else {oldSurface?.release();oldTexture?.release()}
    }
    override fun close() {if(closed)return;closed=true;requestFrame={};detach()}
}
