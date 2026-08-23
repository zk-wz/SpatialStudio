package com.zkwz.spatialstudio.windowhost

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/** Debug-only QTI MediaCodec -> PICO Surface feasibility/performance Gate. */
class MediaCodecProbeActivity : ComponentActivity() {
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var callbackThread: HandlerThread? = null
    private var codec: MediaCodec? = null
    private var windowId: WindowId? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)
        val windowRaw = data?.getString(BUNDLE_KEY_WINDOW_ID)
        val relativePath = data?.getString(BUNDLE_KEY_MEDIA_PATH)
        val runId = data?.getString(BUNDLE_KEY_RUN_ID) ?: "media-probe"
        val maxDurationUs = data?.getLong(BUNDLE_KEY_MEDIA_MAX_DURATION_US) ?: 0L
        if (windowRaw == null || relativePath == null) {
            finish()
            return
        }
        val id = WindowId(windowRaw)
        windowId = id
        host().registry.onContainerOpened(id)
        val mediaRoot = File(filesDir, "media-gate").canonicalFile
        val mediaFile = File(filesDir, relativePath).canonicalFile
        if (mediaFile.parentFile != mediaRoot) {
            finish()
            return
        }
        val view = SurfaceView(this).apply {
            holder.setFixedSize(1920, 1080)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    startProbe(id, runId, mediaFile, maxDurationUs, holder.surface)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    stopProbe()
                }
            })
        }
        setContentView(view)
    }

    override fun onDestroy() {
        stopProbe()
        windowId?.let { host().registry.onContainerClosed(it) }
        super.onDestroy()
    }

    private fun host(): SpatialWindowHost =
        (applicationContext as SpatialWindowHostProvider).windowHost

    private fun startProbe(
        id: WindowId,
        runId: String,
        mediaFile: File,
        maxDurationUs: Long,
        surface: Surface,
    ) {
        if (!running.compareAndSet(false, true)) return
        worker = Thread(
            { decode(id, runId, mediaFile, maxDurationUs, surface) },
            "media-codec-probe",
        ).apply { start() }
    }

    private fun stopProbe() {
        running.set(false)
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        callbackThread?.quitSafely()
        callbackThread = null
        worker?.interrupt()
        worker = null
    }

    private fun decode(
        id: WindowId,
        runId: String,
        mediaFile: File,
        maxDurationUs: Long,
        surface: Surface,
    ) {
        val startedNs = System.nanoTime()
        val extractor = MediaExtractor()
        var localCodec: MediaCodec? = null
        try {
            require(mediaFile.isFile) { "media file missing" }
            extractor.setDataSource(mediaFile.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: error("video track missing")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("video mime missing")
            val decoderName = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .findDecoderForFormat(format) ?: error("decoder unavailable for $mime")
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            val declaredFps = format.getIntegerOrDefault(MediaFormat.KEY_FRAME_RATE, 0)
            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)
            val testedDurationUs = if (maxDurationUs > 0L) minOf(durationUs, maxDurationUs) else durationUs
            StructuredLog.event(
                LogLevel.INFO,
                Component.MEDIA_BRIDGE,
                Events.MEDIA_CODEC_PROBE_START,
                windowId = id.raw,
                fields = mapOf(
                    "runId" to runId,
                    "decoder" to decoderName,
                    "mime" to mime,
                    "width" to width.toString(),
                    "height" to height.toString(),
                    "declaredFps" to declaredFps.toString(),
                    "durationUs" to durationUs.toString(),
                    "testedDurationUs" to testedDurationUs.toString(),
                ),
            )

            val rendered = AtomicLong(0)
            val firstRenderedNs = AtomicLong(0)
            val lastRenderedNs = AtomicLong(0)
            val callbackTimes = mutableListOf<Long>()
            val callback = HandlerThread("media-frame-callback").also { it.start() }
            callbackThread = callback
            localCodec = MediaCodec.createByCodecName(decoderName)
            codec = localCodec
            localCodec.setOnFrameRenderedListener(
                { _, _, nanoTime ->
                    if (nanoTime > 0) {
                        firstRenderedNs.compareAndSet(0, nanoTime)
                        lastRenderedNs.set(nanoTime)
                        rendered.incrementAndGet()
                        synchronized(callbackTimes) { callbackTimes.add(nanoTime) }
                    }
                },
                Handler(callback.looper),
            )
            localCodec.configure(format, surface, null, 0)
            localCodec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var inputFrames = 0L
            var outputFrames = 0L
            var firstPtsUs = Long.MIN_VALUE
            var firstInputPtsUs = Long.MIN_VALUE
            var playbackStartNs = 0L
            var finalTargetNs = startedNs
            while (running.get() && !outputDone) {
                if (!inputDone) {
                    val inputIndex = localCodec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val buffer = localCodec.getInputBuffer(inputIndex) ?: error("input buffer missing")
                        val sampleTimeUs = extractor.sampleTime
                        if (firstInputPtsUs == Long.MIN_VALUE && sampleTimeUs >= 0L) {
                            firstInputPtsUs = sampleTimeUs
                        }
                        val reachedDurationLimit = maxDurationUs > 0L &&
                            firstInputPtsUs != Long.MIN_VALUE &&
                            sampleTimeUs - firstInputPtsUs >= maxDurationUs
                        val size = if (reachedDurationLimit) -1 else extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            localCodec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            localCodec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            inputFrames++
                            extractor.advance()
                        }
                    }
                }
                when (val outputIndex = localCodec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER,
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED,
                    -> Unit
                    else -> if (outputIndex >= 0) {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (info.size > 0) {
                            if (firstPtsUs == Long.MIN_VALUE) {
                                firstPtsUs = info.presentationTimeUs
                                playbackStartNs = System.nanoTime() + 100_000_000L - firstPtsUs * 1_000L
                            }
                            finalTargetNs = playbackStartNs + info.presentationTimeUs * 1_000L
                            localCodec.releaseOutputBuffer(outputIndex, finalTargetNs)
                            outputFrames++
                        } else {
                            localCodec.releaseOutputBuffer(outputIndex, false)
                        }
                        outputDone = eos
                    }
                }
            }
            val remainingNs = finalTargetNs + 1_000_000_000L - System.nanoTime()
            if (remainingNs > 0) Thread.sleep(remainingNs / 1_000_000L)

            val renderedFrames = rendered.get()
            val firstNs = firstRenderedNs.get()
            val lastNs = lastRenderedNs.get()
            val actualFps = if (renderedFrames > 1 && lastNs > firstNs) {
                (renderedFrames - 1) * 1_000_000_000.0 / (lastNs - firstNs)
            } else {
                0.0
            }
            val intervalsMs = synchronized(callbackTimes) {
                callbackTimes.zipWithNext { a, b -> (b - a) / 1_000_000.0 }.sorted()
            }
            val p95Ms = percentile95(intervalsMs)
            val dropped = max(0L, outputFrames - renderedFrames)
            val hardware = !decoderName.contains("android", ignoreCase = true) &&
                !decoderName.contains("google", ignoreCase = true)
            val pass = hardware && width == 1920 && height == 1080 && declaredFps >= 59 &&
                outputFrames == inputFrames && renderedFrames == outputFrames && dropped == 0L &&
                actualFps >= 59.5 && p95Ms <= 18.0
            StructuredLog.event(
                if (pass) LogLevel.INFO else LogLevel.ERROR,
                Component.MEDIA_BRIDGE,
                Events.MEDIA_CODEC_PROBE_RESULT,
                windowId = id.raw,
                durationMs = (System.nanoTime() - startedNs) / 1_000_000L,
                result = if (pass) "ok" else "error",
                fields = mapOf(
                    "runId" to runId,
                    "decoder" to decoderName,
                    "hardware" to hardware.toString(),
                    "mime" to mime,
                    "width" to width.toString(),
                    "height" to height.toString(),
                    "declaredFps" to declaredFps.toString(),
                    "sourceDurationUs" to durationUs.toString(),
                    "testedDurationUs" to testedDurationUs.toString(),
                    "inputFrames" to inputFrames.toString(),
                    "outputFrames" to outputFrames.toString(),
                    "renderedFrames" to renderedFrames.toString(),
                    "droppedFrames" to dropped.toString(),
                    "actualFps" to "%.3f".format(java.util.Locale.US, actualFps),
                    "intervalP95Ms" to "%.3f".format(java.util.Locale.US, p95Ms),
                    "firstFrameMs" to if (firstNs > 0) ((firstNs - startedNs) / 1_000_000L).toString() else "-1",
                ),
            )
        } catch (t: Throwable) {
            StructuredLog.event(
                LogLevel.ERROR,
                Component.MEDIA_BRIDGE,
                Events.MEDIA_CODEC_PROBE_RESULT,
                windowId = id.raw,
                durationMs = (System.nanoTime() - startedNs) / 1_000_000L,
                result = "error",
                fields = mapOf("runId" to runId, "detail" to (t.message ?: t.javaClass.simpleName)),
            )
        } finally {
            running.set(false)
            runCatching { localCodec?.stop() }
            runCatching { localCodec?.release() }
            if (codec === localCodec) codec = null
            extractor.release()
        }
    }

    private fun percentile95(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val index = ((values.size - 1) * 0.95).toInt().coerceIn(values.indices)
        return values[index]
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
        if (containsKey(key)) getInteger(key) else fallback

    private fun MediaFormat.getLongOrDefault(key: String, fallback: Long): Long =
        if (containsKey(key)) getLong(key) else fallback
}
