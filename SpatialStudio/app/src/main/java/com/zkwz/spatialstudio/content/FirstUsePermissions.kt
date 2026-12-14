package com.zkwz.spatialstudio.content

import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.storage.openFileAccessSettings
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import java.util.UUID
import kotlinx.coroutines.delay

private enum class PermissionStep { WAITING, EXPLANATION, FILES, MICROPHONE }

@Composable
internal fun FirstUsePermissions(graph: AppGraph, home: Boolean) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var step by rememberSaveable { mutableStateOf(PermissionStep.WAITING) }
    val finish = graph.onboarding::finishPermissions
    val requestMicrophone = rememberMicrophoneRequest(graph.microphone, finish)

    fun afterFiles() {
        graph.microphone.refresh()
        step = PermissionStep.MICROPHONE
        if (graph.microphone.granted.value || !requestMicrophone()) finish()
    }

    val registry = LocalPermissionRegistry.current
    val packageName = LocalContext.current.packageName
    val key = rememberSaveable { "onboarding-file-access:${UUID.randomUUID()}" }
    var launcher by remember { mutableStateOf<ActivityResultLauncher<Intent>?>(null) }
    val returned by rememberUpdatedState<() -> Unit> {
        if (step == PermissionStep.FILES) {
            graph.fileAccess.refresh()
            afterFiles()
        }
    }
    DisposableEffect(registry, key) {
        val request = registry?.register(key, ActivityResultContracts.StartActivityForResult()) { returned() }
        launcher = request
        onDispose { request?.unregister() }
    }

    fun authorize() {
        if (step != PermissionStep.EXPLANATION) return
        step = PermissionStep.FILES
        graph.fileAccess.refresh()
        if (!graph.fileAccess.snapshot.value.granted) {
            val request = launcher
            if (request == null) graph.fileAccess.requestAccess()
            else if (openFileAccessSettings(packageName) { request.launch(it) }) return
        }
        afterFiles()
    }

    if (!home || !lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return
    if (step == PermissionStep.WAITING) {
        LaunchedEffect(graph) {
            delay(1000)
            graph.fileAccess.refresh()
            graph.microphone.refresh()
            if (graph.fileAccess.snapshot.value.granted && graph.microphone.granted.value) finish()
            else step = PermissionStep.EXPLANATION
        }
    }
    if (step != PermissionStep.EXPLANATION) return
    WorkspaceAlertDialog(onDismissRequest = finish) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.onboarding_permissions_title))
            ManagementBody(stringResource(R.string.onboarding_permissions_files))
            ManagementBody(stringResource(R.string.onboarding_permissions_microphone))
            ManagementBody(stringResource(R.string.onboarding_permissions_settings))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementButton(onClick = ::authorize, tone = ManagementButtonTone.PRIMARY) {
                    ManagementControlText(stringResource(R.string.onboarding_permissions_continue))
                }
                ManagementButton(onClick = finish) {
                    ManagementControlText(stringResource(R.string.onboarding_permissions_later))
                }
            }
        }
    }
}
