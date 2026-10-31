package com.zkwz.spatialstudio.files

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.view.WindowManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.content.store.StoreLaunchResult
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One owned file window; real keys, menus, modal roots, filesystem operations and frame positions. */
@RunWith(AndroidJUnit4::class)
class FileManagerInteractionDeviceTest {
    @Test fun dialogsClipboardAnimationAndGioCache() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as SpatialApplication
        val run = InstrumentationRegistry.getArguments().getString("artifact_prefix") ?: "files-dialog"
        require(run.matches(Regex("[A-Za-z0-9-]+")))
        val fixture = File(app.filesDir, "linux/home/Files-Dialog-${UUID.randomUUID().toString().take(8)}").also { assertTrue(it.mkdir()) }
        val path = "/home/spatialdesktop/${fixture.name}"
        File(fixture, "a.txt").createNewFile(); File(fixture, "b.txt").createNewFile()
        val destination = File(fixture, "target").also { assertTrue(it.mkdir()) }
        val readOnly = File(fixture, "read-only").also { assertTrue(it.mkdir()); assertTrue(it.setWritable(false, false)) }
        val remainingOnly = InstrumentationRegistry.getArguments().getString("remaining_only") == "true"
        val proof = JSONObject().put("remainingOnly", remainingOnly)
        var id: WindowId? = null
        var activity: FileManagerActivity? = null
        var root: View? = null
        var model: FileManagerModel? = null
        val linuxOwned = linkedSetOf<WindowId>()
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        fun await(label: String, timeout: Long = 12000, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + timeout
            while (SystemClock.uptimeMillis() < deadline) {
                var ok = false; main { ok = check() }; if (ok) return
                SystemClock.sleep(20)
            }
            fail(label)
        }
        fun owner(view: View): FileManagerActivity? {
            (view.findViewTreeLifecycleOwner() as? FileManagerActivity)?.let { return it }
            var context: android.content.Context? = view.context
            repeat(12) { if (context is FileManagerActivity) return context as FileManagerActivity; context = (context as? android.content.ContextWrapper)?.baseContext }
            return null
        }
        fun roots() = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && owner(it) === activity }
        fun descendants(node: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(node); node.children.forEach { yieldAll(descendants(it)) } }
        fun hasLabel(node: SemanticsNode, label: String) = descendants(node).any { child ->
            child.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true || child.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        }
        fun node(label: String, target: View? = null): SemanticsNode = (target?.let(::listOf) ?: roots()).asSequence().flatMap(DebugFileFields::nodes)
            .filter { it.config.getOrNull(SemanticsActions.OnClick)?.action != null && hasLabel(it, label) }
            .minByOrNull { it.boundsInRoot.width * it.boundsInRoot.height } ?: error("missing UI action: $label")
        fun click(label: String, target: View? = null) { main { assertTrue(node(label, target).config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()) }; instrumentation.waitForIdleSync() }
        fun row(name: String) = node(name, checkNotNull(root))
        fun edit(tag: String, text: String, submit: Boolean, target: View = checkNotNull(root)) {
            fun editor() = descendants(checkNotNull(DebugFileFields.field(target, tag))).first { it.config.getOrNull(SemanticsActions.SetText)?.action != null }
            main { assertTrue(editor().config.getOrNull(SemanticsActions.SetText)!!.action!!.invoke(AnnotatedString(text))) }
            instrumentation.waitForIdleSync()
            if (submit) { main { assertTrue(editor().config.getOrNull(SemanticsActions.OnImeAction)!!.action!!.invoke()) }; instrumentation.waitForIdleSync() }
        }
        fun navigate(next: String) {
            val expected = model!!.repository.list(next).entries.map { it.name }.toSet()
            edit("file-manager-path", next, true)
            await("directory listing ready") { model!!.directory == next && model!!.visibleEntries.map { it.name }.toSet() == expected }
        }
        fun key(code: Int) { main {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) assertTrue(activity!!.dispatchKeyEvent(KeyEvent(now, now + action, action, code, 0, KeyEvent.META_CTRL_ON)))
        }; instrumentation.waitForIdleSync() }
        fun capture(label: String, target: View = checkNotNull(root)) {
            val bitmap = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
            if (target !== root) {
                // SDK popup roots have no readable Android window buffer on this firmware.
                // Capture their real View tree and label the source explicitly; parent rows use PixelCopy.
                main { target.draw(android.graphics.Canvas(bitmap)) }
                File(app.cacheDir, "$run-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                proof.put("captureSource-$label", "view-tree")
                bitmap.recycle(); return
            }
            proof.put("captureSource-$label", "window-pixelcopy")
            var status = -1
            repeat(2) { attempt ->
                if (attempt > 0 || target !== root) {
                    val committed = CountDownLatch(1)
                    main { target.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }; target.invalidate() }
                    committed.await(2, TimeUnit.SECONDS)
                }
                val ready = CountDownLatch(1)
                main {
                    if (target === root) PixelCopy.request(activity!!.window, bitmap, { status = it; ready.countDown() }, Handler(Looper.getMainLooper()))
                    else PixelCopy.request(PixelCopy.Request.Builder.ofWindow(target).setDestinationBitmap(bitmap).build(), app.mainExecutor) { status = it.status; ready.countDown() }
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS))
                if (status == PixelCopy.SUCCESS) {
                    File(app.cacheDir, "$run-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle(); return
                }
                assertEquals("only wait for a missing first native frame", PixelCopy.ERROR_SOURCE_NO_DATA, status)
            }
            bitmap.recycle(); fail("native frame unavailable for $label: $status")
        }
        fun pointer(target: View, x: Float, y: Float, right: Boolean = false) {
            main {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val props = arrayOf(MotionEvent.PointerProperties().apply { this.id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
                    val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f })
                    val event = MotionEvent.obtain(now, now + action, action, 1, props, coords, 0,
                        if (action == MotionEvent.ACTION_DOWN) (if (right) MotionEvent.BUTTON_SECONDARY else MotionEvent.BUTTON_PRIMARY) else 0,
                        1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0)
                    try { target.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            instrumentation.waitForIdleSync()
        }
        fun context(name: String?) {
            var x = 0f; var y = 0f
            main { if (name != null) { val b = row(name).boundsInRoot; x = b.center.x; y = b.center.y } else { x = 600f; y = 980f } }
            pointer(root!!, x, y, true)
            await("context menu attached") { roots().any { it !== root && it.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) != null } }
            SystemClock.sleep(200)
        }
        fun modal(): View = roots().single { it !== root && it.width >= 600 && it.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) != null }
        fun switchToMain(dialog: View) {
            main { app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)!!) }
            await("another real window receives focus") {
                !dialog.hasWindowFocus() && WindowInspector.getGlobalWindowViews().any { it.isAttachedToWindow && owner(it) !== activity && it.hasWindowFocus() }
            }
        }
        fun closeModal() { click("取消", modal()); await("modal closed") { model!!.dialog == null }; SystemClock.sleep(180) }
        fun animate(operation: () -> Unit): List<Float> {
            val positions = mutableListOf<Float>()
            val complete = CountDownLatch(1)
            lateinit var clock: android.view.Choreographer
            main { clock = android.view.Choreographer.getInstance() }
            val end = SystemClock.uptimeMillis() + 1400
            lateinit var callback: android.view.Choreographer.FrameCallback
            callback = android.view.Choreographer.FrameCallback {
                runCatching { positions += row("b.txt").boundsInRoot.top }
                if (SystemClock.uptimeMillis() < end) clock.postFrameCallback(callback) else complete.countDown()
            }
            main { positions += row("b.txt").boundsInRoot.top; clock.postFrameCallback(callback) }
            try { operation(); assertTrue(complete.await(4, TimeUnit.SECONDS)) }
            finally { main { clock.removeFrameCallback(callback) } }
            return positions
        }
        try {
            assertTrue("expected metadata implementation is installed", com.zkwz.spatialstudio.supervisor.GuestAppLauncher::class.java.declaredMethods.any { it.name.startsWith("launchFileMetadataService") })
            instrumentation.startActivitySync(app.packageManager.getLaunchIntentForPackage(app.packageName)!!)
            runBlocking { app.graph.settings.snapshot.first { it.ready } }
            app.graph.catalog.refresh()
            val item = app.graph.catalog.store.value.installed.single { it.desktopId == "spatialstudio-files.desktop" }
            id = (runBlocking { app.graph.storeController.open(item).await() } as StoreLaunchResult.HostWindow).windowId
            await("file window ready") {
                root = WindowInspector.getGlobalWindowViews().firstOrNull { owner(it)?.let { candidate -> activity = candidate; DebugFileFields.field(it, "file-manager-path") != null } == true }
                if (root != null) model = activity!!.javaClass.getDeclaredMethod("getModel").apply { isAccessible = true }.invoke(activity) as FileManagerModel
                root != null
            }
            main { assertTrue(app.graph.windowHost.restoreWindow(id!!)) }
            await("file window foreground") { root!!.hasWindowFocus() }
            navigate(path); await("fixture rows") { model!!.visibleEntries.any { it.name == "b.txt" } }
            if (!remainingOnly) {
            click("a.txt", root); key(KeyEvent.KEYCODE_C)
            assertEquals(listOf("$path/a.txt"), model!!.clipboard!!.first)
            val insert = animate { key(KeyEvent.KEYCODE_V) }
            await("Ctrl V copied") { File(fixture, "a - Copy.txt").exists() && !model!!.busy }
            assertTrue("copy preserves source", File(fixture, "a.txt").exists())
            proof.put("insertPositions", JSONArray(insert.distinct()))
            assertTrue("insert changes other row positions", insert.distinct().size >= 2)
            context("a - Copy.txt"); click("删除…")
            await("delete dialog") { model!!.dialog == "delete" }; SystemClock.sleep(200)
            val deletion = modal(); assertEquals(720, deletion.width); assertTrue(deletion.height in 220..310)
            capture("delete-dialog", deletion)
            val remove = animate { click("确认", deletion) }
            await("delete completed") { !File(fixture, "a - Copy.txt").exists() && !model!!.busy }
            proof.put("removePositions", JSONArray(remove.distinct()))
            assertTrue("delete changes other row positions", remove.distinct().size >= 2)
            click("a.txt", root); key(KeyEvent.KEYCODE_X); SystemClock.sleep(180)
            assertTrue(model!!.clipboard!!.second)
            main { assertEquals("已剪切", row("a.txt").config.getOrNull(SemanticsProperties.StateDescription)) }
            capture("cut-file")
            navigate("$path/target"); await("destination writable") { model!!.writable }; key(KeyEvent.KEYCODE_V)
            await("Ctrl V moved") { File(destination, "a.txt").exists() && !File(fixture, "a.txt").exists() && !model!!.busy }
            assertNull(model!!.clipboard)
            navigate(path)
            click("多选"); click("b.txt", root); click("target", root); click("拷贝")
            await("multi copy exits") { !model!!.multiSelecting && model!!.selection.isEmpty() }
            assertEquals(2, model!!.clipboard!!.first.size)
            click("多选"); click("b.txt", root); click("target", root); click("剪切")
            await("multi cut exits") { !model!!.multiSelecting && model!!.selection.isEmpty() && model!!.clipboard!!.second }
            click("b.txt", root); key(KeyEvent.KEYCODE_C)
            } else {
                context("b.txt"); click("删除…")
                await("compact delete dialog") { model!!.dialog == "delete" }; SystemClock.sleep(180)
                val deletion = modal(); assertEquals(720, deletion.width); assertTrue(deletion.height in 220..310)
                proof.put("deleteDialogHeight", deletion.height); capture("delete-compact", deletion); closeModal()
            }
            context("b.txt"); click("重命名")
            await("rename dialog") { model!!.dialog == "rename" }; SystemClock.sleep(180)
            val rename = modal(); assertEquals(720, rename.width); assertTrue(rename.height in 240..330)
            main {
                val cancel = node("取消", rename).boundsInRoot; val confirm = node("确认", rename).boundsInRoot
                assertTrue(confirm.left > cancel.right); assertTrue(confirm.center.x > rename.width / 2)
                assertTrue(confirm.bottom >= rename.height - 40)
            }
            capture("rename-dialog", rename)
            // These dialogs retain their state and native root when another real window receives focus.
            switchToMain(rename)
            assertEquals("rename", model!!.dialog); assertTrue(rename.isAttachedToWindow)
            main { app.graph.windowHost.restoreWindow(id!!) }; closeModal()
            if (remainingOnly) {
                click("多选"); click("b.txt", root); click("target", root); click("创建副本")
                await("completed duplicate batch exits multi select") { !model!!.busy && model!!.completedCount == 2 && !model!!.multiSelecting && model!!.selection.isEmpty() }
                proof.put("duplicateBatchExited", true)
            }
            navigate("$path/read-only"); await("real read-only directory") { !model!!.writable }
            context(null)
            main {
                for (label in listOf("新建文件夹…", "新建文件…", "粘贴")) assertNotNull("disabled action remains visible", node(label).config.getOrNull(SemanticsProperties.Disabled))
            }
            capture("disabled-menu", roots().first { it !== root && it.width < 600 })
            key(KeyEvent.KEYCODE_ESCAPE); SystemClock.sleep(180); navigate(path)
            var coldMs = 0L; var warmMs = 0L
            repeat(2) { attempt ->
                context("b.txt")
                val start = SystemClock.elapsedRealtime(); click("打开方式…")
                await("open-with applications ready", 20000) { model!!.dialog == "open-with" && model!!.applications != null }
                val elapsed = SystemClock.elapsedRealtime() - start
                if (attempt == 0) coldMs = elapsed else warmMs = elapsed
                val dialog = modal(); SystemClock.sleep(200)
                proof.put("okularEntryIds", JSONArray(model!!.applications!!.filter { it.desktopId.contains("okular", true) }.map { it.desktopId }))
                assertEquals(840, dialog.width); assertEquals(720, dialog.height)
                val layout = dialog.layoutParams as WindowManager.LayoutParams
                proof.put("dialogX", layout.x).put("dialogY", layout.y)
                assertTrue(kotlin.math.abs((root!!.width - dialog.width) / 2 - layout.x) <= 4)
                assertTrue(kotlin.math.abs((root!!.height - dialog.height) / 2 - layout.y) <= 4)
                val mousepad = model!!.applications!!.first { it.desktopId == "org.xfce.mousepad.desktop" }
                main {
                    if (runCatching { node(mousepad.name, dialog) }.isFailure) {
                        val scroll = DebugFileFields.nodes(dialog).first { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action != null }
                        assertTrue(scroll.config.getOrNull(SemanticsActions.ScrollToIndex)!!.action!!.invoke(model!!.applications!!.indexOf(mousepad)))
                    }
                }
                instrumentation.waitForIdleSync()
                click(mousepad.name, dialog)
                assertEquals("open-with", model!!.dialog); assertEquals(mousepad.desktopId, model!!.selectedApplication)
                if (attempt == 0) {
                    click("设置为默认打开应用", dialog); assertTrue(model!!.makeDefault)
                    capture("open-with", dialog)
                    switchToMain(dialog)
                    assertTrue(dialog.isAttachedToWindow); assertEquals("open-with", model!!.dialog)
                    main { app.graph.windowHost.restoreWindow(id!!) }; closeModal()
                } else closeModal()
            }
            proof.put("coldChoicesMs", coldMs).put("warmChoicesMs", warmMs)
            assertTrue("cached choices avoid per-click process startup: $warmMs ms", warmMs < 750)
            // Open with the footer button, then with a true double-click, one owned editor at a time.
            repeat(2) { method ->
                context("b.txt"); click("打开方式…"); await("choices") { model!!.applications != null }
                SystemClock.sleep(200); val dialog = modal()
                val selected = model!!.applications!!.first { it.desktopId == "org.xfce.mousepad.desktop" }
                main {
                    if (runCatching { node(selected.name, dialog) }.isFailure) {
                        val scroll = DebugFileFields.nodes(dialog).first { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action != null }
                        assertTrue(scroll.config.getOrNull(SemanticsActions.ScrollToIndex)!!.action!!.invoke(model!!.applications!!.indexOf(selected)))
                    }
                }
                instrumentation.waitForIdleSync()
                val baseline = DebugLinuxWindowCapture.targets(app.graph.windowHost).map { it.windowId }.toSet()
                if (method == 0) { click(selected.name, dialog); click("打开", dialog) }
                else {
                    var x = 0f; var y = 0f
                    main { val b = node(selected.name, dialog).boundsInRoot; x = b.center.x; y = b.center.y }
                    pointer(dialog, x, y); SystemClock.sleep(60); pointer(dialog, x, y)
                }
                await("request closes only after opening", 30000) { model!!.dialog == null }
                var target: DebugLinuxWindowTarget? = null
                await("actual editor loaded target", 40000) {
                    val targets = DebugLinuxWindowCapture.targets(app.graph.windowHost).filter { it.windowId !in baseline }
                    targets.filter { it.appId.contains("mousepad", true) }.forEach { linuxOwned += WindowId(it.windowId) }
                    target = targets.firstOrNull { it.windowId in linuxOwned.map(WindowId::raw) && it.title.contains("b.txt") && it.contentReady && it.surfaceValid }
                    target != null
                }
                val closing = WindowId(target!!.windowId)
                main { app.graph.windowHost.closeWindow(closing) }
                await("owned editor closes") { DebugLinuxWindowCapture.targets(app.graph.windowHost).none { it.windowId == closing.raw } }
                linuxOwned.remove(closing)
            }
            proof.put("result", if (remainingOnly) "remaining-passed" else "passed")
        } finally {
            File(app.cacheDir, "$run-proof.json").writeText(proof.toString(2))
            main { linuxOwned.forEach(app.graph.windowHost::closeWindow); id?.let(app.graph.windowHost::closeWindow) }
            assertTrue(readOnly.setWritable(true, true)); assertTrue(fixture.deleteRecursively())
        }
    }
}
