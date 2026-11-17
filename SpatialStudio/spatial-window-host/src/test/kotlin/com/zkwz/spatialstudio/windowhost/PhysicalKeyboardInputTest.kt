package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class PhysicalKeyboardInputTest {
    private fun press(action: Int=KeyEvent.ACTION_DOWN,code: Int=KeyEvent.KEYCODE_A,
        source: Int=InputDevice.SOURCE_KEYBOARD,virtual: Boolean?=false,flags: Int=0)=
        physicalKeyboardPress(action,code,source,virtual,flags)

    @Test fun realLettersAndChordModifiersTakeOverFromTheVirtualKeyboard() {
        for(code in listOf(KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_SPACE,KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_SHIFT_RIGHT))assertTrue(press(code=code))
        assertTrue(press(source=InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD))
    }
    @Test fun virtualKeysNeverDismissTheirOwnKeyboardEvenOnHardwareLikeSources() {
        assertFalse(press(virtual=true))
        assertFalse(press(flags=KeyEvent.FLAG_SOFT_KEYBOARD))
        assertFalse(press(virtual=null))
        assertFalse(press(source=InputDevice.SOURCE_MOUSE))
    }
    @Test fun releasesAndPlatformButtonsDoNotSwitchInputDevice() {
        assertFalse(press(action=KeyEvent.ACTION_UP))
        assertFalse(press(action=KeyEvent.ACTION_MULTIPLE))
        for(code in listOf(KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_HOME,KeyEvent.KEYCODE_POWER))assertFalse(press(code=code))
    }
}
