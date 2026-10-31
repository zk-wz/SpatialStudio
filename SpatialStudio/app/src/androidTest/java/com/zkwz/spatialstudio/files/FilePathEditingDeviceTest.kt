package com.zkwz.spatialstudio.files

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputConnection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestFileAssociations
import com.zkwz.spatialstudio.windowhost.*
import com.zkwz.spatialstudio.content.store.StoreLaunchResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One owned file window. Selection state AND rendered pixels are checked before mouse release. */
@RunWith(AndroidJUnit4::class)
class FilePathEditingDeviceTest {
    @Test fun liveSelectionAndFileLabels() = verify("path")
    @Test fun mimeDefaultsAndInstalledHandlers() = verify("associations")
    @Test fun sharedFileAndDirectoryLaunch() = verify("vscode")
    private fun verify(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as SpatialApplication
        val run = InstrumentationRegistry.getArguments().getString("artifact_prefix") ?: UUID.randomUUID().toString()
        require(run.matches(Regex("[A-Za-z0-9-]+")))
        val fixture = File(app.filesDir, "linux/home/Files-Edit-${UUID.randomUUID().toString().take(8)}")
        assertTrue(fixture.mkdir())
        for (name in listOf("README", "unknown.obscure", "note.txt")) assertTrue(File(fixture, name).createNewFile())
        val child = File(fixture, "child").also { assertTrue(it.mkdir()) }
        val path = "/home/spatialdesktop/${fixture.name}"
        val diagnosticConfig = File(app.cacheDir, "files-mime-$run").also { assertTrue(it.mkdir()) }
        instrumentation.startActivitySync(instrumentation.targetContext.packageManager.getLaunchIntentForPackage(instrumentation.targetContext.packageName)!!)
        runBlocking { app.graph.settings.snapshot.first { it.ready } }
        val keyboardMode = runBlocking { app.linuxKeyboardMode.first() }
        var id: WindowId? = null
        var activity: FileManagerActivity? = null
        var root: View? = null
        var pressed = false
        val ownedLinux = linkedSetOf<WindowId>()
        var downTime = 0L
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        fun await(timeoutMs: Long = 10000, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (SystemClock.uptimeMillis() < deadline) {
                var done = false; main { done = check() }
                if (done) return
                SystemClock.sleep(30)
            }
            var detail = ""
            main {
                val controller = activity?.javaClass?.getDeclaredField("keyboard")?.apply { isAccessible = true }?.get(activity)
                fun member(name: String): Any? = controller?.javaClass?.getDeclaredField(name)?.apply { isAccessible = true }?.get(controller)
                val active = member("activeView") as? View
                detail = "windowFocus=${root?.hasWindowFocus()} rootFocus=${root?.hasFocus()} full=${member("fullMode")} session=${member("session") != null} active=${active?.javaClass?.simpleName} activeFocus=${active?.hasFocus()}"
            }
            fail("file UI condition timed out: $detail")
        }
        fun field(): SemanticsNode {
            fun descendants(node: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(node); node.children.forEach { yieldAll(descendants(it)) } }
            return descendants(checkNotNull(DebugFileFields.field(checkNotNull(root), "file-manager-path")))
                .first { it.config.getOrNull(SemanticsProperties.TextSelectionRange) != null }
        }
        fun selection() = checkNotNull(field().config.getOrNull(SemanticsProperties.TextSelectionRange))
        fun text() = checkNotNull(field().config.getOrNull(SemanticsProperties.EditableText)).text
        fun edit(path: String) {
            main {
                field().config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
                assertTrue("standard editor SetText", field().config.getOrNull(SemanticsActions.SetText)?.action?.invoke(androidx.compose.ui.text.AnnotatedString(path)) == true)
            }
            instrumentation.waitForIdleSync()
            main { assertTrue("standard editor Go", field().config.getOrNull(SemanticsActions.OnImeAction)?.action?.invoke() == true) }
            instrumentation.waitForIdleSync()
        }
        fun send(action: Int, x: Float, y: Float, mouse: Boolean = true) {
            main {
                if (action == MotionEvent.ACTION_DOWN) { downTime = SystemClock.uptimeMillis(); pressed = true }
                val properties = arrayOf(MotionEvent.PointerProperties().apply { this.id = 0; toolType = if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER })
                val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f })
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, properties, coords, 0,
                    if (mouse && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) MotionEvent.BUTTON_PRIMARY else 0,
                    1f, 1f, 0, 0, if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { checkNotNull(root).dispatchTouchEvent(event) } finally { event.recycle() }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pressed = false
            }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(50)
        }
        fun blur() { send(MotionEvent.ACTION_DOWN, 600f, 960f, false); send(MotionEvent.ACTION_UP, 600f, 960f, false) }
        fun capture(label: String): Bitmap {
            val latch = CountDownLatch(1); var status = -1
            val bitmap = Bitmap.createBitmap(checkNotNull(root).width, checkNotNull(root).height, Bitmap.Config.ARGB_8888)
            main { PixelCopy.request(checkNotNull(activity).window, bitmap, { status = it; latch.countDown() }, Handler(Looper.getMainLooper())) }
            assertTrue("rendered frame arrived while button remains held", latch.await(5, TimeUnit.SECONDS))
            assertEquals("actual window PixelCopy", PixelCopy.SUCCESS, status)
            File(app.cacheDir, "files-edit-$run-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return bitmap
        }
        try {
            if (stage == "path") {
            app.graph.catalog.refresh()
            val item = app.graph.catalog.store.value.installed.single { it.desktopId == "spatialstudio-files.desktop" }
            id = (runBlocking { app.graph.storeController.open(item).await() } as StoreLaunchResult.HostWindow).windowId
            await {
                root = WindowInspector.getGlobalWindowViews().firstOrNull { view ->
                    val owner = view.findViewTreeLifecycleOwner() as? FileManagerActivity
                    if (owner != null && DebugFileFields.field(view, "file-manager-path") != null) { activity = owner; true } else false
                }
                root != null
            }
            main { app.graph.windowHost.restoreWindow(checkNotNull(id)) }
            edit(path)
            await { text() == path && DebugFileFields.nodes(checkNotNull(root)).any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "note.txt" } == true } }
            main {
                assertEquals("unknown and extensionless files have a FILE label", 2, DebugFileFields.nodes(checkNotNull(root)).count { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "FILE" } == true })
            }
            var x1 = 0f; var x2 = 0f; var y = 0f; var width = 0f
            main { val bounds = field().boundsInRoot; x1 = bounds.left + 70; x2 = bounds.left + 210; y = bounds.center.y; width = bounds.width }
            val clicks = mutableListOf<Int>()
            for (x in listOf(x1, x2)) {
                blur(); SystemClock.sleep(350); send(MotionEvent.ACTION_DOWN, x, y); send(MotionEvent.ACTION_UP, x, y)
                main { val range = selection(); assertTrue(range.collapsed); assertTrue(range.start in 1 until text().length); clicks += range.start; assertEquals(width, field().boundsInRoot.width) }
            }
            assertTrue("first click follows actual position", clicks[1] > clicks[0])
            for ((start, end) in listOf(x1 to x2, x2 to x1)) {
                blur(); SystemClock.sleep(350); send(MotionEvent.ACTION_DOWN, start, y)
                val before = capture(if (start == x1) "forward-down" else "reverse-down")
                for (step in 1..6) {
                    send(MotionEvent.ACTION_MOVE, start + (end - start) * step / 6f, y)
                    if (step >= 2) main { assertFalse("selection already expands on MOVE before UP", selection().collapsed) }
                }
                assertTrue("mouse still held", pressed)
                val held = capture(if (start == x1) "forward-held" else "reverse-held")
                var changed = 0
                main {
                    val b = field().boundsInRoot
                    for (py in (b.top.toInt()+8) until (b.bottom.toInt()-8)) for (px in (b.left.toInt()+8) until (b.right.toInt()-8))
                        if (before.getPixel(px, py) != held.getPixel(px, py)) changed++
                }
                before.recycle(); held.recycle()
                assertTrue("selection is painted while held, not only after release", changed > 500)
                send(MotionEvent.ACTION_UP, end, y)
                main { assertFalse(selection().collapsed) }
            }
            // Verify the existing mode; tests never change user keyboard settings.
            if (keyboardMode == LinuxKeyboardMode.FULL) {
            await { checkNotNull(root).hasWindowFocus() }
            main {
                val controller = checkNotNull(activity).javaClass.getDeclaredField("keyboard").apply { isAccessible = true }.get(activity)
                controller.javaClass.getDeclaredMethod("open").invoke(controller)
            }
            var connection: InputConnection? = null
            await {
                val controller = checkNotNull(activity).javaClass.getDeclaredField("keyboard").apply { isAccessible = true }.get(activity) ?: return@await false
                connection = controller.javaClass.getDeclaredField("connection").apply { isAccessible = true }.get(controller) as? InputConnection
                connection != null
            }
            main { assertTrue(checkNotNull(connection).setSelection(0, text().length)); assertTrue(checkNotNull(connection).commitText(path, 1)) }
            instrumentation.waitForIdleSync()
            main { assertTrue(checkNotNull(connection).performEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO)) }
            await { text() == path }
            }
            edit("$path/child")
            await { text() == "$path/child" }
            edit(path)
            await { text() == path }
            capture("final").recycle()
            }
            if (stage == "associations") {
            val applications = app.graph.catalog.fileApplications()
            assertTrue("installed imv is an eligible file handler", applications.any { it.desktopId == "imv.desktop" })
            val choicesReady = CountDownLatch(1); var choices: List<FileOpenApplication>? = null
            main { app.managedFileApplications("$path/note.txt") { choices = it; choicesReady.countDown() } }
            assertTrue("actual open-with choices complete", choicesReady.await(30, TimeUnit.SECONDS))
            assertNotNull(choices)
            assertTrue("imv reaches the same provider used by the menu", checkNotNull(choices).any { it.desktopId == "imv.desktop" })
            if (checkNotNull(choices).any { it.isDefault }) assertTrue("default application is first", checkNotNull(choices).first().isDefault)
            // Real GIO/XDG writes, scoped only to an owned diagnostic XDG_CONFIG_HOME.
            val constructor = GuestFileAssociations::class.java.getDeclaredConstructor(Context::class.java, GuestAppLauncher::class.java, File::class.java).apply { isAccessible = true }
            val associations = constructor.newInstance(app, app.graph.launcher, diagnosticConfig)
            val first = applications.first { it.desktopId == "com.microsoft.VSCode.desktop" }
            val second = applications.first { it.desktopId == "org.xfce.mousepad.desktop" }
            try { for (target in listOf(first, second)) {
                val changed = runBlocking { app.graph.storeController.fileAssociation("$path/note.txt", associations, target.desktopId) }
                assertEquals(target.desktopId, changed?.desktopId)
                assertEquals(target.desktopId, runBlocking { app.graph.storeController.fileAssociation("$path/note.txt", associations) }?.desktopId)
            } } finally { associations.close() }
            }
            if (stage == "vscode") {
            // File and directory requests use the same public route as the menu, one at a time.
            val baseline = DebugLinuxWindowCapture.targets(app.graph.windowHost).map { it.windowId }.toSet()
            for ((suffix, label) in listOf("/note.txt" to "code-file", "/child" to "code-directory")) {
                val opened = CountDownLatch(1); var accepted = false
                main { app.openManagedFileWith(path + suffix, "com.microsoft.VSCode.desktop") { accepted = it; opened.countDown() } }
                assertTrue("normal file-open request finished", opened.await(30, TimeUnit.SECONDS))
                assertTrue("normal file-open request accepted", accepted)
                var target: DebugLinuxWindowTarget? = null
                await(60000) {
                    val targets = DebugLinuxWindowCapture.targets(app.graph.windowHost).filter { it.windowId !in baseline }
                    targets.filter { it.appId in setOf("vscode", "code", "com.microsoft.VSCode") }.forEach { ownedLinux += WindowId(it.windowId) }
                    target = targets.firstOrNull { it.windowId in ownedLinux.map(WindowId::raw) && it.contentReady && it.surfaceValid &&
                        it.title.contains(if (suffix == "/note.txt") "note.txt" else "child") }
                    target != null
                }
                SystemClock.sleep(500)
                val captured = CountDownLatch(1); var png: File? = null
                main { assertTrue(DebugLinuxWindowCapture.capture(app, app.graph.windowHost, WindowId(checkNotNull(target).windowId), "files-edit-$run-$label") { png = it; captured.countDown() }) }
                assertTrue(captured.await(10, TimeUnit.SECONDS)); assertNotNull("actual VS Code Surface pixels", png)
                val closed = checkNotNull(target).windowId
                main { app.graph.windowHost.closeWindow(WindowId(closed)) }
                await { DebugLinuxWindowCapture.targets(app.graph.windowHost).none { it.windowId == closed } }
                ownedLinux.remove(WindowId(closed))
            }
            }
        } finally {
            if (pressed && root != null) send(MotionEvent.ACTION_CANCEL, 0f, 0f)
            main { ownedLinux.forEach(app.graph.windowHost::closeWindow); id?.let(app.graph.windowHost::closeWindow) }
            assertTrue(diagnosticConfig.deleteRecursively())
            for (name in listOf("README", "unknown.obscure", "note.txt")) assertTrue(File(fixture, name).delete())
            assertTrue(child.delete()); assertTrue(fixture.delete())
        }
    }
}
