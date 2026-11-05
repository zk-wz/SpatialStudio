package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.json.JSONArray
import org.json.JSONObject
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/** Debug-only metadata and bounded resize controls. No input text, pixels, titles or head poses. */
object DebugModelWorkspace {
    private var featherReplay: FeatherReplay?=null
    private var lastFeatherReplay: JSONObject?=null
    /** Fixed 30 s, two existing panels only. Restores transforms on completion/cancellation. */
    fun featherProbe(host: SpatialWindowHost,action: String): Boolean {
        if(action=="cancel") {featherReplay?.finish();return true}
        val scene=host.workspace.presenter as? ImmersiveScene?:return false
        if(action=="state")return true
        if(action!="start" || featherReplay?.running==true || !scene.presentationReady || scene.modelDragActive)return false
        val main=scene.windows[ImmersiveScene.MANAGEMENT_ID]?:return false
        val dock=scene.windows[ImmersiveScene.DOCK_ID]?:return false
        featherReplay=FeatherReplay(scene,main,dock).also {it.start()}
        return true
    }
    private class FeatherReplay(val scene: ImmersiveScene,val main: ModelWindow,val dock: ModelWindow): android.view.Choreographer.FrameCallback {
        private val clock=android.view.Choreographer.getInstance()
        private val a=checkNotNull(main.root.components.get<com.pico.spatial.core.ecs.TransformComponent>())
        private val b=checkNotNull(dock.root.components.get<com.pico.spatial.core.ecs.TransformComponent>())
        private val savedA=Triple(a.position,a.quaternion,a.scaleVector)
        private val savedB=Triple(b.position,b.quaternion,b.scaleVector)
        private val right=a.quaternion.rotateVector(com.pico.spatial.core.math.Vector3(1f,0f,0f))
        private val normal=a.quaternion.rotateVector(com.pico.spatial.core.math.Vector3(0f,0f,1f))
        private val center=a.position
        private var started=0L
        private var phase=-1
        private var moving=false
        var running=false;private set
        var frames=0;private set
        var overlaps=0;private set
        var checks=0;private set
        var mismatches=0;private set
        var error="";private set
        fun state()=JSONObject().put("running",running).put("frames",frames).put("overlapFrames",overlaps)
            .put("rayChecks",checks).put("rayMismatches",mismatches).put("error",error)
        fun start() {
            main.pauseMotion();dock.pauseMotion();scene.activate(main.id)
            b.position=center+right*.55f+normal*.15f;b.quaternion=a.quaternion
            running=true;clock.postFrameCallback(this)
        }
        override fun doFrame(time: Long) {
            if(!running)return
            try {
                if(started==0L)started=time
                val elapsed=(time-started)/1e9
                if(elapsed>=30 || !scene.acceptsInput) {finish();return}
                val next=(elapsed/5).toInt()
                if(next!=phase) {
                    main.end();moving=false;phase=next
                    ModelRenderTrace.counter("ss.probe.phase",phase.toLong())
                    if(next>0) {
                        // Alternate overlap and clear travel, using the actual mouse-follow/inertia code.
                        a.position=center-right*(if(next%2==0)1.4f else .4f)
                        main.pauseMotion()
                        moving=main.begin(ModelControl.DRAG,a.position,true)
                        check(moving)
                    }
                }
                if(moving) {
                    val t=elapsed-phase*5
                    if(t<3.8) {
                        val span=if(phase%2==0).3f else .75f
                        main.mousePoint(center+right*((if(phase%2==0)-1.4f else -.4f)+kotlin.math.sin(t*1.8).toFloat()*span),android.os.SystemClock.uptimeMillis())
                    }else {main.end();moving=false}
                }
                frames++
                if(dock.occlusion.mask!=null || dock.occlusion.previousMask!=null)overlaps++
                if(frames%72==0)audit()
                clock.postFrameCallback(this)
            }catch(failure: Exception) {error=failure.javaClass.simpleName;finish()}
        }
        private fun audit() {
            val eye=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}?:return
            for(window in listOf(main,dock))for(y in listOf(-.25f,0f,.25f))for(x in listOf(-.25f,0f,.25f)) {
                val point=window.root.convertPositionTo(com.pico.spatial.core.math.Vector3(x*window.geometry.widthM,y*window.geometry.heightM,0f),scene.owner)
                val candidates=listOf(main,dock).filter {candidate ->
                    val h=candidate.root.convertPositionFrom(eye,scene.owner)
                    val p=candidate.root.convertPositionFrom(point,scene.owner)
                    val dz=p.z-h.z
                    if(kotlin.math.abs(dz)<1e-7f)false else {
                        val t=-h.z/dz
                        val q=h+(p-h)*t
                        t>0 && kotlin.math.abs(q.x)<candidate.geometry.widthM*.5f-.002f && kotlin.math.abs(q.y)<candidate.geometry.heightM*.5f-.002f
                    }
                }
                val expected=if(main in candidates)main else candidates.firstOrNull()?:continue
                val actual=scene.entityOnRay(eye,point)
                if(actual==null) {checks++;mismatches++;continue}
                // Ignore separate titlebar/argument controls: this fixture checks body-to-body ownership.
                if(actual!==main.root && actual!==dock.root)continue
                checks++;if(actual!==expected.root)mismatches++
            }
        }
        fun finish() {
            if(!running)return
            running=false;clock.removeFrameCallback(this)
            try {
                if(scene.windows[main.id]===main) {
                    main.end();main.pauseMotion()
                    a.position=savedA.first;a.quaternion=savedA.second;a.scaleVector=savedA.third
                }
                if(scene.windows[dock.id]===dock) {
                    dock.pauseMotion()
                    b.position=savedB.first;b.quaternion=savedB.second;b.scaleVector=savedB.third
                }
                scene.invalidateMasks()
            }catch(failure: Exception) {error="Restore"+failure.javaClass.simpleName}
            finally {
                // Keep only metadata after the bounded run, never pin a retired Scene/Activity.
                lastFeatherReplay=state()
                if(featherReplay===this)featherReplay=null
            }
        }
    }
    fun state(host: SpatialWindowHost): JSONObject {
        val scene=host.workspace.presenter as? ImmersiveScene
        val spare=scene?.chromeAttachments?.slots?.singleOrNull {it.window==null}
        val groups=JSONArray().apply {scene?.chromeAttachments?.slots?.forEach {slot ->
            put(JSONObject().put("assigned",slot.window!=null).put("parts",slot.parts).put("bindings",JSONArray().apply {
                ModelChromePart.entries.forEach {part ->val raster=scene.hostRasters[slot.key(part)]
                    put(JSONObject().put("part",part.name).put("bound",slot.bindings.getValue(part).value!=null)
                        .put("committed",raster?.hasCommittedFrame==true).put("ownerMatches",raster?.owner==slot.window?.id))
                }
            }))
        }}
        return JSONObject().put("chromeGroups",groups).put("newWindowPreparation",JSONObject().put("spareChromeParts",spare?.parts?:0)
            .put("spareChromeCommitted",spare?.let {slot ->ModelChromePart.entries.take(slot.parts).count {scene.hostRasters[slot.key(it)]?.hasCommittedFrame==true}}?:0)
            .put("spareControls",scene?.resources?.spareControlCount?:0)).put("featherProbe",featherReplay?.state()?:lastFeatherReplay).put("mode",host.workspace.state.value.mode.name).put("attached",scene!=null)
            .put("head",scene?.let {JSONObject(it.headReadiness())})
            .put("windows",JSONArray().apply {scene?.windows?.values?.forEach {w ->
                put(JSONObject().put("windowId",w.id.raw).put("management",w.id==ImmersiveScene.MANAGEMENT_ID)
                    .put("host",w.hostContent!=null).put("minimized",w.minimized).put("phase",w.resizePhase.name)
                    .put("alpha",w.contentAlpha.toDouble()).put("width",w.geometry.widthPx).put("height",w.geometry.heightPx)
                    .put("contentWidth",w.contentGeometry.widthPx).put("contentHeight",w.contentGeometry.heightPx)
                    .put("targetsCreated",w.targetsCreated).put("contentFrame",w.hostContent!=null || w.firstContentFrame).put("hostDrawWidth",w.hostDrawWidth).put("hostDrawHeight",w.hostDrawHeight).put("panels",scene.panels.entries.values.count {it.owner==w.id})
                    .put("canResize",w.canResize).put("fixed",w.sizing.isFullyFixed).put("resizeControls",w.resizeControlsVisible)
                    .put("hostBodyInitializations",w.hostBodyInitializations).put("hostFrames",w.hostFrames)
                    .put("hostDensityScale",w.hostDensityScale.toDouble())
                    .put("uiViewWidth",w.hostUiView?.width?:0).put("uiViewHeight",w.hostUiView?.height?:0))
            }}).put("panels",JSONArray().apply {scene?.panels?.entries?.values?.forEach {p ->
                put(JSONObject().put("key",p.key.toString()).put("width",p.size.width).put("height",p.size.height)
                    .put("alpha",p.alpha.toDouble()).put("progress",p.visualProgress.toDouble()))
            }})
    }
    private fun view(host: SpatialWindowHost,id: String,panel: String?): android.view.View? {
        val scene=host.workspace.presenter as? ImmersiveScene?:return null
        return if(panel.isNullOrEmpty())scene.windows[WindowId(id)]?.hostUiView
            else scene.panels.entries.values.firstOrNull {it.key.toString()==panel}?.view
    }
    fun input(host: SpatialWindowHost,id: String,panel: String?,x: Float,y: Float,hover: String?): Boolean {
        val view=view(host,id,panel)?:return false
        if(!view.isAttachedToWindow || x<0 || y<0 || x>=view.width || y>=view.height)return false
        val now=android.os.SystemClock.uptimeMillis()
        fun send(action: Int): Boolean {
            val event=if(hover==null)android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,x,y,0)
            else android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,1,
                arrayOf(android.view.MotionEvent.PointerProperties().apply {this.id=0;toolType=android.view.MotionEvent.TOOL_TYPE_MOUSE}),
                arrayOf(android.view.MotionEvent.PointerCoords().apply {this.x=x;this.y=y}),0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_MOUSE,0)
            try {
                if(hover!=null)event.source=android.view.InputDevice.SOURCE_MOUSE
                return if(hover!=null)view.dispatchGenericMotionEvent(event)else view.dispatchTouchEvent(event)
            }finally {event.recycle()}
        }
        if(hover!=null) {
            send(if(hover=="exit")android.view.MotionEvent.ACTION_HOVER_EXIT else android.view.MotionEvent.ACTION_HOVER_ENTER)
            return true
        }
        send(android.view.MotionEvent.ACTION_DOWN)
        view.postDelayed({if(view.isAttachedToWindow)send(android.view.MotionEvent.ACTION_UP)},25)
        return true
    }
    fun capture(host: SpatialWindowHost,id: String,panel: String?,file: java.io.File,complete: (JSONObject)->Unit) {
        try {
            val view=checkNotNull(view(host,id,panel));check(view.isAttachedToWindow && view.width>0 && view.height>0)
            if(panel.isNullOrEmpty()) {
                val scene=host.workspace.presenter as? ImmersiveScene
                val capture=checkNotNull(scene?.windows?.get(WindowId(id))?.captureHostLayer)
                checkNotNull(view.findViewTreeLifecycleOwner()).lifecycleScope.launch {
                    try {
                        val bitmap=withTimeout(3_000) {capture()}
                        val width=bitmap.width;val height=bitmap.height
                        try {withContext(Dispatchers.IO) {
                            file.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
                        }}finally {bitmap.recycle()}
                        complete(JSONObject().put("result","ok").put("png",file.relativeTo(java.io.File(view.context.applicationInfo.dataDir)).invariantSeparatorsPath)
                            .put("width",width).put("height",height).put("captureSource","host-recorded-graphics-layer"))
                    }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
                }
                return
            }
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            val xy=IntArray(2);view.getLocationInWindow(xy)
            val request=android.view.PixelCopy.Request.Builder.ofWindow(view)
                .setSourceRect(android.graphics.Rect(xy[0],xy[1],xy[0]+view.width,xy[1]+view.height)).setDestinationBitmap(bitmap).build()
            android.view.PixelCopy.request(request,view.context.mainExecutor) {result ->
                try {
                    check(result.status==android.view.PixelCopy.SUCCESS)
                    file.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
                    complete(JSONObject().put("result","ok").put("png",file.relativeTo(java.io.File(view.context.applicationInfo.dataDir)).invariantSeparatorsPath)
                        .put("width",view.width).put("height",view.height).put("captureSource","host-view-root-pixelcopy"))
                }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
                finally {bitmap.recycle()}
            }
        }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
    }
    fun restoreManagement(host: SpatialWindowHost): Boolean =
        (host.workspace.presenter as? ImmersiveScene)?.restore(ImmersiveScene.MANAGEMENT_ID)==true
    fun resize(host: SpatialWindowHost,id: String,action: String,width: Int,height: Int): Boolean {
        val scene=host.workspace.presenter as? ImmersiveScene?:return false
        val window=scene.windows[WindowId(id)]?:return false
        return when(action) {
            "begin" -> {scene.activate(window.id);window.begin(ModelControl.RESIZE_RIGHT)}
            "preview" -> window.previewResize(width,height)
            "end" -> {window.end();true}
            "cancel" -> {window.cancel();true}
            else -> false
        }
    }
}
