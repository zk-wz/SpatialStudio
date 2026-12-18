package com.zkwz.spatialstudio.content

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.MenuItem
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.store.AppImageState
import com.zkwz.spatialstudio.files.FileRepository
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.windowhost.FileBrowserRequest
import com.zkwz.spatialstudio.windowhost.FileManagerPanel
import com.zkwz.spatialstudio.windowhost.FileManagerSubwindow
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.androidFileRepository
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppImagePicker { MENU, ANDROID, LINUX }
private val AppImageExtensions = setOf("appimage")

@Composable
internal fun HomeAppImageInstall(graph: AppGraph, active: Boolean) {
    val controller = graph.appImages
    val state by controller.state.collectAsStateWithLifecycle()
    val runtime by graph.rootfsManager.snapshot.collectAsStateWithLifecycle()
    val busy = state == AppImageState.INSTALLING
    val snackbar = LocalWorkspaceSnackbarHostState.current
    var notice by remember(active) { mutableIntStateOf(0) }
    LaunchedEffect(active, state) {
        if (!active) return@LaunchedEffect
        notice = when (state) {
            AppImageState.IDLE, AppImageState.INSTALLING -> return@LaunchedEffect
            AppImageState.INSTALLED -> R.string.management_home_appimage_installed
            AppImageState.INVALID -> R.string.management_home_appimage_invalid
            AppImageState.CONFLICT -> R.string.status_install_file_conflict
            AppImageState.FAILED -> R.string.management_home_appimage_failed
        }
        controller.dismiss()
    }
    val message = notice
    if (message != 0) LaunchedEffect(message) {
        snackbar.show(message = { Text(stringResource(message)) })
        notice = 0
    }

    // ManagementUi retains the Activity registry before installing its localized Context.
    val registry = LocalPermissionRegistry.current
    val key = rememberSaveable { "appimage:${UUID.randomUUID()}" }
    var pending by rememberSaveable { mutableStateOf(false) }
    var launcher by remember { mutableStateOf<ActivityResultLauncher<Array<String>>?>(null) }
    DisposableEffect(registry, key) {
        val request = registry?.register(key, ActivityResultContracts.OpenDocument()) { uri ->
            pending = false
            if (uri != null) controller.install(uri)
        }
        launcher = request
        onDispose { request?.unregister() }
    }

    val enabled = active && !pending && !busy && runtime.state == RootfsState.READY
    var picker by remember(enabled) { mutableStateOf<AppImagePicker?>(null) }
    Box {
        AppImageButton(enabled && picker == null, busy) {
            notice = 0
            picker = AppImagePicker.MENU
        }
        if (picker == AppImagePicker.MENU) Menu(
            onDismissRequest = { if (picker == AppImagePicker.MENU) picker = null },
            positionProvider = rememberMenuPositionProvider(HorizontalPlacement.center(), VerticalPlacement.above(8.dp)),
        ) {
            MenuItem(title = { Text(stringResource(R.string.management_home_appimage_android)) }, onClick = {
                picker = null
                pending = launchDocument(launcher)
                if (!pending) {
                    graph.fileAccess.refresh()
                    if (graph.fileAccess.snapshot.value.granted) picker = AppImagePicker.ANDROID
                    else notice = R.string.management_home_appimage_access
                }
            })
            MenuItem(title = { Text(stringResource(R.string.management_home_appimage_linux)) }, onClick = {
                picker = AppImagePicker.LINUX
            })
        }
    }
    if (enabled) AppImageFiles(graph, picker, close = { picker = null }, error = { notice = it })
}

private fun launchDocument(launcher: ActivityResultLauncher<Array<String>>?): Boolean {
    if (launcher == null) return false
    return try {
        // Providers disagree on AppImage MIME types. The controller checks the name and contents.
        launcher.launch(arrayOf("*/*"))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

@Composable
private fun AppImageFiles(graph: AppGraph, picker: AppImagePicker?, close: () -> Unit, error: (Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    val access by graph.fileAccess.snapshot.collectAsStateWithLifecycle()
    val visible = picker == AppImagePicker.ANDROID || picker == AppImagePicker.LINUX
    val scope = rememberCoroutineScope()
    LaunchedEffect(picker, access.granted) {
        if (picker == AppImagePicker.ANDROID && !access.granted) {
            close()
            error(R.string.management_home_appimage_access)
        }
    }
    FileManagerSubwindow(visible = visible, onDismiss = close, size = DpSize(460.dp, 480.dp)) {
        val repository = produceState<FileRepository?>(null, context) {
            value = readPickerFile { androidFileRepository(context) }
            if (value == null) {
                close()
                error(R.string.management_home_appimage_unreadable)
            }
        }.value ?: return@FileManagerSubwindow
        var directory by remember(repository) {
            mutableStateOf(if (picker == AppImagePicker.ANDROID) "/mnt/shared" else repository.homePath)
        }
        val open by rememberUpdatedState(visible)
        FileManagerPanel(repository, FileBrowserRequest(stringResource(R.string.management_home_appimage_choose),
            extensions = AppImageExtensions), directory = directory, navigate = { directory = it }, close = close,
            enabled = visible,
            choose = { entry ->
                if (open) {
                    close()
                    when {
                        entry.directory || !entry.name.endsWith(".appimage", ignoreCase = true) ->
                            error(R.string.management_home_appimage_invalid)
                        !access.granted && !entry.path.startsWith("${repository.homePath}/") ->
                            error(R.string.management_home_appimage_access)
                        else -> scope.launch {
                            val file = readPickerFile { repository.resolve(entry.path) }
                            if (file == null) error(R.string.management_home_appimage_unreadable)
                            else graph.appImages.install(file)
                        }
                    }
                }
            })
    }
}

private suspend fun <T> readPickerFile(read: () -> T): T? = withContext(Dispatchers.IO) {
    try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
private fun AppImageButton(enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    val colors = PicoTheme.colorScheme
    val border = colors.labelTertiary
    val ink = if (enabled) colors.labelPrimary else colors.labelSecondary
    val radius = 14.dp
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(radius))
            .background(managementContentFill()).drawWithCache {
                val stroke = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(7.dp.toPx(), 5.dp.toPx())))
                val offset = 6.dp.toPx() + stroke.width / 2
                val corner = CornerRadius(radius.toPx() - offset)
                onDrawBehind { inset(offset) { drawRoundRect(border, cornerRadius = corner, style = stroke) } }
            }
            .spatialHoverEffect(enabled = enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Icon(painterResource(R.drawable.ic_store_update), contentDescription = null,
            modifier = Modifier.size(24.dp).rotate(180f), tint = ink)
        Text(stringResource(if (busy) R.string.management_home_appimage_installing else R.string.management_home_appimage_install),
            color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
