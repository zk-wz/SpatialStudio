@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.translation

import android.app.Activity
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.content.ClipData
import android.content.ClipboardManager
import androidx.core.content.FileProvider
import java.io.File
import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.FrameLayout
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** One source + one independent window; actual selection, physical key dispatch, crop and offline OCR. */
@RunWith(AndroidJUnit4::class)
class TranslationDetachedShortcutsDeviceTest {
    @Test fun shortcutsStayLocalAndEditorBlursAndPastedImageWaitsForEnter() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SpatialApplication
        val host = app.graph.windowHost
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 15000
            while (SystemClock.uptimeMillis() < until) {
                var ready = false
                main { ready = check() }
                if (ready) return
                Thread.sleep(40)
            }
            main {
                fun all(v: View): Sequence<View> = sequence {
                    yield(v)
                    if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(all(v.getChildAt(i)))
                }
                WindowInspector.getGlobalWindowViews().flatMap { all(it).toList() }.filterIsInstance<EditText>()
                    .filter { it.tag == "translation-input" }.forEach { editor ->
                        val focus = editor.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_input_focus)
                        fun token(name: String): Long? = focus?.javaClass?.getDeclaredField(name)?.let { it.isAccessible = true; it.getLong(focus) }
                        android.util.Log.i("TranslationFocusTest", "attached=${editor.isAttachedToWindow} shown=${editor.isShown} windowFocus=${editor.hasWindowFocus()} editorFocus=${editor.hasFocus()} cursor=${editor.isCursorVisible} requested=${token("requested")} completed=${token("completed")}")
                    }
            }
            fail(label)
        }
        fun children(v: View): Sequence<View> = sequence {
            yield(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(children(v.getChildAt(i)))
        }
        fun roots() = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow }
        fun key(activity: Activity, code: Int, meta: Int = KeyEvent.META_ALT_ON) = main {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val handled = activity.dispatchKeyEvent(KeyEvent(now, now + action, action, code, 0, meta))
                if (meta != 0) assertTrue("shortcut $code edge $action must be handled", handled)
            }
        }
        fun fixture(activity: Activity): EditText = EditText(activity).apply {
            setText("Hello world"); textSize = 44f; gravity = Gravity.CENTER
            setTextColor(Color.BLACK); setBackgroundColor(Color.WHITE)
            showSoftInputOnFocus = false
            activity.findViewById<FrameLayout>(android.R.id.content).addView(this, FrameLayout.LayoutParams(-1, -1))
        }
        instrumentation.startActivitySync(context.packageManager.getLaunchIntentForPackage(context.packageName)!!)
        val settings = app.graph.settings
        val before = runBlocking { settings.preferences().translation }
        var sourceId: WindowId? = null
        var independentId: WindowId? = null
        val existingWindows = host.registry.windows.value.keys.toSet()
        val existingTranslationCount = host.registry.windows.value.values.count { it.contentSource == WindowContentSource.HOST_TRANSLATION }
        try {
            runBlocking {
                assertTrue(settings.saveTranslationEnabled(true).await())
                assertTrue(settings.resetTranslationShortcuts().await())
                for (provider in TranslationProvider.entries) assertTrue(settings.saveTranslationProvider(provider, false).await())
            }
            main { sourceId = host.openFileManager() }
            var source: FileManagerActivity? = null
            await("source Activity ready") {
                source = roots().mapNotNull { it.findViewTreeLifecycleOwner() as? FileManagerActivity }.firstOrNull {
                    it.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == sourceId!!.raw
                }
                source != null
            }
            // Set up only our source panel, even if a user already has an independent translator.
            main {
                val event = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, 0f, 0f, 0)
                try { source!!.dispatchGenericMotionEvent(event) } finally { event.recycle() }
                DebugTranslation.run(host, sourceId!!, "toolbar-toggle", context.cacheDir, "shortcut-test")
            }
            await("attached detach button ready") { roots().any { root ->
                val motion = root.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_panel_motion) as? TranslationPanelMotion
                motion?.isIdle == true && motion.currentState && children(root).any { it.tag == "translation-detach-root" }
            } }
            main {
                DebugTranslation.run(host, sourceId!!, "tap-detach", context.cacheDir, "shortcut-test")
                independentId = host.registry.windows.value.values.single { it.contentSource == WindowContentSource.HOST_TRANSLATION && it.windowId !in existingWindows }.windowId
            }
            var independent: TranslationActivity? = null
            var editor: EditText? = null
            await("independent input ready") {
                independent = host.translationActivityForDebug(independentId!!)
                editor = independent?.window?.decorView?.let { children(it).filterIsInstance<EditText>().firstOrNull { it.tag == "translation-input" } }
                editor?.isShown == true
            }
            val target = independent!!
            val input = editor!!
            val targetRoot = target.window.decorView
            val independentModel = host.translationSessions.model(independentId!!)
            main { input.setText("independent draft"); assertTrue(host.restoreWindow(sourceId!!)) }
            await("source is foreground before its physical shortcut") { source!!.hasWindowFocus() }
            key(source!!, KeyEvent.KEYCODE_2)
            val targetModel = host.translationSessions.model(sourceId!!)
            var localInput: EditText? = null
            await("source creates its own attached panel despite independent translator") {
                localInput = roots().asSequence().filter { it !== targetRoot }.flatMap(::children)
                    .filterIsInstance<EditText>().firstOrNull { it.tag == "translation-input" }
                localInput?.hasWindowFocus() == true && localInput?.hasFocus() == true
            }
            var attached = localInput!!
            main { assertEquals("independent draft", input.text.toString()) }
            // An explicit source-body click must cancel the editor's focus without a later layout stealing it back.
            main {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, now, action, 4f, 4f, 0)
                    try { source!!.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            await("source click removes caret") { !attached.isCursorVisible }
            main { targetModel.resize(335f, 440f) }
            Thread.sleep(350)
            main { assertFalse("resize must not refocus editor", attached.isCursorVisible) }
            val closedRoot = attached.rootView
            key(source!!, KeyEvent.KEYCODE_2)
            await("Alt+2 closes the attached window and releases sidebar occupancy") {
                !targetModel.state.value.visible && !closedRoot.isAttachedToWindow && source!!.screenshotControllerForDebug()?.translationState?.value?.occupied == false
            }
            key(source!!, KeyEvent.KEYCODE_2)
            await("Alt+2 reopens the source panel with an editable input") {
                val editor = roots().asSequence().filter { it !== targetRoot }.flatMap(::children)
                    .filterIsInstance<EditText>().firstOrNull { it.tag == "translation-input" }
                if (editor != null) attached = editor
                editor?.hasFocus() == true && editor.isCursorVisible && editor.hasWindowFocus()
            }
            main { assertTrue(host.restoreWindow(independentId!!)) }
            await("another real container gets focus") { target.hasWindowFocus() && !attached.hasWindowFocus() }
            await("switching real windows removes attached caret") { !attached.isCursorVisible }
            main { assertTrue(host.restoreWindow(sourceId!!)) }
            await("source container returns to foreground") { source!!.hasWindowFocus() }
            Thread.sleep(150)
            main { assertFalse("returning focus alone must not restart editing", attached.isCursorVisible) }
            key(source!!, KeyEvent.KEYCODE_1)
            await("new explicit selection request restores caret") { attached.isCursorVisible }
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            var originalClip: ClipData? = null
            val imageFile = File(context.cacheDir, "screenshots/translation-paste-test.png")
            imageFile.parentFile!!.mkdirs()
            Bitmap.createBitmap(640, 180, Bitmap.Config.ARGB_8888).also { bitmap ->
                Canvas(bitmap).apply { drawColor(Color.WHITE); drawText("Hello world", 24f, 110f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f }) }
                imageFile.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
            }
            try {
                main {
                    originalClip = clipboard.primaryClip
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.screenshots", imageFile)
                    clipboard.setPrimaryClip(ClipData("Translation paste test", arrayOf("image/png"), ClipData.Item(uri)))
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                        assertTrue(attached.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_ON)))
                }
                await("paste recognizes the image without translating") { !targetModel.state.value.recognizing && targetModel.state.value.image != null && targetModel.state.value.text.contains("Hello", true) }
                main { assertTrue(targetModel.state.value.ocrOnly); assertTrue(targetModel.state.value.results.isEmpty()) }
                main {
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                        attached.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_ENTER, 0))
                }
                await("Enter submits recognized text") { !targetModel.state.value.ocrOnly && !targetModel.state.value.recognizing && targetModel.state.value.text.contains("Hello", true) }
                main { assertFalse(targetModel.state.value.ocrOnly); assertEquals("independent draft", input.text.toString()) }
            } finally {
                main { originalClip?.let(clipboard::setPrimaryClip) ?: clipboard.clearPrimaryClip() }
                imageFile.delete()
            }
            var selected: EditText? = null
            main { selected = fixture(source!!); selected!!.requestFocus(); selected!!.setSelection(6, 11) }
            key(source!!, KeyEvent.KEYCODE_1)
            await("Alt+1 fills source attached input") { attached.text.toString() == "world" }
            await("Alt+1 focuses attached editor") { attached.hasFocus() && attached.hasWindowFocus() }
            main {
                val now = SystemClock.uptimeMillis()
                attached.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0))
            }
            await("typing after reveal goes directly into editor") { attached.text.toString() == "worldz" }
            main { assertEquals("independent draft", input.text.toString()) }
            android.util.Log.i("TranslationShortcutTest", "selection=true inputFocus=true keyboardInput=true")

            fun capture(activity: Activity, controller: () -> WindowScreenshot?, code: Int, ocrOnly: Boolean, activeModel: TranslationViewModel, activeInput: EditText) {
                key(activity, code)
                await("Alt+$code enters actual capture selection") {
                    children(activity.window.decorView).any { it.javaClass.simpleName == "SelectionView" }
                }
                main {
                    val root = activity.findViewById<FrameLayout>(android.R.id.content)
                    val now = SystemClock.uptimeMillis()
                    for ((action, point) in listOf(MotionEvent.ACTION_DOWN to (4f to 4f), MotionEvent.ACTION_MOVE to (root.width - 5f to root.height - 5f), MotionEvent.ACTION_UP to (root.width - 5f to root.height - 5f))) {
                        val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, point.first, point.second, 0)
                        try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    assertFalse("confirmed crop exits capture", controller()!!.active)
                }
                await("offline OCR fills the existing detached input") {
                    !activeModel.state.value.recognizing && activeInput.text.toString().contains("Hello", ignoreCase = true)
                }
                main {
                    assertEquals(ocrOnly, activeModel.state.value.ocrOnly)
                    assertNotNull(activeModel.state.value.image)
                    assertSame(targetRoot, target.window.decorView)
                    assertEquals(existingTranslationCount + 1, host.registry.windows.value.values.count { it.contentSource == WindowContentSource.HOST_TRANSLATION })
                    assertTrue(host.translationSessions.model(sourceId!!).state.value.visible)
                }
            }
            capture(source!!, { source!!.screenshotControllerForDebug() }, KeyEvent.KEYCODE_3, true, targetModel, attached)
            capture(source!!, { source!!.screenshotControllerForDebug() }, KeyEvent.KEYCODE_4, false, targetModel, attached)
            var ownFixture: EditText? = null
            main { ownFixture = fixture(target); ownFixture!!.requestFocus(); ownFixture!!.setSelection(6, 11) }
            key(target, KeyEvent.KEYCODE_1)
            await("independent Alt+1 reads its current native selection") { input.text.toString() == "world" }
            capture(target, { target.screenshotControllerForDebug() }, KeyEvent.KEYCODE_3, true, independentModel, input)
            capture(target, { target.screenshotControllerForDebug() }, KeyEvent.KEYCODE_4, false, independentModel, input)
            main { (ownFixture!!.parent as ViewGroup).removeView(ownFixture); (selected!!.parent as ViewGroup).removeView(selected) }
            key(source!!, KeyEvent.KEYCODE_2)
            await("source Alt+2 closes its local panel") { !targetModel.state.value.visible && !attached.rootView.isAttachedToWindow }
            key(target, KeyEvent.KEYCODE_2)
            await("independent Alt+2 closes its own window") { target.isDestroyed }
            android.util.Log.i("TranslationShortcutTest", "sourceCapture3=true sourceCapture4=true independentCapture3=true independentCapture4=true localRouting=true pasteEnter=true blur=true")
        } finally {
            main { independentId?.let(host::closeWindow); sourceId?.let(host::closeWindow) }
            runBlocking {
                for (provider in TranslationProvider.entries) assertTrue(settings.saveTranslationProvider(provider, provider in before.providers).await())
                for (action in TranslationAction.entries) assertTrue(settings.saveTranslationShortcut(action, before.binding(action)?.let(ScreenshotShortcut::parse)).await())
                assertTrue(settings.saveTranslationEnabled(before.enabled).await())
            }
        }
    }
}
