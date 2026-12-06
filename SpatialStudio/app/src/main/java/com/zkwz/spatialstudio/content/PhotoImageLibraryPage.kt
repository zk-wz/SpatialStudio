package com.zkwz.spatialstudio.content

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.zkwz.spatialstudio.content.environments.PhotoImageFormats
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration
import kotlinx.coroutines.launch
import com.zkwz.spatialstudio.windowhost.FileBrowserRequest
import com.zkwz.spatialstudio.windowhost.FileManagerPanel
import com.zkwz.spatialstudio.windowhost.FileManagerSubwindow
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.R
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentState
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoCapability
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoCapabilityStage
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoKind
import com.zkwz.spatialstudio.windowhost.androidFileRepository
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

internal enum class PhotoQualityPreset(val longEdge: Int, val label: Int) {
    FAST(518, R.string.photo_quality_fast),
    BALANCED(896, R.string.photo_quality_balanced),
    FINE(1120, R.string.photo_quality_fine),
}

@Composable
internal fun PhotoImageLibraryPage(environments: WorkspaceEnvironmentSource, state: WorkspaceEnvironmentState,
    kind: WorkspacePhotoKind, longEdge: Int, setLongEdge: (Int) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val snackbar = LocalWorkspaceSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val isPanorama = kind == WorkspacePhotoKind.PANORAMA
    val addHint = stringResource(if (isPanorama) R.string.panorama_library_add_hint else R.string.photo_library_add_hint)
    val unsupported = stringResource(R.string.photo_library_unsupported)
    val repository = remember(context) { androidFileRepository(context) }
    var browse by remember { mutableStateOf(false) }
    var deleteMode by remember { mutableStateOf(false) }
    var directory by remember { mutableStateOf("/mnt/shared/DCIM") }
    val busy = state.pendingId != null || state.stage == "Saving"
    val capability = if (isPanorama) null else environments.photoCapability.collectAsStateWithLifecycle().value
    val canInteract = !busy && (capability == null || capability.stage == WorkspacePhotoCapabilityStage.READY)
    val scroll = rememberScrollState()
    ModelPresentationFrame(state.photoImages, state.photoLibraryReady, state.pendingId, longEdge, browse, directory, deleteMode, capability)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkspaceIconButton(onClick = onBack, modifier = Modifier.size(42.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Transparent,
                    contentColor = workspaceComponentColors().labelPrimary)) {
                Icon(painterResource(com.zkwz.spatialstudio.R.drawable.management_back), stringResource(R.string.photo_library_back), modifier = Modifier.size(20.dp))
            }
            ManagementPageHeading(stringResource(if (isPanorama) R.string.environment_add_panorama else R.string.environment_generate_panorama))
        }
        if (capability != null) PhotoCapabilityStatus(capability, environments::acquirePhotoCapability)
        Column(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (isPanorama) {
                ManagementBody(stringResource(R.string.panorama_library_description))
            } else {
                ManagementBody(stringResource(R.string.photo_library_description))
                ManagementSectionHeading(stringResource(R.string.photo_quality_selection))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in PhotoQualityPreset.entries) {
                        val size = preset.longEdge; val label = preset.label
                        ManagementButton(onClick = { setLongEdge(size) }, modifier = Modifier.weight(1f), enabled = canInteract,
                            tone = if (longEdge == size) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY) {
                            ManagementControlText(stringResource(label))
                        }
                    }
                }
            }
            ManagementSectionHeading(stringResource(R.string.photo_library_title))
            if (!state.photoLibraryReady) ManagementBody(stringResource(R.string.photo_library_loading))
            EnvironmentCardGrid(buildList {
                for (image in state.photoImages.filter { it.kind == kind }) {
                    val builtIn = image.builtInIndex != null
                    val title = image.builtInIndex?.let { stringResource(R.string.photo_library_sample, it) } ?: image.name
                    add(EnvironmentCard(title, previewFile = image.file, enabled = canInteract && (!deleteMode || !builtIn),
                        deletion = deleteMode && !builtIn, nonDeletable = deleteMode && builtIn,
                        onClick = {
                            if (deleteMode) environments.deletePhotoImage(image.id)
                            else { environments.generatePhoto(image, longEdge); onBack() }
                        }))
                }
                add(EnvironmentCard(stringResource(R.string.photo_library_add), actionIcon = R.drawable.ic_environment_photo_add, enabled = state.photoLibraryReady && canInteract && !deleteMode,
                    onClick = {
                        scope.launch { snackbar.show(addHint, duration = WorkspaceSnackbarDuration.custom(7000)) }
                        browse = true
                    }))
                add(deleteModeCard(R.string.photo_library_delete, deleteMode, enabled = state.photoLibraryReady && canInteract) { deleteMode = !deleteMode })
            })
        }
    }
    FileManagerSubwindow(visible = browse, onDismiss = { browse = false }, size = DpSize(460.dp, 480.dp)) {
        FileManagerPanel(repository, FileBrowserRequest(stringResource(R.string.photo_library_choose), extensions = PhotoImageFormats.extensions),
            directory = directory, navigate = { directory = it }, choose = { entry ->
                val file = repository.resolve(entry.path)
                if (PhotoImageFormats.accepts(file.name)) {
                    browse = false
                    environments.importPhotoImage(file, kind)
                } else {
                    scope.launch { snackbar.show(unsupported, duration = WorkspaceSnackbarDuration.custom(3500)) }
                }
            }, close = { browse = false })
    }
}

@Composable
private fun PhotoCapabilityStatus(capability: WorkspacePhotoCapability, acquire: () -> Unit) {
    when (capability.stage) {
        WorkspacePhotoCapabilityStage.READY -> Unit
        WorkspacePhotoCapabilityStage.CHECKING -> ManagementBody(stringResource(R.string.photo_capability_checking))
        WorkspacePhotoCapabilityStage.REQUIRED, WorkspacePhotoCapabilityStage.FAILED -> {
            val failed = capability.stage == WorkspacePhotoCapabilityStage.FAILED
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val message = if (failed) stringResource(R.string.photo_capability_failed) else
                    stringResource(R.string.photo_capability_required, Formatter.formatShortFileSize(LocalContext.current, capability.downloadBytes))
                Column(Modifier.weight(1f)) { ManagementBody(message) }
                ManagementButton(onClick = acquire, tone = ManagementButtonTone.PRIMARY) {
                    ManagementControlText(stringResource(if (failed) R.string.photo_capability_retry else R.string.photo_capability_acquire))
                }
            }
        }
        WorkspacePhotoCapabilityStage.DOWNLOADING, WorkspacePhotoCapabilityStage.INSTALLING -> {
            val installing = capability.stage == WorkspacePhotoCapabilityStage.INSTALLING
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ManagementBody(if (installing) stringResource(R.string.photo_capability_installing) else
                    stringResource(R.string.photo_capability_downloading, capability.percent))
                LinearProgressIndicator(progress = { if (installing) 1f else capability.percent / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
