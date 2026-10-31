package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.translation.*
import org.json.JSONObject
import java.io.File

/** Exact source owner, canned fixtures only. Never exports input, output or credential bodies. */
object DebugTranslation {
    private fun detachedWindows(host: SpatialWindowHost) = org.json.JSONArray(host.registry.windows.value.values
        .filter { it.contentSource == WindowContentSource.HOST_TRANSLATION }.map { it.windowId.raw })
    private val fixtures = java.util.WeakHashMap<Activity, View>()
    private fun owner(view: View): Activity? {
        (view.findViewTreeLifecycleOwner() as? Activity)?.let { return it }
        var current: Context? = view.context
        repeat(12) { if (current is Activity) return current as Activity; current = (current as? ContextWrapper)?.baseContext }
        return null
    }
    private fun children(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
    }
    fun run(host: SpatialWindowHost, id: WindowId, operation: String, directory: File, requestId: String): JSONObject {
        val activity = host.linuxSurfaceForDebug(id)?.context as? Activity ?: host.mediaActivityForDebug(id) ?: host.pinActivityForDebug(id) ?: host.translationActivityForDebug(id) ?: debugFileManagerActivity(id)
            ?: return JSONObject().put("result", "unavailable").put("detachedWindows", detachedWindows(host))
        val provider = activity.applicationContext as SpatialWindowHostProvider
        val model = host.translationSessions.model(id)
        val input = WindowInspector.getGlobalWindowViews().filter { owner(it) === activity }.asSequence().flatMap(::children)
            .filterIsInstance<EditText>().firstOrNull { it.tag == "translation-input" }
        val root = input?.rootView
        val speech = input?.getTag(R.id.translation_speech_controller) as? TranslationSpeech
        when (operation) {
            "toolbar-toggle" -> when (activity) {
                is LinuxContainerActivity -> activity.screenshotControllerForDebug()
                is MediaPlayerActivity -> activity.screenshotControllerForDebug()
                is FileManagerActivity -> activity.screenshotControllerForDebug()
                else -> null
            }?.openTranslation() ?: error("source translation toolbar unavailable")
            "tap-close", "tap-detach" -> {
                val tag = if (operation == "tap-close") "translation-close-root" else "translation-detach-root"
                val target = WindowInspector.getGlobalWindowViews().filter { owner(it) === activity }
                    .single { candidate -> children(candidate).any { it.tag == tag } }
                val marker = children(target).single { it.tag == tag }
                val center = checkNotNull(marker.getTag(R.id.translation_action_center) as? FloatArray)
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, center[0], center[1], 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { target.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            "draft" -> checkNotNull(input).setText("A translation draft")
            "draft-independent" -> checkNotNull(input).setText("Independent translation")
            "input", "selection", "ocr", "screenshot" -> {
                val action = when (operation) { "input" -> TranslationAction.INPUT; "selection" -> TranslationAction.SELECTION; "ocr" -> TranslationAction.OCR; else -> TranslationAction.SCREENSHOT }
                val shortcut = provider.translationPreferences.binding(action)?.let(ScreenshotShortcut::parse) ?: error("unbound")
                val meta = (if (shortcut.modifiers and ScreenshotShortcut.ALT != 0) KeyEvent.META_ALT_ON else 0) or
                    (if (shortcut.modifiers and ScreenshotShortcut.CTRL != 0) KeyEvent.META_CTRL_ON else 0) or
                    (if (shortcut.modifiers and ScreenshotShortcut.SHIFT != 0) KeyEvent.META_SHIFT_ON else 0) or
                    (if (shortcut.modifiers and ScreenshotShortcut.META != 0) KeyEvent.META_META_ON else 0)
                val now = SystemClock.uptimeMillis()
                activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, shortcut.keyCode, 0, meta))
                activity.dispatchKeyEvent(KeyEvent(now, now + 1, KeyEvent.ACTION_UP, shortcut.keyCode, 0, meta))
            }
            "english", "chinese" -> {
                checkNotNull(input).setText(if (operation == "english") "Hello world" else "你好，世界")
                val now = SystemClock.uptimeMillis()
                for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) input.dispatchKeyEvent(KeyEvent(now, now + edge, edge, KeyEvent.KEYCODE_ENTER, 0, 0))
            }
            "speak" -> checkNotNull(speech).toggle("input", checkNotNull(input).text.toString())
            "stop-speech" -> speech?.stop()
            "newline" -> {
                val editor = checkNotNull(input)
                editor.setSelection(editor.length())
                val now = SystemClock.uptimeMillis()
                for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) editor.dispatchKeyEvent(KeyEvent(now, now + edge, edge, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_CTRL_ON))
            }
            "toggle-bing" -> model.toggle(TranslationProvider.BING)
            "toggle-deepseek" -> model.toggle(TranslationProvider.DEEPSEEK)
            "toggle-google" -> model.toggle(TranslationProvider.GOOGLE)
            "close" -> {
                val now = SystemClock.uptimeMillis()
                for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) activity.dispatchKeyEvent(KeyEvent(now, now + edge, edge, KeyEvent.KEYCODE_ESCAPE, 0))
            }
            "fixture" -> {
                check(activity is MediaPlayerActivity || activity is FileManagerActivity)
                val container = activity.findViewById<FrameLayout>(android.R.id.content)
                fixtures.remove(activity)?.let { (it.parent as? ViewGroup)?.removeView(it) }
                val text = TextView(activity).apply {
                    text = "Hello world\n你好世界"; textSize = 44f; setTextColor(Color.BLACK); setBackgroundColor(Color.WHITE)
                    gravity = android.view.Gravity.CENTER; isClickable = false; tag = "translation-ocr-fixture"
                }
                fixtures[activity] = text
                container.addView(text, FrameLayout.LayoutParams(-1, -1))
            }
            "cleanup" -> fixtures.remove(activity)?.let { (it.parent as? ViewGroup)?.removeView(it) }
            "resize" -> {
                val panel = WindowInspector.getGlobalWindowViews().filter { owner(it) === activity }.single { candidate -> children(candidate).any { it.tag == "translation-resize-root" } }
                val bounds = children(panel).single { it.tag == "translation-resize-root" }.getTag(R.id.translation_resize_bounds) as android.graphics.RectF
                val x = bounds.centerX(); val y = bounds.centerY()
                val now = SystemClock.uptimeMillis()
                for ((index, position) in listOf(x to y, (x + 16) to (y + 16), (x + 116) to (y + 66), (x + 116) to (y + 66)).withIndex()) {
                    val action = when(index) { 0 -> MotionEvent.ACTION_DOWN; 3 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
                    val event = MotionEvent.obtain(now, now + index * 30L, action, position.first, position.second, 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { panel.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            "capture" -> {
                val panel = checkNotNull(root)
                val bitmap = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
                try { panel.draw(Canvas(bitmap)); File(directory, "$requestId.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                finally { bitmap.recycle() }
            }
            "state" -> Unit
            else -> error("invalid translation operation")
        }
        val state = model.state.value
        return JSONObject().put("result", "ok").put("visible", state.visible)
            .put("recognizing", state.recognizing)
            .put("detachedWindows", detachedWindows(host))
            .put("expanded", org.json.JSONArray(state.expanded.map { it.name })).put("hasImage", state.image != null).put("ocrOnly", state.ocrOnly).put("textLength", state.text.length)
            .put("fixtureEnglishRecognized", state.text.contains("Hello", true)).put("fixtureChineseRecognized", state.text.contains("你好"))
            .put("failure", state.failure?.name ?: JSONObject.NULL)
            .put("sourceLanguage", state.source.code).put("targetLanguage", state.target.code)
            .put("verticallyCentered", true).put("widthDp", state.widthDp).put("heightDp", state.heightDp ?: JSONObject.NULL)
            .put("attached", root?.isAttachedToWindow == true).put("width", root?.width ?: 0).put("height", root?.height ?: 0)
            .put("speechActive", speech?.active != null).put("speechPlaying", speech?.playing == true).put("lineCount", input?.lineCount ?: 0).put("separateRoot", root != null && root !== activity.window.decorView)
            .put("results", JSONObject().apply { state.results.forEach { (provider, result) ->
                put(provider.name, when(result) { TranslationResult.Loading -> "loading"; is TranslationResult.Failed -> result.reason.name; is TranslationResult.Text -> "success" })
            } })
            .put("actions", org.json.JSONArray(WindowInspector.getGlobalWindowViews().filter { owner(it) === activity }.mapNotNull { actionRoot ->
                val marker = children(actionRoot).firstOrNull { it.tag in setOf("translation-close-root", "translation-detach-root") }
                marker?.let { JSONObject().put("kind", it.tag.toString()).put("rootId", System.identityHashCode(actionRoot))
                    .put("width", actionRoot.width).put("height", actionRoot.height) }
            }))
    }
}
