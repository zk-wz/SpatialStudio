package com.zkwz.spatialstudio.windowhost

internal enum class TranslationEnterAction { NONE, SUBMIT, NEWLINE }
internal fun translationEnterAction(keyCode: Int, ctrl: Boolean, alt: Boolean = false, meta: Boolean = false): TranslationEnterAction =
    if (keyCode !in setOf(66, 160) || alt || meta) TranslationEnterAction.NONE
    else if (ctrl) TranslationEnterAction.NEWLINE else TranslationEnterAction.SUBMIT

internal data class TranslationPanelSize(val width: Float, val height: Float)

/** Coordinates are in the fixed parent space: x from its right edge, y from its vertical center. */
internal class TranslationResizeSession(private val size: TranslationPanelSize, private val x: Float, private val centeredY: Float) {
    fun move(nextX: Float, nextCenteredY: Float) = TranslationPanelSize(
        (size.width + nextX - x).coerceIn(300f, 900f),
        (size.height + 2 * (nextCenteredY - centeredY)).coerceIn(240f, 1200f),
    )
}
