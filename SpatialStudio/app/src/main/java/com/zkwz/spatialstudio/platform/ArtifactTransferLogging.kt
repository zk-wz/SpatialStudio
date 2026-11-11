package com.zkwz.spatialstudio.platform

import android.system.ErrnoException
import android.system.OsConstants
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.ArtifactTransferDiagnostic

internal fun logArtifactTransfer(diagnostic: ArtifactTransferDiagnostic, component: Component, consumer: String) {
    val fields = diagnostic.fields()
    fields["consumer"] = consumer
    var cause = diagnostic.failure
    var depth = 0
    while (cause != null && depth++ < 8) {
        if (cause is ErrnoException) {
            fields["errno"] = cause.errno.toString()
            OsConstants.errnoName(cause.errno)?.let { fields["errno_name"] = it }
        }
        cause = cause.cause
    }
    StructuredLog.event(
        if (diagnostic.result == "error") LogLevel.WARN else LogLevel.INFO,
        component, Events.ARTIFACT_TRANSFER, durationMs = diagnostic.durationMs,
        result = diagnostic.result, fields = fields,
    )
}
