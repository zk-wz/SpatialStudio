package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.zkwz.spatialstudio.R
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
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
    WorkspaceAlertDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(title)
            label?.let { ManagementBody(it) }
            TextField(value = name, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
                singleLine = true, clearable = false, textStyle = ManagementTypography.Body, colors = colors)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ManagementButton(onClick = onDismiss, modifier = Modifier.padding(end = 12.dp)) {
                    ManagementControlText(stringResource(R.string.management_cancel))
                }
                ManagementButton(onClick = onSave, tone = ManagementButtonTone.PRIMARY) {
                    ManagementControlText(stringResource(R.string.management_confirm))
                }
            }
        }
    }
}
