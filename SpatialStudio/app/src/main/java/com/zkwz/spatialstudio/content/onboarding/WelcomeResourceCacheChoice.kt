package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.resourcecache.ResourceCacheController
import com.zkwz.spatialstudio.resourcecache.ResourceCacheState

@Composable
internal fun WelcomeResourceCacheChoice(controller: ResourceCacheController, state: ResourceCacheState) {
    if (!state.fileAccessGranted) {
        Button(onClick = controller::requestFileAccess) { Text(stringResource(R.string.management_file_access)) }
    }
}
