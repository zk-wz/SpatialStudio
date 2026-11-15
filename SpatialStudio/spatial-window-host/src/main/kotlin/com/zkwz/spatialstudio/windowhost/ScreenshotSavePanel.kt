package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.PicoTheme

/** Only PNG naming/replacement belongs to screenshots; browsing and spatial presentation are shared. */
@Composable
internal fun ScreenshotSavePanel(save: ScreenshotSave, owner: com.zkwz.spatialstudio.runtime.api.WindowId? = null) {
    CompositionLocalProvider(LocalHostEditorWindow provides (owner?:LocalHostEditorWindow.current)) {
    val english = LocalConfiguration.current.locales[0].language != "zh"
    fun label(zh: String, en: String) = if (english) en else zh
    var writable by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val position = save.anchor?.let { FileManagerPopupPosition(it, gapPx = with(density) { 8.dp.roundToPx() }, extendRight = true) }
    FileManagerSubwindow(onDismiss = save::cancel, onAttach = save::attach, onDetach = save::detach, visible = save.open, position = position) {
        FileManagerPanel(save.browser.repository, FileBrowserRequest(label("保存图片", "Save image"), FileBrowserMode.SAVE, setOf("png")),
            directory = save.directory, navigate = save::navigate, choose = { save.filename = it.name }, close = save::cancel,
            modifier = Modifier.onPreviewKeyEvent { save.key(it.nativeKeyEvent) },
            enabled = save.open, writableChanged = { writable = it; save.canConfirm = it && save.filename.isNotBlank() },
            buttonModifier = { saveButton(save, it) }) {
            if (save.error) Text(label("无法保存：请检查目录和文件名", "Unable to save. Check the folder and filename."), color = workspaceComponentColors().error, fontSize = 13.sp)
            if (save.replacement != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label("同名文件已存在，是否替换？", "A file with this name exists. Replace it?"), Modifier.weight(1f), fontSize = 14.sp)
                FileButton({ save.confirm(true) }, saveButton(save, "replace")) { Text(label("替换", "Replace")) }
                FileButton({ save.replacement = null }) { Text(label("返回", "Back")) }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label("文件名", "Filename"), fontSize = 14.sp)
                FileTextField(save.filename, { save.filename = it; save.error = false; save.replacement = null }, Modifier.weight(1f),
                    "screenshot-save-name", onSubmit = { save.confirm() })
                FileButton({ save.confirm() }, saveButton(save, "confirm"), enabled = writable && save.filename.isNotBlank()) { Text(label("保存", "Save")) }
            }
        }
    }
    }
}

private fun saveButton(save: ScreenshotSave, key: String): Modifier = Modifier.onGloballyPositioned { coordinates ->
    val box = coordinates.boundsInWindow()
    save.buttonBounds[key] = android.graphics.Rect(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
}
