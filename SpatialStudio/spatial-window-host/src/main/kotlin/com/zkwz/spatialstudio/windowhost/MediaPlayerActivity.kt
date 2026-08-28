@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.container.SpatialContainerManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.media.FrameworkMediaController
import com.zkwz.spatialstudio.media.MediaBridgeProtocol
import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaLibrary
import com.zkwz.spatialstudio.media.MediaPlaybackMetrics
import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.zkwz.spatialstudio.media.MediaPlaybackState
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/** Product host media window: compressed private FD -> Android decoder/audio -> PICO Surface. */
class MediaPlayerActivity : ComponentActivity(), MediaWindowEndpoint {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: FrameworkMediaController? = null
    private var windowId: WindowId? = null
    private var sourceFile: File? = null
    private var mediaId = ""
    private var lastSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.IDLE)
    private var playButton: Button? = null
    private var seekBar: SeekBar? = null
    private var statusText: TextView? = null
    private var rootView: FrameLayout? = null
    private var surfaceHost: AspectRatioSurfaceContainer? = null
    private var surfaceView: SurfaceView? = null
    private var userSeeking = false
    private var released = false
    private var metricsTick = 0
    private var surfaceGeneration = 0
    private var surfaceChangedCount = 0
    private var surfaceDestroyedCount = 0
    private var configuredSurfaceBufferSize = IntSize.Zero
    private var transparentEdgePx = 0
    private var pendingRecreate: SurfaceRecreateRequest? = null
    private val frameExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "media-frame-probe").apply { isDaemon = true }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (released) return
            controller?.let { local ->
                lastSnapshot = runCatching { local.snapshot() }.getOrDefault(lastSnapshot)
                renderSnapshot(lastSnapshot)
                metricsTick++
                if (metricsTick % 10 == 0) logMetrics(local.metrics(), "periodic")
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
        val relativePath = data.getString(BUNDLE_KEY_MEDIA_PATH)
        if (rawWindowId.isNullOrBlank() || relativePath.isNullOrBlank()) {
            finish()
            return
        }
        val id = WindowId(rawWindowId)
        val homeRoot = File(filesDir, "linux/home").canonicalFile
        val candidate = File(filesDir, relativePath).canonicalFile
        if (!candidate.toPath().startsWith(homeRoot.toPath()) || !MediaLibrary.isSupportedFile(candidate)) {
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

        windowId = id
        transparentEdgePx = data.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, 0).coerceAtLeast(0)
        sourceFile = candidate
        mediaId = MediaLibrary.stableId(relativePath)
        host().registry.onContainerOpened(id)
        host().registerMediaControl(id, this)
        setContentView(buildView(data.getString(BUNDLE_KEY_MEDIA_TITLE).orEmpty().ifBlank { candidate.name }))
        resizePicoContainerForContent(
            data.getInt(BUNDLE_KEY_WINDOW_WIDTH, 1920),
            data.getInt(BUNDLE_KEY_WINDOW_HEIGHT, 1080),
            "media_initial_resize",
        )
        mainHandler.post(ticker)
    }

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
        val view = surfaceView ?: return false
        val source = sourceFile ?: return false
        val snapshot = controller?.snapshot() ?: return false
        if (snapshot.state != MediaPlaybackState.PAUSED || !view.holder.surface.isValid) {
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
            logFrameProbeFailure(requestId, snapshot.positionMs, "surface_view_not_laid_out")
            return false
        }
        val actual = Bitmap.createBitmap(captureSize.width, captureSize.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(view, actual, { result ->
            if (result != PixelCopy.SUCCESS) {
                actual.recycle()
                logFrameProbeFailure(requestId, snapshot.positionMs, "pixel_copy_$result")
                return@request
            }
            frameExecutor.execute {
                analyzeAndPersistFrame(requestId, snapshot.positionMs, source, actual)
            }
        }, mainHandler)
        return true
    }

    override fun recreateSurface(requestId: String): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper()) { "media surface recreation requires main thread" }
        if (pendingRecreate != null) return false
        val host = surfaceHost ?: return false
        val view = surfaceView ?: return false
        val snapshot = controller?.snapshot() ?: return false
        if (snapshot.state != MediaPlaybackState.PLAYING) return false
        val request = SurfaceRecreateRequest(
            requestId = requestId,
            beforeGeneration = surfaceGeneration,
            beforeDestroyedCount = surfaceDestroyedCount,
            beforePositionMs = snapshot.positionMs,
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

    override fun onDestroy() {
        if (!released) {
            released = true
            mainHandler.removeCallbacks(ticker)
            pendingRecreate = null
            frameExecutor.shutdownNow()
            val finalMetrics = runCatching { controller?.release() }.getOrNull()
            if (finalMetrics != null) logMetrics(finalMetrics, "release")
            controller = null
            windowId?.let { id ->
                host().unregisterMediaControl(id, this)
                host().registry.onContainerClosed(id)
            }
        }
        super.onDestroy()
    }

    private fun buildView(title: String): FrameLayout {
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        rootView = root
        val content = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val host = AspectRatioSurfaceContainer(this).apply { setBackgroundColor(Color.BLACK) }
        surfaceHost = host
        val videoSurface = SurfaceView(this).apply {
            keepScreenOn = true
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    surfaceGeneration++
                    attachSurface(holder.surface)
                    logSurfaceLifecycle("created", pendingRecreate?.requestId.orEmpty(), controller?.snapshot(), "ok")
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    surfaceChangedCount++
                    logSurfaceLifecycle("changed", "", controller?.snapshot(), "ok")
                }
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    surfaceDestroyedCount++
                    controller?.attachSurface(null)
                    logSurfaceLifecycle("destroyed", pendingRecreate?.requestId.orEmpty(), controller?.snapshot(), "ok")
                }
            })
        }
        surfaceView = videoSurface
        host.addView(
            videoSurface,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        content.addView(
            host,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundColor(0xCC101010.toInt())
        }
        val titleView = TextView(this).apply {
            text = title.take(80)
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        controls.addView(titleView, LinearLayout.LayoutParams(dp(170), ViewGroup.LayoutParams.WRAP_CONTENT))

        playButton = Button(this).apply {
            text = "暂停"
            setOnClickListener {
                execute(if (lastSnapshot.state == MediaPlaybackState.PLAYING) MediaCommand.Pause else MediaCommand.Play)
            }
        }.also { controls.addView(it, LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT)) }

        seekBar = SeekBar(this).apply {
            max = 1_000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
                override fun onStartTrackingTouch(seekBar: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    userSeeking = false
                    val target = lastSnapshot.durationMs * (seekBar?.progress ?: 0) / 1_000L
                    execute(MediaCommand.SeekTo(target))
                }
            })
        }.also { controls.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }

        statusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }.also { controls.addView(it, LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT)) }

        fun volumeButton(label: String, delta: Float) = Button(this).apply {
            text = label
            setOnClickListener { execute(MediaCommand.SetVolume(lastSnapshot.volume + delta)) }
        }
        controls.addView(volumeButton("音量-", -0.1f), LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT))
        controls.addView(volumeButton("音量+", 0.1f), LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT))
        controls.addView(Button(this).apply {
            text = "关闭"
            setOnClickListener { execute(MediaCommand.Close) }
        }, LinearLayout.LayoutParams(dp(82), ViewGroup.LayoutParams.WRAP_CONTENT))

        content.addView(
            controls,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(76), Gravity.BOTTOM),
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

    private fun attachSurface(surface: Surface) {
        val existing = controller
        if (existing != null) {
            existing.attachSurface(surface)
            return
        }
        val source = sourceFile ?: return
        controller = try {
            FrameworkMediaController(this, source, surface) { snapshot ->
                lastSnapshot = snapshot
                renderSnapshot(snapshot)
                logSnapshot(snapshot)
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
            surfaceView?.holder?.setFixedSize(requested.width, requested.height)
            configuredSurfaceBufferSize = requested
            logSurfaceLifecycle("buffer_configured", "", snapshot, "ok")
        }
        playButton?.text = if (snapshot.state == MediaPlaybackState.PLAYING) "暂停" else "播放"
        if (!userSeeking && snapshot.durationMs > 0) {
            seekBar?.progress = (snapshot.positionMs * 1_000L / snapshot.durationMs).toInt().coerceIn(0, 1_000)
        }
        statusText?.text = "${formatTime(snapshot.positionMs)}/${formatTime(snapshot.durationMs)} · ${(snapshot.volume * 100).toInt()}%"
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
            result = if (metrics.errors <= 0) "ok" else "error",
            fields = mapOf(
                "protocol" to MediaBridgeProtocol.VERSION.toString(),
                "mediaId" to mediaId,
                "reason" to reason,
                "frames" to metrics.framesPlayed.toString(),
                "droppedFrames" to metrics.framesDropped.toString(),
                "playingMs" to metrics.playingMs.toString(),
                "errors" to metrics.errors.toString(),
                "videoMime" to metrics.videoMime,
                "videoCodec" to metrics.videoCodec,
                "audioMime" to metrics.audioMime,
                "audioCodec" to metrics.audioCodec,
            ),
        )
    }

    private fun analyzeAndPersistFrame(
        requestId: String,
        positionMs: Long,
        source: File,
        actual: Bitmap,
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
            val safeRequestId = requestId.filter { it.isLetterOrDigit() || it in "._-" }.take(96)
            val outputDir = File(cacheDir, FRAME_PROBE_DIR).apply { mkdirs() }
            val actualFile = File(outputDir, "$safeRequestId-actual.png")
            val referenceFile = File(outputDir, "$safeRequestId-reference.png")
            writePng(actual, actualFile)
            writePng(reference, referenceFile)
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
    ) {
        val id = windowId ?: return
        val passed = actual.contentPass && reference.contentPass && similarity.referencePass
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
            snapshot.state == MediaPlaybackState.PLAYING &&
            snapshot.positionMs >= request.beforePositionMs + 1_000L &&
            surfaceView?.holder?.surface?.isValid == true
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
                "surfaceValid" to (surfaceView?.holder?.surface?.isValid == true).toString(),
                "configuredBufferSize" to configuredSurfaceBufferSize.let { "${it.width}x${it.height}" },
                "surfaceSize" to surfaceView?.holder?.surfaceFrame?.let { "${it.width()}x${it.height()}" }.orEmpty(),
                "viewSize" to surfaceView?.let { "${it.width}x${it.height}" }.orEmpty(),
                "windowSize" to rootView?.let { "${it.width}x${it.height}" }.orEmpty(),
            ),
        )
    }

    private fun host(): SpatialWindowHost =
        (applicationContext as SpatialWindowHostProvider).windowHost

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatTime(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1_000L)
        return "%d:%02d".format(Locale.US, seconds / 60, seconds % 60)
    }

    private data class SurfaceRecreateRequest(
        val requestId: String,
        val beforeGeneration: Int,
        val beforeDestroyedCount: Int,
        val beforePositionMs: Long,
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
