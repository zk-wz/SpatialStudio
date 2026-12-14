package com.zkwz.spatialstudio.diagnostics

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.SessionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide structured logging facade.
 *
 * Performance path: `event()` only does a `trySend` to a bounded channel; callers are
 * never blocked. A single background consumer coroutine writes to all sinks.
 * Full channel -> the event is dropped and counted; on the next successful write the
 * consumer emits a `log_overflow` event (fields: dropped=<n>).
 * WARN/ERROR trigger an immediate sink flush; everything else is flushed every 500 ms.
 *
 * Core class: no android.* dependencies (time and pid are injected).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
object StructuredLog {

    private const val CHANNEL_CAPACITY = 4096
    private const val FLUSH_INTERVAL_MS = 500L

    private val ready = AtomicBoolean(false)
    private var sessionId: SessionId? = null
    private var sinks: Array<out LogSink> = emptyArray()
    @PublishedApi
    internal var monotonicNow: () -> Long = { System.nanoTime() }
    private var pidProvider: () -> Int = { 0 }
    private var filesDirPrefix: String? = null
    private var minLevel: LogLevel = LogLevel.DEBUG
    private val channel = Channel<LogEvent>(CHANNEL_CAPACITY)
    private val droppedCount = AtomicInteger(0)
    private var scope: CoroutineScope? = null
    private var consumerJob: Job? = null
    private var flusherJob: Job? = null

    /**
     * @param sinks destinations (LogcatSink, JsonlFileSink, ...)
     * @param monotonicNow monotonic clock in nanoseconds
     *        (Android: SystemClock.elapsedRealtimeNanos, JVM tests: System.nanoTime)
     * @param pidProvider process id (Android: Process.myPid, JVM tests: fixed value)
     * @param filesDirPrefix app filesDir for `~/` path rewriting in Sanitizer (null = disabled)
     * @param minLevel events below this level are dropped before entering the channel
     *        (single ordinal comparison; debug builds pass DEBUG, release passes INFO)
     */
    @Synchronized
    fun init(
        sessionId: SessionId,
        vararg sinks: LogSink,
        monotonicNow: () -> Long,
        pidProvider: () -> Int,
        filesDirPrefix: String? = null,
        minLevel: LogLevel = LogLevel.DEBUG,
    ) {
        check(!ready.get()) { "StructuredLog already initialized" }
        this.sessionId = sessionId
        this.minLevel = minLevel
        this.sinks = arrayOf(*sinks)
        wireRotationEvents()
        this.monotonicNow = monotonicNow
        this.pidProvider = pidProvider
        this.filesDirPrefix = filesDirPrefix
        val s = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())
        scope = s
        consumerJob = s.launch { consume() }
        flusherJob = s.launch {
            while (isActive) {
                delay(FLUSH_INTERVAL_MS)
                flushSinks()
            }
        }
        ready.set(true)
    }

    /** Test-only: stop the background consumer and allow re-init. */
    @Synchronized
    fun reset() {
        if (!ready.getAndSet(false)) return
        consumerJob?.cancel()
        flusherJob?.cancel()
        scope = null
        consumerJob = null
        flusherJob = null
        sinks = emptyArray()
        droppedCount.set(0)
    }

    fun event(
        level: LogLevel,
        component: Component,
        event: String,
        windowId: String? = null,
        launchId: String? = null,
        durationMs: Long? = null,
        result: String? = null,
        errorCode: ErrorCode? = null,
        fields: Map<String, String> = emptyMap(),
    ) {
        if (!ready.get() || level.ordinal < minLevel.ordinal) return
        val record = buildEvent(
            level, component, event, windowId, launchId,
            durationMs, result, errorCode?.code, fields,
        )
        if (channel.trySend(record).isFailure) {
            droppedCount.incrementAndGet()
        }
    }

    /**
     * Emits begin/end events sharing fields["spanId"]; end carries durationMs and result.
     * Exceptions are logged (result="error", errorCode) and rethrown.
     */
    inline fun <T> span(
        component: Component,
        event: String,
        windowId: String? = null,
        launchId: String? = null,
        errorCode: ErrorCode? = null,
        fields: Map<String, String> = emptyMap(),
        block: () -> T,
    ): T {
        val spanId = UUID.randomUUID().toString()
        val beginFields = fields + mapOf("spanId" to spanId, "phase" to "begin")
        this.event(LogLevel.INFO, component, event, windowId, launchId, null, null, null, beginFields)
        val start = monotonicNow()
        return try {
            val result = block()
            val endFields = fields + mapOf("spanId" to spanId, "phase" to "end")
            this.event(
                LogLevel.INFO, component, event, windowId, launchId,
                (monotonicNow() - start) / 1_000_000L, "ok", null, endFields,
            )
            result
        } catch (t: Throwable) {
            val endFields = fields + mapOf("spanId" to spanId, "phase" to "end")
            this.event(
                LogLevel.ERROR, component, event, windowId, launchId,
                (monotonicNow() - start) / 1_000_000L, "error", errorCode ?: ErrorCode.UNKNOWN, endFields,
            )
            throw t
        }
    }

    /** Test-only: wait until the consumer has drained pending events. */
    suspend fun awaitDrained(timeoutMs: Long = 5000) {
        kotlinx.coroutines.withTimeout(timeoutMs) {
            while (!channel.isEmpty) {
                kotlinx.coroutines.delay(10)
            }
            kotlinx.coroutines.delay(50) // allow in-flight sink write to complete
        }
    }
    /** Flush all sinks immediately (used before diagnostic export). */
    fun flushNow() {
        flushSinks()
    }

    private fun buildEvent(
        level: LogLevel,
        component: Component,
        event: String,
        windowId: String?,
        launchId: String?,
        durationMs: Long?,
        result: String?,
        errorCode: Int?,
        fields: Map<String, String>,
    ): LogEvent = LogEvent(
        timestampMono = monotonicNow(),
        timestampWall = Instant.now().toString(),
        sessionId = sessionId!!.raw,
        component = component.id,
        level = level,
        event = event,
        windowId = windowId,
        launchId = launchId,
        pid = pidProvider(),
        durationMs = durationMs,
        result = result,
        errorCode = errorCode,
        fields = Sanitizer.sanitize(fields, filesDirPrefix),
    )

    private fun wireRotationEvents() {
        sinks.filterIsInstance<JsonlFileSink>().forEach { sink ->
            sink.onRotation = {
                event(
                    LogLevel.INFO, Component.DIAGNOSTICS, Events.LOG_ROTATION,
                    fields = mapOf("dir" to sink.directory.absolutePath),
                )
            }
        }
    }
    private suspend fun consume() {
        for (event in channel) {
            sinks.forEach { it.write(event) }
            val dropped = droppedCount.getAndSet(0)
            if (dropped > 0) {
                val overflow = buildEvent(
                    LogLevel.WARN, Component.DIAGNOSTICS, Events.LOG_OVERFLOW,
                    null, null, null, null, ErrorCode.LOG_OVERFLOW_DROPPED.code,
                    mapOf("dropped" to dropped.toString()),
                )
                sinks.forEach { it.write(overflow) }
            }
            if (event.level == LogLevel.WARN || event.level == LogLevel.ERROR) {
                sinks.forEach { it.flush() }
            }
        }
    }

    private fun flushSinks() {
        sinks.forEach { it.flush() }
    }
}
