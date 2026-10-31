package com.zkwz.spatialstudio.windowhost

import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel

internal const val translationFoldDegrees = 20f
internal const val translationMaxWidthDp = 450f

internal data class TranslationSidePlacement(val xDp: Float, val zDp: Float, val folded: Boolean, val yDp: Float = 0f)

/** Both the panel and its right-hand controls stay on the source window's vertical center. */
internal fun translationSidePlacement(visible: Boolean, widthDp: Float): TranslationSidePlacement {
    if (!visible) return TranslationSidePlacement(-12f, 0f, false)
    val radians = Math.toRadians(translationFoldDegrees.toDouble())
    val distance = widthDp + 8f
    return TranslationSidePlacement((distance * cos(radians)).toFloat(), (distance * sin(radians)).toFloat(), true)
}

internal enum class TranslationEnterAction { NONE, SUBMIT, NEWLINE }
internal fun translationEnterAction(keyCode: Int, ctrl: Boolean, alt: Boolean = false, meta: Boolean = false): TranslationEnterAction =
    if (keyCode !in setOf(66, 160) || alt || meta) TranslationEnterAction.NONE
    else if (ctrl) TranslationEnterAction.NEWLINE else TranslationEnterAction.SUBMIT

internal data class TranslationPanelSize(val width: Float, val height: Float)

internal enum class TranslationResizePhase { DRAGGING, SETTLING, RESTORING }
internal data class TranslationResizePreview(val initial: TranslationPanelSize, val target: TranslationPanelSize = initial,
    val phase: TranslationResizePhase = TranslationResizePhase.DRAGGING)

internal data class TranslationResizeUpdate(val size: TranslationPanelSize, val finished: Boolean)

/** Only the newest waiting target survives; the consumer commits one geometry at a time. */
internal class TranslationResizeQueue : AutoCloseable {
    private val updates = Channel<TranslationResizeUpdate>(Channel.CONFLATED)
    private var accepting = false
    fun begin() { cancel(); accepting = true }
    fun publish(size: TranslationPanelSize, finished: Boolean = false) {
        if (!accepting) return
        if (finished) accepting = false
        updates.trySend(TranslationResizeUpdate(size, finished))
    }
    fun cancel() { accepting = false; while (updates.tryReceive().isSuccess) { } }
    suspend fun consume(commit: suspend (TranslationResizeUpdate) -> Boolean) {
        for (update in updates) if (!commit(update)) cancel()
    }
    override fun close() { accepting = false; updates.close() }
}

/** Keep the grabbed point at a fixed inset from the right/bottom edges.
 * SDK centering already moves the top by half the height change; multiplying local
 * displacement by two would count that origin movement again and create positive feedback.
 */
internal class TranslationResizeSession(private val size: TranslationPanelSize, private val x: Float, private val y: Float,
    startedAtNanos: Long = Long.MIN_VALUE) {
    private var latestTime = startedAtNanos
    private var latest = size
    fun move(nextX: Float, nextY: Float, eventTimeNanos: Long = latestTime): TranslationPanelSize {
        if (eventTimeNanos < latestTime) return latest
        latestTime = eventTimeNanos
        latest = TranslationPanelSize((size.width + nextX - x).coerceIn(300f, translationMaxWidthDp),
            (size.height + nextY - y).coerceIn(240f, 1200f))
        return latest
    }
}
