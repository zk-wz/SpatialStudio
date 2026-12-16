package com.zkwz.spatialstudio.platform

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.BackendPolicy
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.content.store.StoreLaunchResult
import com.zkwz.spatialstudio.content.store.navigationShortcutItems
import com.zkwz.spatialstudio.content.store.navigationShortcutKey
import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** No window of its own. Only an installed catalog entry can be opened. */
class ShortcutOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val opens = (application as SpatialApplication).graph.shortcutOpens
        val id = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
        if (id != null && savedInstanceState == null && opens.enqueue(id)) {
            val launcher = ComponentName(this, LaunchActivity::class.java)
            val stage = ComponentName(this, com.zkwz.spatialstudio.windowhost.ImmersiveWorkspaceActivity::class.java)
            val tasks = getSystemService(ActivityManager::class.java).appTasks
            val existing = tasks.firstOrNull { it.taskInfo?.baseActivity == stage }
                ?: tasks.firstOrNull { it.taskInfo?.baseActivity == launcher }
            val resumed = existing != null && runCatching { existing.moveToFront() }.isSuccess
            if (!resumed) startActivity(Intent.makeMainActivity(launcher)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}

/** Main-thread ownership spans the handoff from a cold start through the first window. */
internal class ShortcutOpens(private val graph: AppGraph) {
    private val queued = linkedSetOf<String>()
    private val requests = Channel<String>(Channel.UNLIMITED)
    private var consumers = 0
    private var bringingForward = false

    fun enqueue(id: String): Boolean {
        if (!queued.add(id)) return false
        requests.trySend(id)
        if (consumers != 0 || bringingForward) return false
        bringingForward = true
        return true
    }

    suspend fun consume(context: Context) {
        bringingForward = false
        consumers++
        try {
            for (id in requests) graph.appScope.launch(Dispatchers.Main.immediate) {
                try {
                    open(context, id)
                } finally {
                    queued.remove(id)
                }
            }
        } finally {
            consumers--
        }
    }

    private suspend fun open(context: Context, id: String) {
        val controller = graph.storeController
        val item = runCatching {
            controller.refreshCatalogNow()
            navigationShortcutItems(graph.catalog.store.value).firstOrNull { navigationShortcutKey(it) == id }
        }.getOrNull()
        if (item?.action != StoreAction.OPEN || item.disabledReason != null) {
            Toast.makeText(context, R.string.store_pin_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val windows = graph.windowHost.registry.windows
        val window = windows.value.values.lastOrNull { matches(it, item) }
        if (window != null) {
            if (window.state == WindowState.OPEN) controller.showWindow(window.windowId)
            return
        }
        if (item.desktopId in controller.startingApps.value) return
        val result = controller.open(item).await()
        // A successful process launch can precede the first Wayland surface.
        val running = (result as? StoreLaunchResult.Command)?.outcome as? LaunchOutcome.TimedOut ?: return
        combine(windows, graph.supervisor.guests) { current, guests ->
            guests.none { it.launchId == running.launchId } || current.values.any { matches(it, item) }
        }.first { it }
    }

    private fun matches(window: WindowRecord, item: StoreItemSnapshot): Boolean {
        if (window.parkedInFull) return false
        if (window.state != WindowState.OPEN && window.state != WindowState.OPENING) return false
        return when (window.contentSource) {
            WindowContentSource.HOST_FILES -> item.backend == BackendPolicy.HOST_FILES
            WindowContentSource.HOST_MEDIA -> item.backend == BackendPolicy.HOST_MEDIA
            WindowContentSource.HOST_TRANSLATION -> item.backend == BackendPolicy.HOST_TRANSLATION
            WindowContentSource.LINUX -> {
                val id = window.appId?.removeSuffix(".desktop")
                val process = graph.supervisor.guests.value.firstOrNull { it.guestPid == window.peerPid }
                val launch = process?.let { graph.launcher.applicationNames.value[it.launchId] }
                id == item.desktopId.removeSuffix(".desktop") || id == item.appId || launch?.appId == item.appId
            }
            else -> false
        }
    }
}

@Composable
internal fun HandleShortcutOpens(graph: AppGraph) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current.applicationContext
    LaunchedEffect(graph, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            graph.shortcutOpens.consume(context)
        }
    }
}
