package com.zkwz.spatialstudio.supervisor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.zkwz.spatialstudio.windowhost.MediaPlayerActivity
import com.zkwz.spatialstudio.windowhost.BUNDLE_KEY_WINDOW_ID
import com.zkwz.spatialstudio.windowhost.EXTRA_DATA_BUNDLE_KEY
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Shell-only UI evidence for one exact live player, including its Spatial UI augments. */
internal object PlayerWindowDebug {
    private fun activity(view: View): MediaPlayerActivity? {
        (view.findViewTreeLifecycleOwner() as? MediaPlayerActivity)?.let { return it }
        var context: Context? = view.context
        repeat(12) {
            if (context is MediaPlayerActivity) return context as MediaPlayerActivity
            context = (context as? ContextWrapper)?.baseContext
        }
        return null
    }

    fun run(method: String, extras: Bundle?, result: File, complete: (JSONObject) -> Unit) {
        Handler(Looper.getMainLooper()).post {
            try {
                val id = requireNotNull(extras?.getString("window_id"))
                val roots = WindowInspector.getGlobalWindowViews().filter { view ->
                    val owner = activity(view)
                    view.isAttachedToWindow && view.width > 0 && view.height > 0 && owner != null && !owner.isDestroyed &&
                        owner.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == id
                }
                if (method == "media_ui_windows") {
                    complete(JSONObject().put("result", "ok").put("roots", JSONArray(roots.map { view ->
                        val location = IntArray(2).also(view::getLocationOnScreen)
                        val attributes = view.layoutParams as? WindowManager.LayoutParams
                        JSONObject().put("rootId", System.identityHashCode(view)).put("width", view.width).put("height", view.height)
                            .put("screenX", location[0]).put("screenY", location[1])
                            .put("layoutX", attributes?.x).put("layoutY", attributes?.y)
                            .put("source", if (view === activity(view)?.window?.decorView) "window" else "augment")
                    })))
                    return@post
                }
                val rootId = requireNotNull(extras.getString("root_id")).toInt()
                val view = roots.single { System.identityHashCode(it) == rootId }
                val body = JSONObject().put("rootId", rootId).put("width", view.width).put("height", view.height)
                if (method == "media_ui_drag") {
                    // One bounded gesture on the exact live root. Out-of-bounds moves exercise clamping.
                    val points = JSONArray(requireNotNull(extras.getString("points")))
                    require(points.length() in 2..16)
                    val samples = (0 until points.length()).map { index ->
                        val point = points.getJSONArray(index)
                        val x = point.getDouble(0).toFloat()
                        val y = point.getDouble(1).toFloat()
                        require(x.isFinite() && y.isFinite() && x in -view.width.toFloat()..view.width * 2f && y in 0f..view.height.toFloat())
                        x to y
                    }
                    require(samples.first().first in 0f..view.width.toFloat())
                    val handler = Handler(Looper.getMainLooper())
                    val start = SystemClock.uptimeMillis()
                    val images = JSONArray()
                    fun step(index: Int) {
                        val (x, y) = samples[index]
                        val action = when (index) { 0 -> MotionEvent.ACTION_DOWN; samples.lastIndex -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
                        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                        handler.postDelayed({
                            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                            try {
                                view.draw(Canvas(bitmap))
                                val png = File(result.parentFile, "${result.nameWithoutExtension}-$index.png")
                                png.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                                images.put("cache/device-debug/${png.name}")
                            } finally { bitmap.recycle() }
                            if (index < samples.lastIndex) step(index + 1)
                            else complete(body.put("result", "ok").put("frames", images))
                        }, 120)
                    }
                    step(0)
                } else if (method == "media_ui_path_input") {
                    val path = requireNotNull(extras.getString("path"))
                    require(path.length in 1..4096 && path.none { it == '\u0000' || it == '\n' || it == '\r' })
                    val editor = checkNotNull(view.findFocus())
                    val info = EditorInfo()
                    val connection = checkNotNull(editor.onCreateInputConnection(info))
                    check(info.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_GO)
                    val length = checkNotNull(connection.getExtractedText(ExtractedTextRequest(), 0)).text.length
                    check(length <= 4096)
                    connection.beginBatchEdit()
                    try {
                        check(connection.finishComposingText())
                        check(connection.setSelection(0, length))
                        check(connection.commitText(path, 1))
                    } finally { connection.endBatchEdit() }
                    // The editor action is optional so the actual visible Go button can also be tested.
                    val submit = extras.getString("submit") == "true"
                    if (submit) check(connection.performEditorAction(EditorInfo.IME_ACTION_GO))
                    complete(body.put("result", "ok").put("submitted", submit))
                } else if (method == "media_ui_select") {
                    val path = requireNotNull(extras.getString("media_path"))
                    val selected = checkNotNull(activity(view)).selectLibraryMediaForDebug(path)
                    complete(body.put("result", "ok").put("selected", selected))
                } else if (method == "media_ui_capture") {
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    fun save(source: String) {
                        try {
                            val png = File(result.parentFile, "${result.nameWithoutExtension}.png")
                            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            complete(body.put("result", "ok").put("png", "cache/device-debug/${png.name}").put("captureSource", source))
                        } catch (_: Exception) { complete(body.put("result", "error")) }
                        finally { bitmap.recycle() }
                    }
                    val owner = checkNotNull(activity(view))
                    if (view === owner.window.decorView) PixelCopy.request(owner.window, bitmap, { code ->
                        if (code == PixelCopy.SUCCESS) save("pixel-copy") else { bitmap.recycle(); complete(body.put("result", "error").put("pixelCopy", code)) }
                    }, Handler(Looper.getMainLooper()))
                    else { view.draw(Canvas(bitmap)); save("view-tree") }
                } else {
                    val x = requireNotNull(extras.getString("x")).toFloat()
                    val y = requireNotNull(extras.getString("y")).toFloat()
                    require(x >= 0 && x < view.width && y >= 0 && y < view.height)
                    val start = SystemClock.uptimeMillis()
                    fun send(action: Int, hover: Boolean = false) {
                        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
                        event.source = if (hover) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
                        try { if (hover) view.dispatchGenericMotionEvent(event) else view.dispatchTouchEvent(event) }
                        finally { event.recycle() }
                    }
                    if (method == "media_ui_hover") {
                        send(MotionEvent.ACTION_HOVER_ENTER, true); send(MotionEvent.ACTION_HOVER_MOVE, true)
                    } else { send(MotionEvent.ACTION_DOWN); send(MotionEvent.ACTION_UP) }
                    complete(body.put("result", "ok"))
                }
            } catch (failure: Exception) { complete(JSONObject().put("result", "error").put("reason", failure.javaClass.simpleName)) }
        }
    }
}
