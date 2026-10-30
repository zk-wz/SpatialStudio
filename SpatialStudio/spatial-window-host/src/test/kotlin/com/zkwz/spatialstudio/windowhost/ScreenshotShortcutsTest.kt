package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ScreenshotShortcutsTest {
    @Test fun managementRejectsDefaultAndCustomCaptureButKeepsPinCommands() {
        val prefs = ScreenshotPreferences()
        assertNull(prefs.action(131, 0, allowCapture = false))
        assertEquals(ScreenshotShortcutAction.CAPTURE,prefs.action(131, 0))
        val custom = prefs.copy(capture = ScreenshotShortcut(132))
        assertNull(custom.action(132, 0, allowCapture = false))
        assertEquals(ScreenshotShortcutAction.PIN,custom.action(133, 0, allowCapture = false))
        assertEquals(ScreenshotShortcutAction.CLOSE_ALL,custom.action(133, 1, allowCapture = false))
    }

    @Test fun shortcutReleaseAcrossWindowsIsConsumedAndLostReleaseDoesNotMakeNextPressSticky() {
        val shared = ScreenshotShortcutPresses()
        shared.claim(133,100)
        assertTrue(shared.consumeExisting(133,100,false,true))
        assertTrue(shared.consumeExisting(133,100,true,false))
        assertFalse(shared.consumeExisting(133,200,true,false))
        shared.claim(133,300)
        assertFalse(shared.consumeExisting(133,400,false,false))
        shared.claim(133,400)
        assertTrue(shared.consumeExisting(133,400,true,false))
    }

    @Test fun exactModifiersKeepPinAndCloseAllIndependent() {
        val prefs = ScreenshotPreferences()
        assertEquals(ScreenshotShortcutAction.CAPTURE, prefs.action(131, 0))
        assertEquals(ScreenshotShortcutAction.PIN, prefs.action(133, 0))
        assertEquals(ScreenshotShortcutAction.CLOSE_ALL, prefs.action(133, ScreenshotShortcut.SHIFT))
        assertNull(prefs.action(133, ScreenshotShortcut.CTRL))
        assertNull(prefs.copy(enabled = false).action(131, 0))
    }
    @Test fun clearedAndReboundBindingsDoNotKeepHiddenDefaults() {
        val changed = ScreenshotPreferences().withShortcut(ScreenshotShortcutAction.CAPTURE, ScreenshotShortcut(29, 6))
            .withShortcut(ScreenshotShortcutAction.PIN, null)
        assertNull(changed.action(131,0)); assertNull(changed.action(133,0))
        assertEquals(ScreenshotShortcutAction.CAPTURE, changed.action(29,6))
        assertTrue(changed.copy(closeAll = changed.capture).hasConflicts())
        assertFalse(changed.hasConflicts())
    }
    @Test fun invalidWireBindingsCannotClaimSystemOrModifierKeys() {
        for (text in listOf("", "131", "131:16", "-1:0", "9999:0", "113:0", "3:0", "4:0", "131:0:0")) assertNull(text, ScreenshotShortcut.parse(text))
        assertEquals(ScreenshotShortcut(133,1),ScreenshotShortcut.parse("133:1"))
    }
}
