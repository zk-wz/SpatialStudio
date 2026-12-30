package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.view.ViewTreeObserver
import android.view.WindowManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class NoteClip(val text: String, val markup: String, val copiedAtMillis: Long, val image: String? = null)

internal fun updatedNoteHistory(previous: List<NoteClip>, entry: NoteClip): List<NoteClip> {
    fun same(other: NoteClip) = other.image == entry.image && other.text == entry.text && other.markup == entry.markup
    if (previous.any { same(it) && it.copiedAtMillis >= entry.copiedAtMillis }) return previous
    // Large image deliveries can finish after newer copies. Arrival order is not copy order.
    return (listOf(entry) + previous.filterNot(::same)).sortedByDescending { it.copiedAtMillis }.take(8)
}

/** Activity leases only acquire the current platform clip. All image, provider and history work is serialized off main. */
class NoteClipboard internal constructor(private val application: Application) {
    private val store = NoteClipStore(application.noBackupFilesDir)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val imageReaders = Semaphore(2)
    val entries = store.entries
    private val windows = mutableMapOf<Activity, WindowLease>()

    private inline fun storeOperation(operation: () -> Unit) {
        // External providers, decoder workers and storage may become unavailable. Never log their message or the body.
        try { store.open(); operation() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { reportFailure(failure) }
    }
    private fun reportFailure(failure: Exception) {
        StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, result = "error",
            fields = mapOf("clipboard" to "private-history-unavailable", "type" to failure.javaClass.simpleName))
    }
    init {
        scope.launch { try { store.open() } catch (failure: Exception) { reportFailure(failure) } }
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { windows[activity] = WindowLease(activity) }
            override fun onActivityPaused(activity: Activity) { windows.remove(activity)?.close() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    fun clear() {
        val time = System.currentTimeMillis()
        scope.launch { storeOperation { store.clear(time) } }
    }

    private fun image(bytes: ByteArray) =
        ClipboardImage(bytes, (application as SpatialWindowHostProvider)::decodeNoteClipboardImage)

    suspend fun guestCopy(bytes: ByteArray, mime: String, copiedAt: Long, system: Boolean, history: Boolean) {
        val picture = if (mime.startsWith("image/")) image(bytes) else null
        picture.use {
            if (system) ClipboardBridge.publishGuestCopy(application, bytes, copiedAt, picture)
            // Evaluate the lease on main after publication, even when IO took long
            // enough to lose focus. System delivery never grants history access.
            if (!history || windows.values.none { it.canReadSince(copiedAt) }) return
            withContext(io) { storeOperation {
                if (copiedAt <= store.clearedAt) return@storeOperation
                val entry = if (picture != null) {
                    if (bytes.size > WindowScreenshot.MAX_PNG_BYTES) return@storeOperation
                    store.captureImage(picture, copiedAt)
                } else {
                    if (bytes.size > ClipboardBridge.MAX_TEXT_BYTES) return@storeOperation
                    val text = ClipboardBridge.boundedText(bytes.toString(Charsets.UTF_8)) ?: return@storeOperation
                    NoteClip(text, NoteSource(text, rich = false).forEditing(), copiedAt)
                }
                if (entry != null) store.add(entry, host = false)
            } }
        }
    }

    suspend fun retainImage(id: String, noteId: String): Boolean = withContext(io) {
        try { store.open(); store.retain(id, noteId) } catch (failure: Exception) { reportFailure(failure); false }
    }

    suspend fun readImage(id: String, noteId: String? = null, maxEdge: Int = 256): Bitmap? = withContext(io) {
        store.image(id, noteId, maxEdge)
    }

    private fun acquire(clip: ClipData, change: Boolean) {
        val time = clip.description.timestamp
        fun alreadyRead() = time <= store.clearedAt || (!change && time == store.lastHostCopy)
        if (alreadyRead()) return
        val uri = clip.noteImageUri()
        if (uri == null) {
            scope.launch { storeOperation {
                if (!alreadyRead()) noteClipFromInline(clip, time)?.let { store.add(it, host = true) }
            } }
            return
        }
        scope.launch(Dispatchers.IO) {
            // A slow provider must not hold the history lane hostage (especially Clear). At most two image buffers in flight.
            imageReaders.withPermit {
                if (alreadyRead()) return@withPermit
                try {
                    val bytes = readGrantedNoteImage(application, clip, uri) ?: return@withPermit
                    withContext(io) { storeOperation {
                        if (!alreadyRead()) image(bytes).use { picture ->
                            store.captureImage(picture, time)?.let { store.add(it, host = true) }
                        }
                    } }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { reportFailure(failure) }
            }
        }
    }

    private inner class WindowLease(private val activity: Activity) : ViewTreeObserver.OnWindowFocusChangeListener {
        private val decor = activity.window.decorView
        private val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        private var focusedSince: Long? = null
        private val changed = ClipboardManager.OnPrimaryClipChangedListener { readCurrent(change = true) }

        init {
            decor.viewTreeObserver.addOnWindowFocusChangeListener(this)
            onWindowFocusChanged(activity.hasWindowFocus())
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            if (hasFocus == (focusedSince != null)) return
            focusedSince = if (hasFocus) System.currentTimeMillis() else null
            if (hasFocus) {
                manager.addPrimaryClipChangedListener(changed)
                readCurrent(change = false)
            } else {
                manager.removePrimaryClipChangedListener(changed)
            }
        }

        fun canReadSince(time: Long) = canRead() && time >= (focusedSince ?: Long.MAX_VALUE)

        private fun canRead(): Boolean = focusedSince != null && activity.hasWindowFocus() &&
            activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0

        private fun readCurrent(change: Boolean) {
            if (!canRead()) return
            try {
                val description = manager.primaryClipDescription ?: return
                if (description.noteSensitive() || description.extras?.containsKey(ClipboardBridge.GUEST_COPY_TIME_EXTRA) == true ||
                    description.timestamp <= store.clearedAt ||
                    (!change && description.timestamp == store.lastHostCopy)) return
                val clip = manager.primaryClip ?: return
                // Metadata and data are separate Binder calls; a new (sensitive) copy can intervene.
                if (canRead() && !clip.description.noteSensitive() &&
                    clip.description.extras?.containsKey(ClipboardBridge.GUEST_COPY_TIME_EXTRA) != true && clip.itemCount > 0) acquire(clip, change)
            } catch (_: SecurityException) {
                // Access can be revoked between focus dispatch and the platform clipboard read.
            }
        }

        fun close() {
            onWindowFocusChanged(false)
            decor.viewTreeObserver.removeOnWindowFocusChangeListener(this)
        }
    }
}

internal fun ClipDescription.noteSensitive(): Boolean = extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true

private val clipboardRasterTypes = setOf("image/png", "image/jpeg", "image/webp", "image/heif", "image/heic",
    "image/avif", "image/bmp", "image/gif", "image/x-icon", "image/vnd.microsoft.icon")

internal fun ClipData.noteImageUri(): Uri? {
    if (description.noteSensitive() || itemCount == 0 ||
        (0 until description.mimeTypeCount).none { description.getMimeType(it).let { mime -> mime == "image/*" || mime in clipboardRasterTypes } }) return null
    val item = getItemAt(0)
    return item.uri?.takeIf { item.intent == null && it.scheme == "content" }
}

/** IO only. A grant must cover this exact clipboard item. Never use general media/storage access as a substitute. */
internal fun readGrantedNoteImage(context: Context, clip: ClipData, uri: Uri): ByteArray? {
    if (uri != clip.noteImageUri()) return null
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    val pid = Process.myPid()
    val uid = Process.myUid()
    if (context.checkUriPermission(uri, pid, uid, read) != PackageManager.PERMISSION_GRANTED) {
        // Android needn't grant a UID a separate temporary permission to its own FileProvider.
        if (uri.authority != "${context.packageName}.screenshots" ||
            clip.description.extras?.getBoolean(ClipboardBridge.ORIGIN_EXTRA) != true ||
            context.checkContentUriPermissionFull(uri, pid, uid, read) != PackageManager.PERMISSION_GRANTED) return null
    }
    val resolver = context.contentResolver
    val mime = resolver.getType(uri)?.takeIf { it in clipboardRasterTypes }
        ?: resolver.getStreamTypes(uri, "image/*")?.firstOrNull { it in clipboardRasterTypes }
        ?: return null
    return resolver.openTypedAssetFileDescriptor(uri, mime, null)?.use { asset ->
        asset.createInputStream().use { it.readNBytes(WindowScreenshot.MAX_PNG_BYTES + 1) }
    }?.takeIf { it.size <= WindowScreenshot.MAX_PNG_BYTES }
}
