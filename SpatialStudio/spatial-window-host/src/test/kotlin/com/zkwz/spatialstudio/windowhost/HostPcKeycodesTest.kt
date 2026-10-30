package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class HostPcKeycodesTest {
    @Test fun nativeFunctionAndEditingKeysUseAndroidNamespace() {
        assertEquals(131, HostPcKeycodes.androidKeyCode(0x70))
        assertEquals(141, HostPcKeycodes.androidKeyCode(0x7a))
        assertEquals(142, HostPcKeycodes.androidKeyCode(0x7b))
        assertEquals(112, HostPcKeycodes.androidKeyCode(0x2e))
        assertEquals(67, HostPcKeycodes.androidKeyCode(0x08))
        assertEquals(21, HostPcKeycodes.androidKeyCode(0x25))
        assertEquals(113, HostPcKeycodes.androidKeyCode(0x11))
        assertEquals(114, HostPcKeycodes.androidKeyCode(0xa3))
        assertEquals(29, HostPcKeycodes.androidKeyCode(0x41))
        assertEquals(154, HostPcKeycodes.androidKeyCode(0x6f))
        assertNull(HostPcKeycodes.androidKeyCode(-1))
    }
}
