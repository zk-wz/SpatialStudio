package com.zkwz.spatialstudio.windowhost

/** Guest buffer -> Android editor-local pixels; frame offset is in the View matrix. */
internal data class ImeCursorGeometry(
    val x: Int, val y: Int, val width: Int, val height: Int,
    val bufferWidth: Int, val bufferHeight: Int,
) {
    fun inView(viewWidth: Int, viewHeight: Int): FloatArray? {
        if (bufferWidth <= 0 || bufferHeight <= 0 || viewWidth <= 0 || viewHeight <= 0 || width < 0 || height < 0) return null
        val sx = viewWidth.toFloat() / bufferWidth
        val sy = viewHeight.toFloat() / bufferHeight
        return floatArrayOf(x * sx, y * sy, (x.toLong() + width) * sx, (y.toLong() + height) * sy)
    }
}

/** UTF-16 selection within an Android preedit -> UTF-8 offset required by Wayland. */
internal fun preeditByteOffset(text: String, index: Int): Int {
    var safe = index.coerceIn(0, text.length)
    if (safe > 0 && safe < text.length && text[safe].isLowSurrogate() && text[safe - 1].isHighSurrogate()) safe--
    return utf8ByteLength(text.substring(0, safe))
}
