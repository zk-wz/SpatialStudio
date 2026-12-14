package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

@Composable
fun PassthroughRegionStatus(state: PassthroughRegionControlState) {
    if(state.handPermissionDenied)Text(stringResource(R.string.model_environment_hand_permission_required),
        style=PicoTheme.typography.bodySmall,color=workspaceComponentColors().labelPrimary)
    else if (state.drawing && !state.placing) Text(stringResource(R.string.model_environment_passthrough_draw_hint),
        style = PicoTheme.typography.bodySmall, color = workspaceComponentColors().labelPrimary)
}
