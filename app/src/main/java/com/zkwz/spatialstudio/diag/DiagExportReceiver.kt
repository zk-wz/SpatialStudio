package com.zkwz.spatialstudio.diag

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Diagnostic export driver for the smoke pipeline. Writes the same zip
 * (DiagnosticExport.saveToDownloads) as the UI button, into
 * /sdcard/Download. The DEBUG guard keeps release broadcasts a no-op
 * (product feature stays reachable through the UI).
 */
class DiagExportReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_EXPORT_DIAGNOSTICS = "com.zkwz.spatialstudio.action.EXPORT_DIAGNOSTICS"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.action != ACTION_EXPORT_DIAGNOSTICS) return

        val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val name = "spatialdesktop-diagnostics-$ts.zip"
        val app = context.applicationContext as? SpatialApplication
        if (app == null) {
            StructuredLog.event(
                LogLevel.ERROR, Component.APP_SHELL, Events.DIAG_EXPORT,
                result = "error", errorCode = ErrorCode.EXPORT_FAILED,
                fields = mapOf("detail" to "application graph not available"),
            )
            return
        }
        val graph = app.graph
        try {
            DiagnosticExport.saveToDownloads(
                context, graph.windowHost.registry, name, graph.rootfsManager, graph.supervisor,
            )
            StructuredLog.event(
                LogLevel.INFO, Component.APP_SHELL, Events.DIAG_EXPORT, result = "ok",
                fields = mapOf("target" to "downloads", "name" to name),
            )
        } catch (t: Throwable) {
            StructuredLog.event(
                LogLevel.ERROR, Component.APP_SHELL, Events.DIAG_EXPORT,
                result = "error", errorCode = ErrorCode.EXPORT_FAILED,
                fields = mapOf("detail" to (t.message ?: "")),
            )
        }
    }
}
