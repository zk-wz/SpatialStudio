package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class SharedKeyboardInputOverrideTest {
    @Test fun manualKeyboardTemporarilyReplacesPicoAndKeepsDirectLanguageChoices() {
        val route=SharedKeyboardInputOverride(active=true)
        assertEquals(LinuxInputMethod.BUILTIN,route.inputMethod(LinuxInputMethod.SYSTEM))
        assertEquals(LinuxInputMethod.BUILTIN,route.inputMethod(LinuxInputMethod.BUILTIN))
        assertEquals(LinuxInputMethod.ENGLISH,route.inputMethod(LinuxInputMethod.ENGLISH))
        for(mode in LinuxKeyboardMode.entries) {
            val expected=if(mode==LinuxKeyboardMode.STANDARD || mode==LinuxKeyboardMode.FULL)LinuxKeyboardMode.HIDDEN else mode
            assertEquals(expected,route.transport(mode))
            assertEquals(mode,route.copy(active=false).transport(mode))
        }
    }
    @Test fun closingRestoresSavedMethodAndRetirementClearsTemporaryLanguage() {
        val state=SharedKeyboardWindowState()
        state.show();state.attached(state.generation)
        state.selectLanguage(LinuxInputMethod.ENGLISH)
        assertEquals(LinuxInputMethod.ENGLISH,state.inputOverride.value.inputMethod(LinuxInputMethod.SYSTEM))
        state.hide()
        assertEquals(LinuxInputMethod.SYSTEM,state.inputOverride.value.inputMethod(LinuxInputMethod.SYSTEM))
        state.detached(state.generation)
        state.show()
        assertEquals(LinuxInputMethod.BUILTIN,state.inputOverride.value.inputMethod(LinuxInputMethod.SYSTEM))
    }
    @Test fun picoInputIsAvailableOnlyWithDefaultOrPhysicalKeyboard() {
        for(mode in LinuxKeyboardMode.entries) {
            assertEquals(mode==LinuxKeyboardMode.STANDARD || mode==LinuxKeyboardMode.HIDDEN,
                InputMethodSettings.isAllowed(mode,LinuxInputMethod.SYSTEM))
        }
    }
}
