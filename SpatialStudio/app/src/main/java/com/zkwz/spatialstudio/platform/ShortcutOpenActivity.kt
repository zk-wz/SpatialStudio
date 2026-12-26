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
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.content.store.navigationShortcutItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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

/** Coalesce requests until the app center takes ownership of the launch. */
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
            navigationShortcutItems(graph.catalog.store.value).firstOrNull { it.libraryKey == id }
        }.getOrNull()
        if (item?.action != StoreAction.OPEN || item.disabledReason != null) {
            Toast.makeText(context, R.string.store_pin_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        if (item.desktopId in controller.startingApps.value) return
        controller.open(item)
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
