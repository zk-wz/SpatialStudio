package com.zkwz.spatialstudio.content.store

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.content.ManagementButton
import com.zkwz.spatialstudio.content.ManagementNameDialog
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ShortcutButton(item: StoreItemSnapshot) {
    val app = LocalContext.current.applicationContext as SpatialApplication
    val installer = app.graph.shortcutInstaller
    val id = navigationShortcutKey(item)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val pending by installer.pending.collectAsStateWithLifecycle()
    var installed by remember(id) { mutableStateOf<Boolean?>(null) }
    var draft by remember(id) { mutableStateOf<TextFieldValue?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(app) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { changes++ }
        }
        app.registerReceiver(receiver, IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }, Context.RECEIVER_NOT_EXPORTED)
        onDispose { app.unregisterReceiver(receiver) }
    }
    LaunchedEffect(id, lifecycle, changes, id in pending) {
        installed = withContext(Dispatchers.IO) { installer.installed(app, id) }
    }
    ModelPresentationFrame(installed, draft, id in pending)
    ManagementButton(enabled = installed == false && id !in pending,
        onClick = { draft = TextFieldValue(item.name, TextRange(0, item.name.length)) }) {
        Text(stringResource(if (installed == true) R.string.store_pin_added else R.string.store_pin_add))
    }
    draft?.let { name ->
        ManagementNameDialog(stringResource(R.string.store_shortcut_name), name, { draft = it },
            onDismiss = { draft = null }, onSave = {
                draft = null
                installer.install(app, item, name.text.ifBlank { item.name })
            })
    }
}
