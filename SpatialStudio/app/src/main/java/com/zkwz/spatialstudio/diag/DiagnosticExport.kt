package com.zkwz.spatialstudio.diag

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.diagnostics.JsonEscaper
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.WindowContainerRegistry
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Diagnostic export: `manifest.json` (device/app info + window records) and
 * `logs/events-*.jsonl`. Two destinations share this single writer:
 *  - SAF document (user picks a location via the system picker), and
 *  - Downloads collection via MediaStore (one tap, no picker, no permission
 *    needed since API 29).
 * All log sinks are flushed before reading. Rootfs/session services are passed
 * in from the composition-root graph (null = section reports "unavailable").
 */
object DiagnosticExport {

    fun writeZip(
        context: Context,
        registry: WindowContainerRegistry,
        out: OutputStream,
        rootfs: RootfsManager? = null,
        supervisor: RuntimeSupervisor? = null,
    ) {
        StructuredLog.flushNow()
        ZipOutputStream(BufferedOutputStream(out)).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(buildManifest(context, registry, rootfs, supervisor).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val logDir = File(context.filesDir, "logs")
            val logFiles = logDir.listFiles { f -> f.name.startsWith("events-") }
                ?.sortedBy { it.name }
                .orEmpty()
            for (f in logFiles) {
                zip.putNextEntry(ZipEntry("logs/${f.name}"))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * One-tap export into Downloads. MediaStore.Downloads requires no storage
     * permission (API 29+); IS_PENDING hides the half-written file from other
     * apps and is cleared on success, removed on failure.
     */
    fun saveToDownloads(
        context: Context,
        registry: WindowContainerRegistry,
        displayName: String,
        rootfs: RootfsManager? = null,
        supervisor: RuntimeSupervisor? = null,
    ) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                writeZip(context, registry, out, rootfs, supervisor)
            } ?: error("openOutputStream returned null")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun buildManifest(
        context: Context,
        registry: WindowContainerRegistry,
        rootfs: RootfsManager?,
        supervisor: RuntimeSupervisor?,
    ): String {
        val sb = StringBuilder(1024)
        sb.append("{\"schemaVersion\":1,")
        sb.append("\"exportedAt\":\"").append(JsonEscaper.escape(Instant.now().toString())).append("\",")
        sb.append("\"device\":{\"model\":\"").append(JsonEscaper.escape(Build.MODEL))
            .append("\",\"sdkInt\":").append(Build.VERSION.SDK_INT).append("},")
        sb.append("\"app\":{\"versionName\":\"").append(JsonEscaper.escape(BuildConfig.VERSION_NAME))
            .append("\",\"versionCode\":").append(BuildConfig.VERSION_CODE)
            .append(",\"picoBom\":\"").append(JsonEscaper.escape(BuildConfig.PICO_BOM_VERSION))
            .append("\",\"abi\":\"").append(JsonEscaper.escape(Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"))
            .append("\"},")
        sb.append("\"windows\":[")
        var first = true
        for (r in registry.windows.value.values.sortedBy { it.windowId.raw }) {
            if (!first) sb.append(',')
            first = false
            sb.append("{\"windowId\":\"").append(JsonEscaper.escape(r.windowId.raw))
                .append("\",\"containerName\":\"").append(JsonEscaper.escape(r.containerName))
                .append("\",\"tag\":\"").append(JsonEscaper.escape(r.tag))
                .append("\",\"parentId\":\"").append(JsonEscaper.escape(r.parentId))
                .append("\",\"state\":\"").append(r.state.name)
                .append("\"}")
        }
        sb.append("],")
        sb.append(appendRuntimeSection(rootfs, supervisor))
        sb.append("}")
        return sb.toString()
    }
}

/** Rootfs/session status only: no command text, no output content (FR-064). */
private fun appendRuntimeSection(rootfs: RootfsManager?, supervisor: RuntimeSupervisor?): String {
    val sb = StringBuilder(512)
    sb.append("\"rootfs\":{")
    if (rootfs != null) {
        sb.append("\"state\":\"").append(rootfs.currentState().name)
            .append("\",\"version\":\"").append(JsonEscaper.escape(rootfs.installedVersion()))
            .append("\"")
    } else {
        sb.append("\"state\":\"unavailable\"")
    }
    sb.append("},")
    sb.append("\"session\":{")
    if (supervisor != null) {
        sb.append("\"state\":\"").append(supervisor.state.value.name).append("\",\"guests\":[")
        var first = true
        for (g in supervisor.guests.value) {
            if (!first) sb.append(',')
            first = false
            sb.append("{\"launchId\":\"").append(JsonEscaper.escape(g.launchId.raw))
                .append("\",\"guestPid\":").append(g.guestPid)
                .append(",\"argv0\":\"").append(JsonEscaper.escape(g.argv.firstOrNull() ?: ""))
                .append("\"}")
        }
        sb.append("]")
    } else {
        sb.append("\"state\":\"unavailable\"")
    }
    sb.append("}")
    return sb.toString()
}
