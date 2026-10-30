package com.zkwz.spatialstudio.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TranslationKeyState(val preview: String = "", val checking: Boolean = false, val failure: TranslationFailure? = null)

/** UI receives a masked preview only. A failed check never replaces the saved credential. */
class TranslationKeyConfiguration(
    private val read: suspend () -> String?,
    private val write: suspend (String) -> Unit,
    private val validate: suspend (String) -> Unit,
) {
    private val mutex = Mutex()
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

    suspend fun verifyAndSave(value: String): Boolean {
        if (!mutex.tryLock()) return false
        mutable.update { it.copy(checking = true, failure = null) }
        try {
            val candidate = value.trim()
            if (candidate.isEmpty() || candidate.length > 512 || candidate.any { it.code !in 33..126 || it == '*' })
                throw TranslationException(TranslationFailure.AUTH)
            validate(candidate)
            write(candidate)
            mutable.value = TranslationKeyState(preview = mask(candidate))
            return true
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            mutable.update { it.copy(failure = (failure as? TranslationException)?.reason ?: TranslationFailure.SERVICE) }
            return false
        } finally {
            mutable.update { it.copy(checking = false) }
            mutex.unlock()
        }
    }

    companion object {
        fun mask(value: String): String = when {
            value.isEmpty() -> ""
            value.length <= 8 -> "********"
            else -> value.take(4) + "********" + value.takeLast(4)
        }
    }
}
