package com.zkwz.spatialstudio.translation

enum class TranslationAction { SELECTION, INPUT, OCR, SCREENSHOT }
enum class TranslationProvider(val title: String) { DEEPSEEK("DeepSeek"), BING("Bing"), GOOGLE("Google") }
/** Stable service codes; names are also used in the bounded DeepSeek system instruction. */
enum class TranslationLanguage(val code: String, val englishName: String, val chineseName: String,
    val voice: String?, val bingCode: String = code) {
    AUTO("auto", "Auto detect", "自动检测", null, "auto-detect"),
    CHINESE("zh-CN", "Simplified Chinese", "简体中文", "zh-CN-XiaoxiaoNeural", "zh-Hans"),
    TRADITIONAL_CHINESE("zh-TW", "Traditional Chinese", "繁体中文", "zh-TW-HsiaoChenNeural", "zh-Hant"),
    ENGLISH("en", "English", "英语", "en-US-AriaNeural"),
    JAPANESE("ja", "Japanese", "日语", "ja-JP-NanamiNeural"),
    KOREAN("ko", "Korean", "韩语", "ko-KR-SunHiNeural"),
    FRENCH("fr", "French", "法语", "fr-FR-DeniseNeural"),
    GERMAN("de", "German", "德语", "de-DE-KatjaNeural"),
    SPANISH("es", "Spanish", "西班牙语", "es-ES-ElviraNeural"),
    RUSSIAN("ru", "Russian", "俄语", "ru-RU-SvetlanaNeural"),
    PORTUGUESE("pt", "Portuguese", "葡萄牙语", "pt-BR-FranciscaNeural"),
    ITALIAN("it", "Italian", "意大利语", "it-IT-ElsaNeural"),
    ARABIC("ar", "Arabic", "阿拉伯语", "ar-SA-ZariyahNeural"),
    HINDI("hi", "Hindi", "印地语", "hi-IN-SwaraNeural"),
    THAI("th", "Thai", "泰语", "th-TH-PremwadeeNeural"),
    VIETNAMESE("vi", "Vietnamese", "越南语", "vi-VN-HoaiMyNeural"),
    INDONESIAN("id", "Indonesian", "印度尼西亚语", "id-ID-GadisNeural"),
    TURKISH("tr", "Turkish", "土耳其语", "tr-TR-EmelNeural"),
    MALAY("ms", "Malay", "马来语", "ms-MY-YasminNeural"),
    DUTCH("nl", "Dutch", "荷兰语", "nl-NL-ColetteNeural"),
    POLISH("pl", "Polish", "波兰语", "pl-PL-ZofiaNeural");

    fun displayName(chinese: Boolean) = if (chinese) chineseName else englishName
    companion object {
        fun fromCode(code: String?): TranslationLanguage = entries.firstOrNull { it.code == code } ?: AUTO
    }
}

data class TranslationPreferences(
    val enabled: Boolean = true,
    val providers: Set<TranslationProvider> = TranslationProvider.entries.toSet(),
    val bindings: Map<TranslationAction, String?> = defaultBindings,
    val defaultSource: TranslationLanguage = TranslationLanguage.AUTO,
    val defaultTarget: TranslationLanguage = TranslationLanguage.AUTO,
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
            if (from in setOf(TranslationLanguage.CHINESE, TranslationLanguage.TRADITIONAL_CHINESE)) TranslationLanguage.ENGLISH else TranslationLanguage.CHINESE
        return TranslationDirection(if (source == TranslationLanguage.AUTO) TranslationLanguage.AUTO else source, to)
    }
    /** Only chooses an automatic target/voice. Providers still receive their native source autodetection. */
    fun detectLanguage(text: String): TranslationLanguage {
        val scripts = mutableSetOf<Character.UnicodeScript>()
        text.codePoints().forEach { scripts += Character.UnicodeScript.of(it) }
        return when {
            Character.UnicodeScript.HIRAGANA in scripts || Character.UnicodeScript.KATAKANA in scripts -> TranslationLanguage.JAPANESE
            Character.UnicodeScript.HANGUL in scripts -> TranslationLanguage.KOREAN
            Character.UnicodeScript.HAN in scripts -> TranslationLanguage.CHINESE
            Character.UnicodeScript.CYRILLIC in scripts -> TranslationLanguage.RUSSIAN
            Character.UnicodeScript.ARABIC in scripts -> TranslationLanguage.ARABIC
            Character.UnicodeScript.DEVANAGARI in scripts -> TranslationLanguage.HINDI
            Character.UnicodeScript.THAI in scripts -> TranslationLanguage.THAI
            else -> TranslationLanguage.ENGLISH
        }
    }
}

enum class TranslationFailure { NETWORK, AUTH, RATE_LIMIT, SERVICE, EMPTY, TOO_LONG, KEY_REQUIRED, OCR, OCR_EMPTY, IMAGE_PASTE }
class TranslationException(val reason: TranslationFailure) : Exception(reason.name)

sealed interface TranslationResult {
    data object Loading : TranslationResult
    data class Text(val value: String) : TranslationResult
    data class Failed(val reason: TranslationFailure) : TranslationResult
}
