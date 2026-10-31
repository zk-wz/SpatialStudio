@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.translation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.*
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real frame sampling of one owned panel; canned UI states never invoke a network provider. */
@RunWith(AndroidJUnit4::class)
class TranslationMotionDeviceTest {
    @Test fun panelAndCardsHaveIntermediateFramesInBothDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SpatialApplication
        val host = app.graph.windowHost
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        fun views(v: View): Sequence<View> = sequence {
            yield(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
        }
        fun activity(v: View): Activity? {
            (v.findViewTreeLifecycleOwner() as? Activity)?.let { return it }
            var c: Context? = v.context
            repeat(12) { if (c is Activity) return c as Activity; c = (c as? ContextWrapper)?.baseContext }
            return null
        }
        var source: FileManagerActivity? = null
        fun roots() = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && activity(it) === source }
        fun nodes(n: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(n); n.children.forEach { yieldAll(nodes(it)) } }
        fun panel() = roots().firstOrNull { it.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_panel_motion) != null }
        var cachedRoot: View? = null
        var cachedOwner: SemanticsOwner? = null
        fun geometry(): Map<String, SemanticsNode> {
            val root = panel() ?: return emptyMap()
            if (root !== cachedRoot) {
                cachedRoot = root
                cachedOwner = views(root).mapNotNull { view ->
                    view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }?.invoke(view) as? SemanticsOwner
                }.firstOrNull()
            }
            return cachedOwner?.let { owner -> nodes(owner.unmergedRootSemanticsNode).mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.let { it to node }
            }.toMap() }.orEmpty()
        }
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 7000
            while (SystemClock.uptimeMillis() < until) {
                var ready = false
                main { ready = check() }
                if (ready) return
                Thread.sleep(25)
            }
            fail(label)
        }
        data class Sample(val x: Float?, val card: Int?, val input: Int?)
        val traces = JSONObject()
        fun record(name: String, action: () -> Unit, milliseconds: Long = 600): List<Sample> {
            val samples = mutableListOf<Sample>()
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(time: Long) {
                    val nodes = geometry()
                    samples += Sample(nodes["translation-panel-surface"]?.layoutInfo?.coordinates?.positionInWindow()?.x,
                        nodes["translation-card-BING"]?.boundsInWindow?.height?.roundToInt(), nodes["translation-input-card"]?.boundsInWindow?.height?.roundToInt())
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
            main { Choreographer.getInstance().postFrameCallback(callback); action() }
            try { Thread.sleep(milliseconds) } finally { main { Choreographer.getInstance().removeFrameCallback(callback) } }
            traces.put(name, JSONArray(samples.map { JSONObject().put("x", it.x ?: JSONObject.NULL)
                .put("cardHeight", it.card ?: JSONObject.NULL).put("inputHeight", it.input ?: JSONObject.NULL) }))
            return samples
        }
        fun varying(name: String, values: List<Int>) {
            assertTrue("$name must contain intermediate layout sizes", values.distinct().size >= 4)
            assertTrue("$name must change by more than a rounding pixel", values.max() - values.min() > 10)
        }
        instrumentation.startActivitySync(context.packageManager.getLaunchIntentForPackage(context.packageName)!!)
        var id: WindowId? = null
        var preview: Bitmap? = null
        try {
            main { id = host.openFileManager() }
            await("owned source ready") {
                source = WindowInspector.getGlobalWindowViews().mapNotNull { activity(it) as? FileManagerActivity }.firstOrNull {
                    it.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == id!!.raw
                }
                source != null
            }
            val owner = source!!
            val opening = record("open", {
                val e = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, 0f, 0f, 0)
                try { owner.dispatchGenericMotionEvent(e) } finally { e.recycle() }
                DebugTranslation.run(host, id!!, "toolbar-toggle", context.cacheDir, "motion-test")
            }, milliseconds = 2000)
            await("panel finishes sliding in") {
                val motion = panel()?.getTag(com.zkwz.spatialstudio.windowhost.R.id.translation_panel_motion) as? TranslationPanelMotion
                motion?.isIdle == true && motion.currentState == true
            }
            val xs = opening.mapNotNull { it.x }
            assertTrue("complete panel must slide in from the left", xs.any { it < -20f } && xs.distinct().size >= 4)
            val root = panel()!!
            val width = root.width; val height = root.height
            val model = host.translationSessions.model(id!!)
            @Suppress("UNCHECKED_CAST")
            val state = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }.get(model) as MutableStateFlow<TranslationUiState>
            main { state.value = state.value.copy(providers = setOf(TranslationProvider.BING)) }
            Thread.sleep(320)
            varying("card expansion", record("expand", { model.toggle(TranslationProvider.BING) }).mapNotNull { it.card })
            record("loading", { state.value = state.value.copy(results = mapOf(TranslationProvider.BING to TranslationResult.Loading)) })
            varying("loading to long result", record("result", {
                state.value = state.value.copy(results = mapOf(TranslationProvider.BING to TranslationResult.Text("Motion fixture\n".repeat(5))))
            }).mapNotNull { it.card })
            varying("card collapse", record("collapse", { model.toggle(TranslationProvider.BING) }).mapNotNull { it.card })
            varying("card re-expansion", record("reexpand", { model.toggle(TranslationProvider.BING) }).mapNotNull { it.card })
            varying("result to error", record("error", {
                state.value = state.value.copy(results = mapOf(TranslationProvider.BING to TranslationResult.Failed(TranslationFailure.NETWORK)))
            }).mapNotNull { it.card })
            main { preview = Bitmap.createBitmap(400, 120, Bitmap.Config.ARGB_8888) }
            varying("OCR preview entrance", record("ocr", { state.value = state.value.copy(image = preview, recognizing = true) }).mapNotNull { it.input })
            varying("OCR completion", record("ocr-done", { state.value = state.value.copy(recognizing = false) }).mapNotNull { it.input })
            varying("OCR preview removal", record("preview-out", { state.value = state.value.copy(image = null) }).mapNotNull { it.input })
            assertFalse("outgoing preview must never be recycled while an animation can draw it", preview!!.isRecycled)
            val repeated = record("reuse", { model.prepareCapture(false) })
            assertTrue("replacing current content does not replay entrance", repeated.mapNotNull { it.x }.all { kotlin.math.abs(it) < 1f })
            main { assertSame(root, panel()); assertEquals(width, root.width); assertEquals(height, root.height) }
            val closing = record("close", { model.close() })
            assertTrue("closing keeps visible content for the slide-out", closing.mapNotNull { it.x }.any { it < -10f })
            await("closed panel removed after animation") { panel() == null }
            android.util.Log.i("TranslationMotionTest", "slide=true expand=true collapse=true result=true error=true preview=true reuse=true exit=true")
        } finally {
            File(context.cacheDir, "translation-motion-frames.json").writeText(traces.toString())
            main { id?.let(host::closeWindow) }
        }
    }
}
