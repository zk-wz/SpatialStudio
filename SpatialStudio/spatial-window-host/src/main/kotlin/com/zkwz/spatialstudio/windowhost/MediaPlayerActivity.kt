@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.Context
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
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: HostMediaController? = null
    private var windowId: WindowId? = null
    private var sourceFile: File? = null
    private var mediaId = ""
    private var lastSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.IDLE)
    private var lastMetrics = MediaPlaybackMetrics()
    private var playButton: Button? = null
    private var seekBar: SeekBar? = null
    private var statusText: TextView? = null
    private var rootView: FrameLayout? = null
    private var surfaceHost: AspectRatioSurfaceContainer? = null
    private var textureView: TextureView? = null
    private val libraryButtons = mutableMapOf<String, Button>()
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
        val restoredPath = savedInstanceState?.getString(BUNDLE_KEY_MEDIA_PATH)
        val relativePath = restoredPath ?: data.getString(BUNDLE_KEY_MEDIA_PATH)
        if (rawWindowId.isNullOrBlank()) {
            finish()
            return
        }
        val id = WindowId(rawWindowId)
        // Retain ownership before validation: rejected sources must also retire their registry row.
        windowId = id
        val library = restoredPath == null && data.getBoolean(BUNDLE_KEY_MEDIA_LIBRARY, false)
        if (relativePath.isNullOrBlank() && !library) {
            finish()
            return
        }
        val homeRoot = File(filesDir, "linux/home").canonicalFile
        val candidate = if (library) null else File(filesDir, checkNotNull(relativePath)).canonicalFile
        if (candidate != null && (!candidate.toPath().startsWith(homeRoot.toPath()) || !MediaLibrary.isSupportedFile(candidate))) {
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
        sourceFile = candidate
        mediaId = relativePath?.let(MediaLibrary::stableId) ?: "library"
        host().registry.onContainerOpened(id)
        bindWindowLabel(host().registry, id)
        host().registerMediaControl(id, this)
        setContentView(if (candidate == null) buildLibraryView() else buildView(data.getString(BUNDLE_KEY_MEDIA_TITLE).orEmpty().ifBlank { candidate.name }))
        resizePicoContainerForContent(
            data.getInt(BUNDLE_KEY_WINDOW_WIDTH, 1920),
            data.getInt(BUNDLE_KEY_WINDOW_HEIGHT, 1080),
            "media_initial_resize",
        )
        mainHandler.post(ticker)
    }

    private fun buildLibraryView(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 24)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        val english = resources.configuration.locales[0].language != "zh"
        val status = TextView(this).apply {
            text = if (english) "Choose a local video…" else "选择本地视频…"
            textSize = 22f
            setTextColor(android.graphics.Color.WHITE)
        }
        column.addView(status)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        rootView = root
        val clip = RoundedClipFrameLayout(this, contentCornerRadiusPx.toFloat()).apply {
            setBackgroundColor(Color.BLACK)
            addView(ScrollView(this@MediaPlayerActivity).apply { addView(column) })
        }
        root.addView(clip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(transparentEdgePx, transparentEdgePx, transparentEdgePx, transparentEdgePx)
        })
        frameExecutor.execute {
            val items = runCatching { MediaLibrary(filesDir, File(filesDir, "linux/home")).scan() }
            mainHandler.post {
                if (released || sourceFile != null) return@post
                status.text = if (items.isFailure) {
                    if (english) "Unable to read the media library" else "无法读取媒体列表"
                } else if (items.getOrThrow().isEmpty()) {
                    if (english) "No videos in Linux home" else "Linux 主目录中暂无视频"
                } else if (english) "Choose a local video" else "选择本地视频"
                items.getOrDefault(emptyList()).forEach { item ->
                    column.addView(Button(this).apply {
                        text = item.displayName
                        libraryButtons[item.appFilesRelativePath] = this
                        setOnClickListener {
                            val source = File(filesDir, item.appFilesRelativePath).canonicalFile
                            val home = File(filesDir, "linux/home").canonicalFile
                            if (!source.toPath().startsWith(home.toPath()) || !MediaLibrary.isSupportedFile(source)) return@setOnClickListener
                            libraryButtons.clear()
                            sourceFile = source
                            mediaId = item.mediaId
                            setContentView(buildView(item.displayName))
                        }
                    })
                }
            }
        }
        return root
    }

    override fun onSaveInstanceState(outState: Bundle) {
        sourceFile?.let { outState.putString(BUNDLE_KEY_MEDIA_PATH, it.relativeTo(filesDir).invariantSeparatorsPath) }
        super.onSaveInstanceState(outState)
    }

    override fun selectLibraryMediaForDebug(relativePath: String): Boolean =
        BuildConfig.DEBUG && !released && sourceFile == null && libraryButtons[relativePath]?.performClick() == true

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

    override fun onDestroy() {
        if (!released) {
            released = true
            mainHandler.removeCallbacks(ticker)
            pendingRecreate = null
            frameExecutor.shutdownNow()
            val oldSurface = decoderSurface
            val oldController = controller
            val finalMetrics = oldController?.release { oldSurface?.release() }
            if (oldController == null) oldSurface?.release()
            if (finalMetrics != null) logMetrics(finalMetrics, "release")
            decoderSurface = null
            windowId?.let { id ->
                host().unregisterMediaControl(id, this)
                host().registry.onContainerClosed(id)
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
        controls.addView(titleView, LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT))

        playButton = Button(this).apply {
            text = "暂停"
            setOnClickListener {
                execute(if (lastSnapshot.state == MediaPlaybackState.PLAYING) MediaCommand.Pause else MediaCommand.Play)
            }
        }.also { controls.addView(it, LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT)) }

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
        }.also { controls.addView(it, LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT)) }

        controls.addView(Button(this).apply {
            text = "更多"
            setOnClickListener { showPlaybackOptions(this) }
        }, LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT))
        controls.addView(Button(this).apply {
            text = "关闭"
            setOnClickListener { execute(MediaCommand.Close) }
        }, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))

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
        controller = try {
            HostMediaControllerFactory.create(this, source, surface, benchmarkDecode) { snapshot ->
                val previous = lastSnapshot
                lastSnapshot = snapshot
                renderSnapshot(snapshot)
                if (previous.state != snapshot.state || previous.width != snapshot.width ||
                    previous.height != snapshot.height || previous.error != snapshot.error ||
                    previous.backend != snapshot.backend || previous.commandError != snapshot.commandError ||
                    previous.volume != snapshot.volume || previous.speed != snapshot.speed ||
                    previous.qualityPreset != snapshot.qualityPreset || previous.tracks != snapshot.tracks ||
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
        playButton?.text = if (snapshot.state == MediaPlaybackState.PLAYING) "暂停" else "播放"
        playButton?.isEnabled = snapshot.state in setOf(MediaPlaybackState.PLAYING, MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED)
        seekBar?.isEnabled = snapshot.durationMs > 0 && snapshot.state != MediaPlaybackState.ERROR
        if (!userSeeking && snapshot.durationMs > 0) {
            seekBar?.progress = (snapshot.positionMs * 1_000L / snapshot.durationMs).toInt().coerceIn(0, 1_000)
        }
        val engine = when (lastMetrics.backend) {
            com.zkwz.spatialstudio.media.MediaBackend.LIBMPV_ANDROID -> "mpv"
            com.zkwz.spatialstudio.media.MediaBackend.FRAMEWORK_MEDIAPLAYER -> "系统"
        }
        val decode = when (lastMetrics.decodePath) {
            MediaDecodePath.MEDIACODEC -> "MediaCodec"
            MediaDecodePath.FFMPEG_SOFTWARE -> "软解"
            MediaDecodePath.UNKNOWN -> ""
        }
        statusText?.text = when {
            snapshot.state == MediaPlaybackState.ERROR -> "无法播放此文件\n详细原因已记录"
            snapshot.commandError != null -> "该操作不可用\n详细原因已记录"
            else -> "${formatTime(snapshot.positionMs)}/${formatTime(snapshot.durationMs)} · $engine${if (decode.isEmpty()) "" else "/$decode"}"
        }
    }

    private fun showPlaybackOptions(anchor: View) {
        val snapshot = lastSnapshot
        val popup = PopupMenu(this, anchor)
        fun add(label: String, command: MediaCommand) {
            popup.menu.add(label).setOnMenuItemClickListener { execute(command); true }
        }
        add("音量 −", MediaCommand.SetVolume(snapshot.volume - 0.1f))
        add("音量 +", MediaCommand.SetVolume(snapshot.volume + 0.1f))
        if (snapshot.capabilities.speed) {
            listOf(0.5f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                add("${if (snapshot.speed == speed) "✓ " else ""}${speed}x", MediaCommand.SetSpeed(speed))
            }
        }
        if (snapshot.capabilities.quality) {
            listOf("流畅", "均衡", "画质").zip(MediaQualityPreset.entries).forEach { (label, preset) ->
                add("${if (snapshot.qualityPreset == preset) "✓ " else ""}$label", MediaCommand.SetQualityPreset(preset))
            }
        }
        snapshot.tracks.forEach { track ->
            val audio = track.type == MediaTrackType.AUDIO
            if ((audio && snapshot.capabilities.audioTracks) || (!audio && snapshot.capabilities.subtitles)) {
                val label = "${if (track.selected) "✓ " else ""}${if (audio) "音轨" else "字幕"} ${track.id} ${track.language} ${track.title}"
                add(label, if (audio) MediaCommand.SelectAudioTrack(track.id) else MediaCommand.SelectSubtitleTrack(track.id))
            }
        }
        if (snapshot.capabilities.subtitles) {
            add("关闭字幕", MediaCommand.SelectSubtitleTrack(null))
            sourceFile?.let { source ->
                listOf("srt", "ass", "vtt").forEach { extension ->
                    val sibling = File(source.parentFile, "${source.nameWithoutExtension}.$extension")
                    add("载入同名 .$extension 字幕", MediaCommand.AddExternalSubtitle(sibling.relativeTo(filesDir).invariantSeparatorsPath))
                }
            }
        }
        popup.show()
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

    private fun formatTime(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1_000L)
        return "%d:%02d".format(Locale.US, seconds / 60, seconds % 60)
    }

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
