package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class PcKeyboardTest {
    @Test fun pcCodesDoNotUseAndroidNamespace() {
        assertEquals(LinuxEvdev.KEY_F1, PcKeyboard.linuxScanCode(112))
        assertEquals(LinuxEvdev.KEY_DELETE, LinuxKeycodes.fromKeyCode(112))
        assertEquals(LinuxEvdev.KEY_A, PcKeyboard.linuxScanCode(65))
        assertEquals(LinuxEvdev.KEY_LEFTCTRL, PcKeyboard.linuxScanCode(17))
        assertEquals(LinuxEvdev.KEY_LEFTCTRL, PcKeyboard.linuxScanCode(162))
        assertEquals(LinuxEvdev.KEY_RIGHTCTRL, PcKeyboard.linuxScanCode(163))
        assertEquals(LinuxEvdev.KEY_LEFTMETA, PcKeyboard.linuxScanCode(91))
        assertEquals(LinuxEvdev.KEY_RIGHTMETA, PcKeyboard.linuxScanCode(92))
    }

    @Test fun navigationFunctionNumpadAndPunctuationAreDistinct() {
        val expected = mapOf(27 to 1, 9 to 15, 13 to 28, 32 to 57, 33 to 104, 34 to 109,
            35 to 107, 36 to 102, 37 to 105, 38 to 103, 39 to 106, 40 to 108,
            44 to 99, 45 to 110, 46 to 111, 96 to 82, 97 to 79, 105 to 73,
            106 to 55, 107 to 78, 109 to 74, 110 to 83, 111 to 98,
            122 to 87, 123 to 88, 144 to 69, 145 to 70,
            186 to 39, 187 to 13, 188 to 51, 189 to 12, 190 to 52,
            191 to 53, 192 to 41, 219 to 26, 220 to 43, 221 to 27, 222 to 40)
        expected.forEach { (code, scan) -> assertEquals("VK $code", scan, PcKeyboard.linuxScanCode(code)) }
        assertEquals(11, PcKeyboard.linuxScanCode(48))
        assertEquals(2, PcKeyboard.linuxScanCode(49))
        assertEquals(10, PcKeyboard.linuxScanCode(57))
        assertEquals(44, PcKeyboard.linuxScanCode(90))
    }

    @Test fun unrecognizedKeysCannotBecomeLettersOrSystemBack() {
        for (code in listOf(-1, 0, 4, 255, 256, Int.MAX_VALUE)) assertNull(PcKeyboard.linuxScanCode(code))
    }
    @Test fun privateEnvelopeRequiresExactActionAndIntegerFields() {
        for ((code, event) in listOf(null to 0, 112L to 0, "112" to 0, 112 to null, 112 to 0L, 112 to "0", 112 to -1, 112 to 2)) {
            assertNull(PcKeyboardEvent.parse(PcKeyboard.ACTION, code, event))
        }
        assertNull(PcKeyboardEvent.parse(null, 112, 0))
        assertNull(PcKeyboardEvent.parse("other", 112, 0))
        assertTrue(checkNotNull(PcKeyboardEvent.parse(PcKeyboard.ACTION, 112, 0)).down)
        assertFalse(checkNotNull(PcKeyboardEvent.parse(PcKeyboard.ACTION, 112, 1)).down)
    }

}
