package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent

data class QuickInputEntry(val code: String = "", val text: String = "", val enabled: Boolean = true)

data class QuickInputTable(
    val listCode: String = "hh",
    val listEnabled: Boolean = true,
    val entries: List<QuickInputEntry> = listOf(QuickInputEntry()),
)

data class InputShortcuts(
    val scrollEnabled: Boolean = false,
    val up: KeyboardShortcut? = KeyboardShortcut(KeyEvent.KEYCODE_A, KeyboardShortcut.ALT),
    val down: KeyboardShortcut? = KeyboardShortcut(KeyEvent.KEYCODE_Z, KeyboardShortcut.ALT),
    val quickInputEnabled: Boolean = false,
    val prefix: KeyboardShortcut? = KeyboardShortcut(KeyEvent.KEYCODE_C, KeyboardShortcut.CTRL or KeyboardShortcut.ALT),
    val table: QuickInputTable = QuickInputTable(),
) {
    val bindings get() = listOfNotNull(up, down, prefix)
}
