package com.zkwz.spatialstudio.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TranslationKeyState(val preview: String = "", val saving: Boolean = false, val failure: TranslationFailure? = null)

/** Persist edits without authentication. Only actual translation checks credential validity. */
class TranslationKeyConfiguration(
    private val read: suspend () -> String?,
    private val write: suspend (String) -> Unit,
) {
    private val mutex = Mutex()
    private val revisions = java.util.concurrent.atomic.AtomicLong()
    private val mutable = MutableStateFlow(TranslationKeyState())
    val state = mutable.asStateFlow()

    suspend fun load() = mutex.withLock {
        try {
            val preview = mask(read().orEmpty())
            mutable.update { it.copy(preview = preview) }
        }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { mutable.update { it.copy(failure = TranslationFailure.SERVICE) } }
    }

    fun clearFailure() { mutable.update { it.copy(failure = null) } }

    fun saveAsync(value: String, scope: CoroutineScope) {
        val revision = revisions.incrementAndGet()
        scope.launch { save(value, revision) }
    }
    suspend fun save(value: String): Boolean = save(value, revisions.incrementAndGet())
    private suspend fun save(value: String, revision: Long): Boolean = mutex.withLock {
        if (revision != revisions.get()) return@withLock true
        mutable.update { it.copy(saving = true, failure = null) }
        try {
            require(value.length <= MAX_LENGTH)
            write(value)
            mutable.value = TranslationKeyState(preview = mask(value))
            true
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            mutable.update { it.copy(failure = (failure as? TranslationException)?.reason ?: TranslationFailure.SERVICE) }
            false
        } finally {
            mutable.update { it.copy(saving = false) }
        }
    }

    companion object {
        const val MAX_LENGTH = 512
        /** Header safety only; no guessed vendor key length. Authentication stays in translate. */
        fun failureForTranslation(value: String?): TranslationFailure? = when {
            value.isNullOrBlank() -> TranslationFailure.KEY_REQUIRED
            value.length > MAX_LENGTH || value.any { it.code !in 33..126 || it == '*' } -> TranslationFailure.AUTH
            else -> null
        }
        fun mask(value: String): String = when {
            value.isEmpty() -> ""
            value.length <= 8 -> "********"
            else -> value.take(4) + "********" + value.takeLast(4)
        }
    }
}
