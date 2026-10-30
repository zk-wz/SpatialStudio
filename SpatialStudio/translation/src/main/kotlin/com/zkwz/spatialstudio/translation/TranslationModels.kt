package com.zkwz.spatialstudio.translation

enum class TranslationAction { SELECTION, INPUT, OCR, SCREENSHOT }
enum class TranslationProvider(val title: String) { DEEPSEEK("DeepSeek"), BING("Bing"), GOOGLE("Google") }
enum class TranslationLanguage(val code: String) { AUTO("auto"), CHINESE("zh-CN"), ENGLISH("en") }

data class TranslationPreferences(
    val enabled: Boolean = true,
    val providers: Set<TranslationProvider> = TranslationProvider.entries.toSet(),
    val bindings: Map<TranslationAction, String?> = defaultBindings,
) {
    fun binding(action: TranslationAction) = bindings[action]
    fun withBinding(action: TranslationAction, value: String?) = copy(bindings = bindings + (action to value))
    fun hasConflicts(otherBindings: Collection<String?> = emptyList()): Boolean {
        val own = TranslationAction.entries.mapNotNull(::binding)
        return own.distinct().size != own.size || own.any { it in otherBindings }
    }
    companion object {
        // Android KEYCODE_1..KEYCODE_4 + semantic Alt, compatible with the screenshot recorder.
        val defaultBindings = TranslationAction.entries.mapIndexed { index, action -> action to "${8 + index}:4" }.toMap()
    }
}

data class TranslationDirection(val source: TranslationLanguage, val target: TranslationLanguage)

object TranslationPolicy {
    const val MAX_TEXT = 10_000
    /** Both Auto controls mean Chinese ↔ English; punctuation alone is not a Chinese signal. */
    fun direction(text: String, source: TranslationLanguage, target: TranslationLanguage): TranslationDirection {
        val detected = detectLanguage(text)
        val from = if (source == TranslationLanguage.AUTO) detected else source
        val to = if (target != TranslationLanguage.AUTO) target else
            if (from == TranslationLanguage.CHINESE) TranslationLanguage.ENGLISH else TranslationLanguage.CHINESE
        return TranslationDirection(if (source == TranslationLanguage.AUTO) TranslationLanguage.AUTO else source, to)
    }
    fun detectLanguage(text: String) = if (text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN })
        TranslationLanguage.CHINESE else TranslationLanguage.ENGLISH
}

enum class TranslationFailure { NETWORK, AUTH, RATE_LIMIT, SERVICE, EMPTY, TOO_LONG, KEY_REQUIRED, OCR, NO_SELECTION }
class TranslationException(val reason: TranslationFailure) : Exception(reason.name)

sealed interface TranslationResult {
    data object Loading : TranslationResult
    data class Text(val value: String) : TranslationResult
    data class Failed(val reason: TranslationFailure) : TranslationResult
}
