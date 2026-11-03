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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelProvider
import com.zkwz.spatialstudio.media.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File

@Composable
internal fun HostedFileManager(id: WindowId,directory: String) {
    val context=LocalContext.current
    val provider=context.applicationContext as SpatialWindowHostProvider
    val owner=remember(id) {object: ViewModelStoreOwner {override val viewModelStore=ViewModelStore()}}
    val model=remember(owner) {
        ViewModelProvider(owner,ViewModelProvider.AndroidViewModelFactory.getInstance(context.applicationContext as android.app.Application))[FileManagerModel::class.java].apply {this.directory=directory}
    }
    DisposableEffect(owner) {onDispose {owner.viewModelStore.clear()}}
    FileManagerBody(model,id,provider)
}

@Composable
internal fun HostedTranslation(host: SpatialWindowHost,id: WindowId) {
    val model=remember(id) {host.translationSessions.model(id)}
    val state by model.state.collectAsStateWithLifecycle()
    val input=remember(id) {TranslationInputController()}
    TranslationPanelBody(model,state,600.dp,shortcut={false},modifier=Modifier.fillMaxSize(),reserveResizeSpace=false,inputController=input)
}

@Composable
internal fun HostedImage(file: File) {
    AndroidView(factory={context ->ImageView(context).apply {scaleType=ImageView.ScaleType.FIT_CENTER;setImageURI(android.net.Uri.fromFile(file))}},modifier=Modifier.fillMaxSize())
}

/** Existing decoder/controller and browser, mounted into a model attachment without any system window. */
@Composable
internal fun HostedMedia(host: SpatialWindowHost,id: WindowId,path: String?,benchmark: MediaBenchmarkDecode?) {
    val context=LocalContext.current
    val state=remember(id) {HostedMediaState(context,path,benchmark)}
    val requestFrame=LocalModelHostFrameRequest.current
    DisposableEffect(state,requestFrame) {state.requestFrame=requestFrame;onDispose {state.requestFrame={}}}
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(state,lifecycle) {
        var resume=false
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                resume=state.snapshot.state==MediaPlaybackState.PLAYING
                if(resume)state.command(MediaCommand.Pause)
            } else if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME && resume) {resume=false;state.command(MediaCommand.Play)}
        }
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer);state.close()}
    }
    MediaPlayerContent(context.filesDir,state.source,state.snapshot,videoView={state.view},
        chooseFile={entry,subtitle ->state.choose(entry,subtitle)},command={state.command(it)},visibleFiles={},edgePx=0,cornerPx=8)
}

private class HostedMediaState(val context: android.content.Context,path: String?,private val benchmark: MediaBenchmarkDecode?) : AutoCloseable {
    private val access=androidMediaSources(context)
    var source by mutableStateOf(path?.let {runCatching {access.resolve(it)}.getOrNull()})
        private set
    var snapshot by mutableStateOf(if(path!=null && source==null)
        MediaPlaybackSnapshot(MediaPlaybackState.ERROR,error="media-source-unavailable")
        else MediaPlaybackSnapshot(MediaPlaybackState.IDLE))
        private set
    val view=TextureView(context).apply {isOpaque=false}
    var requestFrame: ()->Unit = {}
    private var surface: Surface?=null
    private var controller: HostMediaController?=null
    private var releasingController: HostMediaController?=null
    private var closed=false
    private var switching=false
    private var bufferWidth=0
    private var bufferHeight=0
    init {
        view.surfaceTextureListener=object: TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture,width: Int,height: Int) {
                if(bufferWidth>0 && bufferHeight>0)texture.setDefaultBufferSize(bufferWidth,bufferHeight)
                surface=Surface(texture);start()
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture,width: Int,height: Int) {layoutVideo()}
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {requestFrame()}
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                val old=surface;surface=null
                (controller?:releasingController)?.attachSurface(null) {old?.release();texture.release()}?:run {old?.release();texture.release()}
                return false
            }
        }
    }
    private fun start() {
        if(closed || switching)return
        val output=surface?:return
        val file=source?:return
        if(controller!=null) {controller?.attachSurface(output);return}
        controller=HostMediaControllerFactory.create(context,file,output,benchmark) {value ->
            if(!closed) {
                snapshot=value
                if(value.width>0 && value.height>0 && (bufferWidth!=value.width || bufferHeight!=value.height)) {
                    bufferWidth=value.width;bufferHeight=value.height
                    view.surfaceTexture?.setDefaultBufferSize(value.width,value.height)
                }
                layoutVideo()
            }
        }
    }
    private fun layoutVideo() {
        if(view.width<=0 || view.height<=0 || snapshot.width<=0 || snapshot.height<=0)return
        val videoRatio=snapshot.width.toFloat()/snapshot.height
        val viewRatio=view.width.toFloat()/view.height
        val sx=if(videoRatio<viewRatio)videoRatio/viewRatio else 1f
        val sy=if(videoRatio>viewRatio)viewRatio/videoRatio else 1f
        view.setTransform(Matrix().apply {setScale(sx,sy,view.width/2f,view.height/2f)})
    }
    fun command(command: MediaCommand) {if(!closed)controller?.execute(command)}
    fun choose(entry: MediaBrowserEntry,subtitle: Boolean) {
        if(closed || switching)return
        val file=runCatching {access.resolve(entry.relativePath,subtitle)}.getOrNull()?:return
        if(subtitle) {command(MediaCommand.AddExternalSubtitle(entry.relativePath));return}
        switching=true
        val previous=controller;controller=null;releasingController=previous
        fun next() {if(releasingController===previous)releasingController=null;if(!closed) {source=file;snapshot=MediaPlaybackSnapshot(MediaPlaybackState.PREPARING);switching=false;start()}}
        if(previous!=null)previous.release {next()} else next()
    }
    override fun close() {
        if(closed)return
        closed=true
        requestFrame={}
        val previous=controller?:releasingController;controller=null;releasingController=previous
        val old=surface;surface=null
        if(previous!=null)previous.release {if(releasingController===previous)releasingController=null;old?.release()}else old?.release()
    }
}
