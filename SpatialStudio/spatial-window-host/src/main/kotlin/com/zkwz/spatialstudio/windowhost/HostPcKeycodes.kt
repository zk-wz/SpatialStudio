package com.zkwz.spatialstudio.windowhost

/** Windows VK -> Android namespace for native host controls; Linux retains its own evdev mapping. */
internal object HostPcKeycodes {
    private val byScan = (1..288).map { it to LinuxKeycodes.fromKeyCode(it) }.filter { it.second > 0 }.associate { it.second to it.first }
    fun androidKeyCode(vk: Int): Int? = when (vk) {
        in 0x70..0x7b -> 131 + vk - 0x70
        in 0x60..0x69 -> 144 + vk - 0x60
        0x6a -> 155
        0x6b -> 157
        0x6d -> 156
        0x6e -> 158
        0x6f -> 154
        0x13 -> 121
        0x2f -> 259
        0x5d -> 82
        0x90 -> 143
        0x91 -> 116
        0xe2 -> 73
        else -> PcKeyboard.linuxScanCode(vk)?.let(byScan::get)
    }
}
