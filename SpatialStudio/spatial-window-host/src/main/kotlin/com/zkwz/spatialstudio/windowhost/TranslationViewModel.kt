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
    val expanded: Set<TranslationProvider> = emptySet(),
    val widthDp: Float = 320f,
    val heightDp: Float? = null,
    val inputFocusRequest: Long = 0,
)

/** One retained translation session; its ViewModelStore can move from source to independent window. */
internal class TranslationViewModel(private val service: TranslationBackend, preferences: Flow<TranslationPreferences>) : ViewModel() {
    private val mutable = MutableStateFlow(TranslationUiState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var revision = 0L
    private var focusSequence = 0L
    private var defaults = TranslationPreferences()
    private fun fresh() = TranslationUiState(providers = defaults.providers, source = defaults.defaultSource, target = defaults.defaultTarget)
    /** Starting new content must not destroy the already visible surface or its user-adjusted geometry. */
    private fun contentState(visible: Boolean = true, onlyRecognize: Boolean = false): TranslationUiState {
        val previous = state.value
        return fresh().copy(visible = visible, ocrOnly = onlyRecognize,
            widthDp = if (previous.visible) previous.widthDp else 320f,
            heightDp = if (previous.visible) previous.heightDp else null,
            source = if (previous.visible) previous.source else defaults.defaultSource,
            target = if (previous.visible) previous.target else defaults.defaultTarget)
    }
    private val requests = mutableMapOf<TranslationProvider, Job>()
    init {
        viewModelScope.launch {
            preferences.collect { settings ->
                defaults = settings
                if (!state.value.visible) mutable.update { it.copy(source = settings.defaultSource, target = settings.defaultTarget) }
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
        invalidate()
        mutable.value = contentState(onlyRecognize = onlyRecognize).copy(inputFocusRequest = ++focusSequence)
    }
    fun togglePanel() { if (state.value.visible) close() else open() }
    /** Reattaches the retained session to a panel without discarding its input or results. */
    fun show() { if (!state.value.visible) mutable.update { it.copy(visible = true) } }
    fun close() { invalidate(); mutable.value = fresh() }
    fun resize(width: Float, height: Float) { mutable.update { it.copy(widthDp = width.coerceIn(300f, translationMaxWidthDp), heightDp = height.coerceIn(240f, 1200f)) } }
    fun edit(text: String) {
        invalidate()
        mutable.update { it.copy(text = if (text.isBlank()) "" else text.take(TranslationPolicy.MAX_TEXT), recognizing = false, results = emptyMap(), failure = null) }
    }
    fun languages(source: TranslationLanguage, target: TranslationLanguage) {
        invalidate(); mutable.update { it.copy(source = source, target = target, results = emptyMap(), failure = null, recognizing = false) }
        if (state.value.text.isNotBlank() && !state.value.ocrOnly) translate()
    }
    fun selection(read: suspend () -> String?) {
        val token = invalidate()
        mutable.value = contentState(visible = state.value.visible)
        work {
            val text = try { read() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (revision != token) return@work
            mutable.update { it.copy(visible = true, text = text?.take(TranslationPolicy.MAX_TEXT).orEmpty(), inputFocusRequest = ++focusSequence,
                failure = if (text != null && text.length > TranslationPolicy.MAX_TEXT) TranslationFailure.TOO_LONG else null) }
            if (!text.isNullOrBlank() && text.length <= TranslationPolicy.MAX_TEXT) translate()
        }
    }
    fun prepareCapture(onlyRecognize: Boolean) {
        if (!state.value.visible) return
        invalidate()
        mutable.value = contentState(onlyRecognize = onlyRecognize)
    }
    private fun preview(bitmap: Bitmap): Bitmap? = try {
        val scale = minOf(1f, 900f / maxOf(bitmap.width, bitmap.height))
        Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            .let { if (it === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else it }
    } catch (_: OutOfMemoryError) { null }

    fun pasteClipboard(read: suspend () -> Bitmap?) {
        val token = invalidate()
        mutable.value = contentState(onlyRecognize = true).copy(recognizing = true, inputFocusRequest = ++focusSequence)
        work {
            val bitmap = try { read() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (revision != token || !isActive) { bitmap?.recycle(); return@work }
            if (bitmap == null) mutable.update { it.copy(recognizing = false, failure = TranslationFailure.IMAGE_PASTE) }
            else image(bitmap, onlyRecognize = true)
        }
    }
    fun clearImage() {
        if (state.value.recognizing) invalidate()
        mutable.update { it.copy(image = null, recognizing = false,
            failure = if (it.failure in setOf(TranslationFailure.OCR, TranslationFailure.OCR_EMPTY, TranslationFailure.IMAGE_PASTE)) null else it.failure) }
    }
    fun submit() { if (!state.value.recognizing) translate() }
    fun image(bitmap: Bitmap, onlyRecognize: Boolean) {
        val token = invalidate()
        val preview = preview(bitmap) ?: run {
            bitmap.recycle()
            mutable.value = contentState(onlyRecognize = onlyRecognize).copy(failure = TranslationFailure.OCR)
            return
        }
        mutable.value = contentState(onlyRecognize = onlyRecognize).copy(image = preview, recognizing = true, inputFocusRequest = ++focusSequence)
        work {
            try {
                val text = service.recognize(bitmap)
                if (revision != token) return@work
                mutable.update { it.copy(text = if (text.isBlank()) "" else text.take(TranslationPolicy.MAX_TEXT), recognizing = false,
                    failure = if (text.isBlank()) TranslationFailure.OCR_EMPTY else if (text.length > TranslationPolicy.MAX_TEXT) TranslationFailure.TOO_LONG else null) }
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
        if (value.recognizing) return
        if (value.text.isBlank()) {
            if (value.failure == null) mutable.update { it.copy(failure = TranslationFailure.EMPTY) }
            return
        }
        val token = invalidate()
        val direction = TranslationPolicy.direction(value.text, value.source, value.target)
        mutable.update { it.copy(ocrOnly = false, recognizing = false, failure = null, results = emptyMap(),
            expanded = value.providers) }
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
    // Preview bitmaps belong to immutable UI snapshots, including outgoing animated content.
    // Dropping the last UI reference lets Android reclaim them without recycling a drawn bitmap.
    override fun onCleared() { close() }

    class Factory(private val provider: SpatialWindowHostProvider) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TranslationViewModel(checkNotNull(provider.translationService), provider.translationSettings) as T
    }
}
