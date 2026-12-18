package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.KeyEvent
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.util.UUID
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/** Captures the focused content once, then hosts selection and the open-source editor in place. */
internal class WindowScreenshot(
    private val activity: Activity,
    private val id: WindowId,
    private val root: FrameLayout,
    private val contentBounds: () -> Rect,
    private val cornerRadiusPx: Int,
    private val linuxSurface: SurfaceView? = null,
    private val beforeCapture: () -> Unit = {},
    private val backInputCoordinator: BackInputCoordinator,
    private val saveDialog: ScreenshotSave,
    private val completeCapture: ((Bitmap, Rect) -> Boolean)? = null,
    private val allowCaptureShortcut: Boolean = true,
    private val copyToGuest: (ByteArray) -> Unit,
    private val translationInput: TranslationInputController = TranslationInputController(),
    private val captureFrame: ((Bitmap, (Int) -> Unit) -> Unit)? = null,
    private val translationSource: WindowId? = if (linuxSurface != null) id else null,
    private val onEditorInteraction: () -> Unit = {},
    private val onCaptureEnded: (returnFocus: Boolean) -> Unit = {},
    private val surfaceCrop: () -> Rect? = { null },
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var generation by mutableIntStateOf(0)
    internal val presentationGeneration get() = generation
    var exportTimings: Map<String,Long> = emptyMap()
        private set
    private var pending by mutableStateOf(false)
    private var pinWorking = false
    private var destroyed = false
    private var selectedImage: ((Bitmap) -> Unit)? = null
    internal val translation = TranslationWindow(activity, id, translationSource, translationInput) { consume ->
        cancel("translation")
        selectedImage = consume
        start()
    }
    internal val translationState get() = translation.sidebarState
    internal fun openTranslation() = translation.openInput()
    private val shortcuts = ScreenshotShortcutKeys(activity, if (allowCaptureShortcut) ::start else null, ::pinSelection)
    internal val hasEditor get() = overlay is ScreenshotEditor
    internal val nativeEditorFocused get() = (overlay as? ScreenshotEditor)?.nativeEditorFocused == true
    internal fun pinSelection(): Boolean =
        (overlay as? ScreenshotEditor)?.let { it.export(ScreenshotOutput.PIN); true } ?: false
    private var cancelKey: Int? = null
    private var drainRightRelease = false
    private var overlay: View? by mutableStateOf(null)
    private var sizeBadgeRootRef: WeakReference<View>? = null
    val sizeBadgeRoot get() = sizeBadgeRootRef?.get()
    val currentCrop get() = when (val view = overlay) {
        is SelectionView -> view.area
        is ScreenshotEditor -> view.crop
        else -> null
    }
    private var frame: Bitmap? = null
    private var candidates: List<ScreenshotCrop> = emptyList()
    private var bounds = Rect()
    private var pointerX: Float? = null
    private var pointerY: Float? = null
    private val pointer = ScreenshotPointer()
    private var pointerDownTime = 0L
    private var quickCopyTap: Pair<Float, Float>? = null
    private var quickCopyMoved = false
    private val tapSlop = android.view.ViewConfiguration.get(activity).scaledTouchSlop
    // Keep the first click when it changes SelectionView into ScreenshotEditor.
    private val doubleTap = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if ((overlay as? ScreenshotEditor)?.canQuickCopyAt(e.x, e.y) != true) return false
            quickCopyTap = e.x to e.y
            quickCopyMoved = false
            return true
        }
    }).apply { setIsLongpressEnabled(false) }
    val active get() = pending || overlay != null
    private val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (l != ol || t != ot || r != or || b != ob) cancel("resized")
    }

    init { root.addOnLayoutChangeListener(layoutListener) }

    @Composable
    fun ControlsPanel(includeTranslationPanel: Boolean = true) {
        if (includeTranslationPanel) translation.Content()
        val owner = overlay
        val crop = currentCrop
        if (owner != null && crop != null) {
            val origin = IntArray(2).also { if (captureFrame == null) root.getLocationInWindow(it) }
            val editor = owner as? ScreenshotEditor
            ScreenshotSizeBadge(owner, crop, editor?.frameLeftInWindow ?: (origin[0]+bounds.left),
                editor?.frameTopInWindow ?: (origin[1]+bounds.top),
                attach = { if (overlay === owner && !destroyed) sizeBadgeRootRef = WeakReference(it) },
                detach = { if (sizeBadgeRoot === it) sizeBadgeRootRef = null })
        }
        (owner as? ScreenshotEditor)?.let { ScreenshotControlsPanel(it) }
    }

    fun key(event: KeyEvent): Boolean {
        if (destroyed) return false
        val dismissingCapture = active && event.keyCode in setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK)
        if (!dismissingCapture && translation.key(event)) return true
        if (saveDialog.key(event)) return true
        if (event.keyCode == cancelKey) {
            if (event.action == KeyEvent.ACTION_UP) cancelKey = null
            return true
        }
        if (shortcuts.key(event)) return true
        if (!active && event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN && translation.back()) {
            cancelKey = event.keyCode
            return true
        }
        if (!(activity.applicationContext as SpatialWindowHostProvider).screenshotPreferences.enabled && selectedImage == null) {
            if (active) cancel()
            return false
        }
        if (!active) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN && translation.back()) {
                cancelKey = event.keyCode
                return true
            }
            return false
        }
        if ((event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK) && event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && !backInputCoordinator.claimKeyDelivery(
                    event.eventTime, android.os.SystemClock.uptimeMillis())) return true
            cancelKey = event.keyCode
            cancel("key", returnFocus = true)
        } else (overlay as? ScreenshotEditor)?.key(event)
        return true
    }

    /** Full image windows use the same export transaction as an edited crop. */
    internal fun pinKey(event: KeyEvent, file: File): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || !(event.keyCode == KeyEvent.KEYCODE_ESCAPE ||
                event.isCtrlPressed && event.keyCode in listOf(KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_S))) return false
        (activity.applicationContext as SpatialWindowHostProvider).windowHost.screenshotShortcutPresses.claim(event.keyCode, event.downTime)
        if (event.repeatCount != 0) return true
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            (activity.applicationContext as SpatialWindowHostProvider).windowHost.closeWindow(id)
            return true
        }
        if (pinWorking || pending || saveDialog.open) return true
        pinWorking = true
        val token = generation
        val requestedAt = android.os.SystemClock.elapsedRealtime()
        val action = if (event.keyCode == KeyEvent.KEYCODE_C) ScreenshotOutput.COPY else ScreenshotOutput.SAVE
        worker.execute {
            val decoded = runCatching { decodeScreenshotPin(file) }
            main.post {
                pinWorking = false
                if (destroyed || token != generation) decoded.getOrNull()?.recycle()
                else decoded.onSuccess { finish(action, it, requestedAt, 0, file) }.onFailure { failure("pin_decode_failed") }
            }
        }
        return true
    }

    /** Consume both Android Back deliveries, including the callback after the overlay was removed. */
    fun platformBack(): Boolean {
        if (saveDialog.platformBack()) return true
        if (!active) return translation.back()
        if (backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) cancel()
        return true
    }

    /** Activity coordinates. Dispatch editing only into our isolated tree, never into the guest. */
    fun motion(event: MotionEvent): Boolean {
        if (hasEditor && (event.actionMasked == MotionEvent.ACTION_DOWN ||
                event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && event.actionButton == MotionEvent.BUTTON_PRIMARY))
            onEditorInteraction()
        if (event.actionMasked == MotionEvent.ACTION_DOWN ||
            event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && event.actionButton == MotionEvent.BUTTON_PRIMARY)
            translationInput.blur()
        val origin = IntArray(2).also(root::getLocationInWindow)
        if (event.x.isFinite() && event.y.isFinite()) {
            val content = contentBounds()
            val x = event.x - origin[0]
            val y = event.y - origin[1]
            if (content.contains(x.toInt(), y.toInt())) {
                pointerX = x - content.left
                pointerY = y - content.top
            }
        }
        if (drainRightRelease && (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE)) {
            drainRightRelease = false; return true
        }
        if (!active) return false
        if (event.actionButton == MotionEvent.BUTTON_SECONDARY || event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) {
            drainRightRelease = true; cancel("pointer", returnFocus = true); return true
        }
        if (!event.x.isFinite() || !event.y.isFinite()) return true
        val normalized = pointer.normalize(event.actionMasked, event.actionButton) ?: return true
        if (normalized == MotionEvent.ACTION_DOWN) pointerDownTime = event.eventTime
        val properties = Array(event.pointerCount) { index ->
            MotionEvent.PointerProperties().also { event.getPointerProperties(index, it) }
        }
        val coordinates = Array(event.pointerCount) { index ->
            MotionEvent.PointerCoords().also { event.getPointerCoords(index, it) }
        }
        val local = MotionEvent.obtain(pointerDownTime, event.eventTime, normalized, event.pointerCount,
            properties, coordinates, event.metaState, event.buttonState, event.xPrecision, event.yPrecision,
            event.deviceId, event.edgeFlags, event.source, event.flags)
        try {
            local.offsetLocation(-origin[0]-bounds.left.toFloat(), -origin[1]-bounds.top.toFloat())
            if (local.actionMasked in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                doubleTap.onTouchEvent(local)
                quickCopyTap?.let { (x, y) ->
                    if (kotlin.math.abs(local.x - x) > tapSlop || kotlin.math.abs(local.y - y) > tapSlop || local.pointerCount != 1)
                        quickCopyMoved = true
                    if (local.actionMasked == MotionEvent.ACTION_UP) {
                        quickCopyTap = null
                        val editor = overlay as? ScreenshotEditor
                        if (!quickCopyMoved && editor?.canQuickCopyAt(local.x, local.y) == true) editor.export(ScreenshotOutput.COPY)
                    } else if (local.actionMasked == MotionEvent.ACTION_CANCEL) quickCopyTap = null
                    return true
                }
            }
            when (val view = overlay) {
                is SelectionView -> view.motion(local)
                is ScreenshotEditor -> {
                    if (local.actionMasked in listOf(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER,
                            MotionEvent.ACTION_HOVER_EXIT, MotionEvent.ACTION_SCROLL, MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE))
                        view.dispatchGenericMotionEvent(local)
                    else view.dispatchTouchEvent(local)
                }
            }
        } finally { local.recycle() }
        return true
    }

    fun cancel() = cancel("user", returnFocus = true)

    private fun resetDoubleTap() {
        quickCopyTap = null
        quickCopyMoved = false
        val now = android.os.SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try { doubleTap.onTouchEvent(event) } finally { event.recycle() }
    }

    private fun cancel(reason: String, returnFocus: Boolean = false) {
        val wasActive = active
        if (wasActive) log("cancel_$reason", 0, 0)
        generation++
        pending = false
        pointer.reset()
        resetDoubleTap()
        (overlay as? ScreenshotEditor)?.dispose()
        overlay?.let(root::removeView)
        overlay = null
        sizeBadgeRootRef = null
        frame?.recycle()
        frame = null
        candidates = emptyList()
        selectedImage = null
        if (wasActive) onCaptureEnded(returnFocus)
    }

    /** A selected image is an unsaved document; gaze/IME focus changes must not discard annotations. */
    fun focusLost() {
        resetDoubleTap()
        (overlay as? ScreenshotEditor)?.tooltip?.dismiss()
        if (pointer.isDown && overlay is ScreenshotEditor) {
            val event = MotionEvent.obtain(pointerDownTime, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL,
                pointerX ?: 0f, pointerY ?: 0f, 0)
            try { overlay?.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        pointer.reset()
        if (overlay !is ScreenshotEditor) cancel("focus")
    }

    fun destroy(releaseTranslation: Boolean = true) {
        if (releaseTranslation) translation.destroy() else translation.cancelInput()
        destroyed = true
        cancel("destroyed")
        root.removeOnLayoutChangeListener(layoutListener)
        worker.shutdown()
    }

    private fun start() {
        if (destroyed || active || activity.isFinishing || activity.isDestroyed) return
        resetDoubleTap()
        val area = contentBounds()
        if (area.width() <= 0 || area.height() <= 0 || area.width().toLong() * area.height() > MAX_PIXELS) { failure("invalid_size"); return }
        beforeCapture()
        bounds = Rect(area)
        pending = true
        val token = ++generation
        val bitmap = try { Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888) }
            catch (_: OutOfMemoryError) { pending = false; failure("allocation_failed"); return }
        val callback = PixelCopy.OnPixelCopyFinishedListener { result ->
            if (destroyed || token != generation) bitmap.recycle()
            else if (result != PixelCopy.SUCCESS) {
                pending = false; bitmap.recycle(); failure("pixel_copy_$result")
            } else {
                val completed = completeCapture?.let { capture -> runCatching { capture(bitmap, area) }.getOrDefault(false) } ?: true
                if (!completed) {
                    pending = false
                    bitmap.recycle()
                    failure("content_capture_unavailable")
                    return@OnPixelCopyFinishedListener
                }
                // The worker owns the frame until analysis completes; cancel never recycles it underneath OpenCV.
                worker.execute {
                    val targets = runCatching { ScreenshotSnap.detect(bitmap) }
                    main.post {
                        if (destroyed || token != generation) bitmap.recycle()
                        else {
                            pending = false
                            frame = bitmap
                            candidates = targets.getOrElse {
                                log("snap_unavailable", 0, 0)
                                Toast.makeText(activity, R.string.screenshot_snap_unavailable, Toast.LENGTH_SHORT).show()
                                listOf(ScreenshotCrop(0, 0, bitmap.width, bitmap.height))
                            }
                            select()
                        }
                    }
                }
            }
        }
        try {
            if (captureFrame != null) captureFrame.invoke(bitmap) { callback.onPixelCopyFinished(it) }
            else if (linuxSurface != null) {
                val crop = surfaceCrop()
                if (crop == null) PixelCopy.request(linuxSurface, bitmap, callback, main)
                else PixelCopy.request(linuxSurface.holder.surface, crop, bitmap, callback, main)
            }
            else {
                val origin = IntArray(2)
                root.getLocationInWindow(origin)
                PixelCopy.request(activity.window, Rect(area).apply { offset(origin[0], origin[1]) }, bitmap, callback, main)
            }
        } catch (_: IllegalArgumentException) { bitmap.recycle(); pending = false; failure("surface_unavailable") }
    }

    private fun attach(view: View) {
        pointer.reset()
        overlay?.let(root::removeView)
        overlay = view
        root.addView(view, FrameLayout.LayoutParams(bounds.width(), bounds.height()).apply {
            leftMargin = bounds.left; topMargin = bounds.top
        })
    }

    private fun select() {
        (overlay as? ScreenshotEditor)?.dispose()
        val bitmap = frame ?: return
        attach(SelectionView(bitmap))
        log("selecting", bitmap.width, bitmap.height)
    }

    private fun edit(crop: ScreenshotCrop) {
        val bitmap = frame ?: return
        selectedImage?.let { consume ->
            val selected = try { Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height).let {
                if (it === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else it
            } } catch (_: OutOfMemoryError) { cancel("allocation_failed"); failure("allocation_failed"); return }
            cancel("translation_selected")
            consume(selected)
            return
        }
        val origin = IntArray(2).also { if (captureFrame == null) root.getLocationInWindow(it) }
        attach(ScreenshotEditor(activity, bitmap, crop, ::finish, ::cancel,
            windowLeft = origin[0]+bounds.left, windowTop = origin[1]+bounds.top,
            localCoordinates = captureFrame != null) { owner,event ->
            if (overlay === owner && !destroyed) key(event) else false
        })
        onEditorInteraction()
        log("editing", crop.width, crop.height)
    }

    private fun finish(action: ScreenshotOutput, bitmap: Bitmap, requestedAt: Long, renderMs: Long, pin: File? = null) {
        exportTimings = mapOf("requestedAt" to requestedAt,"renderMs" to renderMs)
        if (pending || destroyed) { bitmap.recycle(); return }
        pending = true
        val token = generation
        val width = bitmap.width
        val height = bitmap.height
        val context = activity.applicationContext
        // Only an unedited pin already has an immutable, bounded PNG. Never reuse the editor's source.
        if (pin != null) bitmap.recycle()
        if (action == ScreenshotOutput.SAVE) {
            saveDialog.anchor = (overlay as? ScreenshotEditor)?.saveAnchor
            // Keep the source open across pin closure, just as in Shared.
            val input = pin?.let { runCatching { it.inputStream() }.getOrElse { retry("pin_decode_failed"); return } }
            val started = saveDialog.save(prepare = { file ->
                if (input != null) input.use { source -> file.outputStream().use { source.copyTo(it) } }
                else try { ScreenshotStorage.encode(bitmap,file) } finally { bitmap.recycle() }
            }) { result ->
                if (!destroyed && token == generation) {
                    pending = false
                    if (result == "saved") { log("saved",width,height); cancel() }
                    else { (overlay as? ScreenshotEditor)?.retry(); log("save_$result",width,height) }
                }
            }
            if (!started) {
                if (input != null) input.close() else bitmap.recycle()
                retry("save_busy")
            }
            return
        }
        // The worker owns only the immutable crop, independently of the editable source.
        worker.execute {
            val encodeStart = android.os.SystemClock.elapsedRealtime()
            var encodeMs = 0L
            var readMs = 0L
            val saved = runCatching {
                val file = ScreenshotStorage.cacheFile(context,action == ScreenshotOutput.PIN)
                try {
                    if (pin == null) {
                        ScreenshotStorage.encode(bitmap,file)
                        encodeMs = android.os.SystemClock.elapsedRealtime()-encodeStart
                    }
                    val readStart = android.os.SystemClock.elapsedRealtime()
                    val data = when {
                        pin != null -> copyScreenshotPin(pin, file)
                        action == ScreenshotOutput.COPY -> file.readBytes()
                        else -> null
                    }
                    readMs = android.os.SystemClock.elapsedRealtime()-readStart
                    file to data
                } catch (failure: Throwable) { file.delete(); throw failure }
            }
            if (pin == null) bitmap.recycle()
            main.post {
                if (destroyed || token != generation) { saved.getOrNull()?.first?.delete(); return@post }
                pending = false
                exportTimings = exportTimings + mapOf("encodeMs" to encodeMs,"readMs" to readMs)
                saved.onSuccess { (file,data) ->
                    when (action) {
                        ScreenshotOutput.COPY -> runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.screenshots", file)
                            val clip = ClipData("Screenshot", arrayOf("image/png"), ClipData.Item(uri))
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean(ClipboardBridge.ORIGIN_EXTRA, true)
                                putBoolean("android.content.extra.IS_SENSITIVE", true)
                            }
                            activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                            copyToGuest(checkNotNull(data))
                            exportTimings = exportTimings + ("totalMs" to (android.os.SystemClock.elapsedRealtime()-requestedAt))
                            log("copied",width,height)
                            saveDialog.notice.show(R.string.screenshot_copied)
                            cancel()
                        }.onFailure { file.delete(); retry("clipboard_failed") }
                        ScreenshotOutput.PIN -> runCatching {
                            (context as SpatialWindowHostProvider).windowHost.openScreenshotPin(file,width,height,source = id)
                            log("pinned",width,height)
                            cancel("user")
                        }.onFailure { file.delete(); retry("pin_failed") }
                        ScreenshotOutput.SAVE -> Unit
                    }
                }.onFailure { retry("encode_failed") }
            }
        }
    }

    private fun retry(reason: String) { pending = false; (overlay as? ScreenshotEditor)?.retry(); failure(reason) }
    private fun failure(reason: String) {
        log(reason, 0, 0)
        Toast.makeText(activity, R.string.screenshot_failed, Toast.LENGTH_SHORT).show()
    }
    private fun log(result: String, width: Int, height: Int) {
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "window_screenshot", windowId = id.raw,
            result = result, fields = mapOf("width" to width.toString(), "height" to height.toString()))
    }

    private inner class SelectionView(private val bitmap: Bitmap) : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var startX = 0f
        private var startY = 0f
        private var x = pointerX?.coerceIn(0f, bitmap.width.toFloat()) ?: (bitmap.width / 2f)
        private var y = pointerY?.coerceIn(0f, bitmap.height.toFloat()) ?: (bitmap.height / 2f)
        private var dragging = false
        private var level = 0
        var area: ScreenshotCrop? by mutableStateOf(screenshotTarget(candidates, x, y))
            private set
        private val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop

        fun motion(event: MotionEvent) {
            if (!event.x.isFinite() || !event.y.isFinite()) return
            x = event.x.coerceIn(0f, bitmap.width.toFloat())
            y = event.y.coerceIn(0f, bitmap.height.toFloat())
            val previousArea = area
            val wasDragging = dragging
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER -> {
                    level = 0; area = screenshotTarget(candidates, x, y)
                }
                MotionEvent.ACTION_SCROLL -> {
                    val factor = if (activity is ImmersiveWorkspaceActivity || event.hasTouchpadScroll()) 1f
                        else (activity.applicationContext as SpatialWindowHostProvider).mouseWheelMode.factor
                    level = (level + if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * factor < 0) 1 else -1).coerceAtLeast(0)
                    area = screenshotTarget(candidates, x, y, level)
                }
                MotionEvent.ACTION_DOWN -> { startX = x; startY = y; dragging = true }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    if (kotlin.math.abs(x - startX) > slop || kotlin.math.abs(y - startY) > slop)
                        area = screenshotCrop(startX, startY, x, y, bitmap.width, bitmap.height)
                } else { level = 0; area = screenshotTarget(candidates, x, y) }
                MotionEvent.ACTION_UP -> if (dragging) {
                    dragging = false
                    val selected = if (kotlin.math.abs(x - startX) <= slop && kotlin.math.abs(y - startY) <= slop)
                        screenshotTarget(candidates, x, y, level) else screenshotCrop(startX, startY, x, y, bitmap.width, bitmap.height)
                    if (selected != null) edit(selected)
                    return
                }
                MotionEvent.ACTION_CANCEL -> { cancel(); return }
            }
            if (area != previousArea || dragging != wasDragging) invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (cornerRadiusPx > 0) canvas.clipPath(android.graphics.Path().apply {
                addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), cornerRadiusPx.toFloat(), cornerRadiusPx.toFloat(), android.graphics.Path.Direction.CW)
            })
            canvas.drawBitmap(bitmap, 0f, 0f, null)
            canvas.drawColor(0x88000000.toInt())
            area?.let {
                val rect = Rect(it.left, it.top, it.right, it.bottom)
                // A full-window hover candidate must not erase the capture-mode mask.
                if (dragging || it.width != bitmap.width || it.height != bitmap.height)
                    canvas.drawBitmap(bitmap, rect, rect, null)
                paint.color = Color.rgb(78, 165, 255); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
                canvas.drawRect(rect, paint)
            }
        }
    }

    companion object {
        const val MAX_PNG_BYTES = 16 * 1024 * 1024
        const val MAX_PIXELS = 20_000_000L
    }
}
