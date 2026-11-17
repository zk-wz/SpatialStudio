package com.zkwz.spatialstudio.windowhost

enum class LinuxKeyboardMode(val wireValue: String) {
    STANDARD("standard"), HIDDEN("hidden"), FULL("full"), BUILTIN("builtin");

    val showsShortcut: Boolean get() = this != HIDDEN
    val ownsShortcut: Boolean get() = this == FULL || this == BUILTIN
}

/** The system owns Shared's normal shortcut; a Stage source owns its cursor button. */
enum class LinuxKeyboardPresentation { SYSTEM, CURSOR_BUTTON }

/** PC keyboard Windows VK namespace, never Android KeyEvent keyCodes. */
object PcKeyboard {
    const val INPUT_TYPE = 26
    const val ACTION = "keyCodeCommand"

    fun linuxScanCode(vk: Int): Int? = when (vk) {
        in 0x41..0x5a -> LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_A + vk - 0x41)
        in 0x31..0x39 -> vk - 0x31 + 2
        0x30 -> 11
        in 0x70..0x79 -> vk - 0x70 + 59
        0x7a -> 87
        0x7b -> 88
        0x08 -> 14
        0x09 -> 15
        0x0d -> 28
        0x10, 0xa0 -> 42
        0xa1 -> 54
        0x11, 0xa2 -> 29
        0xa3 -> 97
        0x12, 0xa4 -> 56
        0xa5 -> 100
        0x13 -> 119
        0x14 -> 58
        0x1b -> 1
        0x20 -> 57
        0x21 -> 104
        0x22 -> 109
        0x23 -> 107
        0x24 -> 102
        0x25 -> 105
        0x26 -> 103
        0x27 -> 106
        0x28 -> 108
        0x2c -> 99
        0x2d -> 110
        0x2e -> 111
        0x2f -> 138
        0x5b -> 125
        0x5c -> 126
        0x5d -> 139
        0x60 -> 82
        0x61 -> 79
        0x62 -> 80
        0x63 -> 81
        0x64 -> 75
        0x65 -> 76
        0x66 -> 77
        0x67 -> 71
        0x68 -> 72
        0x69 -> 73
        0x6a -> 55
        0x6b -> 78
        0x6d -> 74
        0x6e -> 83
        0x6f -> 98
        0x90 -> 69
        0x91 -> 70
        0xba -> 39
        0xbb -> 13
        0xbc -> 51
        0xbd -> 12
        0xbe -> 52
        0xbf -> 53
        0xc0 -> 41
        0xdb -> 26
        0xdc -> 43
        0xdd -> 27
        0xde -> 40
        0xe2 -> 86
        else -> null
    }
}

/** Validate the incoming protocol envelope, independently of the IME build or package. */
internal class PcKeyboardEvent(val virtualKey: Int, val down: Boolean) {
    companion object {
        fun parse(action: String?, keyCode: Any?, keyEvent: Any?): PcKeyboardEvent? {
            if (action != PcKeyboard.ACTION || keyCode !is Int || keyEvent !is Int || keyEvent !in 0..1) return null
            return PcKeyboardEvent(keyCode, keyEvent == 0)
        }
    }
}
