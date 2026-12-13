package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.sign
import java.nio.charset.StandardCharsets

/** text-input-v3 cursor/delete offsets are UTF-8 bytes, not UTF-16 units. */
fun utf8ByteLength(text: String): Int = text.toByteArray(StandardCharsets.UTF_8).size

/** Linux evdev codes (linux/input-event-codes.h) used by the compositor. */
object LinuxEvdev {
    const val BTN_LEFT = 0x110
    const val BTN_RIGHT = 0x111
    const val BTN_MIDDLE = 0x112
    const val BTN_SIDE = 0x113
    const val BTN_EXTRA = 0x114
    const val KEY_ESC = 1
    const val KEY_1 = 2
    const val KEY_MINUS = 12
    const val KEY_EQUAL = 13
    const val KEY_BACKSPACE = 14
    const val KEY_TAB = 15
    const val KEY_Q = 16
    const val KEY_ENTER = 28
    const val KEY_LEFTCTRL = 29
    const val KEY_A = 30
    const val KEY_X = 45
    const val KEY_C = 46
    const val KEY_V = 47
    const val KEY_LEFTSHIFT = 42
    const val KEY_RIGHTSHIFT = 54
    const val KEY_LEFTALT = 56
    const val KEY_SPACE = 57
    const val KEY_CAPSLOCK = 58
    const val KEY_F1 = 59
    const val KEY_RIGHTCTRL = 97
    const val KEY_RIGHTALT = 100
    const val KEY_HOME = 102
    const val KEY_UP = 103
    const val KEY_PAGEUP = 104
    const val KEY_LEFT = 105
    const val KEY_RIGHT = 106
    const val KEY_END = 107
    const val KEY_DOWN = 108
    const val KEY_PAGEDOWN = 109
    const val KEY_INSERT = 110
    const val KEY_DELETE = 111
    const val KEY_LEFTMETA = 125
    const val KEY_RIGHTMETA = 126
    const val KEY_BROWSER_BACK = 158
}

/** Android MotionEvent button masks, kept pure for local JVM routing tests. */
object AndroidPointerButtons {
    const val PRIMARY = 1
    const val SECONDARY = 2
    const val TERTIARY = 4
    const val BACK = 8
    const val FORWARD = 16
}

fun linuxPointerButton(actionButton: Int): Int? = when (actionButton) {
    AndroidPointerButtons.PRIMARY -> LinuxEvdev.BTN_LEFT
    AndroidPointerButtons.SECONDARY -> LinuxEvdev.BTN_RIGHT
    AndroidPointerButtons.TERTIARY -> LinuxEvdev.BTN_MIDDLE
    AndroidPointerButtons.BACK -> LinuxEvdev.BTN_SIDE
    AndroidPointerButtons.FORWARD -> LinuxEvdev.BTN_EXTRA
    else -> null
}

/** Android's pointer mapper synthesizes KEYCODE_BACK with scan code 0 before the mouse event. */
internal fun isPointerBackKeyAlias(source: Int, scanCode: Int): Boolean =
    scanCode == 0 && (
        source and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE ||
        source and InputDevice.SOURCE_MOUSE_RELATIVE == InputDevice.SOURCE_MOUSE_RELATIVE ||
        source and InputDevice.SOURCE_TOUCHPAD == InputDevice.SOURCE_TOUCHPAD
    )

internal fun BackInputCoordinator.consumePointerBackKey(event: KeyEvent): Boolean {
    if (event.keyCode != LinuxKeycodes.KEYCODE_BACK || !isPointerBackKeyAlias(event.source, event.scanCode)) return false
    if (event.action == KeyEvent.ACTION_UP || (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)) {
        claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())
    }
    return true
}

/**
 * Correlates deliveries from one Back input across Activities, including a
 * delayed platform callback after focus moved. Uses KeyEvent.eventTime as
 * the stable token.
 *
 * Event times and SystemClock.uptimeMillis() share Android's uptime clock.
 */
internal class BackInputCoordinator(
    private val correlationWindowMs: Long = 1_000L,
) {
    private var claimedKeyEventTimeMs: Long? = null
    private var lastObservedAtMs: Long? = null

    @Synchronized
    fun claimKeyDelivery(eventTimeMs: Long, observedAtMs: Long): Boolean {
        if (claimedKeyEventTimeMs == eventTimeMs) {
            lastObservedAtMs = observedAtMs
            return false
        }
        claimedKeyEventTimeMs = eventTimeMs
        lastObservedAtMs = observedAtMs
        return true
    }

    @Synchronized
    fun claimPlatformDelivery(nowMs: Long): Boolean {
        val last = lastObservedAtMs
        if (last != null && nowMs - last in 0L..correlationWindowMs) {
            // Keep the window open while Swan drains further callbacks from
            // the same input after focus moves to another container.
            lastObservedAtMs = nowMs
            return false
        }
        claimedKeyEventTimeMs = null
        lastObservedAtMs = nowMs
        return true
    }
}

