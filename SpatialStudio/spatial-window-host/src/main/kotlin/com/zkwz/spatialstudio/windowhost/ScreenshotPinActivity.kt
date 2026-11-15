@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.util.concurrent.Executors

/** An independent host image container. Source-window closure cannot release its image. */
class ScreenshotPinActivity : ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    internal val screenshotSave = ScreenshotSave(this)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var id: WindowId? = null
    private var bitmap: Bitmap? = null
    private var destroyed = false
    private var working = false
    private var zoom = 1f
    private var opacity = 1f
    private var contentRoot: FrameLayout? = null
    private var imageView: ImageView? = null
    private val shortcuts = ScreenshotShortcutKeys(this)
    private var translationCapture: WindowScreenshot? by mutableStateOf(null)
    private val consumedKeys = mutableSetOf<Int>()
    private val host get() = (applicationContext as SpatialWindowHostProvider).windowHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY) ?: intent.extras ?: Bundle.EMPTY
        val rawId = data.getString(BUNDLE_KEY_WINDOW_ID)
        if (rawId.isNullOrBlank()) { finish(); return }
        val windowId = WindowId(rawId)
        id = windowId
        val file = host.screenshotPinFile(windowId, data.getString("screenshot-token").orEmpty())
        if (file == null) { finish(); return }
        zoom = (savedInstanceState?.getFloat("pin-zoom", 1f) ?: 1f).let {
            if (it.isFinite()) it.coerceIn(0.25f, 1f) else 1f
        }
        opacity = savedInstanceState?.getFloat("pin-opacity", 1f) ?: 1f
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        host.bindScreenshotPin(windowId, this)
        val edge = data.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX).coerceAtLeast(0)
        val radius = data.getInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX).coerceAtLeast(0)
        val root = object : FrameLayout(this) {
            override fun dispatchDraw(canvas: Canvas) {
                val checkpoint = canvas.save()
                canvas.clipPath(Path().apply { addRoundRect(edge.toFloat(), edge.toFloat(), width - edge.toFloat(), height - edge.toFloat(),
                    radius.toFloat(), radius.toFloat(), Path.Direction.CW) })
                super.dispatchDraw(canvas)
                canvas.restoreToCount(checkpoint)
            }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.MATRIX; alpha = opacity }
        imageView = image
        root.addView(image, FrameLayout.LayoutParams(-1, -1).apply { setMargins(edge, edge, edge, edge) })
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(0.25f, 1f); fitImage(); return true
            }
        })
        var downX = 0f
        var downY = 0f
        var moved = false
        image.setOnTouchListener { _, event ->
            scale.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; moved = false }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(event.x - downX) + kotlin.math.abs(event.y - downY) > dp(8)) moved = true
                MotionEvent.ACTION_UP -> if (!moved && !scale.isInProgress) {
                    image.performClick()
                }
            }
            true
        }
        image.setOnGenericMotionListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
                val delta = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (delta.isFinite() && delta != 0f) {
                    zoom = (zoom * if (delta > 0) 1.1f else 1 / 1.1f).coerceIn(0.25f, 1f)
                    fitImage()
                }
                true
            } else false
        }
        image.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitImage() }
        contentRoot = root
        translationCapture = WindowScreenshot(this, windowId, root,
            contentBounds = { android.graphics.Rect(edge, edge, root.width - edge, root.height - edge) },
            cornerRadiusPx = radius, backInputCoordinator = host.backInputCoordinator, saveDialog = screenshotSave,
            allowCaptureShortcut = false, copyToGuest = { (applicationContext as SpatialWindowHostProvider).surfaceSink?.clipboardSetImage(it) })
        bindWindowLabel(host.registry, windowId)
        host.registry.onContainerOpened(windowId)
        spatialDelegate.setSpatialContent()
        runCatching {
            com.pico.spatial.core.container.SpatialContainerManager.resizeWindowContainer(
                retrievePicoContainerId(this), data.getInt(BUNDLE_KEY_WINDOW_WIDTH), data.getInt(BUNDLE_KEY_WINDOW_HEIGHT))
        }.onFailure {
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST, "screenshot_pin_resize", windowId = windowId.raw, result = "failed")
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (translationCapture?.platformBack() == true) return
                if (screenshotSave.platformBack()) return
                if (host.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) host.closeWindow(windowId)
            }
        })
        worker.execute {
            val decoded = runCatching {
                check(file.length() in 1..WindowScreenshot.MAX_PNG_BYTES.toLong())
                val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, info)
                check(info.outWidth > 0 && info.outHeight > 0 && info.outWidth.toLong() * info.outHeight <= WindowScreenshot.MAX_PIXELS)
                checkNotNull(BitmapFactory.decodeFile(file.path))
            }
            main.post {
                if (destroyed) decoded.getOrNull()?.recycle()
                else decoded.onSuccess { bitmap = it; image.setImageBitmap(it); fitImage() }
                    .onFailure { Toast.makeText(this, R.string.screenshot_failed, Toast.LENGTH_SHORT).show(); finish() }
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (translationCapture?.key(event) == true) return true
        if (screenshotSave.key(event)) return true
        if (shortcuts.key(event)) return true
        if (event.keyCode in consumedKeys) {
            if (event.action == android.view.KeyEvent.ACTION_UP) consumedKeys.remove(event.keyCode)
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN && (event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE ||
                event.isCtrlPressed && event.keyCode in listOf(android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_S))) {
            consumedKeys.add(event.keyCode)
            if (event.repeatCount == 0) when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_ESCAPE -> id?.let(host::closeWindow)
                android.view.KeyEvent.KEYCODE_C -> copyImage()
                android.view.KeyEvent.KEYCODE_S -> if (!working) saveImage()
            }
            return true
        }
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                host.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())) {
                id?.let(host::closeWindow)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        if (translationCapture?.motion(event) == true) true else super.dispatchTouchEvent(event)
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        if (translationCapture?.motion(event) == true) true else super.dispatchGenericMotionEvent(event)

    private fun copyImage() {
        if (working) return
        processFile { png, clipboardFile ->
            val uri = FileProvider.getUriForFile(this, "$packageName.screenshots", clipboardFile)
            val clip = ClipData("Screenshot", arrayOf("image/png"), ClipData.Item(uri)).apply {
                description.extras = android.os.PersistableBundle().apply {
                    putBoolean(ClipboardBridge.ORIGIN_EXTRA, true)
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            (applicationContext as SpatialWindowHostProvider).surfaceSink?.clipboardSetImage(png)
            screenshotSave.notice.show(R.string.screenshot_copied)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) { consumedKeys.clear(); translationCapture?.focusLost() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun fitImage() {
        val image = imageView ?: return
        val source = bitmap ?: return
        if (image.width <= 0 || image.height <= 0) return
        val scale = minOf(image.width.toFloat() / source.width, image.height.toFloat() / source.height) * zoom
        image.imageMatrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((image.width - source.width * scale) / 2, (image.height - source.height * scale) / 2)
        }
    }

    private fun saveImage() {
        val windowId = id ?: return
        val token = (intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY) ?: intent.extras)?.getString("screenshot-token").orEmpty()
        val file = host.screenshotPinFile(windowId,token) ?: return
        val input = runCatching { file.inputStream() }.getOrElse {
            screenshotSave.notice.show(R.string.screenshot_failed); return
        }
        working = true
        if (!screenshotSave.save(prepare = { target ->
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
        }) { working = false }) { input.close(); working = false }
    }

    private fun processFile(copy: (ByteArray, java.io.File) -> Unit) {
        val windowId = id ?: return
        val token = (intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY) ?: intent.extras)?.getString("screenshot-token").orEmpty()
        val file = host.screenshotPinFile(windowId,token) ?: return
        working = true
        worker.execute {
            val result = runCatching {
                check(file.length() in 1..WindowScreenshot.MAX_PNG_BYTES.toLong())
                val data = file.readBytes()
                val copied = ScreenshotStorage.cacheFile(applicationContext)
                try {
                    copied.writeBytes(data)
                    data to copied
                } catch (failure: Throwable) { copied.delete(); throw failure }
            }
            main.post {
                working = false
                if (!destroyed) result.onSuccess {
                    runCatching { copy(it.first,it.second) }.onFailure { screenshotSave.notice.show(R.string.screenshot_failed) }
                }.onFailure { screenshotSave.notice.show(R.string.screenshot_failed) }
            }
        }
    }

    @Composable
    internal fun PinContent() {
        translationCapture?.ControlsPanel()
        contentRoot?.let { root -> AndroidView(factory = { root }, modifier = Modifier.fillMaxSize()) }
        screenshotSave.notice.Content()
            ScreenshotSavePanel(screenshotSave, owner=id)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putFloat("pin-zoom", zoom)
        outState.putFloat("pin-opacity", opacity)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        translationCapture?.destroy(); translationCapture = null
        destroyed = true
        imageView?.setImageDrawable(null)
        bitmap?.recycle()
        bitmap = null
        worker.shutdown()
        id?.let { if (host.unbindScreenshotPin(it, this) && !isChangingConfigurations) host.registry.onContainerClosed(it) }
        super.onDestroy()
    }
}
