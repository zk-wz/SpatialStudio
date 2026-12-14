package com.zkwz.spatialstudio.platform

import android.content.Context
import android.widget.Toast
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Application-wide debug notices. A single switch hides all callers, independently of their work. */
internal class DebugPopupNotifier(private val context: Context, scope: CoroutineScope) {
    private val enabled = BuildConfig.DEBUG && SHOW_DEBUG_POPUPS
    private val pending = Channel<String>(Channel.UNLIMITED)

    init {
        if (enabled) scope.launch(Dispatchers.Main.immediate) {
            for (message in pending) {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                // Presentation alone is paced; producing stages never wait for a popup.
                delay(2200)
            }
        }
    }

    fun show(message: String, elapsedMs: Long) {
        if (enabled) pending.trySend(context.getString(R.string.debug_stage_popup, message, elapsedMs))
    }

    private companion object {
        const val SHOW_DEBUG_POPUPS = false
    }
}