/**
 * Map Android KeyEvent.keyCode → Linux evdev scan code when hardware
 * scanCode is missing (0). Android KEYCODE_A is 29, which is Linux
 * KEY_LEFTCTRL — never forward keyCode as scanCode.
 */
object LinuxKeycodes {
    // Android KeyEvent constants (duplicated so this stays a JVM-pure table).
    const val KEYCODE_UNKNOWN = 0
    const val KEYCODE_BACK = 4
    const val KEYCODE_0 = 7
    const val KEYCODE_A = 29
    const val KEYCODE_C = 31
    const val KEYCODE_V = 50
    const val KEYCODE_X = 52
    const val KEYCODE_Z = 54
    const val KEYCODE_COMMA = 55
    const val KEYCODE_PERIOD = 56
    const val KEYCODE_ALT_LEFT = 57
    const val KEYCODE_ALT_RIGHT = 58
    const val KEYCODE_SHIFT_LEFT = 59
    const val KEYCODE_SHIFT_RIGHT = 60
    const val KEYCODE_TAB = 61
    const val KEYCODE_SPACE = 62
    const val KEYCODE_ENTER = 66
    const val KEYCODE_DEL = 67
    const val KEYCODE_GRAVE = 68
    const val KEYCODE_MINUS = 69
    const val KEYCODE_EQUALS = 70
    const val KEYCODE_LEFT_BRACKET = 71
    const val KEYCODE_RIGHT_BRACKET = 72
    const val KEYCODE_BACKSLASH = 73
    const val KEYCODE_SEMICOLON = 74
    const val KEYCODE_APOSTROPHE = 75
    const val KEYCODE_SLASH = 76
    const val KEYCODE_PAGE_UP = 92
    const val KEYCODE_PAGE_DOWN = 93
    const val KEYCODE_ESCAPE = 111
    const val KEYCODE_FORWARD_DEL = 112
    const val KEYCODE_CTRL_LEFT = 113
    const val KEYCODE_CTRL_RIGHT = 114
    const val KEYCODE_CAPS_LOCK = 115
    const val KEYCODE_SCROLL_LOCK = 116
    const val KEYCODE_BREAK = 121
    const val KEYCODE_META_LEFT = 117
    const val KEYCODE_META_RIGHT = 118
    const val KEYCODE_SYSRQ = 120
    const val KEYCODE_MOVE_HOME = 122
    const val KEYCODE_MOVE_END = 123
    const val KEYCODE_INSERT = 124
    const val KEYCODE_F1 = 131
    const val KEYCODE_F11 = 141
    const val KEYCODE_F12 = 142
    const val KEYCODE_CUT = 277
    const val KEYCODE_COPY = 278
    const val KEYCODE_PASTE = 279
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_HOME = 3
    const val KEYCODE_VOLUME_UP = 24
    const val KEYCODE_VOLUME_DOWN = 25
    const val KEYCODE_POWER = 26
    const val KEYCODE_VOLUME_MUTE = 164

    private val LETTERS = intArrayOf(
        30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49, 24, 25,
        16, 19, 31, 20, 22, 47, 17, 45, 21, 44,
    )

    fun isSystemKey(keyCode: Int): Boolean = when (keyCode) {
        KEYCODE_BACK, KEYCODE_HOME, KEYCODE_VOLUME_UP, KEYCODE_VOLUME_DOWN,
        KEYCODE_VOLUME_MUTE, KEYCODE_POWER,
        -> true
        else -> false
    }

    fun isModifier(scan: Int): Boolean = when (scan) {
        LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_RIGHTCTRL,
        LinuxEvdev.KEY_LEFTSHIFT, LinuxEvdev.KEY_RIGHTSHIFT,
        LinuxEvdev.KEY_LEFTALT, LinuxEvdev.KEY_RIGHTALT,
        LinuxEvdev.KEY_LEFTMETA, LinuxEvdev.KEY_RIGHTMETA,
        LinuxEvdev.KEY_CAPSLOCK,
        -> true
        else -> false
    }

