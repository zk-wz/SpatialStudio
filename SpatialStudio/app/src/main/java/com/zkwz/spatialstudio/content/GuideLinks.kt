package com.zkwz.spatialstudio.content

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration
import com.zkwz.spatialstudio.windowhost.WorkspaceToolbarIconButton
import kotlinx.coroutines.launch

internal const val OFFICIAL_WEBSITE_URL = "https://spatialstudio.v50to.cc"
internal const val VIDEO_OVERVIEW_URL = "https://www.bilibili.com/video/BV1g2UfzdEeZ"

@Composable
internal fun HomeGuideLinks() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_home_guide))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(managementContentFill()).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            GuideLink(stringResource(R.string.management_home_website), OFFICIAL_WEBSITE_URL)
            GuideLink(stringResource(R.string.management_home_video), VIDEO_OVERVIEW_URL)
        }
    }
}

@Composable
private fun GuideLink(label: String, url: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementBody(label)
        Text(url, modifier = Modifier.weight(1f), style = managementTitleStyle(ManagementTypography.Body))
        CopyAddressButton(label, url, showFeedback = false)
    }
}

@Composable
internal fun CopyAddressButton(label: String, address: String, showFeedback: Boolean = true) {
    val context = LocalContext.current
    val snackbar = LocalWorkspaceSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.management_contact_copied)
    WorkspaceToolbarIconButton(
        painter = painterResource(com.zkwz.spatialstudio.windowhost.R.drawable.ic_translation_copy),
        contentDescription = stringResource(R.string.management_copy_address, label),
        onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, address))
            if (showFeedback) scope.launch { snackbar.show(copied, duration = WorkspaceSnackbarDuration.custom(1500)) }
        },
    )
}
