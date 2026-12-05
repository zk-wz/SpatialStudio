package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class DebugLinuxWindowTarget(
    val windowId: String,
    val title: String,
    val appId: String,
    val state: String,
    val visibility: Int,
    val width: Int,
    val height: Int,
    val surfaceValid: Boolean,
    val displayLabel: String,
    val nameSource: String,
    val peerPid: Int,
    val contentReady: Boolean,
)

/** Debug-only capture of the actual Linux SurfaceView pixels. */
object DebugLinuxWindowCapture {
    fun openPcKeyboard(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val activity = surface.context as? LinuxContainerActivity ?: return false
        val shortcut = activity.fullKeyboardShortcut ?: return false
        if (!shortcut.isShown || !shortcut.isEnabled) return false
        val bounds=shortcut.touchBounds ?: android.graphics.Rect().also {rect ->
            val location=IntArray(2).also(shortcut::getLocationInWindow)
            rect.set(location[0],location[1],location[0]+shortcut.width,location[1]+shortcut.height)
        }
        if(bounds.width()<=0 || bounds.height()<=0)return false
        // Hit the current cursor popup or fallback Augment through its real SDK button bounds.
        // The parent Activity consumes Linux pointer events; calling performClick would miss that regression.
        val now = android.os.SystemClock.uptimeMillis()
        var accepted = true
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(now, now + if (action == android.view.MotionEvent.ACTION_UP) 30 else 0,
                action, bounds.exactCenterX(), bounds.exactCenterY(), 0).apply {
                source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            }
            try { accepted = shortcut.rootView.dispatchTouchEvent(event) && accepted } finally { event.recycle() }
        }
        return accepted
    }

    fun hidePcKeyboard(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val root = surface.parent as? android.view.ViewGroup ?: return false
        val editor = (0 until root.childCount).map { root.getChildAt(it) }
            .filterIsInstance<LinuxImeView>().firstOrNull() ?: return false
        if (!editor.fullKeyboard) return false
        editor.hideIme()
        return true
    }

    /** Fixed pinyin fixture through the live PicoIME private-command receiver, never arbitrary text. */
    fun typeChineseFixture(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val root = surface.parent as? android.view.ViewGroup ?: return false
        val editor = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<LinuxImeView>().firstOrNull() ?: return false
        val connection = LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(editor)
            as? android.view.inputmethod.InputConnection ?: return false
        var accepted = true
        for (code in listOf(78, 73, 72, 65, 79)) for (event in listOf(0, 1)) {
            accepted = connection.performPrivateCommand(PcKeyboard.ACTION,
                android.os.Bundle().apply { putInt("keyCode", code); putInt("keyEvent", event) }) && accepted
        }
        return accepted
    }

    /** Fixed ordinary soft-keyboard commit, independent of the private PC protocol. */
    fun commitChineseFixture(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val root = surface.parent as? android.view.ViewGroup ?: return false
        val editor = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<LinuxImeView>().firstOrNull() ?: return false
        val connection = LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(editor)
            as? android.view.inputmethod.InputConnection ?: return false
        return connection.commitText("nihao", 1)
    }

    /** Fixed language-switch fixture; no arbitrary key/text parameters. */
    fun toggleChineseLanguage(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val root = surface.parent as? android.view.ViewGroup ?: return false
        val editor = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<LinuxImeView>().firstOrNull() ?: return false
        val connection = LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(editor)
            as? android.view.inputmethod.InputConnection ?: return false
        var accepted = true
        for ((code, event) in listOf(17 to 0, 32 to 0, 32 to 1, 17 to 1)) {
            accepted = connection.performPrivateCommand(PcKeyboard.ACTION,
                android.os.Bundle().apply { putInt("keyCode", code); putInt("keyEvent", event) }) && accepted
        }
        return accepted
    }

    fun chineseState(host: SpatialWindowHost, id: WindowId): org.json.JSONObject {
        val surface = host.linuxSurfaceForDebug(id) ?: return org.json.JSONObject().put("present", false)
        val activity = surface.context as? LinuxContainerActivity ?: return org.json.JSONObject().put("present", false)
        val input = (activity.applicationContext as SpatialWindowHostProvider).chineseInput
        val panel = input?.panel?.value
        val root = surface.parent as? android.view.ViewGroup
        val editor = root?.let { (0 until it.childCount).map(it::getChildAt).filterIsInstance<LinuxImeView>().firstOrNull() }
        val cursor = editor?.candidateCursor
        val popup = activity.chineseCandidateRoot
        return org.json.JSONObject().put("present", true).put("windowId", id.raw)
            .put("panelOwnsWindow", panel?.windowId == id.raw).put("builtinChinese", input?.chineseEnabled?.value == true)
            .put("scalePercent", input?.scalePercent?.value ?: 100).put("candidateCount", panel?.candidates?.size ?: 0)
            .put("preeditLength", panel?.preedit?.length ?: 0).put("epoch", panel?.epoch ?: 0)
            .put("popupAttached", popup?.isAttachedToWindow == true).put("popupWidth", popup?.width ?: 0).put("popupHeight", popup?.height ?: 0)
            .put("cursorPresent", cursor != null).put("cursorLeft", cursor?.left ?: 0f).put("cursorTop", cursor?.top ?: 0f)
            .put("cursorBottom", cursor?.bottom ?: 0f).put("cursorHeight", cursor?.height() ?: 0f)
            .put("popupX", (popup?.layoutParams as? android.view.WindowManager.LayoutParams)?.x ?: 0)
            .put("popupY", (popup?.layoutParams as? android.view.WindowManager.LayoutParams)?.y ?: 0)
            .put("windowFocused", surface.hasWindowFocus())
    }

    fun selectFirstChineseCandidate(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val activity = surface.context as? LinuxContainerActivity ?: return false
        val root = activity.chineseCandidateRoot ?: return false
        val bounds = activity.firstChineseCandidateBounds ?: return false
        val now = android.os.SystemClock.uptimeMillis()
        var accepted = true
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(now, now + if (action == android.view.MotionEvent.ACTION_UP) 30 else 0,
                action, bounds.centerX(), bounds.centerY(), 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            try { accepted = root.dispatchTouchEvent(event) && accepted } finally { event.recycle() }
        }
        return accepted
    }

    fun captureChineseCandidate(context: Context, host: SpatialWindowHost, id: WindowId, requestId: String): org.json.JSONObject {
        val surface = host.linuxSurfaceForDebug(id) ?: return org.json.JSONObject().put("result", "target_unavailable")
        val root = (surface.context as? LinuxContainerActivity)?.chineseCandidateRoot
            ?: return org.json.JSONObject().put("result", "target_unavailable")
        require(root.width in 1..4096 && root.height in 1..2048)
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(android.graphics.Canvas(image))
            val file = File(context.cacheDir, "window-captures/$requestId.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return org.json.JSONObject().put("result", "ok").put("relativePath", "cache/window-captures/$requestId.png")
                .put("width", root.width).put("height", root.height).put("captureSource", "candidate-popup-view")
        } finally { image.recycle() }
    }

    /** Fixed controls through the live product InputConnection, without character input or an observer. */
    fun pcKeyboardControls(host: SpatialWindowHost, id: WindowId): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val root = surface.parent as? android.view.ViewGroup ?: return false
        val editor = (0 until root.childCount).map { root.getChildAt(it) }
            .filterIsInstance<LinuxImeView>().firstOrNull() ?: return false
        val connection = LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }
            .get(editor) as? android.view.inputmethod.InputConnection ?: return false
        fun send(code: Int, event: Int) = connection.performPrivateCommand(PcKeyboard.ACTION,
            android.os.Bundle().apply { putInt("keyCode", code); putInt("keyEvent", event) })
        // F1, Ctrl+A, Up: only fixed control sequences, never arbitrary user text.
        var accepted = true
        for ((code, event) in listOf(112 to 0, 112 to 1, 17 to 0, 65 to 0, 65 to 1, 17 to 1, 38 to 0, 38 to 1)) {
            accepted = send(code, event) && accepted
        }
        return accepted
    }

    /** Fixed synthetic scroll through the real Activity, without an input observer. */
    fun touchpadScroll(host: SpatialWindowHost, id: WindowId, x: Float, y: Float, distance: Float): Boolean {
        val surface = host.linuxSurfaceForDebug(id) ?: return false
        val activity = surface.context as? LinuxContainerActivity ?: return false
        if (activity.isFinishing || activity.isDestroyed || !distance.isFinite() || kotlin.math.abs(distance) > 1000f ||
            !x.isFinite() || !y.isFinite() || x < 0 || x >= surface.width || y < 0 || y >= surface.height) return false
        val now = android.os.SystemClock.uptimeMillis()
        val location = IntArray(2).also(surface::getLocationInWindow)
        val properties = android.view.MotionEvent.PointerProperties().apply { this.id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER }
        for (action in listOf(android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP)) {
            val coords = android.view.MotionEvent.PointerCoords().apply {
                this.x = x + location[0]; this.y = y + location[1]
                if (action == android.view.MotionEvent.ACTION_MOVE) setAxisValue(android.view.MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE, distance)
            }
            val event = android.view.MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0)
            try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        return true
    }

    /** Inspect applied preferences only; no pointer samples or user content. */
    fun touchpadState(host: SpatialWindowHost): org.json.JSONArray = org.json.JSONArray().apply {
        val field = LinuxContainerActivity::class.java.getDeclaredField("touchpadScrollPercent").apply { isAccessible = true }
        host.linuxSurfacesForDebug().forEach { (id, surface) ->
            val activity = surface.context as? LinuxContainerActivity ?: return@forEach
            put(org.json.JSONObject().put("windowId", id.raw).put("percent", field.getInt(activity)))
        }
    }

    /** Exercise the production Activity input path; never inject chat text or send keys. */
    fun screenshotInput(host: SpatialWindowHost, id: WindowId, operation: String, x: Float, y: Float): Boolean {
        val surface = host.linuxSurfaceForDebug(id)
        val activity = surface?.context as? LinuxContainerActivity ?: host.mediaActivityForDebug(id) ?: host.pinActivityForDebug(id) ?: debugFileManagerActivity(id) ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (operation == "left-edge-fixture") {
            if (!screenshotInput(host,id,"down",80f,160f)) return false
            if (!screenshotInput(host,id,"move",0f,160f)) return false
            return screenshotInput(host,id,"up",0f,160f)
        }
        if (operation == "preview-drag-fixture") {
            if (!screenshotInput(host,id,"down",80f,80f)) return false
            return screenshotInput(host,id,"move",680f,480f)
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (operation == "double-tap-fixture") {
            val location = IntArray(2).also { surface?.getLocationInWindow(it) }
            for ((action, offset) in listOf(0 to -160L, 1 to -130L, 0 to -50L, 1 to 0L)) {
                val down = if (offset < -50) now - 160 else now - 50
                val event = android.view.MotionEvent.obtain(down, now + offset, action, 300f + location[0], 180f + location[1], 0)
                try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            return true
        }
        if (operation in setOf("pin-wheel-up", "pin-wheel-down", "pin-wheel-horizontal")) {
            if (activity !is ScreenshotPinActivity) return false
            val root = activity.window.decorView
            val coords = android.view.MotionEvent.PointerCoords().apply {
                this.x = root.width / 2f; this.y = root.height / 2f
                setAxisValue(android.view.MotionEvent.AXIS_VSCROLL, when (operation) { "pin-wheel-up" -> 1f; "pin-wheel-down" -> -1f; else -> 0f })
                if (operation == "pin-wheel-horizontal") setAxisValue(android.view.MotionEvent.AXIS_HSCROLL, 1f)
            }
            val event = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_SCROLL, 1,
                arrayOf(android.view.MotionEvent.PointerProperties().apply { this.id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_MOUSE }),
                arrayOf(coords), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0)
            try { activity.dispatchGenericMotionEvent(event) } finally { event.recycle() }
            return true
        }
        if (operation == "select-fixture") {
            screenshotInput(host, id, "start", 0f, 0f)
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            handler.post(object : Runnable {
                override fun run() {
                    if (DebugScreenshot.state(host, id).optBoolean("selecting")) {
                        screenshotInput(host, id, "drag-fixture", 0f, 0f)
                    } else if (!activity.isDestroyed && android.os.SystemClock.uptimeMillis() < deadline) handler.postDelayed(this, 30)
                }
            })
            return true
        }
        if (operation == "drag-fixture" || operation == "annotation-fixture" || operation == "tap-fixture") {
            val start = if (operation == "drag-fixture") 80f to 80f else if (operation == "tap-fixture") 300f to 180f else 160f to 160f
            val end = if (operation == "drag-fixture") 680f to 480f else if (operation == "tap-fixture") start else 400f to 300f
            if (!screenshotInput(host, id, "down", start.first, start.second)) return false
            if (operation != "tap-fixture") screenshotInput(host, id, "move", end.first, end.second)
            return screenshotInput(host, id, "up", end.first, end.second)
        }
        if (operation == "platform-back") {
            (activity as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
            return true
        }
        val keyBindings = mapOf(
            "start" to ((activity.applicationContext as SpatialWindowHostProvider).screenshotPreferences.capture ?: KeyboardShortcut(131)),
            "f1" to KeyboardShortcut(131), "f3" to KeyboardShortcut(133), "shift-f3" to KeyboardShortcut(133, KeyboardShortcut.SHIFT),
            "ctrl-c" to KeyboardShortcut(android.view.KeyEvent.KEYCODE_C, KeyboardShortcut.CTRL),
            "ctrl-s" to KeyboardShortcut(android.view.KeyEvent.KEYCODE_S, KeyboardShortcut.CTRL),
            "enter" to KeyboardShortcut(android.view.KeyEvent.KEYCODE_ENTER), "cancel" to KeyboardShortcut(android.view.KeyEvent.KEYCODE_ESCAPE), "back" to KeyboardShortcut(android.view.KeyEvent.KEYCODE_BACK))
        if (operation in keyBindings) {
            val chord = checkNotNull(keyBindings[operation])
            val key = chord.keyCode
            val meta = (if (chord.modifiers and KeyboardShortcut.SHIFT != 0) android.view.KeyEvent.META_SHIFT_ON else 0) or
                (if (chord.modifiers and KeyboardShortcut.CTRL != 0) android.view.KeyEvent.META_CTRL_ON else 0) or
                (if (chord.modifiers and KeyboardShortcut.ALT != 0) android.view.KeyEvent.META_ALT_ON else 0) or
                (if (chord.modifiers and KeyboardShortcut.META != 0) android.view.KeyEvent.META_META_ON else 0)
            for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                activity.dispatchKeyEvent(android.view.KeyEvent(now, now, action, key, 0, meta))
            }
        } else {
            if (!x.isFinite() || !y.isFinite()) return false
            val action = when (operation) {
                "hover" -> android.view.MotionEvent.ACTION_HOVER_MOVE
                "down" -> android.view.MotionEvent.ACTION_DOWN
                "move" -> android.view.MotionEvent.ACTION_MOVE
                "up" -> android.view.MotionEvent.ACTION_UP
                else -> return false
            }
            val location = IntArray(2)
            surface?.getLocationInWindow(location)
            val event = android.view.MotionEvent.obtain(now, now, action, x + location[0], y + location[1], 0)
            try { if (operation == "hover") activity.dispatchGenericMotionEvent(event) else activity.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        return true
    }

    fun screenshotBackPair(host: SpatialWindowHost, source: WindowId, callbackTarget: WindowId, complete: (Boolean) -> Unit) {
        val key = screenshotInput(host, source, "back", 0f, 0f)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            complete(key && screenshotInput(host, callbackTarget, "platform-back", 0f, 0f))
        }, 100)
    }

    /** Main-thread snapshot, with no editor text or candidate contents. */
    fun keyboardState(host: SpatialWindowHost): org.json.JSONArray = org.json.JSONArray().apply {
        host.linuxSurfacesForDebug().forEach { (id, surface) ->
            val activity = surface.context as? LinuxContainerActivity ?: return@forEach
            val root = surface.parent as? android.view.ViewGroup ?: return@forEach
            val editor = (0 until root.childCount).map { root.getChildAt(it) }
                .filterIsInstance<LinuxImeView>().firstOrNull() ?: return@forEach
            val mode = LinuxImeView::class.java.getDeclaredField("keyboardMode").apply { isAccessible = true }.get(editor) as LinuxKeyboardMode
            val textActive = LinuxImeView::class.java.getDeclaredField("active").apply { isAccessible = true }.getBoolean(editor)
            val shortcut = activity.fullKeyboardShortcut
            put(org.json.JSONObject().put("windowId", id.raw)
                .put("keyboardMode", mode.wireValue)
                .put("shortcutVisible", shortcut?.isShown == true)
                .put("keyboardExpanded", activity.keyboardExpanded)
                .put("imeVisible", editor.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true)
                .put("inputConnection", LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(editor) != null)
                .put("pcKeyPairVerified", (LinuxImeView::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(editor) as? LinuxInputConnection)?.pcKeyPairVerified == true)
                .put("shortcutAttached", shortcut?.isAttachedToWindow == true)
                .put("shortcutLocation",shortcut?.presentation?:"none")
                .put("shortcutX", shortcut?.touchBounds?.left?:shortcut?.x ?: 0f).put("shortcutY", shortcut?.touchBounds?.top?:shortcut?.y ?: 0f)
                .put("shortcutWidth", shortcut?.touchBounds?.width()?:shortcut?.width ?: 0).put("shortcutHeight", shortcut?.touchBounds?.height()?:shortcut?.height ?: 0)
                .put("softInputMode", activity.window.attributes.softInputMode)
                .put("editorActive", editor.onCheckIsTextEditor()).put("guestTextActive", textActive)
                .put("editorFocused", editor.hasFocus()).put("windowFocused", surface.hasWindowFocus()))
        }
    }

    fun recreateActivity(host: SpatialWindowHost, windowId: WindowId, completed: (Boolean) -> Unit): Boolean {
        val scene=host.workspace.presenter as? ImmersiveScene
        val oldWindow=scene?.windows?.get(windowId)
        if(scene!=null && oldWindow==null)return false
        val oldSurface=if(scene==null)host.linuxSurfaceForDebug(windowId)?:return false else null
        val activity=if(scene!=null)scene.activity else (oldSurface?.context as? LinuxContainerActivity?:return false)
        if(activity.isFinishing || activity.isDestroyed)return false
        activity.recreate()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 15_000
        handler.post(object : Runnable {
            override fun run() {
                val ready=if(scene!=null) {
                    val fresh=host.workspace.presenter as? ImmersiveScene
                    fresh!=null && fresh!==scene && fresh.windows[windowId]?.let {
                        it!==oldWindow && it.currentContentPrepared && host.registry.windows.value[windowId]?.contentReady==true
                    }==true
                } else {
                    val fresh=host.linuxSurfaceForDebug(windowId)
                    fresh!=null && fresh!==oldSurface && fresh.holder.surface.isValid
                }
                if(ready)completed(true)
                else if (host.registry.windows.value[windowId] == null || android.os.SystemClock.uptimeMillis() >= deadline) completed(false)
                else handler.postDelayed(this, 100)
            }
        })
        return true
    }

    fun hasWindowFocus(host: SpatialWindowHost, windowId: WindowId): Boolean =
        host.linuxSurfaceForDebug(windowId)?.hasWindowFocus() == true || host.pinActivityForDebug(windowId)?.hasWindowFocus() == true

    /** Main-thread snapshot of Shared Linux SurfaceViews, without resolving titles or reading pixels. */
    fun sharedPerfState(host: SpatialWindowHost): JSONObject {
        val records = host.registry.windows.value
        val endpoints = JSONArray()
        for ((id, view) in host.linuxSurfacesForDebug()) {
            val record = records[id]
            val holder = view.holder
            val valid = holder.surface.isValid
            val frame = holder.surfaceFrame
            endpoints.put(JSONObject().put("windowId", id.raw)
                .put("viewWidth", view.width).put("viewHeight", view.height)
                .put("surfaceValid", valid)
                .put("bufferWidth", if (valid) frame.width() else JSONObject.NULL)
                .put("bufferHeight", if (valid) frame.height() else JSONObject.NULL)
                .put("containerGeneration", record?.generation)
                .put("visibility", record?.visibility).put("contentReady", record?.contentReady)
                .put("peerPid", record?.peerPid))
        }
        return JSONObject().put("registeredLinuxWindows", records.values.count { it.contentSource == WindowContentSource.LINUX })
            .put("endpoints", endpoints)
    }

    fun targets(host: SpatialWindowHost): List<DebugLinuxWindowTarget> {
        val records = host.registry.windows.value
        return host.linuxSurfacesForDebug().map { (windowId, surface) ->
            val record = records[windowId]
            DebugLinuxWindowTarget(
                windowId = windowId.raw,
                title = record?.title.orEmpty(),
                appId = record?.appId.orEmpty(),
                state = record?.state?.name ?: "UNREGISTERED",
                visibility = record?.visibility ?: -1,
                width = surface.width,
                height = surface.height,
                surfaceValid = surface.width > 0 && surface.height > 0 && surface.holder.surface.isValid,
                displayLabel = record?.displayLabel().orEmpty(),
                nameSource = record?.nameSource.orEmpty(),
                peerPid = record?.peerPid ?: 0,
                contentReady = record?.contentReady ?: false,
            )
        }.sortedWith(compareBy({ it.title.lowercase() }, { it.windowId }))
    }

    fun capture(
        context: Context,
        host: SpatialWindowHost,
        windowId: WindowId,
        requestId: String,
        captureUi: Boolean = false,
        onComplete: (File?) -> Unit,
    ): Boolean {
        val surface = host.linuxSurfaceForDebug(windowId) ?: return false
        val width = surface.width
        val height = surface.height
        if (width <= 0 || height <= 0 || !surface.holder.surface.isValid) return false
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val callback = PixelCopy.OnPixelCopyFinishedListener { result ->
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    log(windowId, requestId, width, height, "pixel_copy_$result", null, captureUi)
                    onComplete(null)
                    return@OnPixelCopyFinishedListener
                }
                Thread({
                    val safeId = requestId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
                    val directory = File(context.cacheDir, "window-captures")
                    val output = File(directory, "$safeId.png")
                    val saved = runCatching {
                        check(directory.exists() || directory.mkdirs())
                        output.outputStream().buffered().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                        output
                    }.getOrNull()
                    bitmap.recycle()
                    log(
                        windowId,
                        requestId,
                        width,
                        height,
                        if (saved == null) "save_failed" else "ok",
                        saved,
                        captureUi,
                    )
                    Handler(Looper.getMainLooper()).post { onComplete(saved) }
                }, "linux-window-capture").start()
            }
        if (captureUi) {
            val activity = surface.context as? LinuxContainerActivity ?: return false
            val location = IntArray(2)
            surface.getLocationInWindow(location)
            PixelCopy.request(activity.window, android.graphics.Rect(location[0], location[1],
                location[0] + width, location[1] + height), bitmap, callback, Handler(Looper.getMainLooper()))
        } else PixelCopy.request(surface, bitmap, callback, Handler(Looper.getMainLooper()))
        return true
    }

    private fun log(
        windowId: WindowId,
        requestId: String,
        width: Int,
        height: Int,
        result: String,
        output: File?,
        captureUi: Boolean,
    ) {
        StructuredLog.event(
            if (output != null) LogLevel.INFO else LogLevel.WARN,
            Component.WINDOW_HOST,
            Events.WINDOW_CAPTURE_RESULT,
            windowId = windowId.raw,
            result = result,
            fields = mapOf(
                "capture" to if (captureUi) "android_window_ui_png" else "surface_png",
                "requestId" to requestId.take(96),
                "size" to "${width}x$height",
                "relativePath" to (output?.let { "cache/window-captures/${it.name}" } ?: ""),
            ),
        )
    }
}