    fun resolve(scanCode: Int, keyCode: Int): Int {
        if (scanCode in 1..255) return scanCode
        return fromKeyCode(keyCode)
    }

    fun fromKeyCode(keyCode: Int): Int = when (keyCode) {
        in KEYCODE_A..KEYCODE_Z -> LETTERS[keyCode - KEYCODE_A]
        KEYCODE_0 -> 11
        in 8..16 -> keyCode - 6 // 1..9
        KEYCODE_ESCAPE -> LinuxEvdev.KEY_ESC
        KEYCODE_TAB -> LinuxEvdev.KEY_TAB
        KEYCODE_SPACE -> LinuxEvdev.KEY_SPACE
        KEYCODE_ENTER -> LinuxEvdev.KEY_ENTER
        KEYCODE_DEL -> LinuxEvdev.KEY_BACKSPACE
        KEYCODE_FORWARD_DEL -> LinuxEvdev.KEY_DELETE
        KEYCODE_GRAVE -> 41
        KEYCODE_MINUS -> LinuxEvdev.KEY_MINUS
        KEYCODE_EQUALS -> LinuxEvdev.KEY_EQUAL
        KEYCODE_LEFT_BRACKET -> 26
        KEYCODE_RIGHT_BRACKET -> 27
        KEYCODE_BACKSLASH -> 43
        KEYCODE_SEMICOLON -> 39
        KEYCODE_APOSTROPHE -> 40
        KEYCODE_SLASH -> 53
        KEYCODE_COMMA -> 51
        KEYCODE_PERIOD -> 52
        KEYCODE_SHIFT_LEFT -> LinuxEvdev.KEY_LEFTSHIFT
        KEYCODE_SHIFT_RIGHT -> LinuxEvdev.KEY_RIGHTSHIFT
        KEYCODE_CTRL_LEFT -> LinuxEvdev.KEY_LEFTCTRL
        KEYCODE_CTRL_RIGHT -> LinuxEvdev.KEY_RIGHTCTRL
        KEYCODE_ALT_LEFT -> LinuxEvdev.KEY_LEFTALT
        KEYCODE_ALT_RIGHT -> LinuxEvdev.KEY_RIGHTALT
        KEYCODE_META_LEFT -> LinuxEvdev.KEY_LEFTMETA
        KEYCODE_META_RIGHT -> LinuxEvdev.KEY_RIGHTMETA
        KEYCODE_CAPS_LOCK -> LinuxEvdev.KEY_CAPSLOCK
        KEYCODE_DPAD_UP -> LinuxEvdev.KEY_UP
        KEYCODE_DPAD_DOWN -> LinuxEvdev.KEY_DOWN
        KEYCODE_DPAD_LEFT -> LinuxEvdev.KEY_LEFT
        KEYCODE_DPAD_RIGHT -> LinuxEvdev.KEY_RIGHT
        KEYCODE_PAGE_UP -> LinuxEvdev.KEY_PAGEUP
        KEYCODE_PAGE_DOWN -> LinuxEvdev.KEY_PAGEDOWN
        KEYCODE_MOVE_HOME -> LinuxEvdev.KEY_HOME
        KEYCODE_MOVE_END -> LinuxEvdev.KEY_END
        KEYCODE_INSERT -> LinuxEvdev.KEY_INSERT
        KEYCODE_SYSRQ -> 99
        KEYCODE_SCROLL_LOCK -> 70
        KEYCODE_BREAK -> 119
        KEYCODE_F11 -> 87
        KEYCODE_F12 -> 88
        in KEYCODE_F1..KEYCODE_F12 -> LinuxEvdev.KEY_F1 + (keyCode - KEYCODE_F1)
        else -> 0
    }
}

/**
 * Android AXIS_VSCROLL: +up, one detent ≈ 1.0.
 * Wayland pointer axis: +down, surface distance; use an 8-unit
 * wheel policy and preserve fractional detents without a minimum-step clamp.
 */
fun androidScrollToWayland(delta: Float): Float {
    if (delta == 0f) return 0f
    return -delta * 8f
}

/** Wayland axis semantics after decoding an Android pointer event. */
enum class PointerAxisSource(val wireValue: Int) {
    WHEEL(0),
    FINGER(1),
}

data class PointerAxisDelta(
    val vertical: Float,
    val horizontal: Float,
    val source: PointerAxisSource,
)

