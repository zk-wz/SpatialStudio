package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.KeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Only explicit native paste actions inspect the clipboard. Text keeps Android's normal paste path. */
internal class TranslationEditText(context: Context) : HostPcEditText(context) {
    var pasteImage: (() -> Unit)? = null
    private var pastePress: Long? = null
    private fun pasteImageIfAvailable(): Boolean {
        if (context.getSystemService(ClipboardManager::class.java).primaryClip?.isTranslationImage() != true) return false
        pasteImage?.invoke() ?: return false
        return true
    }
    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id in setOf(android.R.id.paste, android.R.id.pasteAsPlainText) && pasteImageIfAvailable()) return true
        return super.onTextContextMenuItem(id)
    }
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_V && event.hasModifiers(KeyEvent.META_CTRL_ON)) {
            if (pastePress == event.downTime) return true
            if (event.repeatCount == 0 && pasteImageIfAvailable()) { pastePress = event.downTime; return true }
        }
        return super.onKeyShortcut(keyCode, event)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_V && event.hasModifiers(KeyEvent.META_CTRL_ON)) {
            if (pastePress == event.downTime) return true
            if (event.repeatCount == 0 && pasteImageIfAvailable()) { pastePress = event.downTime; return true }
        }
        return super.onKeyDown(keyCode, event)
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_V && pastePress == event.downTime) { pastePress = null; return true }
        return super.onKeyUp(keyCode, event)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) focusFromPointer()
        return handled
    }
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val handled = super.onGenericMotionEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && event.actionButton == MotionEvent.BUTTON_PRIMARY)
            focusFromPointer()
        return handled
    }
    private fun focusFromPointer() {
        if ((hasWindowFocus() || hostEditor?.preserveWindowFocus==true) && focusHostEditorFromPointer()) { isCursorVisible = true; keyboard?.focusEditor(this) }
    }
}

private fun ClipData.isTranslationImage() = itemCount == 1 &&
    getItemAt(0).uri?.scheme == "content" && description.hasMimeType("image/*")

/** Providers may convert other image formats to PNG; untrusted bytes always use the isolated decoder. */
internal suspend fun readTranslationClipboard(context: Context): Bitmap? {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
    if (!clip.isTranslationImage()) return null
    val uri = clip.getItemAt(0).uri ?: return null
    var decoded: Bitmap? = null
    try {
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val bytes = if (clip.description.hasMimeType("image/png")) {
                resolver.openInputStream(uri)?.use { it.readNBytes(WindowScreenshot.MAX_PNG_BYTES + 1) }
            } else {
                resolver.openTypedAssetFileDescriptor(uri, "image/png", null)?.use { descriptor ->
                    descriptor.createInputStream().use { it.readNBytes(WindowScreenshot.MAX_PNG_BYTES + 1) }
                }
            } ?: return@withContext null
            if (bytes.size > WindowScreenshot.MAX_PNG_BYTES) return@withContext null
            decoded = (context.applicationContext as SpatialWindowHostProvider).decodeScreenshotClipboardImage(bytes)
        }
        return decoded
    } catch (cancel: CancellationException) {
        decoded?.recycle()
        throw cancel
    } catch (_: OutOfMemoryError) {
        decoded?.recycle()
        return null
    }
}
