package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zkwz.spatialstudio.translation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class TranslationUiState(
    val visible: Boolean = false,
    val text: String = "",
    val image: Bitmap? = null,
    val recognizing: Boolean = false,
    val ocrOnly: Boolean = false,
    val source: TranslationLanguage = TranslationLanguage.AUTO,
    val target: TranslationLanguage = TranslationLanguage.AUTO,
    val results: Map<TranslationProvider, TranslationResult> = emptyMap(),
    val failure: TranslationFailure? = null,
    val providers: Set<TranslationProvider> = TranslationProvider.entries.toSet(),
    val expanded: Set<TranslationProvider> = TranslationProvider.entries.toSet(),
    val widthDp: Float = 400f,
    val heightDp: Float? = null,
)

/** One owner per source Activity. Closing or replacing input cancels every old request. */
internal class TranslationViewModel(private val service: TranslationBackend, preferences: Flow<TranslationPreferences>) : ViewModel() {
    private val mutable = MutableStateFlow(TranslationUiState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var revision = 0L
    private val requests = mutableMapOf<TranslationProvider, Job>()
    init {
        viewModelScope.launch {
            preferences.collect { settings ->
                if (!settings.enabled) close()
                if (state.value.providers != settings.providers) {
                    if (!state.value.recognizing) invalidate()
                    mutable.update { it.copy(providers = settings.providers, results = emptyMap()) }
                }
            }
        }
    }
    private fun invalidate(): Long {
        job?.cancel(); job = null
        requests.values.forEach { it.cancel() }; requests.clear()
        return ++revision
    }
    private fun work(block: suspend CoroutineScope.() -> Unit) {
        val task = viewModelScope.launch(start = CoroutineStart.LAZY, block = block)
        job = task
        task.start()
    }
    fun open(onlyRecognize: Boolean = false) {
        invalidate(); releaseImage()
        mutable.value = TranslationUiState(visible = true, providers = state.value.providers, ocrOnly = onlyRecognize,
            expanded = if (onlyRecognize) emptySet() else state.value.providers)
    }
    fun close() { invalidate(); releaseImage(); mutable.value = TranslationUiState(providers = state.value.providers) }
    fun resize(width: Float, height: Float) { mutable.update { it.copy(widthDp = width.coerceIn(300f, 900f), heightDp = height.coerceIn(240f, 1200f)) } }
    fun edit(text: String) {
        invalidate()
        mutable.update { it.copy(text = text.take(TranslationPolicy.MAX_TEXT), recognizing = false, results = emptyMap(), failure = null) }
    }
    fun languages(source: TranslationLanguage, target: TranslationLanguage) {
        invalidate(); mutable.update { it.copy(source = source, target = target, results = emptyMap(), failure = null, recognizing = false) }
        if (state.value.text.isNotBlank() && !state.value.ocrOnly) translate()
    }
    fun selection(read: suspend () -> String?) {
        val token = invalidate()
        releaseImage()
        mutable.value = TranslationUiState(providers = state.value.providers)
        work {
            val text = try { read() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (revision != token) return@work
            mutable.update { it.copy(visible = true, text = text?.take(TranslationPolicy.MAX_TEXT).orEmpty(),
                failure = if (text.isNullOrBlank()) TranslationFailure.NO_SELECTION else if (text.length > TranslationPolicy.MAX_TEXT) TranslationFailure.TOO_LONG else null) }
            if (!text.isNullOrBlank() && text.length <= TranslationPolicy.MAX_TEXT) translate()
        }
    }
    fun image(bitmap: Bitmap, onlyRecognize: Boolean) {
        val token = invalidate()
        releaseImage()
        val scale = minOf(1f, 900f / maxOf(bitmap.width, bitmap.height))
        val preview = try { Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            .let { if (it === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else it } }
            catch (_: OutOfMemoryError) {
                bitmap.recycle()
                mutable.value = TranslationUiState(visible = true, providers = state.value.providers, failure = TranslationFailure.OCR)
                return
            }
        mutable.value = TranslationUiState(visible = true, image = preview, recognizing = true, ocrOnly = onlyRecognize,
            providers = state.value.providers, expanded = if (onlyRecognize) emptySet() else state.value.providers)
        work {
            try {
                val text = service.recognize(bitmap)
                if (revision != token) return@work
                mutable.update { it.copy(text = text.take(TranslationPolicy.MAX_TEXT), recognizing = false,
                    failure = if (text.isBlank()) TranslationFailure.EMPTY else if (text.length > TranslationPolicy.MAX_TEXT) TranslationFailure.TOO_LONG else null) }
                if (text.isNotBlank() && text.length <= TranslationPolicy.MAX_TEXT) {
                    if (!onlyRecognize) translate()
                    else state.value.expanded.intersect(state.value.providers).forEach {
                        request(it, state.value.text, TranslationPolicy.direction(state.value.text, state.value.source, state.value.target), token)
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (revision == token) mutable.update { it.copy(recognizing = false, failure = TranslationFailure.OCR) } }
        }
    }
    fun translate() {
        val value = state.value
        val token = invalidate()
        if (value.text.isBlank()) { mutable.update { it.copy(failure = TranslationFailure.EMPTY) }; return }
        val direction = TranslationPolicy.direction(value.text, value.source, value.target)
        mutable.update { it.copy(ocrOnly = false, recognizing = false, failure = null, results = emptyMap(),
            expanded = if (value.ocrOnly) value.providers else it.expanded) }
        value.providers.forEach { request(it, value.text, direction, token) }
    }
    fun toggle(provider: TranslationProvider) {
        val value = state.value
        if (provider !in value.providers) return
        if (provider in value.expanded) {
            requests.remove(provider)?.cancel()
            mutable.update { it.copy(expanded = it.expanded - provider,
                results = if (it.results[provider] == TranslationResult.Loading) it.results - provider else it.results) }
        } else {
            mutable.update { it.copy(expanded = it.expanded + provider) }
            if (value.text.isNotBlank() && !value.recognizing && value.results[provider] == null)
                request(provider, value.text, TranslationPolicy.direction(value.text, value.source, value.target), revision)
        }
    }
    private fun request(provider: TranslationProvider, text: String, direction: TranslationDirection, token: Long) {
        requests.remove(provider)?.cancel()
        mutable.update { it.copy(results = it.results + (provider to TranslationResult.Loading)) }
        val task = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val result = try { TranslationResult.Text(service.translate(provider, text, direction)) }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: TranslationException) { TranslationResult.Failed(failure.reason) }
                catch (_: Exception) { TranslationResult.Failed(TranslationFailure.SERVICE) }
            if (isActive && revision == token && provider in state.value.providers)
                mutable.update { it.copy(results = it.results + (provider to result)) }
        }
        requests[provider] = task
        task.start()
    }
    private fun releaseImage() { state.value.image?.recycle() }
    override fun onCleared() { close() }

    class Factory(private val provider: SpatialWindowHostProvider) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TranslationViewModel(checkNotNull(provider.translationService), provider.translationSettings) as T
    }
}
