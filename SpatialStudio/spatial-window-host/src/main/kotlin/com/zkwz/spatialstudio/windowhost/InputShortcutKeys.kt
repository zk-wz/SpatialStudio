package com.zkwz.spatialstudio.windowhost

import android.os.Handler
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.runtime.api.WindowId

/** The two keystrokes belong to the editor or Guest that received the prefix. */
internal class InputShortcutKeys(private val handler: Handler, private val preferences: () -> InputShortcuts) {
    private val pressed = KeyboardShortcutPresses()
    private var owner: Any? = null
    private var armed: InputShortcuts? = null
    private var first: Char? = null
    private var repeating: KeyboardShortcut? = null
    private class Preview(val target: Any, val entries: List<QuickInputEntry>)
    private var preview by mutableStateOf<Preview?>(null)
    private val hidePreview = Runnable { preview = null }
    var quickInputAllowed by mutableStateOf(false)
        private set

    fun setInputMethod(method: LinuxInputMethod) {
        quickInputAllowed = method != LinuxInputMethod.SYSTEM
        if (!quickInputAllowed) {
            // Dismissing a list alone must not interrupt a subsequent scrolling shortcut.
            if (armed != null) cancel() else dismissPreview()
        }
    }

    fun previewFor(target: Any): List<QuickInputEntry>? = preview?.takeIf { it.target == target }?.entries

    private fun dismissPreview() {
        if (preview != null) {
            handler.removeCallbacks(hidePreview)
            preview = null
        }
    }

    fun cancel(target: Any? = owner) {
        if (target != owner) return
        dismissPreview()
        owner = null
        armed = null
        first = null
        repeating = null
    }

    fun consumeExisting(event: KeyEvent) = pressed.consumeExisting(event.keyCode, event.downTime,
        event.action == KeyEvent.ACTION_UP, event.repeatCount > 0)

    fun guest(event: KeyEvent, id: WindowId, sink: LinuxSurfaceSink, held: Set<Int>, pc: Set<Int> = emptySet()): Boolean =
        handle(event, id, scroll = { delta ->
            sink.scrollByKey(id, delta, event.eventTime)
        }, paste = { text ->
            ClipboardBridge.pasteText(sink, id, text, held + pc, event.eventTime)
        })

    fun editor(event: KeyEvent, target: Any, commit: (String) -> Unit) =
        handle(event, target, scroll = null, paste = commit)

    private inline fun handle(event: KeyEvent, target: Any, noinline scroll: ((Float) -> Unit)?, paste: (String) -> Unit): Boolean {
        val settings = preferences()
        if (owner != null && (owner != target || (armed != null && armed !== settings))) cancel()
        val quickInput = quickInputAllowed && settings.quickInputEnabled
        if (!quickInput && !settings.scrollEnabled) return consumeExisting(event)
        val code = event.keyCode
        if (consumeExisting(event)) {
            if (repeating?.keyCode == code) {
                if (event.action == KeyEvent.ACTION_UP) repeating = null
                else if (event.repeatCount > 0 && settings.scrollEnabled && repeating == keyboardShortcutFromEvent(event)) {
                    settings.delta(repeating)?.let { scroll?.invoke(it) }
                }
            }
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || code in KeyboardShortcut.modifierKeys) return false
        if (quickInput && armed != null) {
            val character = when (code) {
                in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 'a' + (code - KeyEvent.KEYCODE_A)
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (code - KeyEvent.KEYCODE_0)
                in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (code - KeyEvent.KEYCODE_NUMPAD_0)
                else -> null
            }
            if (character != null || code == KeyEvent.KEYCODE_ESCAPE) {
                pressed.claim(code, event.downTime)
                val previous = first
                if (character == null) cancel()
                else if (previous == null) first = character
                else {
                    cancel()
                    val suffix = "$previous$character"
                    val table = settings.table
                    if (table.listEnabled && table.listCode.equals(suffix, ignoreCase = true)) {
                        owner = target
                        preview = Preview(target, table.entries.filter { it.code.length == 2 && it.text.isNotEmpty() })
                        handler.postDelayed(hidePreview, 3_000L)
                    } else {
                        table.entries.firstOrNull {
                            it.enabled && it.text.isNotEmpty() && it.code.equals(suffix, ignoreCase = true)
                        }?.let { paste(it.text) }
                    }
                }
                return true
            }
            cancel()
        }
        val chord = keyboardShortcutFromEvent(event) ?: return false
        if (quickInput && chord == settings.prefix) {
            pressed.claim(code, event.downTime)
            owner = target
            armed = settings
            repeating = null
            return true
        }
        if (scroll != null && settings.scrollEnabled) {
            val delta = settings.delta(chord) ?: return false
            pressed.claim(code, event.downTime)
            owner = target
            repeating = chord
            scroll(delta)
            return true
        }
        return false
    }

    private fun InputShortcuts.delta(chord: KeyboardShortcut?): Float? = when (chord) {
        null -> null
        up -> androidScrollToWayland(1f)
        down -> androidScrollToWayland(-1f)
        else -> null
    }
}
