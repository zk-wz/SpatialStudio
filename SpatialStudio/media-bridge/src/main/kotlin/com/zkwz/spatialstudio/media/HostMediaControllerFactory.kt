package com.zkwz.spatialstudio.media

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import java.io.File

object HostMediaControllerFactory {
    fun create(
        context: Context,
        source: File,
        surface: Surface,
        benchmarkDecode: MediaBenchmarkDecode? = null,
        initial: MediaPlaybackSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING),
        onSnapshot: (MediaPlaybackSnapshot) -> Unit,
    ): HostMediaController = ThreadedMediaController(context.applicationContext, source, surface, benchmarkDecode, initial, onSnapshot)
}

/** One owner Looper for file I/O, codec calls and teardown; UI reads immutable cached state. */
private class ThreadedMediaController(
    private val context: Context,
    private val source: File,
    surface: Surface,
    private val benchmarkDecode: MediaBenchmarkDecode?,
    initial: MediaPlaybackSnapshot,
    private val onSnapshot: (MediaPlaybackSnapshot) -> Unit,
) : HostMediaController {
    private val caller = Handler(checkNotNull(Looper.myLooper()))
    private val thread = HandlerThread("host-media-owner").apply { start() }
    private val worker = Handler(thread.looper)
    private var engine: HostMediaController? = null
    private var activeSurface: Surface? = surface
    private var resume = initial
    @Volatile private var cached = resume
    @Volatile private var cachedMetrics = MediaPlaybackMetrics()
    private var closed = false
    private var releaseFinished = false
    private val afterRelease = mutableListOf<() -> Unit>()
    private var detaching = false
    private var selectedBackend: MediaBackend? = null
    private var initializationFallback = ""
    override val backend get() = cached.backend ?: MediaBackend.LIBMPV_ANDROID
    override val fallbackReason get() = cached.fallbackReason

    private val poll = object : Runnable {
        override fun run() {
            engine?.let { local ->
                runCatching {
                    publish(local.snapshot())
                    cachedMetrics = local.metrics()
                }.onFailure { publish(resume.copy(state = MediaPlaybackState.ERROR, error = "engine-${it.javaClass.simpleName}")) }
            }
            worker.postDelayed(this, 250)
        }
    }

    init {
        require(benchmarkDecode == null || BuildConfig.DEBUG) { "benchmark requires Debug" }
        worker.post { create(surface) }
        worker.post(poll)
    }

    private fun create(surface: Surface) {
        try {
            engine = try {
                if (benchmarkDecode != null) LibmpvMediaController(context, source, surface, resume, ::publish, benchmarkDecode)
                else if (!BuildConfig.ENABLE_HOST_LIBMPV) framework(surface, "libmpv-device-gate-pending")
                else if (selectedBackend == MediaBackend.FRAMEWORK_MEDIAPLAYER) framework(surface, initializationFallback)
                else LibmpvMediaController(context, source, surface, resume, ::publish)
            } catch (error: LinkageError) {
                if (selectedBackend != null || benchmarkDecode != null) throw error
                framework(surface, "libmpv-load-${error.javaClass.simpleName}")
            } catch (error: LibmpvInitializationException) {
                if (selectedBackend != null || benchmarkDecode != null) throw error
                framework(surface, error.reason)
            }
            selectedBackend = engine?.backend
            initializationFallback = engine?.fallbackReason.orEmpty()
        } catch (error: LinkageError) {
            publish(resume.copy(state = MediaPlaybackState.ERROR, error = "media-link-${error.javaClass.simpleName}"))
        } catch (error: Exception) {
            publish(resume.copy(state = MediaPlaybackState.ERROR, error = "media-init-${error.javaClass.simpleName}"))
        }
    }

    private fun framework(surface: Surface, reason: String): HostMediaController =
        FrameworkMediaController(context, source, surface, reason, resume, ::publish)

    private fun publish(value: MediaPlaybackSnapshot) {
        if (detaching) return
        resume = value
        cached = value
        caller.post { if (!closed) onSnapshot(value) }
    }

    override fun execute(command: MediaCommand): MediaPlaybackSnapshot {
        checkCaller()
        if (closed) return cached
        worker.post {
            val local = engine
            if (local != null) {
                runCatching {
                    if (command is MediaCommand.SetDecoderMode && local.snapshot().capabilities.decoderSelection && benchmarkDecode == null) {
                        val saved = local.snapshot()
                        if (saved.decoderMode != command.mode) {
                            // Changing Android MediaCodec in place can drop mpv's video chain.
                            // Reopen on the same Surface after the old producer has stopped.
                            engine = null
                            detaching = true
                            try { cachedMetrics = local.release() } finally { detaching = false }
                            resume = saved.withDeferred(command)
                            publish(resume)
                            activeSurface?.let(::create)
                        }
                    } else publish(local.execute(command))
                }.onFailure {
                    publish(resume.copy(commandError = "control-${it.javaClass.simpleName}"))
                }
            } else {
                publish(resume.withDeferred(command))
            }
        }
        return cached
    }

    override fun attachSurface(surface: Surface?, onDetached: () -> Unit) {
        checkCaller()
        if (closed) {
            if (releaseFinished) onDetached() else afterRelease += onDetached
            return
        }
        worker.post {
            activeSurface = surface
            // Android EGL reads wid only at VO creation. Stop the old producer before
            // returning ownership; restore the same logical session on the new Surface.
            val old = engine
            engine = null
            if (old != null) {
                val saved = old.snapshot()
                detaching = true
                cachedMetrics = old.release()
                detaching = false
                resume = saved
            }
            caller.post(onDetached)
            if (surface != null) create(surface)
        }
    }

    override fun snapshot(): MediaPlaybackSnapshot = cached
    override fun metrics(): MediaPlaybackMetrics = cachedMetrics

    override fun release(onReleased: () -> Unit): MediaPlaybackMetrics {
        checkCaller()
        if (closed) {
            if (releaseFinished) onReleased() else afterRelease += onReleased
            return cachedMetrics
        }
        afterRelease += onReleased
        closed = true
        worker.post {
            worker.removeCallbacks(poll)
            try {
                engine?.let { cachedMetrics = it.release() }
                engine = null
            } finally {
                activeSurface = null
                cached = cached.copy(state = MediaPlaybackState.RELEASED)
                caller.post {
                    releaseFinished = true
                    afterRelease.toList().also { afterRelease.clear() }.forEach { it() }
                }
                thread.quitSafely()
            }
        }
        return cachedMetrics
    }

    private fun checkCaller() = check(Looper.myLooper() == caller.looper)
}

internal fun MediaPlaybackSnapshot.withDeferred(command: MediaCommand): MediaPlaybackSnapshot = when (command) {
    MediaCommand.Play -> copy(state = MediaPlaybackState.PLAYING)
    MediaCommand.Pause -> copy(state = MediaPlaybackState.PAUSED)
    is MediaCommand.SeekTo -> copy(positionMs = command.positionMs.coerceAtLeast(0))
    is MediaCommand.SetVolume -> if (command.volume.isFinite()) copy(volume = command.volume.coerceIn(0f, 1f)) else this
    is MediaCommand.SetSpeed -> if (command.speed.isFinite()) copy(speed = command.speed.coerceIn(0.25f, 4f)) else this
    is MediaCommand.SetQualityPreset -> copy(qualityPreset = command.preset)
    is MediaCommand.SetDecoderMode -> copy(decoderMode = command.mode)
    is MediaCommand.SetAudioDelay -> copy(audioDelayMs = command.offsetMs.coerceIn(-10_000, 10_000))
    is MediaCommand.SetSubtitlesEnabled -> copy(subtitlesEnabled = command.enabled)
    else -> this
}
