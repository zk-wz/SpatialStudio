package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import com.zkwz.spatialstudio.R
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster

@Composable
internal fun ManagementNameDialog(title: String, name: TextFieldValue, onChange: (TextFieldValue) -> Unit,
    onDismiss: () -> Unit, onSave: () -> Unit, label: String? = null) {
    val colors = if (workspaceUsesRaster()) {
        val palette = workspaceComponentColors()
        TextFieldDefaults.textFieldColors(textColor = palette.labelPrimary,
            backgroundColor = palette.fillTertiary, focusedColor = palette.fillSecondary,
            placeholderColor = palette.labelQuaternary, errorColor = palette.error)
    } else TextFieldDefaults.textFieldColors()
    ManagementPrompt(title, onDismiss, confirmLabel = stringResource(R.string.management_confirm), onConfirm = onSave) {
        label?.let { ManagementBody(it) }
        TextField(value = name, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
            singleLine = true, clearable = false, textStyle = ManagementTypography.Body, colors = colors)
    }
}
