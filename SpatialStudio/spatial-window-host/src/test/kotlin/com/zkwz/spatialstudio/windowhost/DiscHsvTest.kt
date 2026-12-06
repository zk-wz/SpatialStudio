package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscHsvTest {
    @Test fun openingLegacyStopsDoesNotQuantizeChannelsOrLoseAlpha() {
        for (packed in intArrayOf(0x002f2f30, 0x81547492.toInt(), 0xffd8a3a4.toInt(),
            0xff6d6d6d.toInt(), 0x99000000.toInt(), 0xff609c52.toInt())) {
            assertEquals(packed, DiscHsv.fromArgb(packed).argb)
        }
    }

    @Test fun changingHueWhileGrayAndSaturationWhileBlackControlsTheRestoredColor() {
        val gray = DiscHsv.fromArgb(0x60808080)
        val cyan = gray.copy(hue = 180f)
        assertEquals(gray.argb, cyan.argb)
        val dark = cyan.copy(value = 0f, saturation = .5f)
        assertEquals(0x60000000, dark.argb)
        assertEquals(0x6066cccc, dark.copy(value = .8f).argb)
    }
}
