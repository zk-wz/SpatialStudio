package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.translation.TranslationService
import com.zkwz.spatialstudio.translation.TranslationLanguage
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Explicit speaker clicks only; audio and text stay in memory and die with this panel. */
internal class TranslationSpeech(private val context: Context, private val service: TranslationService) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var player: MediaPlayer? = null
    var active: String? by mutableStateOf(null)
        private set
    var playing: Boolean = false
        private set
    private val manager by lazy { context.getSystemService(AudioManager::class.java) }
    private var focusHeld = false
    private val attributes by lazy { AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
    private val focus by lazy { AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }.build() }
    fun toggle(id: String, text: String, language: TranslationLanguage = TranslationLanguage.AUTO) {
        if (active == id) { stop(); return }
        stop()
        if (text.isBlank()) return
        active = id
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) error("Audio focus unavailable")
                focusHeld = true
                for (chunk in translationSpeechChunks(text)) play(service.speech(chunk, language))
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { Toast.makeText(context, R.string.translation_speech_error, Toast.LENGTH_SHORT).show() }
            finally { releasePlayer(); releaseAudioFocus(); active = null }
        }
        job = task
        task.start()
    }
    private suspend fun play(bytes: ByteArray) = suspendCancellableCoroutine<Unit> { continuation ->
        val media = MediaPlayer()
        player = media
        try {
            media.setAudioAttributes(attributes)
            media.setDataSource(object : MediaDataSource() {
                override fun getSize() = bytes.size.toLong()
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position < 0 || position >= bytes.size) return -1
                    val count = minOf(size, bytes.size - position.toInt())
                    bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                    return count
                }
                override fun close() = Unit
            })
            media.setOnPreparedListener { if (continuation.isActive) { playing = true; it.start() } }
            media.setOnCompletionListener { playing = false; if (continuation.isActive) continuation.resume(Unit) }
            media.setOnErrorListener { _, _, _ ->
                playing = false
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Speech playback failed"))
                true
            }
            continuation.invokeOnCancellation { releasePlayer() }
            media.prepareAsync()
        } catch (failure: Exception) { if (continuation.isActive) continuation.resumeWithException(failure) }
    }.also { releasePlayer() }
    private fun releasePlayer() { player?.release(); player = null; playing = false }
    private fun releaseAudioFocus() {
        if (!focusHeld) return
        focusHeld = false
        manager.abandonAudioFocusRequest(focus)
    }
    fun stop() { job?.cancel(); job = null; releasePlayer(); releaseAudioFocus(); active = null }
    fun close() { stop(); scope.cancel() }
}

internal fun translationSpeechChunks(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 800, text.length)
        if (end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        text.substring(start, end).takeIf { it.isNotBlank() }?.let(::add)
        start = end
    }
}
