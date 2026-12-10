@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.os.SystemClock
import android.view.View
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** One Stage, one player card and two sequential real furniture instances. Existing user placements are not moved. */
@RunWith(AndroidJUnit4::class)
class SpatialComponentsDeviceTest {
    @Test fun playerSettingsAndAuthoredSupportPlanes() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext.applicationContext as SpatialApplication
        val host = app.graph.windowHost
        val media = DeskWidgetKind.AUDIO_VISUALIZER
        val settings = host.audioDiscSettings
        val saved = settings.state.value
        fun main(block: () -> Unit) = ins.runOnMainSync(block)
        fun await(label: String, predicate: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 18000
            do {
                var done = false
                main { done = predicate() }
                if (done) return
                SystemClock.sleep(80)
            } while (SystemClock.uptimeMillis() < until)
            fail(label)
        }
        fun matches(node: SemanticsNode, label: String): Boolean = node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true || node.children.any { matches(it, label) }
        fun action(label: String, roots: List<View>, progress: Float? = null): Boolean {
            val candidates = roots.asSequence().flatMap(DebugFileFields::nodes).filter { matches(it, label) }
                .sortedBy { it.size.width.toLong() * it.size.height }
            return if (progress == null) candidates.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.firstOrNull()?.invoke() == true
                else candidates.mapNotNull { it.config.getOrNull(SemanticsActions.SetProgress)?.action }.firstOrNull()?.invoke(progress) == true
        }
        fun globalClick(res: Int) = await(app.getString(res)) {
            action(app.getString(res), WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow })
        }
        ins.startActivitySync(app.packageManager.getLaunchIntentForPackage(app.packageName)!!)
        assertTrue("Do not switch space with user windows open", host.registry.windows.value.isEmpty())
        globalClick(com.zkwz.spatialstudio.R.string.workspace_enter_full)
        globalClick(com.zkwz.spatialstudio.R.string.workspace_switch_confirm)
        lateinit var scene: ImmersiveScene
        await("Full presentation") { (host.workspace.presenter as? ImmersiveScene)?.takeIf { it.presentationReady }?.also { scene = it } != null }
        val placements = WidgetPlacements(app)
        fun audioIds() = runBlocking { placements.read().map { it.model }.filterIsInstance<PlacementModel.Widget>().filter { it.kind == media }.map { it.widgetId }.toSet() }
        val original = audioIds()
        var widget: String? = null
        var window: WindowId? = null
        val dir = File(app.cacheDir, "audio-disc-panel-proof").apply { mkdirs() }
        fun fieldOfView(name: String) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(
                "screencap --spatial --size 1920x1080 -p")).use { source ->
                File(dir, "$name.png").outputStream().use { sink -> source.copyTo(sink) }
            }
        }
        // Compare the mounted planes on the real Editor bundles with independent measurements from the source meshes.
        // Only the disposable contact key is moved; no saved paper or user widget is repositioned.
        val part = InstrumentationRegistry.getArguments().getString("part")
        val supports = when (part) {
            "player" -> emptyList()
            "blackboard-player" -> listOf(DeskPropKind.BLACKBOARD)
            else -> DeskPropKind.entries
        }
        for (kind in supports) {
            fun placedProps() = runBlocking { placements.read().filter { it.model == PlacementModel.Prop(kind) } }
            val old = placedProps().mapTo(mutableSetOf()) { it.propId }
            var placed: ModelWorldObject? = null
            val key = "fixture:${java.util.UUID.randomUUID()}"
            main { host.workspace.placeProp(kind) }
            try {
                val deadline = SystemClock.uptimeMillis() + 15000L
                while (placed == null && SystemClock.uptimeMillis() < deadline) {
                    placed = placedProps().singleOrNull { it.propId !in old }
                    if (placed == null) SystemClock.sleep(80)
                }
                val record = checkNotNull(placed) { "$kind did not load" }
                val propId = checkNotNull(record.propId)
                val pose = ShellPose(record.position, record.rotation, record.scale)
                val isTable = kind == DeskPropKind.TABLE
                val half = Vector3(.075f, .055f, .001f)
                val source = if (isTable) MountBody.model(PlacementModel.Widget(media, key), half, Vector3.ZERO, null)!!
                    else MountBody.panel(ContactBounds(half * -1f, half), paper = true)
                val normal = if (isTable) Vector3(0f,1f,0f) else Vector3(0f,0f,1f)
                // Source top of cloth at <= .78980 m; writing face at -.017704 m. Runtime pivot is the visual center.
                val contact = if (isTable) Vector3(0f,.78980f-.395824f,0f) else Vector3(0f,1.25f-1.3583539f,-.0177042875f-.003654473f)
                val thickness = if (isTable) half.y else half.z
                val free = pose.compose(ShellPose(contact + normal * (thickness + .028f)))
                main {
                    val surface = scene.propSurfaces
                    val mounted = surface.preview(key, free, source)
                    surface.finish(key, mounted, source)
                    assertEquals("wrong support for $kind", propId, surface.snapshot()[key]?.propId)
                    val clearance = Vector3.dot(pose.relative(mounted).position - contact, normal) - thickness
                    assertTrue("$kind support clearance=$clearance m", clearance in -.0001f.. .003f)
                }
                fieldOfView("prop-${kind.name.lowercase()}")
            } finally {
                main { scene.propSurfaces.remove(key); placed?.propId?.let(scene.modelPlacement::removeProp) }
            }
        }
        try {
            // Existing user discs may be outside the stationary headset's field of view. Never move one for a screenshot.
            main { scene.modelPlacement.placeWidget(media) }
            val deadline = SystemClock.uptimeMillis() + 15000
            while (widget == null && SystemClock.uptimeMillis() < deadline) { SystemClock.sleep(100); widget = (audioIds() - original).singleOrNull() }
            val item = checkNotNull(widget) { "sound disc did not load" }
            await("disc has visible bounds") { scene.modelPlacement.deskNoteBounds(item) != null }
            main { assertTrue(scene.setWidgetMenuOpen(item, media, true)) }
            await("committed player body") {
                window = host.registry.windows.value.values.singleOrNull { it.widgetMenu?.widgetId == item }?.windowId
                window?.let { scene.windows[it]?.hostBodyVisible == true && scene.bodyRaster(it)?.framePrepared == true } == true
            }
            val id = checkNotNull(window)
            fun card() = listOfNotNull(scene.bodyRaster(id)?.inputView)
            fun click(res: Int) = await(app.getString(res)) { action(app.getString(res), card()) }
            fun capture(name: String): Pair<Int, Int> {
                val latch = CountDownLatch(1)
                var width = 0; var height = 0
                main { DebugModelWorkspace.capture(host, id.raw, null, File(dir, "$name.png")) { result ->
                    width = result.optInt("width"); height = result.optInt("height"); latch.countDown()
                } }
                assertTrue(latch.await(6, TimeUnit.SECONDS)); assertTrue("$name PixelCopy", width > 0 && height > 0)
                return width to height
            }
            // PixelCopy above is the owned panel; these separate screenshots are the headset composition.
            val compact = capture("player")
            var foldedHeight = 0
            main { foldedHeight = scene.windows[id]!!.geometry.heightPx }
            fieldOfView("disc-default")
            if (InstrumentationRegistry.getArguments().getString("playSample") == "true") {
                val music = CountDownLatch(1)
                app.guestSpectrum.subscribe { bands -> if (bands.any { it > .05f }) music.countDown() }.use {
                    runBlocking {
                        app.graph.compositorHost.start()
                        app.graph.supervisor.startSession()
                        val home = checkNotNull(app.graph.supervisor.account()).home
                        app.graph.launcher.launchApp(listOf("/usr/bin/ffplay", "-nodisp", "-autoexit", "-t", "8", "$home/Music/Tidal Orbit.mp3"))
                    }
                    assertTrue("mixed Guest spectrum during sample", music.await(6, TimeUnit.SECONDS))
                    // Sample an established beat rather than the first non-silent FFT at startup.
                    SystemClock.sleep(2700)
                    fieldOfView("disc-playing")
                }
            }
            click(R.string.audio_widget_settings)
            await("hit area expanded") { scene.windows[id]!!.let { it.geometry.heightPx > foldedHeight && it.contentInteractive } }
            fun adjust(label: Int, fraction: Float) = await(app.getString(label)) { action(app.getString(label), card(), fraction) }
            val startHue = (saved.startHsv.hue.toInt() + 135) % 360
            val endHue = (saved.endHsv.hue.toInt() + 90) % 360
            adjust(R.string.audio_widget_hue, startHue / 360f)
            val startSaturation = if (saved.startHsv.saturation > .75f) .65f else .95f
            adjust(R.string.audio_widget_saturation, startSaturation)
            click(R.string.audio_widget_end_color)
            adjust(R.string.audio_widget_hue, endHue / 360f)
            val endValue = if (saved.endHsv.value > .8f) .7f else 1f
            adjust(R.string.audio_widget_value, endValue)
            val amplitude = if (saved.amplitude < 1.3f) 1.7f else .8f
            await("amplitude slider") { action(app.getString(R.string.audio_widget_amplitude), card(), (amplitude - .6f) / 1.2f) }
            val targetRings = if (saved.rings == 16) 8 else 16
            val label = app.getString(R.string.audio_widget_count_choice, app.getString(R.string.audio_widget_rings), targetRings)
            await("ring count") { action(label, card()) }
            val targetSegments = if (saved.segments == 8) 32 else 8
            val sectors = app.getString(R.string.audio_widget_count_choice, app.getString(R.string.audio_widget_segments), targetSegments)
            await("frequency segments") { action(sectors, card()) }
            val applied = settings.state.value
            assertEquals("ring choice: $applied", targetRings, applied.rings)
            assertEquals("band choice: $applied", targetSegments, applied.segments)
            assertEquals("amplitude: $applied", amplitude, applied.amplitude, .011f)
            assertEquals(startHue.toFloat(), applied.startHsv.hue, .51f)
            assertEquals(startSaturation, applied.startHsv.saturation, .006f)
            assertEquals(saved.startHsv.value, applied.startHsv.value, 0f)
            assertEquals(endHue.toFloat(), applied.endHsv.hue, .51f)
            assertEquals(saved.endHsv.saturation, applied.endHsv.saturation, 0f)
            assertEquals(endValue, applied.endHsv.value, .006f)
            await("actual frequency segment selected") {
                card().asSequence().flatMap(DebugFileFields::nodes).any { matches(it, sectors) && it.config.getOrNull(SemanticsProperties.Selected) == true }
            }
            fieldOfView("disc-adjusted")
            val expanded = capture("settings")
            assertEquals(compact.first, expanded.first); assertTrue(expanded.second > compact.second)
            assertEquals(settings.state.value, AudioDiscSettings(app).state.value)
            click(R.string.audio_widget_settings)
            await("original hit area restored") { scene.windows[id]!!.let { it.geometry.heightPx == foldedHeight && it.contentInteractive } }
            assertEquals(compact, capture("folded"))
        } finally {
            main {
                settings.update(saved)
                window?.let(host::closeWindow)
                widget?.let { scene.modelPlacement.removeWidget(it) }
            }
        }
    }
}
