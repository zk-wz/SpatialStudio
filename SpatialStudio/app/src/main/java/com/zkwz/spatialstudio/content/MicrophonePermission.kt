package com.zkwz.spatialstudio.content

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.zkwz.spatialstudio.platform.MicrophoneAccess
import com.zkwz.spatialstudio.storage.permissionActivityResults
import java.util.UUID

// A localized configuration context no longer wraps the hosting Activity.
internal val LocalPermissionRegistry = staticCompositionLocalOf<ActivityResultRegistry?> { null }

@Composable
internal fun rememberMicrophoneRequest(access: MicrophoneAccess, onReturn: () -> Unit = {}): () -> Boolean {
    val context = LocalContext.current
    val registry = LocalPermissionRegistry.current ?: remember(context) { context.permissionActivityResults() }
    val key = rememberSaveable { "microphone:${UUID.randomUUID()}" }
    val returned by rememberUpdatedState(onReturn)
    var launcher by remember { mutableStateOf<ActivityResultLauncher<String>?>(null) }
    DisposableEffect(registry, key) {
        val request = registry?.register(key, ActivityResultContracts.RequestPermission()) {
            access.refresh()
            returned()
        }
        launcher = request
        onDispose { request?.unregister() }
    }
    return request@{
        val request = launcher ?: return@request false
        try {
            request.launch(Manifest.permission.RECORD_AUDIO)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
