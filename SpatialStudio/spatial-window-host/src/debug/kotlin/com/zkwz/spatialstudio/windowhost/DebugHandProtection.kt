@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inspector.WindowInspector
import androidx.lifecycle.findViewTreeLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Proxy

/** Debug-only fixture and view metadata; no text, gaze coordinates or user input recording. */
object DebugHandProtection {
    private fun owner(view: View): Activity? {
        (view.findViewTreeLifecycleOwner() as? Activity)?.let { return it }
        var context: Context? = view.context
        repeat(12) {
            if (context is Activity) return context as Activity
            context = (context as? ContextWrapper)?.baseContext
        }
        return null
    }
    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    fun states(): JSONArray {
        val roots = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow }
        return JSONArray(roots.mapNotNull { owner(it) }.distinct().mapNotNull { activity ->
            val guard = activity.window.decorView.getTag(R.id.window_hand_guard) as? WindowHandGuard ?: return@mapNotNull null
            JSONObject().put("rootId", System.identityHashCode(activity.window.decorView))
                .put("windowId", guard.windowKey).put("activity", activity.javaClass.simpleName).put("enabled", guard.enabled).put("locked", guard.locked)
                .put("dragScroll", (activity as? LinuxContainerActivity)?.dragScrollEnabled)
                .put("dragScrollAvailable", (activity as? LinuxContainerActivity)?.dragScrollAvailable)
                .put("sidePanels", JSONArray(roots.filter {
                    (it.getTag(R.id.window_side_panel) as? SidePanelHandle)?.windowKey == guard.windowKey
                }.map { root ->
                    val marker = root.getTag(R.id.window_side_panel) as SidePanelHandle
                    JSONObject().put("rootId", System.identityHashCode(root)).put("width", root.width).put("height", root.height)
                        .put("hoverImplementation", "adaptive-pointer").put("appTracksHover", true)
                        .put("open", marker.panelOpen).put("controlsReady", marker.controlsReady)
                        .put("revealProgress", marker.revealProgress)
                        .put("arrowAlpha", marker.arrowAlpha).put("committedFrames", marker.committedFrames)
                        .put("hardwareAccelerated", root.isHardwareAccelerated)
                        .put("contentWidth", marker.contentWidth).put("contentHeight", marker.contentHeight)
                        .put("waitingForCollapse", marker.hoverGate?.let { gate ->
                            gate.javaClass.getDeclaredField("closing").apply { isAccessible = true }.getBoolean(gate)
                        })
                        .put("waitingForMotion", marker.hoverGate?.let { gate ->
                            gate.javaClass.getDeclaredField("needsMotion").apply { isAccessible = true }.getBoolean(gate)
                        })
                        .put("lastHoverType", marker.lastHoverType).put("lastHoverMoved", marker.lastHoverMoved)
                        .put("arrowClickable", marker.arrowClickable).put("clickExpanded", marker.clickExpanded)
                        .put("autoCollapseAt", marker.hoverGate?.autoCollapseAt ?: JSONObject.NULL)
                        .put("lastAutoCollapseAt", marker.hoverGate?.lastAutoCollapseAt ?: JSONObject.NULL)
                        .put("lastHoverOverHandle", marker.lastHoverOverHandle)
                        .put("lastHoverFresh", marker.hoverGate?.let { gate -> marker.lastHoverTime >
                            gate.javaClass.getDeclaredField("settledAfter").apply { isAccessible = true }.getLong(gate)
                        })
                        .put("nativeVisualState", "button-rings-not-observable-in-app")
                        .put("transitionMs", 220).put("tooltips", false)
                        .put("controls", JSONArray(marker.nativeControls.map { control ->
                            JSONObject().put("tag", control.tag).put("active", control.active)
                                .put("x", control.bounds.left).put("y", control.bounds.top)
                                .put("width", control.bounds.width()).put("height", control.bounds.height())
                        }))
                }))
                .put("hostKeyboard", (activity as? MediaPlayerActivity)?.hostKeyboard?.let { JSONObject().put("full", it.fullMode).put("expanded", it.expanded).put("connection", it.connection != null).put("pcKeyPairVerified", it.connection?.pcKeyPairVerified == true).put("activeView", it.activeView != null).put("mainFocus", it.mainView?.hasWindowFocus()).put("hasViewFocus", it.mainView?.hasFocus()).put("activeClass", it.activeView?.javaClass?.simpleName) })
                .put("buttons", JSONArray(roots.filter { owner(it) === activity }.flatMap { root ->
                    views(root).filter { it.tag == "window-hand-lock" || it.tag == "full-keyboard-shortcut" || it.tag == "window-drag-scroll" }.map { button ->
                        val xy = IntArray(2).also(button::getLocationInWindow)
                        JSONObject().put("tag", button.tag).put("rootId", System.identityHashCode(root))
                            .put("width", button.width).put("height", button.height).put("x", xy[0]).put("y", xy[1])
                            .put("selected", button.isSelected).put("shown", button.isShown).put("alpha", button.alpha)
                            .put("hint", button.contentDescription)
                            .put("nativeHintRegistered", false).put("enabled", button.isEnabled)
                            .put("translationX", button.translationX)
                            .put("rootWidth", root.width).put("rootHeight", root.height)
                    }
                }))
        })
    }

    fun click(rootId: Int, keyboard: Boolean = false, scroll: Boolean = false, handle: Boolean = false, direct: Boolean = false, mouse: Boolean = false): Boolean {
        val root = WindowInspector.getGlobalWindowViews().firstOrNull { System.identityHashCode(it) == rootId } ?: return false
        val marker = root.getTag(R.id.window_side_panel) as? SidePanelHandle
        if (marker != null) {
            val control = marker.nativeControls.firstOrNull {
                it.tag == (if (scroll) "window-drag-scroll" else if (keyboard) "full-keyboard-shortcut" else "window-hand-lock") }
            if (!handle && control == null) return false
            // Deliberate business-callback check only. Never count this as spatial hit evidence.
            if (direct) { control?.click() ?: return false; return true }
            val x = if (handle) root.width / 2f else control!!.bounds.exactCenterX()
            val y = if (handle) root.height / 2f else control!!.bounds.exactCenterY()
            val start = SystemClock.uptimeMillis()
            var accepted = true
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val e = rootEvent(root, start, action,
                    if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN,
                    if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER, x, y,
                    if (mouse && action == MotionEvent.ACTION_DOWN) MotionEvent.BUTTON_PRIMARY else 0)
                try { accepted = root.dispatchTouchEvent(e) && accepted } finally { e.recycle() }
            }
            return accepted
        }
        val button = views(root).firstOrNull { it.tag == (if (handle) "window-side-arrow" else if (scroll) "window-drag-scroll" else if (keyboard) "full-keyboard-shortcut" else "window-hand-lock") && it.isShown } ?: return false
        // A synthetic Android event carries no system gaze/hover hit state. This explicit branch
        // verifies the real product callback only; it must not count as a spatial hit-test result.
        if (direct) return button.performClick()
        val xy = IntArray(2).also(button::getLocationInWindow)
        val start = SystemClock.uptimeMillis()
        var accepted = true
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = rootEvent(root, start, action,
                if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN,
                if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER,
                xy[0] + button.width / 2f, xy[1] + button.height / 2f,
                if (mouse && action == MotionEvent.ACTION_DOWN) MotionEvent.BUTTON_PRIMARY else 0)
            try { accepted = root.dispatchTouchEvent(event) && accepted } finally { event.recycle() }
        }
        return if (mouse) accepted else true
    }

    /** Exercise the product pointer/press pipeline; no system gaze/ring or optical claims. */
    fun tracePanel(rootId: Int, complete: (JSONObject) -> Unit) {
        val root = WindowInspector.getGlobalWindowViews().singleOrNull { System.identityHashCode(it) == rootId }
        val marker = root?.getTag(R.id.window_side_panel) as? SidePanelHandle
        if (root == null || marker == null) { complete(JSONObject().put("result", "unavailable")); return }
        val checks = JSONObject()
        val samples = JSONArray()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val density = root.resources.displayMetrics.density
        val collapsedWidth = (24 * density).toInt()
        val collapsedHeight = (40 * density).toInt()
        fun current() = marker.nativeControls.firstOrNull { it.tag == "window-hand-lock" }
        fun sample() {
            samples.put(JSONObject().put("width", root.width).put("height", root.height)
                .put("progress", marker.revealProgress).put("ready", marker.controlsReady)
                .put("arrowAlpha", marker.arrowAlpha).put("committedFrames", marker.committedFrames))
        }
        fun waitFor(remaining: Int = 100, condition: () -> Boolean, next: () -> Unit) {
            sample()
            if (condition()) next()
            else if (remaining > 0) handler.postDelayed({ waitFor(remaining - 1, condition, next) }, 16)
            else complete(JSONObject().put("result", "timeout").put("checks", checks).put("samples", samples))
        }
        fun press(action: Int, time: Long) {
            val control = current() ?: return
            val e = rootEvent(root, time, action, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE,
                control.bounds.exactCenterX(), control.bounds.exactCenterY(),
                if (action == MotionEvent.ACTION_DOWN) MotionEvent.BUTTON_PRIMARY else 0)
            try { root.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        checks.put("real_collapsed_window", root.width == collapsedWidth && root.height == collapsedHeight)
        checks.put("collapsed_controls_disabled", !marker.controlsReady && marker.revealProgress == 0f)
        val originalActive = current()?.active ?: false
        val originalCommits = marker.committedFrames
        hoverPanel(rootId, "enter", root.width / 2f, root.height / 2f)
        waitFor(condition = { marker.panelOpen && root.width == (64 * density).toInt() && marker.revealProgress in 0f..0.95f }, next = {
            checks.put("window_grows_before_controls_enable", !marker.controlsReady && root.height > collapsedHeight)
            checks.put("arrow_hidden_before_window_grows", marker.arrowAlpha == 0f && marker.committedFrames > originalCommits)
            val downTime = SystemClock.uptimeMillis()
            press(MotionEvent.ACTION_DOWN, downTime)
            waitFor(condition = { marker.controlsReady }, next = {
                checks.put("ready_only_at_full_reveal", marker.revealProgress == 1f)
                checks.put("expanded_buffer_committed_before_controls_enable", marker.committedFrames >= originalCommits + 2)
                press(MotionEvent.ACTION_UP, downTime)
                handler.postDelayed({
                    checks.put("early_down_late_up_rejected", current()?.active == originalActive)
                    click(rootId, mouse = true)
                    waitFor(condition = { current()?.active != originalActive }, next = {
                        checks.put("ready_button_accepts_mouse_click", true)
                        click(rootId, mouse = true)
                        waitFor(condition = { current()?.active == originalActive }, next = {
                            checks.put("button_state_restored", true)
                            hoverPanel(rootId, "exit", -1f, root.height / 2f)
                            handler.postDelayed({
                                checks.put("exit_disables_controls_immediately", !marker.controlsReady)
                                // Re-layout can synthesize entry into the old large window while closing.
                                hoverPanel(rootId, "enter", collapsedWidth / 2f, root.height / 2f)
                                hoverPanel(rootId, "move", collapsedWidth / 2f + 1, root.height / 2f)
                                waitFor(condition = { root.width == collapsedWidth && root.height == collapsedHeight && marker.revealProgress == 0f && marker.arrowAlpha == 1f }, next = {
                                    checks.put("real_window_shrinks_after_hiding", !marker.panelOpen && !marker.controlsReady)
                                    checks.put("transparent_frame_committed_before_shrink", marker.committedFrames >= originalCommits + 3)
                                    checks.put("closing_entry_does_not_reverse", !marker.panelOpen)
                                    hoverPanel(rootId, "move", -1f, root.height / 2f)
                                    handler.postDelayed({
                                        checks.put("left_outside_does_not_reopen", !marker.panelOpen && root.width == collapsedWidth && root.height == collapsedHeight)
                                        hoverPanel(rootId, "enter", collapsedWidth / 2f, collapsedHeight / 2f)
                                        hoverPanel(rootId, "move", collapsedWidth / 2f, collapsedHeight / 2f)
                                        handler.postDelayed({
                                            checks.put("stationary_entry_after_resize_does_not_reopen", !marker.panelOpen)
                                            hoverPanel(rootId, "move", collapsedWidth / 2f + 2, collapsedHeight / 2f)
                                            waitFor(condition = { marker.controlsReady }, next = {
                                                checks.put("fresh_arrow_movement_reopens", true)
                                                hoverPanel(rootId, "exit", -1f, root.height / 2f)
                                                waitFor(condition = { root.width == collapsedWidth && root.height == collapsedHeight && marker.revealProgress == 0f && marker.arrowAlpha == 1f }, next = {
                                                    checks.put("small_buffer_committed_before_arrow_returns", marker.committedFrames >= originalCommits + 8)
                                                    checks.put("arrow_never_visible_in_large_window", (0 until samples.length()).all { index ->
                                                        val frame = samples.getJSONObject(index)
                                                        frame.getDouble("arrowAlpha") <= 0.001 ||
                                                            (frame.getInt("width") == collapsedWidth && frame.getInt("height") == collapsedHeight)
                                                    })
                                                    val names = checks.keys().asSequence().toList()
                                                    complete(JSONObject().put("result", if (names.all { checks.getBoolean(it) }) "ok" else "failed")
                                                        .put("evidence", "android-pointer-layout-not-optical").put("checks", checks).put("samples", samples))
                                                })
                                            })
                                        }, 32)
                                    }, 80)
                                })
                            }, 16)
                        })
                    })
                }, 32)
            })
        })
    }

    fun hoverPanel(rootId: Int, action: String, x: Float, y: Float): Boolean {
        val root = WindowInspector.getGlobalWindowViews().singleOrNull { System.identityHashCode(it) == rootId }
            ?: return false
        if (root.getTag(R.id.window_side_panel) !is SidePanelHandle) return false
        val kind = when (action) {
            "enter" -> MotionEvent.ACTION_HOVER_ENTER
            "move" -> MotionEvent.ACTION_HOVER_MOVE
            "exit" -> MotionEvent.ACTION_HOVER_EXIT
            else -> return false
        }
        val e = rootEvent(root, SystemClock.uptimeMillis(), kind, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, x, y)
        return try { root.dispatchGenericMotionEvent(e); true } finally { e.recycle() }
    }

    /** Android pixels before system hover/clipping; deliberately not an optical/gaze capture. */
    fun capturePanel(context: Context, rootId: Int, requestId: String): JSONObject {
        val root = WindowInspector.getGlobalWindowViews().singleOrNull { System.identityHashCode(it) == rootId }
            ?: return JSONObject().put("result", "target_unavailable")
        if (root.getTag(R.id.window_side_panel) !is SidePanelHandle || root.width !in 1..1024 || root.height !in 1..1024)
            return JSONObject().put("result", "target_unavailable")
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        return try {
            root.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File(context.cacheDir, "side-panel-captures/$requestId.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            JSONObject().put("result", "ok").put("captureSource", "android-view-before-system-hover")
                .put("relativePath", file.relativeTo(java.io.File(context.applicationInfo.dataDir)).invariantSeparatorsPath)
        } finally { bitmap.recycle() }
    }

    fun pointer(rootId: Int, sourceName: String): Boolean {
        val root = WindowInspector.getGlobalWindowViews().firstOrNull { System.identityHashCode(it) == rootId } ?: return false
        if (root.getTag(R.id.window_hand_guard) !is WindowHandGuard) return false
        val (source, tool) = when (sourceName) {
            "hand" -> InputDevice.SOURCE_TOUCHSCREEN to MotionEvent.TOOL_TYPE_FINGER
            "mouse" -> InputDevice.SOURCE_MOUSE to MotionEvent.TOOL_TYPE_MOUSE
            "controller" -> InputDevice.SOURCE_GAMEPAD to MotionEvent.TOOL_TYPE_UNKNOWN
            else -> return false
        }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = rootEvent(root, start, action, source, tool, root.width / 2f, root.height / 2f)
            try { root.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        return true
    }

    fun hostPcKey(rootId: Int, vk: Int, kind: Int): Boolean {
        val root = WindowInspector.getGlobalWindowViews().firstOrNull { System.identityHashCode(it) == rootId } ?: return false
        val host = (owner(root) as? MediaPlayerActivity)?.hostKeyboard ?: return false
        return host.connection?.performPrivateCommand(PcKeyboard.ACTION, android.os.Bundle().apply {
            putInt("keyCode", vk); putInt("keyEvent", kind)
        }) == true
    }

    fun focusHostPath(windowId: String): Boolean {
        val field = WindowInspector.getGlobalWindowViews().filter { root ->
            val activity = owner(root) as? MediaPlayerActivity ?: return@filter false
            activity.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == windowId
        }.flatMap(::views).filterIsInstance<HostPcEditText>().firstOrNull() ?: return false
        return field.requestFocus()
    }
    fun closeHostKeyboard(rootId: Int): Boolean {
        val root = WindowInspector.getGlobalWindowViews().firstOrNull { System.identityHashCode(it) == rootId } ?: return false
        val host = (owner(root) as? MediaPlayerActivity)?.hostKeyboard ?: return false
        val view = host.activeView ?: host.mainView ?: return false
        view.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
        return true
    }

    fun testHostEditor(rootId: Int, complete: (JSONObject) -> Unit) {
        val root = WindowInspector.getGlobalWindowViews().firstOrNull { System.identityHashCode(it) == rootId }
        val host = root?.let(::owner)?.let { it as? MediaPlayerActivity }?.hostKeyboard
        val editor = host?.activeView as? HostPcEditText
        if (editor == null || host.connection == null) { complete(JSONObject().put("result", "editor_unavailable")); return }
        val original = editor.text.toString(); val oldStart = editor.selectionStart; val oldEnd = editor.selectionEnd
        val checks = JSONObject(); val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun send(vk: Int, kind: Int) = host.connection?.performPrivateCommand(PcKeyboard.ACTION, android.os.Bundle().apply { putInt("keyCode", vk); putInt("keyEvent", kind) }) == true
        checks.put("live_pc_connection", send(0x11, 0) && send(0x41, 0) && send(0x41, 1) && send(0x11, 1))
        handler.postDelayed({
            checks.put("ctrl_a_selects_actual_editor", editor.selectionStart == 0 && editor.selectionEnd == original.length)
            send(0x5a, 0); send(0x5a, 1)
            handler.postDelayed({
                checks.put("pc_character_reaches_actual_editor", editor.text.toString().equals("z", ignoreCase = true))
                send(0x08, 0); send(0x08, 1)
                handler.postDelayed({
                    checks.put("pc_backspace_edits_actual_editor", editor.length() == 0)
                    val old = host.connection
                    send(0x11, 0)
                    val info = android.view.inputmethod.EditorInfo()
                    val fresh = editor.onCreateInputConnection(info)
                    checks.put("native_editor_requests_pc_layout", info.inputType == PcKeyboard.INPUT_TYPE)
                    checks.put("old_private_connection_rejected", old?.performPrivateCommand(PcKeyboard.ACTION, android.os.Bundle().apply { putInt("keyCode", 0x70); putInt("keyEvent", 0) }) == false)
                    checks.put("replaced_connection_released_modifiers", ((HostPcInputConnection::class.java.getDeclaredField("pressed").apply { isAccessible = true }.get(old)) as Map<*, *>).isEmpty())
                    checks.put("new_connection_accepts_controls", fresh?.performPrivateCommand(PcKeyboard.ACTION, android.os.Bundle().apply { putInt("keyCode", 0x70); putInt("keyEvent", 0) }) == true)
                    fresh?.performPrivateCommand(PcKeyboard.ACTION, android.os.Bundle().apply { putInt("keyCode", 0x70); putInt("keyEvent", 1) })
                    editor.setText(original)
                    editor.setSelection(oldStart.coerceIn(0, original.length), oldEnd.coerceIn(0, original.length))
                    editor.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.restartInput(editor)
                    checks.put("editor_draft_restored", editor.text.toString() == original)
                    complete(JSONObject().put("result", if (checks.keys().asSequence().all { checks.getBoolean(it) }) "ok" else "failed").put("checks", checks))
                }, 100)
            }, 100)
        }, 100)
    }

    /** Keep raw screen coordinates and local window coordinates consistent after spatial window moves. */
    private fun rootEvent(root: View, time: Long, action: Int, source: Int, tool: Int,
        x: Float, y: Float, buttons: Int = 0): MotionEvent {
        val screen = IntArray(2).also(root::getLocationOnScreen)
        return event(time, action, source, tool, x + screen[0], y + screen[1], buttons).apply {
            offsetLocation(-screen[0].toFloat(), -screen[1].toFloat())
        }
    }

    private fun event(time: Long, action: Int, source: Int, tool: Int, x: Float = 20f, y: Float = 20f, buttons: Int = 0): MotionEvent {
        val props = MotionEvent.PointerProperties().apply { id = 0; toolType = tool }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        return MotionEvent.obtain(time, time + 1, action, 1, arrayOf(props), arrayOf(coords), 0, buttons, 1f, 1f, 9, 0, source, 0)
    }

    /** Exercise real Android MotionEvent and Window.Callback pairing without touching a user window. */
    fun test(): JSONObject {
        val checks = JSONObject()
        val delivered = mutableListOf<Pair<Int, Int>>()
        val target = Proxy.newProxyInstance(Window.Callback::class.java.classLoader, arrayOf(Window.Callback::class.java)) { _, method, args ->
            if (method.name == "dispatchTouchEvent" || method.name == "dispatchGenericMotionEvent") {
                val event = args!![0] as MotionEvent
                delivered.add(event.actionMasked to event.source)
                false
            } else when (method.returnType) { java.lang.Boolean.TYPE -> false; java.lang.Integer.TYPE -> 0; else -> null }
        } as Window.Callback
        val guard = WindowHandGuard(target)
        val start = SystemClock.uptimeMillis()
        fun send(time: Long, action: Int, source: Int, tool: Int): Boolean {
            val e = event(time, action, source, tool)
            return try { guard.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        val probe = event(start, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        try {
            check(HandInputPolicy.rawKind(probe, 0) != null)
            checks.put("sdk_adapter_callable", true)
        } catch (_: Throwable) { checks.put("sdk_adapter_callable", false) }
        finally { probe.recycle() }
        send(start, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        checks.put("disabled_hand_delivered", delivered.size == 1)
        send(start, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        guard.setEnabled(true)
        delivered.clear()
        send(start + 10, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        guard.setLocked(true)
        checks.put("locking_cancels_only_accepted_hand", delivered.map { it.first } == listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL))
        delivered.clear()
        send(start + 10, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        checks.put("canceled_hand_release_consumed", delivered.isEmpty())
        send(start + 20, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        guard.setLocked(false)
        send(start + 20, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        checks.put("unlock_mid_hand_stream_has_no_orphan_up", delivered.isEmpty())
        guard.setLocked(true)
        for ((name, source, tool) in listOf(
            Triple("mouse", InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE),
            Triple("touchpad", InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_FINGER),
            Triple("controller", InputDevice.SOURCE_GAMEPAD, MotionEvent.TOOL_TYPE_UNKNOWN))) {
            delivered.clear()
            val down = send(start + 30, MotionEvent.ACTION_DOWN, source, tool)
            val up = send(start + 30, MotionEvent.ACTION_UP, source, tool)
            checks.put("locked_${name}_passes_and_preserves_result", !down && !up && delivered.size == 2)
        }
        guard.setLocked(false)
        delivered.clear()
        send(start + 40, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE)
        guard.setLocked(true)
        send(start + 40, MotionEvent.ACTION_UP, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE)
        checks.put("locking_does_not_cancel_mouse_drag", delivered.map { it.first } == listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP))
        delivered.clear()
        val hand = send(start + 50, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        send(start + 50, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        checks.put("locked_hand_consumed", hand && delivered.isEmpty())
        guard.setEnabled(false)
        send(start + 60, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        send(start + 60, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER)
        checks.put("disable_unlocks_and_restores_hand", !guard.locked && delivered.size == 2)
        guard.dispose()
        val names = checks.keys().asSequence().toList()
        return JSONObject().put("result", if (names.all { checks.getBoolean(it) }) "ok" else "failed").put("checks", checks)
    }
}
