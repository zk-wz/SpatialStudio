package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.windows.rememberSpatialPopupPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import com.zkwz.spatialstudio.translation.TranslationLanguage

/** Call inside the button's Box: right edges align and the menu opens just below that button. */
@Composable
fun TranslationLanguageDropdown(visible: Boolean, source: Boolean, onDismiss: () -> Unit, onSelect: (TranslationLanguage) -> Unit) {
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    FileManagerMenu(onDismissRequest = onDismiss, visible = visible, width = 200.dp, height = 320.dp,
        position = rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.alignEnd(),
            verticalPlacement = VerticalPlacement.below(offset = 4.dp))) {
        TranslationLanguage.entries.forEach { language ->
            val title = if (language == TranslationLanguage.AUTO && !source)
                if (chinese) "自动选择" else "Automatic" else language.displayName(chinese)
            FileMenuRow(title) { onSelect(language); onDismiss() }
        }
    }
}
