@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.Context
import androidx.compose.ui.platform.LocalDensity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.pico.spatial.ui.platform.stub.delegate.SpatialActivityDelegate
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.media.MediaBrowser
import com.zkwz.spatialstudio.media.MediaBrowserEntry
import com.zkwz.spatialstudio.media.androidMediaSources
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.container.SpatialContainerManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.media.HostMediaController
import com.zkwz.spatialstudio.media.MediaBenchmarkDecode
import com.zkwz.spatialstudio.media.HostMediaControllerFactory
import com.zkwz.spatialstudio.media.MediaBridgeProtocol
import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaDecodePath
import com.zkwz.spatialstudio.media.MediaLibrary
import com.zkwz.spatialstudio.media.MediaPlaybackMetrics
import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.zkwz.spatialstudio.media.MediaPlaybackState
import com.zkwz.spatialstudio.media.MediaQualityPreset
import com.zkwz.spatialstudio.media.MediaTrackType
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/** Product host media window: app-private compressed media -> Host engine -> Android Surface. */
class MediaPlayerActivity : ComponentActivity(), MediaWindowEndpoint {
    private lateinit var zoom: SharedNativeZoom
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: HostMediaController? = null
    internal var hostKeyboard: HostPcKeyboardController? = null
    private var windowId: WindowId? = null
    private var sourceFile: File? by mutableStateOf(null)
    private val spatialDelegate: SpatialActivityDelegate by spatialActivityDelegate()
    internal val screenshotSave = ScreenshotSave(this)
    private var uiSnapshot by mutableStateOf(MediaPlaybackSnapshot(MediaPlaybackState.IDLE))
    private var uiMetrics by mutableStateOf(MediaPlaybackMetrics())
    private var switchingSource = false
    private var restoredPlayback = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING)
    private var mediaId = ""
    private var lastSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.IDLE)
    private var lastMetrics = MediaPlaybackMetrics()
    private var rootView: FrameLayout? = null
    private var screenshot: WindowScreenshot? by mutableStateOf(null)
    internal fun screenshotControllerForDebug(): WindowScreenshot? = if (BuildConfig.DEBUG) screenshot else null
    private var surfaceHost: AspectRatioSurfaceContainer? = null
    private var textureView: TextureView? = null
    private var libraryActions: Map<String, () -> Unit> = emptyMap()
    private var benchmarkDecode: MediaBenchmarkDecode? = null
    private var decoderSurface: Surface? = null
    private var userSeeking = false
    private var released = false
    private var metricsTick = 0
    private var surfaceGeneration = 0
    private var surfaceUpdates = 0L
    private var firstSurfaceUpdateMs = -1L
    private var lastSurfaceUpdateMs = -1L
    private var surfaceChangedCount = 0
    private var surfaceDestroyedCount = 0
    private var configuredSurfaceBufferSize = IntSize.Zero
    private var transparentEdgePx = 0
    private var contentCornerRadiusPx = 0
    private var pendingRecreate: SurfaceRecreateRequest? = null
    private val frameExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "media-frame-probe").apply { isDaemon = true }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (released) return
            hostKeyboard?.syncVisibility()
            controller?.let { local ->
                lastSnapshot = runCatching { local.snapshot() }.getOrDefault(lastSnapshot)
                lastMetrics = runCatching { local.metrics() }.getOrDefault(lastMetrics)
                renderSnapshot(lastSnapshot)
                metricsTick++
                if (benchmarkDecode != null || metricsTick % 10 == 0) logMetrics(lastMetrics, "periodic")
            }
            if (!released) mainHandler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)
        if (data == null) {
            finish()
            return
        }
        val rawWindowId = data.getString(BUNDLE_KEY_WINDOW_ID)
        if (rawWindowId.isNullOrBlank()) {
            finish()
            return
        }
        val id = WindowId(rawWindowId)
        // Retain ownership before validation: rejected sources must also retire their registry row.
        windowId = id
        val transfer = host().contentSessions.takePlayback(id)
        val restoredPath = transfer?.path ?: savedInstanceState?.getString(BUNDLE_KEY_MEDIA_PATH)
        val relativePath = restoredPath ?: data.getString(BUNDLE_KEY_MEDIA_PATH)
        val library = restoredPath == null && data.getBoolean(BUNDLE_KEY_MEDIA_LIBRARY, false)
        if (relativePath.isNullOrBlank() && !library) {
            finish()
            return
        }
        val candidate = if (library) null else runCatching { androidMediaSources(this).resolve(checkNotNull(relativePath)) }.getOrNull()
        if (!library && candidate == null) {
            StructuredLog.event(
                LogLevel.ERROR,
                Component.MEDIA_BRIDGE,
                Events.MEDIA_PLAYBACK_STATE,
                windowId = id.raw,
                result = "error",
                fields = mapOf("state" to "rejected_source"),
            )
            finish()
            return
        }

        if (BuildConfig.DEBUG) benchmarkDecode = data.getString(BUNDLE_KEY_MEDIA_BENCHMARK_DECODE)?.let { MediaBenchmarkDecode.valueOf(it) }
        transparentEdgePx = data.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, 0).coerceAtLeast(0)
        contentCornerRadiusPx = data.getInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, 0).coerceAtLeast(0)
        if (savedInstanceState != null) {
            restoredPlayback = MediaPlaybackSnapshot(
                state = if (savedInstanceState.getBoolean("player-paused")) MediaPlaybackState.PAUSED else MediaPlaybackState.PREPARING,
                positionMs = savedInstanceState.getLong("player-position"),
                speed = savedInstanceState.getFloat("player-speed", 1f),
                volume = savedInstanceState.getFloat("player-volume", 1f),
                qualityPreset = savedInstanceState.getString("player-quality")?.let { runCatching { MediaQualityPreset.valueOf(it) }.getOrNull() } ?: MediaQualityPreset.BALANCED,
                decoderMode = savedInstanceState.getString("player-decoder")?.let { runCatching { com.zkwz.spatialstudio.media.MediaDecoderMode.valueOf(it) }.getOrNull() } ?: com.zkwz.spatialstudio.media.MediaDecoderMode.AUTO,
                audioDelayMs = savedInstanceState.getLong("player-audio-delay"),
                subtitlesEnabled = savedInstanceState.getBoolean("player-subtitles", true),
                externalSubtitles = savedInstanceState.getStringArrayList("player-external-subtitles").orEmpty(),
                tracks = listOfNotNull(
                    savedInstanceState.getInt("player-audio-track", -1).takeIf { it >= 0 }?.let { com.zkwz.spatialstudio.media.MediaTrack(it, MediaTrackType.AUDIO, selected = true) },
                    savedInstanceState.getInt("player-subtitle-track", -1).takeIf { it >= 0 }?.let { com.zkwz.spatialstudio.media.MediaTrack(it, MediaTrackType.SUBTITLE, selected = true) },
                ),
            )
        }
        transfer?.let { restoredPlayback = it.snapshot }
        sourceFile = candidate
        mediaId = relativePath?.let(MediaLibrary::stableId) ?: "library"
        host().registry.onContainerOpened(id)
        bindWindowLabel(host().registry, id)
        host().registerMediaControl(id, this)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        zoom = SharedNativeZoom(this, host(), id, transparentEdgePx)
        spatialDelegate.setSpatialContent()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (screenshot?.platformBack() == true) return
                if (host().backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) {
                    windowId?.let(host()::closeWindow)
                }
            }
        })
        val initial = zoom.initialSize(IntSize(data.getInt(BUNDLE_KEY_WINDOW_WIDTH, 1920),
            data.getInt(BUNDLE_KEY_WINDOW_HEIGHT, 1080)))
        resizePicoContainerForContent(initial.width, initial.height, "media_initial_resize")
        mainHandler.post(ticker)
    }

    @Composable
    internal fun PlayerContent() {
        val protection by (applicationContext as SpatialWindowHostProvider).windowHandProtection.collectAsState<Boolean, Boolean?>(null)

        var handLocked by androidx.compose.runtime.remember { mutableStateOf(false) }
        val keyboardMode by (applicationContext as SpatialWindowHostProvider).linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
        val dragScroll by (applicationContext as SpatialWindowHostProvider).windowDragScroll.collectAsState(false)
        val normalSoftInputMode = androidx.compose.runtime.remember { window.attributes.softInputMode }
        androidx.compose.runtime.LaunchedEffect(keyboardMode) {
            window.setSoftInputMode(if (keyboardMode == LinuxKeyboardMode.FULL)
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                else normalSoftInputMode)
        }
        val keyboard = androidx.compose.runtime.remember { HostPcKeyboardController(restoreWindow = { windowId?.let { (applicationContext as SpatialWindowHostProvider).windowHost.restoreWindow(it) } }, nonEditingKey = ::handleHostPcKey) }
        androidx.compose.runtime.DisposableEffect(keyboard) { hostKeyboard = keyboard; onDispose { if (hostKeyboard === keyboard) hostKeyboard = null } }
        WindowSideControls(protection,beforeOpenBuiltinKeyboard=keyboard::closeSystemKeyboard,
            onKeyboardAttach = { keyboard.shortcut = it }, onKeyboardDetach = { if (keyboard.shortcut === it) keyboard.shortcut = null },
            windowKey = windowId?.raw.orEmpty(), onLockedChanged = { handLocked = it },
            zoomPercent = zoom.percent, onZoom = zoom::select,
            translationState = screenshot?.translationState,
            onOpenTranslation = { screenshotController()?.openTranslation() })
        HostPcKeyboardContent(keyboard, keyboardMode == LinuxKeyboardMode.FULL, owner=windowId,builtin=keyboardMode==LinuxKeyboardMode.BUILTIN) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWindowHandLocked provides handLocked, LocalHostDragScrollEnabled provides dragScroll,
            LocalDensity provides zoom.bodyDensity()) {
        MediaPlayerContent(filesDir, sourceFile, uiSnapshot,
            videoView = { buildView(sourceFile?.name.orEmpty()) },
            chooseFile = ::selectFile,
            command = { execute(it) },
            visibleFiles = { libraryActions = it },
            edgePx = transparentEdgePx, cornerPx = contentCornerRadiusPx,
        )
        screenshot?.ControlsPanel()
            screenshotSave.notice.Content()
            ScreenshotSavePanel(screenshotSave)
        }
        }
    }

    private fun handleHostPcKey(event: android.view.KeyEvent) {
        if (host().desktopShortcutPresses.consumeExisting(event.keyCode, event.downTime,
                event.action == android.view.KeyEvent.ACTION_UP, event.repeatCount > 0)) return
        if (screenshotController()?.key(event) == true) return
        if (event.action != android.view.KeyEvent.ACTION_DOWN) return
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_SPACE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (uiSnapshot.state == MediaPlaybackState.PLAYING) execute(MediaCommand.Pause)
                else if (uiSnapshot.state in setOf(MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED)) execute(MediaCommand.Play)
            }
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (uiSnapshot.durationMs > 0) execute(MediaCommand.SeekTo((uiSnapshot.positionMs - 5000).coerceAtLeast(0)))
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (uiSnapshot.durationMs > 0) execute(MediaCommand.SeekTo((uiSnapshot.positionMs + 5000).coerceAtMost(uiSnapshot.durationMs)))
        }
    }

    private fun selectFile(entry: MediaBrowserEntry, subtitle: Boolean) {
        if (released || switchingSource) return
        frameExecutor.execute {
            val file = runCatching {
                androidMediaSources(this).resolve(entry.relativePath, subtitle)
            }.getOrNull()
            mainHandler.post {
                if (released || file == null) return@post
                if (subtitle) {
                    execute(MediaCommand.AddExternalSubtitle(entry.relativePath))
                    execute(MediaCommand.SetSubtitlesEnabled(true))
                } else {
                    switchingSource = true
                    val previous = controller
                    val start = {
                        if (!released) {
                            controller = null
                            restoredPlayback = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING)
                            lastSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING)
                            uiSnapshot = lastSnapshot
                            lastMetrics = MediaPlaybackMetrics()
                            uiMetrics = lastMetrics
                            sourceFile = file
                            mediaId = MediaLibrary.stableId(entry.relativePath)
                            configuredSurfaceBufferSize = IntSize.Zero
                            surfaceUpdates = 0
                            firstSurfaceUpdateMs = -1
                            lastSurfaceUpdateMs = -1
                            switchingSource = false
                            textureView?.surfaceTexture?.takeIf { textureView?.isAvailable == true }?.let(::attachSurface)
                        }
                        Unit
                    }
                    if (previous == null) start() else previous.release { start() }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val playback = controller?.snapshot() ?: lastSnapshot
        outState.putLong("player-position", playback.positionMs)
        outState.putBoolean("player-paused", playback.state in setOf(MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED))
        outState.putFloat("player-speed", playback.speed)
        outState.putFloat("player-volume", playback.volume)
        outState.putString("player-quality", playback.qualityPreset.name)
        outState.putString("player-decoder", playback.decoderMode.name)
        outState.putLong("player-audio-delay", playback.audioDelayMs)
        outState.putBoolean("player-subtitles", playback.subtitlesEnabled)
        outState.putStringArrayList("player-external-subtitles", ArrayList(playback.externalSubtitles))
        outState.putInt("player-audio-track", playback.tracks.firstOrNull { it.type == MediaTrackType.AUDIO && it.selected }?.id ?: -1)
        outState.putInt("player-subtitle-track", playback.tracks.firstOrNull { it.type == MediaTrackType.SUBTITLE && it.selected }?.id ?: -1)
        sourceFile?.let { outState.putString(BUNDLE_KEY_MEDIA_PATH, it.canonicalFile.relativeTo(filesDir.canonicalFile).invariantSeparatorsPath) }
        super.onSaveInstanceState(outState)
    }

    override fun selectLibraryMediaForDebug(relativePath: String): Boolean =
        BuildConfig.DEBUG && !released && libraryActions[relativePath]?.let { it(); true } == true

    override fun execute(command: MediaCommand): MediaPlaybackSnapshot {
        check(Looper.myLooper() == Looper.getMainLooper()) { "media controls require main thread" }
        if (command == MediaCommand.Close) {
            logControl(command)
            finish()
            return lastSnapshot
        }
        val local = controller ?: return lastSnapshot
        logControl(command)
        lastSnapshot = local.execute(command)
        renderSnapshot(lastSnapshot)
        return lastSnapshot
    }

    override fun captureFrame(requestId: String): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper()) { "media frame capture requires main thread" }
        val view = textureView ?: return false
        val source = sourceFile ?: return false
        val snapshot = controller?.snapshot() ?: return false
        if (snapshot.state != MediaPlaybackState.PAUSED || !view.isAvailable || decoderSurface?.isValid != true) {
            logFrameProbeFailure(requestId, snapshot.positionMs, "requires_paused_valid_surface")
            return false
        }
        val captureSize = limitVideoCaptureSize(
            view.width,
            view.height,
            MAX_FRAME_PROBE_WIDTH,
            MAX_FRAME_PROBE_HEIGHT,
        )
        if (captureSize == androidx.compose.ui.unit.IntSize.Zero) {
            logFrameProbeFailure(requestId, snapshot.positionMs, "texture_view_not_laid_out")
            return false
        }
        val actual = view.getBitmap(captureSize.width, captureSize.height)
        if (actual == null) {
            logFrameProbeFailure(requestId, snapshot.positionMs, "texture_bitmap_unavailable")
            return false
        }
        val root = rootView
        if (root == null || root.width <= 0 || root.height <= 0) {
            actual.recycle()
            logFrameProbeFailure(requestId, snapshot.positionMs, "window_not_laid_out")
            return false
        }
        val windowCaptureSize = limitVideoCaptureSize(
            root.width,
            root.height,
            MAX_FRAME_PROBE_WIDTH,
            MAX_FRAME_PROBE_HEIGHT,
        )
        val windowFrame = Bitmap.createBitmap(
            windowCaptureSize.width,
            windowCaptureSize.height,
            Bitmap.Config.ARGB_8888,
        )
        Canvas(windowFrame).apply {
            scale(
                windowCaptureSize.width.toFloat() / root.width,
                windowCaptureSize.height.toFloat() / root.height,
            )
            root.draw(this)
        }
        frameExecutor.execute {
            analyzeAndPersistFrame(
                requestId,
                snapshot.positionMs,
                source,
                actual,
                windowFrame,
                root.width,
                root.height,
            )
        }
        return true
    }

    override fun recreateSurface(requestId: String): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper()) { "media surface recreation requires main thread" }
        if (pendingRecreate != null) return false
        val host = surfaceHost ?: return false
        val view = textureView ?: return false
        val snapshot = controller?.snapshot() ?: return false
        if (snapshot.state !in setOf(MediaPlaybackState.PLAYING, MediaPlaybackState.PAUSED)) return false
        val request = SurfaceRecreateRequest(
            requestId = requestId,
            beforeGeneration = surfaceGeneration,
            beforeDestroyedCount = surfaceDestroyedCount,
            beforePositionMs = snapshot.positionMs,
            beforeState = snapshot.state,
        )
        pendingRecreate = request
        logSurfaceLifecycle("recreate_requested", requestId, snapshot, result = "ok")
        host.removeView(view)
        mainHandler.postDelayed({
            if (released || pendingRecreate !== request) return@postDelayed
            host.addView(
                view,
                0,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
        }, SURFACE_RECREATE_DETACH_MS)
        mainHandler.postDelayed({ completeSurfaceRecreate(request) }, SURFACE_RECREATE_TIMEOUT_MS)
        return true
    }

    override fun resizeWindow(width: Int, height: Int): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper()) { "media resize requires main thread" }
        return resizePicoContainerForContent(width, height, "media_resize_requested")
    }

    private fun resizePicoContainerForContent(width: Int, height: Int, state: String): Boolean {
        val requested = framedContentSize(width, height, transparentEdgePx)
        return runCatching {
            val containerId = retrievePicoContainerId(this)
            SpatialContainerManager.resizeWindowContainer(
                containerId,
                requested.container.width,
                requested.container.height,
            )
            StructuredLog.event(
                LogLevel.INFO,
                Component.WINDOW_HOST,
                Events.SURFACE_CHANGED,
                windowId = windowId?.raw,
                result = "ok",
                fields = mapOf(
                    "state" to state,
                    "containerId" to containerId.toString(),
                    "requestedContentSize" to
                        "${requested.content.width}x${requested.content.height}",
                    "requestedContainerSize" to
                        "${requested.container.width}x${requested.container.height}",
                    "transparentEdgePx" to requested.edgePx.toString(),
                ),
            )
            true
        }.onFailure { error ->
            StructuredLog.event(
                LogLevel.WARN,
                Component.WINDOW_HOST,
                Events.SURFACE_CHANGED,
                windowId = windowId?.raw,
                result = "error",
                fields = mapOf(
                    "state" to "media_resize_failed",
                    "detail" to (error.message ?: error.javaClass.simpleName),
                ),
            )
        }.getOrDefault(false)
    }

    private fun screenshotController(): WindowScreenshot? {
        screenshot?.let { return it }
        val id = windowId ?: return null
        val root = findViewById<FrameLayout>(android.R.id.content) ?: return null
        return WindowScreenshot(this, id, root,
            contentBounds = { android.graphics.Rect(transparentEdgePx, transparentEdgePx,
                root.width - transparentEdgePx, root.height - transparentEdgePx) },
            cornerRadiusPx = contentCornerRadiusPx,
            backInputCoordinator = host().backInputCoordinator,
            saveDialog = screenshotSave,
            completeCapture = ::completeScreenshotCapture,
            copyToGuest = { (applicationContext as? SpatialWindowHostProvider)?.surfaceSink?.clipboardSetImage(it) }
        ).also { screenshot = it }
    }

    /** Window PixelCopy carries Compose chrome; TextureView owns the separately produced video pixels. */
    private fun completeScreenshotCapture(target: Bitmap, area: android.graphics.Rect): Boolean {
        val canvas = Canvas(target)
        if (contentCornerRadiusPx > 0) canvas.clipPath(Path().apply {
            addRoundRect(0f, 0f, target.width.toFloat(), target.height.toFloat(), contentCornerRadiusPx.toFloat(),
                contentCornerRadiusPx.toFloat(), Path.Direction.CW)
        })
        val underneath = android.graphics.Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OVER)
            isFilterBitmap = false
        }
        if (sourceFile != null) {
            val video = textureView ?: return false
            if (!video.isAvailable || decoderSurface?.isValid != true || surfaceUpdates == 0L ||
                video.width <= 0 || video.height <= 0 || video.width.toLong() * video.height > WindowScreenshot.MAX_PIXELS) return false
            val actual = video.getBitmap(video.width, video.height) ?: return false
            try {
                val location = IntArray(2).also(video::getLocationInWindow)
                val content = findViewById<FrameLayout>(android.R.id.content)
                val origin = IntArray(2).also(content::getLocationInWindow)
                val left = location[0] - origin[0] - area.left
                val top = location[1] - origin[1] - area.top
                canvas.drawBitmap(actual, null, android.graphics.Rect(left, top, left + video.width, top + video.height), underneath)
            } finally { actual.recycle() }
        }
        // The product's content background and aspect-ratio letterbox are black; leave the outer frame out.
        underneath.color = Color.BLACK
        canvas.drawRect(0f, 0f, target.width.toFloat(), target.height.toFloat(), underneath)
        return true
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // A desktop chord claimed in Full keeps its Up out of this window's keyboard.
        if (host().desktopShortcutPresses.consumeExisting(event.keyCode, event.downTime,
                event.action == android.view.KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
        if (screenshotController()?.key(event) == true) return true
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                host().backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())) {
                windowId?.let(host()::closeWindow)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
        if (screenshotController()?.motion(event) == true) true else super.dispatchTouchEvent(event)

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        if (screenshotController()?.motion(event) == true) true else super.dispatchGenericMotionEvent(event)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) screenshot?.focusLost()
    }

    override fun onDestroy() {
        screenshot?.destroy()
        screenshot = null
        if (!released) {
            released = true
            mainHandler.removeCallbacks(ticker)
            pendingRecreate = null
            frameExecutor.shutdownNow()
            val oldSurface = decoderSurface
            val oldController = controller
            windowId?.let { id ->
                if (host().retiringToStage(id)) sourceFile?.let { file ->
                    host().contentSessions.savePlayback(id, file, oldController?.snapshot() ?: restoredPlayback)
                }
            }
            val finalMetrics = oldController?.release { oldSurface?.release() }
            if (oldController == null) oldSurface?.release()
            if (finalMetrics != null) logMetrics(finalMetrics, "release")
            decoderSurface = null
            windowId?.let { id ->
                host().unregisterMediaControl(id, this)
                host().onHostWindowDestroyed(id)
            }
        }
        super.onDestroy()
        controller = null
    }

    private fun buildView(title: String): FrameLayout {
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        rootView = root
        val content = RoundedClipFrameLayout(this, contentCornerRadiusPx.toFloat()).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.BLACK)
                cornerRadius = contentCornerRadiusPx.toFloat()
            }
            if (contentCornerRadiusPx > 0) {
                outlineProvider = RoundRectOutlineProvider(contentCornerRadiusPx.toFloat())
                clipToOutline = true
            }
        }
        val host = AspectRatioSurfaceContainer(this).apply { setBackgroundColor(Color.BLACK) }
        surfaceHost = host
        val videoTexture = TextureView(this).apply {
            keepScreenOn = true
            if (contentCornerRadiusPx > 0) {
                outlineProvider = RoundRectOutlineProvider(contentCornerRadiusPx.toFloat())
                clipToOutline = true
            }
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(
                    surfaceTexture: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) {
                    surfaceGeneration++
                    configuredSurfaceBufferSize.takeUnless { it == IntSize.Zero }?.let { requested ->
                        surfaceTexture.setDefaultBufferSize(requested.width, requested.height)
                    }
                    attachSurface(surfaceTexture)
                    logSurfaceLifecycle("created", pendingRecreate?.requestId.orEmpty(), controller?.snapshot(), "ok")
                }

                override fun onSurfaceTextureSizeChanged(
                    surfaceTexture: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) {
                    surfaceChangedCount++
                    logSurfaceLifecycle("changed", "", controller?.snapshot(), "ok")
                }

                override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                    surfaceDestroyedCount++
                    val oldSurface = decoderSurface
                    val local = controller
                    if (local != null) local.attachSurface(null) {
                        oldSurface?.release()
                        surfaceTexture.release()
                    } else {
                        oldSurface?.release()
                        surfaceTexture.release()
                    }
                    decoderSurface = null
                    logSurfaceLifecycle("destroyed", pendingRecreate?.requestId.orEmpty(), controller?.snapshot(), "ok")
                    return false // owner releases only after native producer teardown completes
                }

                override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
                    lastSurfaceUpdateMs = SystemClock.elapsedRealtime()
                    if (firstSurfaceUpdateMs < 0L) firstSurfaceUpdateMs = lastSurfaceUpdateMs
                    surfaceUpdates++
                }
            }
        }
        textureView = videoTexture
        host.addView(
            videoTexture,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        content.addView(
            host,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        root.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply {
                setMargins(
                    transparentEdgePx,
                    transparentEdgePx,
                    transparentEdgePx,
                    transparentEdgePx,
                )
            },
        )
        return root
    }

    private fun attachSurface(surfaceTexture: SurfaceTexture) {
        val oldSurface = decoderSurface
        val surface = Surface(surfaceTexture)
        decoderSurface = surface
        val existing = controller
        if (existing != null) {
            existing.attachSurface(surface) { oldSurface?.release() }
            return
        }
        val source = sourceFile ?: return
        oldSurface?.release()
        controller = try {
            HostMediaControllerFactory.create(this, source, surface, benchmarkDecode, restoredPlayback) { snapshot ->
                val previous = lastSnapshot
                lastSnapshot = snapshot
                renderSnapshot(snapshot)
                if (previous.state != snapshot.state || previous.width != snapshot.width ||
                    previous.height != snapshot.height || previous.error != snapshot.error ||
                    previous.backend != snapshot.backend || previous.commandError != snapshot.commandError ||
                    previous.volume != snapshot.volume || previous.speed != snapshot.speed ||
                    previous.qualityPreset != snapshot.qualityPreset || previous.tracks != snapshot.tracks ||
                    previous.decoderMode != snapshot.decoderMode || previous.audioDelayMs != snapshot.audioDelayMs ||
                    previous.subtitlesEnabled != snapshot.subtitlesEnabled ||
                    (snapshot.state == MediaPlaybackState.PAUSED && previous.positionMs != snapshot.positionMs)
                ) logSnapshot(snapshot)
            }
        } catch (t: Throwable) {
            lastSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.ERROR, error = t.javaClass.simpleName)
            logSnapshot(lastSnapshot)
            renderSnapshot(lastSnapshot)
            null
        }
    }

    private fun renderSnapshot(snapshot: MediaPlaybackSnapshot) {
        surfaceHost?.setVideoSize(snapshot.width, snapshot.height)
        nextVideoBufferSize(configuredSurfaceBufferSize, snapshot.width, snapshot.height)?.let { requested ->
            textureView?.surfaceTexture?.setDefaultBufferSize(requested.width, requested.height)
            configuredSurfaceBufferSize = requested
            logSurfaceLifecycle("buffer_configured", "", snapshot, "ok")
        }
        uiSnapshot = snapshot
        uiMetrics = lastMetrics
    }

    private fun logSnapshot(snapshot: MediaPlaybackSnapshot) {
        val id = windowId ?: return
        StructuredLog.event(
            if (snapshot.state == MediaPlaybackState.ERROR) LogLevel.ERROR else LogLevel.INFO,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_PLAYBACK_STATE,
            windowId = id.raw,
            result = if (snapshot.state == MediaPlaybackState.ERROR) "error" else "ok",
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "sourceName" to (sourceFile?.name ?: ""),
                "state" to snapshot.state.name,
                "positionMs" to snapshot.positionMs.toString(),
                "durationMs" to snapshot.durationMs.toString(),
                "width" to snapshot.width.toString(),
                "height" to snapshot.height.toString(),
                "volume" to String.format(Locale.US, "%.2f", snapshot.volume),
                "speed" to String.format(Locale.US, "%.2f", snapshot.speed),
                "qualityPreset" to snapshot.qualityPreset.name,
                "decoderMode" to snapshot.decoderMode.name,
                "audioDelayMs" to snapshot.audioDelayMs.toString(),
                "subtitlesEnabled" to snapshot.subtitlesEnabled.toString(),
                "audioTracks" to snapshot.tracks.count { it.type == MediaTrackType.AUDIO }.toString(),
                "subtitleTracks" to snapshot.tracks.count { it.type == MediaTrackType.SUBTITLE }.toString(),
                "backend" to snapshot.backend?.name.orEmpty(),
                "fallbackReason" to snapshot.fallbackReason,
                "commandError" to snapshot.commandError.orEmpty(),
                "detail" to (snapshot.error ?: ""),
            ),
        )
    }

    private fun logControl(command: MediaCommand) {
        val id = windowId ?: return
        val fields = mutableMapOf(
            "protocol" to MediaBridgeProtocol.VERSION.toString(),
            "mediaId" to mediaId,
            "command" to command.javaClass.simpleName,
        )
        if (command is MediaCommand.SeekTo) fields["positionMs"] = command.positionMs.toString()
        if (command is MediaCommand.SetVolume) fields["volume"] = String.format(Locale.US, "%.2f", command.volume)
        if (command is MediaCommand.SetSpeed) fields["speed"] = String.format(Locale.US, "%.2f", command.speed)
        if (command is MediaCommand.SetQualityPreset) fields["preset"] = command.preset.name
        StructuredLog.event(
            LogLevel.INFO,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_PLAYBACK_CONTROL,
            windowId = id.raw,
            result = "ok",
            fields = fields,
        )
    }

    private fun logMetrics(metrics: MediaPlaybackMetrics, reason: String) {
        val id = windowId ?: return
        StructuredLog.event(
            LogLevel.INFO,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_PLAYBACK_METRICS,
            windowId = id.raw,
            result = when { metrics.errors < 0 -> "unknown"; metrics.errors == 0 -> "ok"; else -> "error" },
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "reason" to reason,
                "benchmarkDecode" to benchmarkDecode?.name.orEmpty(),
                "decoderDrops" to metrics.decoderDrops.toString(),
                "outputDrops" to metrics.outputDrops.toString(),
                "currentVo" to metrics.currentVo,
                "positionMs" to lastSnapshot.positionMs.toString(),
                "frames" to metrics.framesPlayed.toString(),
                // Texture updates are not decoder frames or PICO optical presentation.
                "surfaceUpdates" to surfaceUpdates.toString(),
                "surfaceUpdateSpanMs" to if (firstSurfaceUpdateMs >= 0L) {
                    (lastSurfaceUpdateMs - firstSurfaceUpdateMs).toString()
                } else "-1",
                "surfaceGeneration" to surfaceGeneration.toString(),
                "droppedFrames" to metrics.framesDropped.toString(),
                "playingMs" to metrics.playingMs.toString(),
                "errors" to metrics.errors.toString(),
                "videoMime" to metrics.videoMime,
                "videoCodec" to metrics.videoCodec,
                "audioMime" to metrics.audioMime,
                "audioCodec" to metrics.audioCodec,
                "backend" to metrics.backend.name,
                "decodePath" to metrics.decodePath.name,
                "outputPath" to metrics.outputPath.name,
                "hwdecApi" to metrics.hwdecApi,
                "playbackRestartObservedMs" to metrics.playbackRestartObservedMs.toString(),
                "avSyncDeltaMs" to if (metrics.avSyncDeltaMs.isFinite()) {
                    String.format(Locale.US, "%.3f", metrics.avSyncDeltaMs)
                } else "",
                "fallbackReason" to metrics.fallbackReason,
            ),
        )
    }

    private fun analyzeAndPersistFrame(
        requestId: String,
        positionMs: Long,
        source: File,
        actual: Bitmap,
        windowFrame: Bitmap,
        windowWidth: Int,
        windowHeight: Int,
    ) {
        var reference: Bitmap? = null
        try {
            reference = decodeReferenceFrame(source, positionMs, actual.width, actual.height)
                ?: error("reference frame unavailable")
            val actualPixels = samplePixels(actual)
            val referencePixels = samplePixels(reference)
            val actualStats = MediaFrameAnalyzer.statistics(actualPixels, SAMPLE_WIDTH, SAMPLE_HEIGHT)
            val referenceStats = MediaFrameAnalyzer.statistics(referencePixels, SAMPLE_WIDTH, SAMPLE_HEIGHT)
            val similarity = MediaFrameAnalyzer.similarity(actualPixels, referencePixels)
            val windowPixels = IntArray(windowFrame.width * windowFrame.height).also { pixels ->
                windowFrame.getPixels(
                    pixels,
                    0,
                    windowFrame.width,
                    0,
                    0,
                    windowFrame.width,
                    windowFrame.height,
                )
            }
            val windowAlpha = analyzeMediaWindowFrameAlpha(
                pixels = windowPixels,
                bitmapWidth = windowFrame.width,
                bitmapHeight = windowFrame.height,
                sourceWidth = windowWidth,
                sourceHeight = windowHeight,
                transparentEdgePx = transparentEdgePx,
                contentCornerRadiusPx = contentCornerRadiusPx,
            )
            val safeRequestId = requestId.filter { it.isLetterOrDigit() || it in "._-" }.take(96)
            val outputDir = File(cacheDir, FRAME_PROBE_DIR).apply { mkdirs() }
            val actualFile = File(outputDir, "$safeRequestId-actual.png")
            val referenceFile = File(outputDir, "$safeRequestId-reference.png")
            val windowFile = File(outputDir, "$safeRequestId-window.png")
            writePng(actual, actualFile)
            writePng(reference, referenceFile)
            writePng(windowFrame, windowFile)
            mainHandler.post {
                if (!released) {
                    logFrameProbe(
                        requestId = safeRequestId,
                        positionMs = positionMs,
                        actual = actualStats,
                        reference = referenceStats,
                        similarity = similarity,
                        frameWidth = actual.width,
                        frameHeight = actual.height,
                        actualFile = actualFile.name,
                        referenceFile = referenceFile.name,
                        windowFile = windowFile.name,
                        windowAlpha = windowAlpha,
                    )
                }
            }
        } catch (t: Throwable) {
            mainHandler.post {
                if (!released) {
                    logFrameProbeFailure(requestId, positionMs, t.javaClass.simpleName)
                }
            }
        } finally {
            reference?.recycle()
            actual.recycle()
            windowFrame.recycle()
        }
    }

    private fun decodeReferenceFrame(
        source: File,
        positionMs: Long,
        targetWidth: Int,
        targetHeight: Int,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                retriever.setDataSource(descriptor.fileDescriptor)
            }
            retriever.getScaledFrameAtTime(
                positionMs * 1_000L,
                MediaMetadataRetriever.OPTION_CLOSEST,
                targetWidth,
                targetHeight,
            )
        } finally {
            retriever.close()
        }
    }

    private fun samplePixels(bitmap: Bitmap): IntArray {
        val scaled = Bitmap.createScaledBitmap(bitmap, SAMPLE_WIDTH, SAMPLE_HEIGHT, true)
        return try {
            IntArray(SAMPLE_WIDTH * SAMPLE_HEIGHT).also { pixels ->
                scaled.getPixels(pixels, 0, SAMPLE_WIDTH, 0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT)
            }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private fun writePng(bitmap: Bitmap, output: File) {
        FileOutputStream(output).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private fun logFrameProbe(
        requestId: String,
        positionMs: Long,
        actual: MediaFrameStatistics,
        reference: MediaFrameStatistics,
        similarity: MediaFrameSimilarity,
        frameWidth: Int,
        frameHeight: Int,
        actualFile: String,
        referenceFile: String,
        windowFile: String,
        windowAlpha: MediaWindowFrameAlpha,
    ) {
        val id = windowId ?: return
        val passed = actual.contentPass && reference.contentPass && similarity.referencePass && windowAlpha.pass
        StructuredLog.event(
            if (passed) LogLevel.INFO else LogLevel.ERROR,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_FRAME_PROBE,
            windowId = id.raw,
            result = if (passed) "ok" else "error",
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "requestId" to requestId,
                "positionMs" to positionMs.toString(),
                "width" to frameWidth.toString(),
                "height" to frameHeight.toString(),
                "sampleWidth" to actual.width.toString(),
                "sampleHeight" to actual.height.toString(),
                "frameHash" to actual.hash,
                "referenceHash" to reference.hash,
                "quantizedColors" to actual.quantizedColors.toString(),
                "lumaMin" to actual.lumaMin.toString(),
                "lumaMax" to actual.lumaMax.toString(),
                "lumaMean" to String.format(Locale.US, "%.3f", actual.lumaMean),
                "uniqueRows" to actual.uniqueRows.toString(),
                "uniqueColumns" to actual.uniqueColumns.toString(),
                "horizontalDelta" to String.format(Locale.US, "%.3f", actual.horizontalDelta),
                "verticalDelta" to String.format(Locale.US, "%.3f", actual.verticalDelta),
                "lumaCorrelation" to String.format(Locale.US, "%.6f", similarity.lumaCorrelation),
                "rgbMae" to String.format(Locale.US, "%.3f", similarity.rgbMeanAbsoluteError),
                "contentPass" to actual.contentPass.toString(),
                "referencePass" to similarity.referencePass.toString(),
                "actualFile" to actualFile,
                "referenceFile" to referenceFile,
                "windowFile" to windowFile,
                "outerFrameTransparent" to windowAlpha.outerFrameTransparent.toString(),
                "contentCornersTransparent" to windowAlpha.contentCornersTransparent.toString(),
                "contentInteriorOpaque" to windowAlpha.contentInteriorOpaque.toString(),
                "outerCornerAlpha" to windowAlpha.outerCornerAlpha.joinToString(","),
                "contentCornerAlpha" to windowAlpha.contentCornerAlpha.joinToString(","),
                "contentInteriorAlpha" to windowAlpha.contentInteriorAlpha.joinToString(","),
            ),
        )
    }

    private fun logFrameProbeFailure(requestId: String, positionMs: Long, detail: String) {
        val id = windowId ?: return
        StructuredLog.event(
            LogLevel.ERROR,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_FRAME_PROBE,
            windowId = id.raw,
            result = "error",
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "requestId" to requestId.take(96),
                "positionMs" to positionMs.toString(),
                "detail" to detail.take(96),
            ),
        )
    }

    private fun completeSurfaceRecreate(request: SurfaceRecreateRequest) {
        if (released || pendingRecreate !== request) return
        val snapshot = controller?.snapshot()
        val passed = snapshot != null &&
            surfaceGeneration > request.beforeGeneration &&
            surfaceDestroyedCount > request.beforeDestroyedCount &&
            mediaPositionRestored(request.beforeState, request.beforePositionMs, snapshot) &&
            textureView?.isAvailable == true && decoderSurface?.isValid == true
        logSurfaceLifecycle(
            phase = "recreate_completed",
            requestId = request.requestId,
            snapshot = snapshot,
            result = if (passed) "ok" else "error",
            beforeGeneration = request.beforeGeneration,
            beforeDestroyedCount = request.beforeDestroyedCount,
            beforePositionMs = request.beforePositionMs,
        )
        pendingRecreate = null
    }

    private fun logSurfaceLifecycle(
        phase: String,
        requestId: String,
        snapshot: MediaPlaybackSnapshot?,
        result: String,
        beforeGeneration: Int = surfaceGeneration,
        beforeDestroyedCount: Int = surfaceDestroyedCount,
        beforePositionMs: Long = snapshot?.positionMs ?: 0L,
    ) {
        val id = windowId ?: return
        StructuredLog.event(
            if (result == "ok") LogLevel.INFO else LogLevel.ERROR,
            Component.MEDIA_BRIDGE,
            Events.MEDIA_SURFACE_LIFECYCLE,
            windowId = id.raw,
            result = result,
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "requestId" to requestId.take(96),
                "phase" to phase,
                "beforeGeneration" to beforeGeneration.toString(),
                "generation" to surfaceGeneration.toString(),
                "changedCount" to surfaceChangedCount.toString(),
                "beforeDestroyedCount" to beforeDestroyedCount.toString(),
                "destroyedCount" to surfaceDestroyedCount.toString(),
                "beforePositionMs" to beforePositionMs.toString(),
                "positionMs" to (snapshot?.positionMs ?: 0L).toString(),
                "state" to (snapshot?.state?.name ?: "NONE"),
                "surfaceValid" to
                    (textureView?.isAvailable == true && decoderSurface?.isValid == true).toString(),
                "configuredBufferSize" to configuredSurfaceBufferSize.let { "${it.width}x${it.height}" },
                "surfaceSize" to configuredSurfaceBufferSize.let { "${it.width}x${it.height}" },
                "viewSize" to textureView?.let { "${it.width}x${it.height}" }.orEmpty(),
                "windowSize" to rootView?.let { "${it.width}x${it.height}" }.orEmpty(),
                "presentationLayer" to "texture_view",
                "contentCornerRadiusPx" to contentCornerRadiusPx.toString(),
            ),
        )
    }

    private fun host(): SpatialWindowHost =
        (applicationContext as SpatialWindowHostProvider).windowHost

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private data class SurfaceRecreateRequest(
        val requestId: String,
        val beforeGeneration: Int,
        val beforeDestroyedCount: Int,
        val beforePositionMs: Long,
        val beforeState: MediaPlaybackState,
    )

    private class AspectRatioSurfaceContainer(context: Context) : FrameLayout(context) {
        private var videoWidth = 0
        private var videoHeight = 0

        fun setVideoSize(width: Int, height: Int) {
            if (width <= 0 || height <= 0 || (width == videoWidth && height == videoHeight)) return
            videoWidth = width
            videoHeight = height
            requestLayout()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val child = getChildAt(0) ?: return
            val availableWidth = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
            val availableHeight = (measuredHeight - paddingTop - paddingBottom).coerceAtLeast(0)
            val fitted = fitVideoSurface(availableWidth, availableHeight, videoWidth, videoHeight)
            child.measure(
                View.MeasureSpec.makeMeasureSpec(fitted.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(fitted.height, View.MeasureSpec.EXACTLY),
            )
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val child = getChildAt(0) ?: return
            val contentWidth = right - left - paddingLeft - paddingRight
            val contentHeight = bottom - top - paddingTop - paddingBottom
            val childLeft = paddingLeft + (contentWidth - child.measuredWidth) / 2
            val childTop = paddingTop + (contentHeight - child.measuredHeight) / 2
            child.layout(
                childLeft,
                childTop,
                childLeft + child.measuredWidth,
                childTop + child.measuredHeight,
            )
        }
    }

    private class RoundRectOutlineProvider(private val radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private class RoundedClipFrameLayout(
        context: Context,
        private val radiusPx: Float,
    ) : FrameLayout(context) {
        private val clipPath = Path()
        private val clipBounds = RectF()

        override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
            super.onSizeChanged(width, height, oldWidth, oldHeight)
            clipBounds.set(0f, 0f, width.toFloat(), height.toFloat())
            clipPath.reset()
            clipPath.addRoundRect(clipBounds, radiusPx, radiusPx, Path.Direction.CW)
        }

        override fun dispatchDraw(canvas: Canvas) {
            if (radiusPx <= 0f) {
                super.dispatchDraw(canvas)
                return
            }
            val checkpoint = canvas.save()
            canvas.clipPath(clipPath)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(checkpoint)
        }
    }

    companion object {
        private const val SAMPLE_WIDTH = 96
        private const val SAMPLE_HEIGHT = 54
        private const val MAX_FRAME_PROBE_WIDTH = 1920
        private const val MAX_FRAME_PROBE_HEIGHT = 1080
        private const val FRAME_PROBE_DIR = "media-frame-probe"
        private const val SURFACE_RECREATE_DETACH_MS = 500L
        private const val SURFACE_RECREATE_TIMEOUT_MS = 5_000L
    }
}
