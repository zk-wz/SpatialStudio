@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.translation

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Paint
import androidx.core.content.FileProvider
import androidx.compose.ui.semantics.*
import java.util.UUID
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** One source and one detach: real resize commits and shortcut routing without replacing windows. */
@RunWith(AndroidJUnit4::class)
class TranslationResizeDeviceTest {
    @Test fun resizingCommitsEachSizeAndHoldingPointerCannotOscillate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SpatialApplication
        val checks = InstrumentationRegistry.getArguments().getString("translationChecks")
        val verifyResize = checks == null || checks == "center"
        val verifyRouting = checks !in setOf("controls", "reuse", "center")
        var sourceOwner: Activity? = null
        instrumentation.startActivitySync(context.packageManager.getLaunchIntentForPackage(context.packageName)!!)
        fun await(check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                instrumentation.runOnMainSync { ready = check() }
                if (ready) return
                Thread.sleep(25)
            }
            fail("translation resize condition timed out")
        }
        fun descendants(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
        fun roots() = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow }
        fun nativeOwner(view: View): Activity? {
            (view.findViewTreeLifecycleOwner() as? Activity)?.let { return it }
            var current: android.content.Context? = view.context
            repeat(12) {
                if (current is Activity) return current as Activity
                current = (current as? android.content.ContextWrapper)?.baseContext
            }
            return null
        }
        fun tagged(tag: String): View? = roots().firstOrNull {
            (checks != "center" || nativeOwner(it) === sourceOwner) && descendants(it).any { child -> child.tag == tag }
        }
        fun key(activity: Activity, code: Int, meta: Int = 0) = instrumentation.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) activity.dispatchKeyEvent(KeyEvent(now, now + edge, edge, code, 0, meta))
        }
        var ownId: WindowId? = null
        var detached: TranslationActivity? = null
        instrumentation.runOnMainSync { ownId = app.graph.windowHost.openFileManager() }
        var owner: FileManagerActivity? = null
        await {
            owner = roots().mapNotNull { it.findViewTreeLifecycleOwner() as? FileManagerActivity }.firstOrNull {
                it.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == ownId?.raw
            }
            owner != null
        }
        val activity = owner!!
        sourceOwner = activity
        val originalLanguages = runBlocking { app.graph.settings.preferences().translation }
        var pointerDown = false
        var handle: View? = null
        val downTime = SystemClock.uptimeMillis()
        var pointerX = 0f; var pointerY = 0f
        var pointerHeight = 0
        fun pointer(action: Int, dx: Float = 0f, dy: Float = 0f, eventAt: Long? = null) = instrumentation.runOnMainSync {
            val target = checkNotNull(handle)
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
                x = pointerX + dx
                y = pointerY + dy
                pressure = 1f; size = 1f
            })
            val event = MotionEvent.obtain(downTime, eventAt ?: SystemClock.uptimeMillis(), action, 1, properties, coordinates, 0,
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0 else MotionEvent.BUTTON_PRIMARY,
                1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
            // A physically stationary pointer gains local Y when the centered top moves up.
            event.offsetLocation(0f, (target.height - pointerHeight) / 2f)
            try { assertTrue("owned handle must consume the complete stream", target.dispatchTouchEvent(event)) } finally { event.recycle() }
            pointerDown = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
        }
        try {
            runBlocking {
                assertTrue(app.graph.settings.saveTranslationDefaults(TranslationLanguage.JAPANESE, TranslationLanguage.FRENCH).await())
                for (provider in TranslationProvider.entries) assertTrue(app.graph.settings.saveTranslationProvider(provider, false).await())
            }
            instrumentation.runOnMainSync {
                val event = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, 0f, 0f, 0)
                try { activity.dispatchGenericMotionEvent(event) } finally { event.recycle() }
                DebugTranslation.run(app.graph.windowHost, ownId!!, "toolbar-toggle", context.cacheDir, "center-test")
            }
            var panel: View? = null
            await { panel = tagged("translation-input"); handle = tagged("translation-resize-root")
                val bounds = handle?.let { root -> descendants(root).firstOrNull { it.tag == "translation-resize-root" }
                    ?.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_resize_bounds) as? android.graphics.RectF }
                panel != null && panel!!.width > 0 && handle != null && bounds != null && bounds.width() > 0 && tagged("translation-detach-root") === panel && (panel!!.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_panel_motion) as? TranslationPanelMotion)?.isIdle == true }
            var root = panel!!
            var input = descendants(root).filterIsInstance<EditText>().single { it.tag == "translation-input" }
            lateinit var panelNativeWindow: android.view.Window
            var initialWidth = 0; var initialHeight = 0; var sourceHeight = 0
            instrumentation.runOnMainSync {
                panelNativeWindow = translationDialogWindow(input)
                initialWidth = root.width; initialHeight = root.height
                pointerHeight = initialHeight
                sourceHeight = activity.window.decorView.height
                input.setText("Resize fixture")
                val dock = tagged("translation-close-root")!!
                assertSame(dock, tagged("translation-detach-root"))
                assertSame("both controls must be inside the main panel", root, dock)
                assertSame("resize input must use the exact same window as the panel", root, handle)
                assertEquals("official Augment retains its native top gravity", android.view.Gravity.TOP,
                    translationDialogWindow(input).attributes.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK)
                assertEquals("official Augment retains its native start gravity", android.view.Gravity.START,
                    translationDialogWindow(input).attributes.gravity and android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
                assertFalse("no separate corner window may remain", roots().any {
                    it.findViewTreeLifecycleOwner() === activity && (it.width == 45 && it.height == 45 || it.width == 56 && it.height == 112)
                })
                val resizeMarker = descendants(root).single { it.tag == "translation-resize-root" }
                val resizeBounds = resizeMarker.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_resize_bounds) as android.graphics.RectF
                pointerX = resizeBounds.centerX(); pointerY = resizeBounds.centerY()
                assertEquals(44.8f, resizeBounds.width(), .5f); assertEquals(44.8f, resizeBounds.height(), .5f)
                for ((tag, expectedX) in listOf("translation-detach-root" to 40f, "translation-close-root" to root.width - 40f)) {
                    val center = descendants(root).single { it.tag == tag }.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_action_center) as FloatArray
                    assertEquals(expectedX, center[0], .5f); assertEquals(32f, center[1], .5f)
                }
                val inputPosition = IntArray(2).also(input::getLocationInWindow)
                assertTrue("content must start below the fixed controls", inputPosition[1] >= 64)
                assertEquals("main window has no transparent extension", 640, root.width)

                fun capture(target: View, name: String, transparent: Boolean = false) {
                    val bitmap = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
                    try {
                        target.draw(Canvas(bitmap))
                        if (target === root) {
                            assertEquals("body reaches its actual right edge", android.graphics.Color.WHITE, bitmap.getPixel(bitmap.width - 1, bitmap.height / 2))
                            assertEquals("restore the main panel's rounded top-right", 0, android.graphics.Color.alpha(bitmap.getPixel(bitmap.width - 1, 0)))
                        }
                        if (transparent) for (y in 0 until bitmap.height) for (x in 0 until bitmap.width)
                            assertEquals("resize input must have no visible disc", 0, android.graphics.Color.alpha(bitmap.getPixel(x, y)))
                        File(context.cacheDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } finally { bitmap.recycle() }
                }
                capture(dock, "translation-refine-dock.png")
                capture(root, "translation-refine-panel.png")
                val state = DebugTranslation.run(app.graph.windowHost, ownId!!, "state", context.cacheDir, "reuse-test")
                assertEquals("ja", state.getString("sourceLanguage")); assertEquals("fr", state.getString("targetLanguage"))
            }
            fun pose(width: Int = root.width, height: Int = root.height): String {
                val dump = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("dumpsys window windows"))
                    .bufferedReader().use { it.readText() }
                val block = dump.split(Regex("(?m)^  Window #")).single { part ->
                    part.take(400).contains("FileManagerActivity") && Regex("taskId=${activity.taskId}\\b").containsMatchIn(part) &&
                        part.lineSequence().any { it.contains("SpaceWindowAttributes") && it.contains("size=[$width, $height]") }
                }
                val attrs = block.lineSequence().single { it.contains("SpaceWindowAttributes") }
                if (width != 48) {
                    assertEquals("main body remains anchored at the source vertical midpoint", "1.0, 0.5, 0.0", Regex("anchor=\\[([^]]+)\\]").find(attrs)!!.groupValues[1])
                    assertEquals("native SDK aligns the body's left midpoint", "0.0, 0.5", Regex("alignment=\\[([^]]+)\\]").find(attrs)!!.groupValues[1])
                }
                return Regex("offset=\\[([^]]+)\\]").find(attrs)!!.groupValues[1]
            }
            val sidebarPose = pose(48, 80).split(',').map { it.trim().toFloat() }
            val angle = Math.toRadians(translationFoldDegrees.toDouble())
            assertEquals("arrow follows body width, excluding transparent extension", (656 * kotlin.math.cos(angle)).toFloat(), sidebarPose[0], 1f)
            assertEquals((656 * kotlin.math.sin(angle)).toFloat(), sidebarPose[2], 1f)
            assertEquals("arrow stays on the source vertical midpoint", 0f, sidebarPose[1], .01f)
            android.util.Log.i("TranslationResizeTest", "shell bodyWidth=640 outerWidth=${root.width} sidebarOffset=$sidebarPose sharedActionRoot=true headerCorners=true resizeInMainRoot=true")
            fun committed() {
                val done = CountDownLatch(1)
                instrumentation.runOnMainSync {
                    root.viewTreeObserver.registerFrameCommitCallback { done.countDown() }
                    root.postInvalidateOnAnimation()
                }
                assertTrue("real resized hardware buffer must commit", done.await(3, TimeUnit.SECONDS))
                instrumentation.runOnMainSync {
                    val native = panelNativeWindow.attributes
                    assertTrue("SDK Adaptive chooses wrap-content or exact measured width",
                        native.width == android.view.WindowManager.LayoutParams.WRAP_CONTENT || native.width == root.width)
                    assertTrue("SDK Adaptive chooses wrap-content or exact measured height",
                        native.height == android.view.WindowManager.LayoutParams.WRAP_CONTENT || native.height == root.height)
                }
            }
            val initialPose = pose()
            if (verifyResize) {
                fun preview() = root.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_resize_phase) as? TranslationResizePreview
                pointer(MotionEvent.ACTION_DOWN)
                await { preview()?.phase?.name == "DRAGGING" }
                pointer(MotionEvent.ACTION_MOVE, 2f, 2f)
                await { root.width == initialWidth + 2 && root.height == initialHeight + 2 }
                committed()
                instrumentation.runOnMainSync {
                    assertFalse("the editor must be truly detached while resizing", input.isAttachedToWindow)
                    assertNull("no input AndroidView may remain", tagged("translation-input"))
                    assertNull("top controls must leave the UI tree", tagged("translation-close-root"))
                    assertNull("resize glyph and its AndroidView must leave the UI tree", tagged("translation-resize-root"))
                    assertTrue("the blank root contains no live editors", descendants(root).none { it is EditText })
                    assertEquals("Resize fixture", input.text.toString())
                }
                await { roots().filter { nativeOwner(it) === activity }.none { candidate ->
                    descendants(candidate).any { it is SidePanelHandle }
                } }
                // Hold the physical point while window-origin changes generate more local events.
                repeat(12) {
                    pointer(MotionEvent.ACTION_MOVE, 2f, 2f)
                    Thread.sleep(25)
                }
                await { root.width == initialWidth + 2 && root.height == initialHeight + 4 }
                repeat(12) { pointer(MotionEvent.ACTION_MOVE, 80f, 50f); Thread.sleep(25) }
                await { root.width == initialWidth + 80 && root.height == initialHeight + 100 }
                committed()
                pointer(MotionEvent.ACTION_UP, 81f, 51f)
                await { root.width == initialWidth + 81 && root.height == initialHeight + 101 && preview() == null }
                committed()
                instrumentation.runOnMainSync {
                    val restored = descendants(root).filterIsInstance<EditText>().single { it.tag == "translation-input" }
                    assertNotSame("the disposed editor is rebuilt only after the final size frame", input, restored)
                    input = restored
                    assertEquals("Resize fixture", input.text.toString()); assertSame(root, tagged("translation-input"))
                    val bounds = descendants(root).single { it.tag == "translation-resize-root" }
                        .getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_resize_bounds) as android.graphics.RectF
                    pointerX = bounds.centerX(); pointerY = bounds.centerY(); pointerHeight = root.height
                }
                pointer(MotionEvent.ACTION_DOWN)
                await { preview()?.phase?.name == "DRAGGING" }
                pointer(MotionEvent.ACTION_MOVE, 40f, 20f)
                await { root.width == initialWidth + 121 && root.height == initialHeight + 121 }
                pointer(MotionEvent.ACTION_CANCEL)
                await { preview() == null && root.width == initialWidth + 81 && root.height == initialHeight + 101 }
                instrumentation.runOnMainSync { input = descendants(root).filterIsInstance<EditText>().single { it.tag == "translation-input" } }
                assertEquals("the SDK midpoint and zero offset stay fixed", initialPose, pose())
                android.util.Log.i("TranslationResizeTest", "emptyTreeResize=true localGrabInset=true stationaryPointerConverges=true editorRebuilt=true releasePointApplied=true cancelRestored=true")
            }
            committed()
            if (verifyResize) assertEquals("release must not recenter or jump", initialPose, pose())
            instrumentation.runOnMainSync {
                assertEquals(initialWidth + (if (verifyResize) 81 else 0), root.width)
                assertEquals(initialHeight + (if (verifyResize) 101 else 0), root.height)
                assertEquals(sourceHeight, activity.window.decorView.height)
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                try {
                    root.draw(Canvas(bitmap))
                    File(context.cacheDir, "translation-refine-panel.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } finally { bitmap.recycle() }
            }
            // Alt+1 replaces content in the exact same resized subwindow; Alt+2 is now a toggle.
            val resizedWidth = root.width; val resizedHeight = root.height
            key(activity, KeyEvent.KEYCODE_1, KeyEvent.META_ALT_ON)
            await { input.text.isEmpty() }
            instrumentation.runOnMainSync {
                assertSame(root, tagged("translation-input"))
                assertEquals(resizedWidth, root.width); assertEquals(resizedHeight, root.height)
                input.setText("Resize fixture")
            }
            if (verifyResize) {
                val model = app.graph.windowHost.translationSessions.model(ownId!!)
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                var beforeClipboard: ClipData? = null
                val fixture = File(context.cacheDir, "screenshots/translation-input-${UUID.randomUUID()}.png")
                fixture.parentFile!!.mkdirs()
                fun writeImage(withText: Boolean) {
                    val bitmap = Bitmap.createBitmap(640, 180, Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(bitmap).apply {
                            drawColor(Color.WHITE)
                            if (withText) drawText("Hello world", 24f, 110f,
                                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f })
                        }
                        fixture.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    } finally { bitmap.recycle() }
                }
                fun paste() = instrumentation.runOnMainSync {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.screenshots", fixture)
                    clipboard.setPrimaryClip(ClipData("Translation image fixture", arrayOf("image/png"), ClipData.Item(uri)))
                    assertTrue(input.onTextContextMenuItem(android.R.id.paste))
                }
                fun nodeChildren(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
                    yield(node); node.children.forEach { yieldAll(nodeChildren(it)) }
                }
                fun clearButton(): SemanticsNode? = descendants(root).mapNotNull { view ->
                    view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }?.invoke(view) as? SemanticsOwner
                }.flatMap { nodeChildren(it.unmergedRootSemanticsNode) }
                    .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == "translation-clear-image" }
                fun clearThroughButton() {
                    await { clearButton() != null }
                    instrumentation.runOnMainSync { assertTrue(clearButton()!!.config[SemanticsActions.OnClick].action!!.invoke()) }
                    await { model.state.value.image == null && clearButton() == null }
                }
                try {
                    instrumentation.runOnMainSync { beforeClipboard = clipboard.primaryClip }
                    writeImage(true); paste()
                    await { !model.state.value.recognizing && model.state.value.image != null && model.state.value.text.contains("Hello", true) }
                    instrumentation.runOnMainSync {
                        assertTrue("paste OCR waits for Enter to translate", model.state.value.ocrOnly)
                        assertTrue(model.state.value.results.isEmpty())
                        model.submit(); assertFalse(model.state.value.ocrOnly)
                    }
                    clearThroughButton()
                    instrumentation.runOnMainSync { assertTrue("removing image keeps editable OCR text", model.state.value.text.contains("Hello", true)) }
                    writeImage(false); paste()
                    await { !model.state.value.recognizing && model.state.value.failure?.name == "OCR_EMPTY" }
                    instrumentation.runOnMainSync {
                        model.submit()
                        assertEquals("OCR_EMPTY", model.state.value.failure?.name)
                        assertTrue(model.state.value.ocrOnly); assertTrue(model.state.value.text.isEmpty())
                        assertTrue(model.state.value.results.isEmpty())
                    }
                    clearThroughButton()
                    instrumentation.runOnMainSync { assertNull(model.state.value.failure); input.setText("Resize fixture") }
                    android.util.Log.i("TranslationResizeTest", "pasteOcrOnly=true enterTranslates=true clearImageButton=true emptyOcrCannotTranslate=true")
                } finally {
                    instrumentation.runOnMainSync { beforeClipboard?.let(clipboard::setPrimaryClip) ?: clipboard.clearPrimaryClip() }
                    fixture.delete()
                }
            }
            if (checks == "center") {
                assertEquals("content replacement preserves native vertical centering", initialPose, pose())
                android.util.Log.i("TranslationResizeTest", "centerCheck=true emptyTreeResize=true editorRebuilt=true samePanel=true")
                return
            }
            if (checks == "controls") {
                // Exercise the changed right-hand close button once, then reopen for the left-hand detach.
                instrumentation.runOnMainSync {
                    val marker = descendants(root).single { it.tag == "translation-close-root" }
                    val center = marker.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_action_center) as FloatArray
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, center[0], center[1], 0)
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        try { root.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                }
                await { tagged("translation-close-root") == null && tagged("translation-input") == null }
                key(activity, KeyEvent.KEYCODE_2, KeyEvent.META_ALT_ON)
                await {
                    val candidate = tagged("translation-input")
                    val center = candidate?.let { descendants(it).firstOrNull { child -> child.tag == "translation-detach-root" } }
                        ?.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_action_center) as? FloatArray
                    candidate != null && candidate.width > 0 && center != null && center[1] > 0
                }
                instrumentation.runOnMainSync {
                    root = tagged("translation-input")!!
                    input = descendants(root).filterIsInstance<EditText>().single { it.tag == "translation-input" }
                    input.setText("Resize fixture")
                }
            }
            // Actual compact detach button: the independent container must have no extra action windows.
            instrumentation.runOnMainSync {
                val button = checkNotNull(tagged("translation-detach-root"))
                val marker = descendants(button).single { it.tag == "translation-detach-root" }
                val center = marker.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_action_center) as FloatArray
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, center[0], center[1], 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { button.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            await {
                detached = roots().mapNotNull { it.findViewTreeLifecycleOwner() as? TranslationActivity }.firstOrNull()
                detached != null && tagged("translation-close-root") == null && tagged("translation-detach-root") == null && tagged("translation-resize-root") == null
            }
            instrumentation.runOnMainSync {
                val transferred = descendants(detached!!.window.decorView).filterIsInstance<EditText>().single { it.tag == "translation-input" }
                assertEquals("Resize fixture", transferred.text.toString())
            }
            if (checks == "reuse" || verifyRouting) {
                val independent = detached!!
                val independentRoot = independent.window.decorView
                val transferred = descendants(independentRoot).filterIsInstance<EditText>().single { it.tag == "translation-input" }
                key(activity, KeyEvent.KEYCODE_2, KeyEvent.META_ALT_ON)
                await { tagged("translation-detach-root") != null }
                instrumentation.runOnMainSync {
                    assertEquals("Resize fixture", transferred.text.toString())
                    assertTrue(app.graph.windowHost.translationSessions.model(ownId!!).state.value.visible)
                    assertSame(independentRoot, independent.window.decorView)
                }
                android.util.Log.i("TranslationResizeTest", "localRouting=true independentUntouched=true")
            } else if (checks == "controls") {
                android.util.Log.i("TranslationResizeTest", "headerControls sharedRoot=true detachLeft=true closeRight=true closeClicked=true detachClicked=true resizeChecksRepeated=false focusRegressionSkipped=true")
            }
            if (!detached!!.isDestroyed) key(detached!!, KeyEvent.KEYCODE_ESCAPE)
            await { detached!!.isDestroyed }
        } finally {
            runBlocking {
                app.graph.settings.saveTranslationDefaults(originalLanguages.defaultSource, originalLanguages.defaultTarget).await()
                for (provider in TranslationProvider.entries) app.graph.settings.saveTranslationProvider(provider, provider in originalLanguages.providers).await()
            }
            if (pointerDown && handle?.isAttachedToWindow == true) pointer(MotionEvent.ACTION_CANCEL)
            instrumentation.runOnMainSync {
                detached?.takeIf { !it.isDestroyed }?.let { target ->
                    target.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID)?.let { app.graph.windowHost.closeWindow(WindowId(it)) }
                }
                ownId?.let(app.graph.windowHost::closeWindow)
            }
        }
        await { activity.isDestroyed && tagged("translation-resize-root") == null }
    }
}
