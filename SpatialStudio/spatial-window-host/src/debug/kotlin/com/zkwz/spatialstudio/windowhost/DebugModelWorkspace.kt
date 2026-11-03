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
    fun state(host: SpatialWindowHost): JSONObject {
        val scene=host.workspace.presenter as? ImmersiveScene
        return JSONObject().put("mode",host.workspace.state.value.mode.name).put("attached",scene!=null)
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
