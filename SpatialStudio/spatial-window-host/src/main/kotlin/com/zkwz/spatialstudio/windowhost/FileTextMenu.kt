package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

internal data class FileTextMenuRequest(val point: IntOffset, val actions: List<FileContextAction>)

/** Text selection and file actions share the same foreground menu, rows and dismissal behavior. */
@Composable
internal fun FileTextMenus(english: Boolean, content: @Composable ((FileTextMenuRequest) -> Unit) -> Unit) {
    var request by remember { mutableStateOf<FileTextMenuRequest?>(null) }
    var previous by remember { mutableStateOf<FileTextMenuRequest?>(null) }
    val toolbar = remember(english) { object : TextToolbar {
        override val status get() = if (request == null) TextToolbarStatus.Hidden else TextToolbarStatus.Shown
        override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?,
            onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
            val actions = buildList {
                add(FileContextAction(if (english) "Cut" else "剪切", onCutRequested != null) { onCutRequested?.invoke() })
                add(FileContextAction(if (english) "Copy" else "复制", onCopyRequested != null) { onCopyRequested?.invoke() })
                add(FileContextAction(if (english) "Paste" else "粘贴", onPasteRequested != null) { onPasteRequested?.invoke() })
                add(FileContextAction(if (english) "Select all" else "全选", onSelectAllRequested != null) { onSelectAllRequested?.invoke() })
            }
            request = FileTextMenuRequest(IntOffset(rect.left.roundToInt(), rect.bottom.roundToInt()), actions).takeIf { actions.isNotEmpty() }
        }
        override fun hide() { request = null }
    } }
    SideEffect { if (request != null) previous = request }
    CompositionLocalProvider(LocalTextToolbar provides toolbar) { content { request = it.takeIf { it.actions.isNotEmpty() } } }
    (request ?: previous)?.let { menu ->
        FileManagerMenu(visible = request != null, focusable = false, onDismissRequest = { request = null }, position = FileMenuPointPosition(menu.point)) {
            menu.actions.forEach { action -> FileMenuRow(action.label, enabled = action.enabled) { request = null; action.perform() } }
        }
    }
}