enum class MouseWheelMode(val wireValue: String, val factor: Float) {
    WINDOWS("windows", 1f), MAC("mac", -1f);

    fun factorFor(source: PointerAxisSource): Float = if (source == PointerAxisSource.WHEEL) factor else 1f
}

/** User preference for finger scrolling; wheel detents retain their own policy. */
object TouchpadScrollSpeed {
    const val DEFAULT = 100
    const val MIN = 10
    const val MAX = 200
    const val STEP = 10
    fun isValid(percent: Int) = percent in MIN..MAX && percent % STEP == 0
}

fun PointerAxisDelta.withTouchpadSpeed(percent: Int): PointerAxisDelta {
    if (source != PointerAxisSource.FINGER) return this
    val factor = (if (TouchpadScrollSpeed.isValid(percent)) percent else TouchpadScrollSpeed.DEFAULT) / 100f
    if (factor == 1f) return this
    return copy(vertical = vertical * factor, horizontal = horizontal * factor)
}

/**
 * Prefer Android 14+'s touchpad scroll-distance axes when present. They report
 * content scroll distance in display pixels, with the same sign as Wayland.
 * Some Android devices
 * expose only the older gesture-offset axes, whose values are proportions of
 * the touchpad dimensions; scale those to the guest buffer as a fallback.
 * Gesture offsets describe finger travel and need inversion. Legacy wheel
 * axes are detents and need scale and sign conversion.
 * Keeping this policy pure makes it testable without an Android MotionEvent.
 */
fun decodePointerAxis(
    wheelVertical: Float,
    wheelHorizontal: Float,
    gestureVertical: Float,
    gestureHorizontal: Float,
    gestureOffsetVertical: Float = 0f,
    gestureOffsetHorizontal: Float = 0f,
    bufferWidth: Float = BUFFER_WIDTH,
    bufferHeight: Float = BUFFER_HEIGHT,
): PointerAxisDelta? {
    if (gestureVertical != 0f || gestureHorizontal != 0f) {
        return PointerAxisDelta(
            vertical = gestureVertical,
            horizontal = gestureHorizontal,
            source = PointerAxisSource.FINGER,
        )
    }
    if (gestureOffsetVertical != 0f || gestureOffsetHorizontal != 0f) {
        return PointerAxisDelta(
            vertical = -gestureOffsetVertical * bufferHeight,
            horizontal = -gestureOffsetHorizontal * bufferWidth,
            source = PointerAxisSource.FINGER,
        )
    }
    if (wheelVertical == 0f && wheelHorizontal == 0f) return null
    return PointerAxisDelta(
        vertical = androidScrollToWayland(wheelVertical),
        horizontal = androidScrollToWayland(wheelHorizontal),
        source = PointerAxisSource.WHEEL,
    )
}

/** Keeps a classified scroll's target fixed, including zero-axis DOWN/UP/CANCEL. */
internal class TouchpadScrollTracker {
    private data class Gesture(val deviceId: Int, val downTime: Long, val anchor: Pair<Float, Float>)
    private var gesture: Gesture? = null

    fun update(
        deviceId: Int,
        downTime: Long,
        starts: Boolean,
        ends: Boolean,
        scrollEvidence: Boolean,
        position: Pair<Float, Float>,
    ): Pair<Float, Float>? {
        if (starts) gesture = null
        val matching = gesture?.takeIf { it.deviceId == deviceId && it.downTime == downTime }
        if (scrollEvidence && matching == null) gesture = Gesture(deviceId, downTime, position)
        val active = gesture?.takeIf { it.deviceId == deviceId && it.downTime == downTime }
        if (ends && active != null) gesture = null
        return active?.anchor
    }

    fun reset() { gesture = null }
}

const val BUFFER_WIDTH = 1920f
const val BUFFER_HEIGHT = 1080f

fun toBufferCoords(
    x: Float,
    y: Float,
    viewWidth: Int,
    viewHeight: Int,
    bufferWidth: Int = BUFFER_WIDTH.toInt(),
    bufferHeight: Int = BUFFER_HEIGHT.toInt(),
): Pair<Float, Float> {
    val w = viewWidth.coerceAtLeast(1).toFloat()
    val h = viewHeight.coerceAtLeast(1).toFloat()
    val bw = bufferWidth.coerceAtLeast(1).toFloat()
    val bh = bufferHeight.coerceAtLeast(1).toFloat()
    return (x / w * bw).coerceIn(0f, bw) to (y / h * bh).coerceIn(0f, bh)
}
