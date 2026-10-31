package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.zkwz.spatialstudio.windowhost.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Shell-only, exact-window UI evidence. Operations are real taps and InputConnection edits. */
internal object FileManagerWindowDebug {
    private fun owner(view: View): FileManagerActivity? {
        (view.findViewTreeLifecycleOwner() as? FileManagerActivity)?.let { return it }
        var context: Context? = view.context
        repeat(12) {
            if (context is FileManagerActivity) return context as FileManagerActivity
            context = (context as? ContextWrapper)?.baseContext
        }
        return null
    }
    fun run(method: String, extras: Bundle?, result: File, complete: (JSONObject) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            var phase = "roots"
            try {
                val id = extras?.getString("window_id")
                require(method == "files_ui_windows" || id != null)
                val roots = WindowInspector.getGlobalWindowViews().filter { root ->
                    root.isAttachedToWindow && root.width > 0 && root.height > 0 && owner(root)?.let {
                        !it.isDestroyed && (id == null || it.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == id)
                    } == true
                }
                if (method == "files_ui_state") {
                    val activity = requireNotNull(roots.firstOrNull()?.let(::owner))
                    val model = activity.javaClass.getDeclaredMethod("getModel").apply { isAccessible = true }.invoke(activity) as FileManagerModel
                    fun findDisplay(view: View): android.widget.TextView? {
                        if (view is android.widget.TextView && view.tag == "file-manager-path-display") return view
                        if (view is ViewGroup) for (i in 0 until view.childCount) findDisplay(view.getChildAt(i))?.let { return it }
                        return null
                    }
                    val display = findDisplay(activity.window.decorView)
                    val layout = display?.layout?.takeIf { it.lineCount > 0 }
                    complete(JSONObject().put("result", "ok").put("directory", model.directory).put("busy", model.busy)
                        .put("failed", model.failed).put("failureType", model.failureType).put("dialog", model.dialog).put("revision", model.revision)
                        .put("pendingPaths", JSONArray(model.pendingPaths)).put("dialogButtons",JSONObject().apply { model.dialogButtons.forEach { (key,rect) -> put(key,JSONArray(listOf(rect.centerX(),rect.centerY()))) } })
                        .put("multiSelecting", model.multiSelecting).put("selection", JSONArray(model.selection.keys.toList())).put("completedCount", model.completedCount).put("failedCount", model.failedCount).put("clipboardCount", model.clipboard?.first?.size ?: 0).put("clipboardMove", model.clipboard?.second ?: false)
                        .put("selected", model.selected?.path).put("hasWindowFocus", activity.hasWindowFocus())
                        .put("pathDisplay", JSONObject().put("present", display != null).put("width", display?.width ?: 0)
                            .put("ellipsisStart", layout?.getEllipsisStart(0) ?: -1).put("ellipsisCount", layout?.getEllipsisCount(0) ?: 0))
                        .put("entries", JSONArray(model.visibleEntries.map { entry -> JSONObject().put("name", entry.name).put("typeLabel",if (entry.directory) JSONObject.NULL else com.zkwz.spatialstudio.files.CommonFileTypes.label(entry.name) ?: "FILE").put("path", entry.path).put("directory", entry.directory) }))
                        .put("applications", JSONArray(model.applications.orEmpty().map { app -> JSONObject().put("desktopId", app.desktopId).put("name", app.name).put("hasIcon",app.icon != null).put("iconFallback",app.iconIsFallback).put("iconWidth",app.icon?.width ?: 0) })))
                    return@post
                }
                if (method == "files_ui_windows") {
                    complete(JSONObject().put("result", "ok").put("roots", JSONArray(roots.map { root ->
                        JSONObject().put("motion", (root.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) as? androidx.compose.animation.core.MutableTransitionState<*>)?.let { state -> JSONObject().put("current",state.currentState).put("target",state.targetState).put("idle",state.isIdle) }).put("windowId", owner(root)?.intent?.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID)).put("rootId", System.identityHashCode(root)).put("spaceDepth", DebugScreenshot.spaceDepth(root.layoutParams as? android.view.WindowManager.LayoutParams)).put("layoutX", (root.layoutParams as? android.view.WindowManager.LayoutParams)?.x).put("layoutY", (root.layoutParams as? android.view.WindowManager.LayoutParams)?.y).put("width", root.width).put("height", root.height)
                            .put("source", if (root === owner(root)?.window?.decorView) "window" else if (root.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) != null) "popup" else "augment")
                    })))
                    return@post
                }
                val root = extras?.getString("root_id")?.toInt()?.let { target -> roots.single { System.identityHashCode(it) == target } }
                    ?: roots.single { it === owner(it)?.window?.decorView }
                val body = JSONObject().put("width", root.width).put("height", root.height)
                if (method == "files_ui_capture") {
                    val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                    fun save(code: Int) {
                        try {
                            check(code == PixelCopy.SUCCESS)
                            val png = File(result.parentFile, "${result.nameWithoutExtension}.png")
                            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            complete(body.put("result", "ok").put("png", "cache/device-debug/${png.name}")
                                .put("captureSource", "window-pixelcopy"))
                        } catch (_: Exception) { complete(body.put("result", "error").put("pixelCopyCode", code)) }
                        finally { bitmap.recycle() }
                    }
                    // API 34+ copies the actual window buffer for SDK popup roots as well.
                    val activity = checkNotNull(owner(root))
                    if (root === activity.window.decorView) PixelCopy.request(activity.window, bitmap, { code -> save(code) }, handler)
                    else {
                        val request = PixelCopy.Request.Builder.ofWindow(root).setDestinationBitmap(bitmap).build()
                        PixelCopy.request(request, activity.mainExecutor) { response -> save(response.status) }
                    }
                } else if (method == "files_ui_input") {
                    val text = requireNotNull(extras?.getString("text"))
                    require(text.length <= 4096 && text.none { it == '\u0000' || it == '\n' || it == '\r' })
                    val tag = requireNotNull(extras?.getString("field"))
                    require(tag in setOf("file-manager-path", "file-manager-name"))
                    if (tag == "file-manager-path") {
                        check(DebugFileFields.edit(root, tag, text, extras?.getString("submit") == "true"))
                        complete(body.put("result", "ok"))
                        return@post
                    }
                    fun field(view: View): View? {
                        if (view.tag == tag) return view
                        if (view is ViewGroup) for (i in 0 until view.childCount) field(view.getChildAt(i))?.let { return it }
                        return null
                    }
                    phase = "field"
                    val editor = requireNotNull(field(root))
                    phase = "focus"
                    check(editor.requestFocus())
                    phase = "connection"
                    val info = EditorInfo(); val input = requireNotNull(editor.onCreateInputConnection(info))
                    phase = "extracted"
                    val length = requireNotNull(input.getExtractedText(ExtractedTextRequest(), 0)).text.length
                    check(length <= 4096)
                    phase = "edit"
                    input.beginBatchEdit()
                    try { check(input.finishComposingText()); check(input.setSelection(0, length)); check(input.commitText(text, 1)) }
                    finally { input.endBatchEdit() }
                    phase = "submit"
                    if (extras?.getString("submit") == "true") check(input.performEditorAction(info.imeOptions and EditorInfo.IME_MASK_ACTION))
                    complete(body.put("result", "ok"))
                } else if (method == "files_ui_key") {
                    val code = requireNotNull(extras?.getString("key_code")).toInt()
                    require(code in setOf(android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE))
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                        val event = android.view.KeyEvent(now, now, action, code, 0)
                        if (root === owner(root)?.window?.decorView) checkNotNull(owner(root)).dispatchKeyEvent(event) else root.dispatchKeyEvent(event)
                    }
                    complete(body.put("result", "ok"))
                } else {
                    val x = requireNotNull(extras?.getString("x")).toFloat(); val y = requireNotNull(extras?.getString("y")).toFloat()
                    require(x in 0f..<root.width.toFloat() && y in 0f..<root.height.toFloat())
                    val now = SystemClock.uptimeMillis()
                    val gesture = extras?.getString("gesture").orEmpty()
                    require(gesture in setOf("", "long", "right", "double"))
                    var downTime = now
                    fun dispatch(action: Int) {
                        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
                        val properties = arrayOf(MotionEvent.PointerProperties().apply { this.id = 0; toolType = if (gesture == "right") MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER })
                        val coordinates = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f })
                        val source = if (gesture == "right") android.view.InputDevice.SOURCE_MOUSE else android.view.InputDevice.SOURCE_TOUCHSCREEN
                        val buttons = if (gesture == "right" && action == MotionEvent.ACTION_DOWN) MotionEvent.BUTTON_SECONDARY else 0
                        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, properties, coordinates, 0, buttons, 1f, 1f, 0, 0, source, 0)
                        try { root.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    fun finish() {
                        if (extras?.getString("trace") != "true") { complete(body.put("result", "ok")); return }
                        val frames = JSONArray()
                        val start = SystemClock.uptimeMillis()
                        var finished = false
                        val clock = android.view.Choreographer.getInstance()
                        lateinit var callback: android.view.Choreographer.FrameCallback
                        fun done() {
                            if (finished) return
                            finished = true; clock.removeFrameCallback(callback)
                            complete(body.put("result", "ok").put("motionFrames", frames))
                        }
                        callback = android.view.Choreographer.FrameCallback {
                            if (!finished) {
                                val current = WindowInspector.getGlobalWindowViews().filter { view -> view.isAttachedToWindow && owner(view)?.intent?.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == id }
                                frames.put(JSONObject().put("elapsedMs",SystemClock.uptimeMillis()-start).put("popups",JSONArray(current.mapNotNull { view ->
                                    val state = view.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) as? androidx.compose.animation.core.MutableTransitionState<*> ?: return@mapNotNull null
                                    JSONObject().put("rootId",System.identityHashCode(view)).put("width",view.width).put("height",view.height)
                                        .put("current",state.currentState).put("target",state.targetState).put("idle",state.isIdle)
                                })))
                                if (frames.length() >= 24) done() else clock.postFrameCallback(callback)
                            }
                        }
                        clock.postFrameCallback(callback)
                        handler.postDelayed({ done() },1500)
                    }
                    dispatch(MotionEvent.ACTION_DOWN)
                    if (gesture == "long") {
                        handler.postDelayed({ dispatch(MotionEvent.ACTION_UP); finish() }, android.view.ViewConfiguration.getLongPressTimeout().toLong() + 100)
                        return@post
                    }
                    dispatch(MotionEvent.ACTION_UP)
                    if (gesture == "double") {
                        handler.postDelayed({ dispatch(MotionEvent.ACTION_DOWN); dispatch(MotionEvent.ACTION_UP); finish() }, 80)
                        return@post
                    }
                    finish()
                }
            } catch (failure: Exception) { complete(JSONObject().put("result", "error").put("reason", failure.javaClass.simpleName).put("phase", phase)) }
        }
    }
}
