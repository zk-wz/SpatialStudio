package com.zkwz.spatialstudio.windowhost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.io.File
import java.util.Locale

/**
 * Debug-only, no-Activity video baseline.
 *
 * Compressed input is decoded by framework MediaPlayer/Codec2 into PRIVATE ImageReader
 * surfaces whose buffers are GPU-sampleable. Images are immediately acquired and closed,
 * so the benchmark exercises hardware decode and the Android surface/buffer-queue path
 * without creating a PICO WindowContainer or displaying media in front of the user.
 */
class BackgroundVideoBenchmarkService : Service() {
    private lateinit var workerThread: HandlerThread
    private lateinit var handler: Handler
    private var activeRun: BenchmarkRun? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("background-video-benchmark").also { it.start() }
        handler = Handler(workerThread.looper)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            notification("正在运行无窗口视频基线"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
        )
        if (intent?.action == ACTION_STOP) {
            handler.post { stopActiveRun("stopped") }
            return START_NOT_STICKY
        }
        val config = runCatching { BenchmarkConfig.fromIntent(this, intent) }.getOrElse { error ->
            logConfigError(intent, error)
            handler.post {
                // A malformed later request must not tear down an already-running
                // valid benchmark. If no run owns the foreground state, clean it up.
                if (activeRun == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            return START_NOT_STICKY
        }
        handler.post {
            if (activeRun != null) {
                logConfigError(intent, IllegalStateException("benchmark already running"))
            } else {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpatialStudio:BackgroundVideoBenchmark")
                    .also { it.acquire(config.durationMs + WAKE_LOCK_GRACE_MS) }
                activeRun = BenchmarkRun(config).also { it.start() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.post { stopActiveRun("service-destroyed") }
        workerThread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopActiveRun(reason: String) {
        activeRun?.cancel(reason)
        activeRun = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private inner class BenchmarkRun(
        private val config: BenchmarkConfig,
    ) {
        private val startedNs = System.nanoTime()
        private val sessions = ArrayList<OffscreenPlayerSession>()
        private var preparedCount = 0
        private var playbackStartedNs = 0L
        private var finished = false
        private var failure: String? = null

        fun start() {
            runCatching { startInternal() }.onFailure { error ->
                finish("setup-${error.javaClass.simpleName}")
            }
        }

        private fun startInternal() {
            val metadata = readMetadata(config.mediaFile)
            StructuredLog.event(
                LogLevel.INFO,
                Component.MEDIA_BRIDGE,
                Events.BACKGROUND_VIDEO_BENCHMARK_START,
                fields = mapOf(
                    "runId" to config.runId,
                    "scenario" to config.scenario,
                    "streamCount" to config.streamCount.toString(),
                    "width" to metadata.width.toString(),
                    "height" to metadata.height.toString(),
                    "declaredFps" to format(metadata.fps),
                    "durationMs" to config.durationMs.toString(),
                    "seekTargetsMs" to config.seekTargetsMs.joinToString(","),
                    "surface" to "ImageReader.PRIVATE",
                    "bufferUsage" to "GPU_SAMPLED_IMAGE",
                    "picoWindowCreated" to "false",
                    "audioEnabled" to "false",
                    "partialWakeLock" to "true",
                ),
            )
            if (metadata.width != config.expectedWidth || metadata.height != config.expectedHeight) {
                finish("unexpected-dimensions-${metadata.width}x${metadata.height}")
                return
            }
            if (metadata.fps + 0.5 < config.minimumFps) {
                finish("unexpected-fps-${format(metadata.fps)}")
                return
            }
            repeat(config.streamCount) { index ->
                sessions += OffscreenPlayerSession(index, config.mediaFile, metadata, ::onPrepared, ::onError)
            }
            sessions.forEach { it.prepare() }
            handler.postDelayed({
                if (!finished && playbackStartedNs == 0L) finish("prepare-timeout")
            }, PREPARE_TIMEOUT_MS)
        }

        private fun onPrepared() {
            if (finished) return
            preparedCount++
            if (preparedCount != sessions.size) return
            playbackStartedNs = System.nanoTime()
            sessions.forEach { it.start(playbackStartedNs) }
            config.seekTargetsMs.forEachIndexed { index, targetMs ->
                handler.postDelayed(
                    { if (!finished) sessions.forEach { it.seekTo(targetMs) } },
                    SEEK_WARMUP_MS + index * SEEK_SPACING_MS,
                )
            }
            handler.postDelayed({ finish(null) }, config.durationMs)
        }

        private fun onError(detail: String) {
            if (failure == null) failure = detail
            finish(detail)
        }

        fun cancel(reason: String) {
            if (!finished) finish(reason, cancelled = true)
        }

        private fun finish(detail: String?, cancelled: Boolean = false) {
            if (finished) return
            finished = true
            if (detail != null && failure == null) failure = detail
            val endedNs = System.nanoTime()
            val summaries = sessions.map { it.snapshotAndRelease(endedNs) }
            val failedChecks = mutableListOf<String>()
            if (cancelled) failedChecks += "cancelled"
            failure?.let { failedChecks += it }
            if (summaries.size != config.streamCount) {
                failedChecks += "stream-count-${summaries.size}-of-${config.streamCount}"
            }
            summaries.forEach { summary ->
                val prefix = "stream${summary.index}"
                if (!summary.hardware) failedChecks += "$prefix:hardware-codec"
                if (summary.error != null) failedChecks += "$prefix:player-error"
                if (summary.width != config.expectedWidth || summary.height != config.expectedHeight) {
                    failedChecks += "$prefix:dimensions"
                }
                if (summary.timing.actualFps < config.minimumFps * MIN_FPS_RATIO) {
                    failedChecks += "$prefix:actual-fps"
                }
                if (summary.timing.intervalP95Ms >
                    1_000.0 / config.minimumFps * MAX_P95_INTERVAL_RATIO
                ) {
                    failedChecks += "$prefix:p95-interval"
                }
                if (summary.timing.deadlineMissRate > MAX_DEADLINE_MISS_RATE) {
                    failedChecks += "$prefix:deadline-miss-rate"
                }
                // MediaPlayer counts frames intentionally skipped by seek as dropped.
                // Keep reporting that raw metric, but only gate it for continuous play.
                if (config.seekTargetsMs.isEmpty() && summary.dropRate > MAX_DROP_RATE) {
                    failedChecks += "$prefix:drop-rate"
                }
                if (summary.seekCompleteMaxMs > MAX_SEEK_LATENCY_MS) {
                    failedChecks += "$prefix:seek-complete"
                }
                if (summary.seekFrameMaxMs > MAX_SEEK_LATENCY_MS) {
                    failedChecks += "$prefix:seek-first-frame"
                }
            }
            val pass = failedChecks.isEmpty()
            val fields = linkedMapOf(
                "runId" to config.runId,
                "scenario" to config.scenario,
                "streamCount" to config.streamCount.toString(),
                "expectedWidth" to config.expectedWidth.toString(),
                "expectedHeight" to config.expectedHeight.toString(),
                "minimumFps" to format(config.minimumFps),
                "surface" to "ImageReader.PRIVATE",
                "bufferUsage" to "GPU_SAMPLED_IMAGE",
                "picoWindowCreated" to "false",
                "audioEnabled" to "false",
                "partialWakeLock" to "true",
                "detail" to (failure ?: "none"),
                "failedChecks" to failedChecks.joinToString(",").ifEmpty { "none" },
                "dropRateGateApplied" to config.seekTargetsMs.isEmpty().toString(),
            )
            summaries.forEach { summary ->
                val prefix = "stream${summary.index}"
                fields["${prefix}Codec"] = summary.codec
                fields["${prefix}Hardware"] = summary.hardware.toString()
                fields["${prefix}Frames"] = summary.timing.frames.toString()
                fields["${prefix}ActualFps"] = format(summary.timing.actualFps)
                fields["${prefix}P50Ms"] = format(summary.timing.intervalP50Ms)
                fields["${prefix}P95Ms"] = format(summary.timing.intervalP95Ms)
                fields["${prefix}P99Ms"] = format(summary.timing.intervalP99Ms)
                fields["${prefix}DeadlineMissRate"] = format(summary.timing.deadlineMissRate)
                fields["${prefix}PlayerFrames"] = summary.playerFrames.toString()
                fields["${prefix}DroppedFrames"] = summary.droppedFrames.toString()
                fields["${prefix}DropRate"] = format(summary.dropRate)
                fields["${prefix}FirstFrameMs"] = summary.firstFrameMs.toString()
                fields["${prefix}SeekCompleteMaxMs"] = summary.seekCompleteMaxMs.toString()
                fields["${prefix}SeekFrameMaxMs"] = summary.seekFrameMaxMs.toString()
                fields["${prefix}Error"] = summary.error ?: "none"
            }
            StructuredLog.event(
                if (pass) LogLevel.INFO else LogLevel.ERROR,
                Component.MEDIA_BRIDGE,
                Events.BACKGROUND_VIDEO_BENCHMARK_RESULT,
                durationMs = (endedNs - startedNs) / 1_000_000L,
                result = if (pass) "ok" else if (cancelled) "cancelled" else "error",
                fields = fields,
            )
            activeRun = null
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            // A duplicate start request may have a newer startId. Stopping by the
            // original run ID would then leave this foreground service alive.
            stopSelf()
        }
    }

    private inner class OffscreenPlayerSession(
        private val index: Int,
        private val source: File,
        private val metadata: VideoMetadata,
        private val preparedCallback: () -> Unit,
        private val errorCallback: (String) -> Unit,
    ) {
        private val deliveryTimesNs = ArrayList<Long>()
        private val seekMeasurements = ArrayList<SeekMeasurement>()
        private val reader = ImageReader.newInstance(
            metadata.width,
            metadata.height,
            ImageFormat.PRIVATE,
            MAX_IMAGES,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
        )
        private val player = MediaPlayer()
        private var playbackStartedNs = 0L
        private var firstFrameNs = 0L
        private var error: String? = null
        private var released = false
        private var pendingSeek: SeekMeasurement? = null

        init {
            try {
                reader.setOnImageAvailableListener({ imageReader -> drainImages(imageReader) }, handler)
                player.setSurface(reader.surface)
                player.setVolume(0f, 0f)
                player.isLooping = true
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    player.setDataSource(descriptor.fileDescriptor)
                }
                player.setOnPreparedListener { preparedCallback() }
                player.setOnSeekCompleteListener {
                    seekMeasurements.lastOrNull { it.completedNs == 0L }?.completedNs = System.nanoTime()
                }
                player.setOnErrorListener { _, what, extra ->
                    error = "media-player-$what-$extra"
                    errorCallback("stream-$index-$error")
                    true
                }
            } catch (error: Throwable) {
                runCatching { player.release() }
                runCatching { reader.close() }
                throw error
            }
        }

        fun prepare() = player.prepareAsync()

        fun start(startedNs: Long) {
            playbackStartedNs = startedNs
            player.start()
        }

        fun seekTo(targetMs: Long) {
            val measurement = SeekMeasurement(targetMs, System.nanoTime())
            seekMeasurements += measurement
            pendingSeek = measurement
            player.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST)
        }

        private fun drainImages(imageReader: ImageReader) {
            while (true) {
                val image = runCatching { imageReader.acquireNextImage() }.getOrNull() ?: break
                image.use {
                    val now = System.nanoTime()
                    if (firstFrameNs == 0L) firstFrameNs = now
                    deliveryTimesNs += now
                    pendingSeek?.let { measurement ->
                        if (measurement.firstFrameNs == 0L && image.timestamp >= measurement.targetMs * 1_000_000L) {
                            measurement.firstFrameNs = now
                            pendingSeek = null
                        }
                    }
                }
            }
        }

        @Suppress("DEPRECATION")
        fun snapshotAndRelease(endedNs: Long): StreamSummary {
            if (released) return StreamSummary.empty(index, metadata)
            val metrics = runCatching { player.metrics }.getOrNull()
            val playerFrames = (metrics?.get(MediaPlayer.MetricsConstants.FRAMES) as? Number)?.toLong() ?: -1L
            val droppedFrames = (metrics?.get(MediaPlayer.MetricsConstants.FRAMES_DROPPED) as? Number)?.toLong() ?: -1L
            val codec = metrics?.getString(MediaPlayer.MetricsConstants.CODEC_VIDEO, "") ?: ""
            val durationNs = if (playbackStartedNs > 0L) endedNs - playbackStartedNs else 0L
            val timing = VideoBenchmarkAnalyzer.summarize(deliveryTimesNs, durationNs, metadata.fps)
            val dropRate = if (playerFrames > 0L && droppedFrames >= 0L) {
                droppedFrames.toDouble() / playerFrames
            } else if (droppedFrames < 0L) {
                1.0
            } else {
                0.0
            }
            released = true
            runCatching { player.stop() }
            runCatching { player.release() }
            runCatching { reader.close() }
            return StreamSummary(
                index = index,
                width = metadata.width,
                height = metadata.height,
                codec = codec,
                hardware = codec.isNotBlank() &&
                    !codec.contains("android", ignoreCase = true) &&
                    !codec.contains("google", ignoreCase = true),
                timing = timing,
                playerFrames = playerFrames,
                droppedFrames = droppedFrames,
                dropRate = dropRate,
                firstFrameMs = if (firstFrameNs > 0L && playbackStartedNs > 0L) {
                    (firstFrameNs - playbackStartedNs) / 1_000_000L
                } else {
                    -1L
                },
                seekCompleteMaxMs = seekMeasurements.maxOfOrNull { measurement ->
                    if (measurement.completedNs > 0L) (measurement.completedNs - measurement.requestedNs) / 1_000_000L
                    else Long.MAX_VALUE
                } ?: 0L,
                seekFrameMaxMs = seekMeasurements.maxOfOrNull { measurement ->
                    if (measurement.firstFrameNs > 0L) (measurement.firstFrameNs - measurement.requestedNs) / 1_000_000L
                    else Long.MAX_VALUE
                } ?: 0L,
                error = error,
            )
        }
    }

    private fun readMetadata(file: File): VideoMetadata {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val format = (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: error("video track missing")
            return VideoMetadata(
                width = format.getInteger(MediaFormat.KEY_WIDTH),
                height = format.getInteger(MediaFormat.KEY_HEIGHT),
                fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    (format.getNumber(MediaFormat.KEY_FRAME_RATE) ?: 0).toDouble()
                } else {
                    0.0
                },
            )
        } finally {
            extractor.release()
        }
    }

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "后台视频基线",
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun notification(text: String): Notification = Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle("SpatialStudio Debug 基线")
        .setContentText(text)
        .setOngoing(true)
        .build()

    private fun logConfigError(intent: Intent?, error: Throwable) {
        val runId = intent?.getStringExtra(EXTRA_RUN_ID)?.take(96) ?: "invalid"
        StructuredLog.event(
            LogLevel.ERROR,
            Component.MEDIA_BRIDGE,
            Events.BACKGROUND_VIDEO_BENCHMARK_RESULT,
            result = "error",
            fields = mapOf("runId" to runId, "detail" to (error.message ?: error.javaClass.simpleName)),
        )
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock -> if (lock.isHeld) lock.release() }
        wakeLock = null
    }

    private data class BenchmarkConfig(
        val runId: String,
        val scenario: String,
        val mediaFile: File,
        val streamCount: Int,
        val durationMs: Long,
        val expectedWidth: Int,
        val expectedHeight: Int,
        val minimumFps: Double,
        val seekTargetsMs: List<Long>,
    ) {
        companion object {
            fun fromIntent(service: Service, intent: Intent?): BenchmarkConfig {
                require(intent?.action == ACTION_START) { "unsupported action" }
                val relativePath = intent.getStringExtra(EXTRA_MEDIA_PATH) ?: error("media_path missing")
                require(relativePath.matches(Regex("media-gate/[A-Za-z0-9._-]{1,120}"))) { "invalid media_path" }
                val mediaRoot = File(service.filesDir, "media-gate").canonicalFile
                val mediaFile = File(service.filesDir, relativePath).canonicalFile
                require(mediaFile.parentFile == mediaRoot && mediaFile.isFile) { "media file missing" }
                val runId = (intent.getStringExtra(EXTRA_RUN_ID) ?: "background-video")
                    .take(96).filter { it.isLetterOrDigit() || it in "._-" }
                require(runId.isNotBlank()) { "invalid run_id" }
                val scenario = (intent.getStringExtra(EXTRA_SCENARIO) ?: "custom")
                    .take(64).filter { it.isLetterOrDigit() || it in "._-" }
                val seekTargets = intent.getStringExtra(EXTRA_SEEK_TARGETS_MS).orEmpty()
                    .split(',').filter { it.isNotBlank() }.map { it.toLong() }
                require(seekTargets.size <= 4 && seekTargets.all { it in 0L..3_600_000L }) {
                    "invalid seek targets"
                }
                return BenchmarkConfig(
                    runId = runId,
                    scenario = scenario,
                    mediaFile = mediaFile,
                    streamCount = intent.getIntExtra(EXTRA_STREAM_COUNT, 1).coerceIn(1, 4),
                    durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 20_000L).coerceIn(5_000L, 120_000L),
                    expectedWidth = intent.getIntExtra(EXTRA_EXPECTED_WIDTH, 1920).coerceIn(16, 7680),
                    expectedHeight = intent.getIntExtra(EXTRA_EXPECTED_HEIGHT, 1080).coerceIn(16, 4320),
                    minimumFps = intent.getFloatExtra(EXTRA_MINIMUM_FPS, 30f).toDouble().coerceIn(1.0, 240.0),
                    seekTargetsMs = seekTargets,
                )
            }
        }
    }

    private data class VideoMetadata(val width: Int, val height: Int, val fps: Double)

    private data class SeekMeasurement(
        val targetMs: Long,
        val requestedNs: Long,
        var completedNs: Long = 0L,
        var firstFrameNs: Long = 0L,
    )

    private data class StreamSummary(
        val index: Int,
        val width: Int,
        val height: Int,
        val codec: String,
        val hardware: Boolean,
        val timing: VideoTimingSummary,
        val playerFrames: Long,
        val droppedFrames: Long,
        val dropRate: Double,
        val firstFrameMs: Long,
        val seekCompleteMaxMs: Long,
        val seekFrameMaxMs: Long,
        val error: String?,
    ) {
        companion object {
            fun empty(index: Int, metadata: VideoMetadata) = StreamSummary(
                index, metadata.width, metadata.height, "", false,
                VideoBenchmarkAnalyzer.summarize(emptyList(), 0L, metadata.fps),
                -1L, -1L, 1.0, -1L, Long.MAX_VALUE, Long.MAX_VALUE, "released",
            )
        }
    }

    companion object {
        const val ACTION_START = "com.zkwz.spatialstudio.action.START_BACKGROUND_VIDEO_BENCHMARK"
        const val ACTION_STOP = "com.zkwz.spatialstudio.action.STOP_BACKGROUND_VIDEO_BENCHMARK"
        const val EXTRA_MEDIA_PATH = "media_path"
        const val EXTRA_RUN_ID = "run_id"
        const val EXTRA_SCENARIO = "scenario"
        const val EXTRA_STREAM_COUNT = "stream_count"
        const val EXTRA_DURATION_MS = "duration_ms"
        const val EXTRA_EXPECTED_WIDTH = "expected_width"
        const val EXTRA_EXPECTED_HEIGHT = "expected_height"
        const val EXTRA_MINIMUM_FPS = "minimum_fps"
        const val EXTRA_SEEK_TARGETS_MS = "seek_targets_ms"

        private const val NOTIFICATION_CHANNEL_ID = "debug-background-video-benchmark"
        private const val NOTIFICATION_ID = 0x564944
        private const val MAX_IMAGES = 3
        private const val PREPARE_TIMEOUT_MS = 15_000L
        private const val WAKE_LOCK_GRACE_MS = 20_000L
        private const val SEEK_WARMUP_MS = 4_000L
        private const val SEEK_SPACING_MS = 4_000L
        private const val MIN_FPS_RATIO = 0.95
        private const val MAX_P95_INTERVAL_RATIO = 1.75
        private const val MAX_DEADLINE_MISS_RATE = 0.02
        private const val MAX_DROP_RATE = 0.02
        private const val MAX_SEEK_LATENCY_MS = 1_500L

        private fun format(value: Double): String = "%.3f".format(Locale.US, value)
    }
}
