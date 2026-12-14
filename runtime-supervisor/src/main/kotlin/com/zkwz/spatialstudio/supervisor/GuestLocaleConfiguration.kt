package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Android system language is independent of the management window's display preference. */
class GuestLocaleConfiguration(
    private val rootfs: () -> File,
    private val systemLocale: () -> Locale,
    private val compile: suspend (List<String>) -> Boolean,
    private val onFallback: () -> Unit = {},
) {
    private val gate = Mutex()

    suspend fun environment(): Map<String, String> = withContext(Dispatchers.IO) {
        gate.withLock {
            val locale = systemLocale()
            val root = rootfs()
            val sources = File(root, "usr/share/i18n/locales").list().orEmpty().toSet()
            val source = sourceName(locale, sources)
            val language = languagePriority(locale)
            if (source == null) {
                onFallback()
                return@withLock fallback(language)
            }
            val directoryName = source.substringBefore('@') + ".utf8" +
                source.substringAfter('@', "").takeIf { it.isNotEmpty() }?.let { "@$it" }.orEmpty()
            val target = File(root, "usr/lib/locale/$directoryName")
            if (!complete(target)) {
                val temporaryName = ".spatial-$source-${UUID.randomUUID()}"
                val temporary = File(root, "usr/lib/locale/$temporaryName")
                check(temporary.mkdirs())
                // A protected command keeps a timed-out compiler from racing runtime maintenance.
                val success = compile(listOf("/usr/bin/localedef", "--no-archive", "-i", source,
                    "-f", "UTF-8", "/usr/lib/locale/$temporaryName"))
                if (!success || !complete(temporary)) {
                    // Unknown completion must not delete output still owned by the compiler.
                    onFallback()
                    return@withLock fallback(language)
                }
                if (target.exists()) {
                    // Never replace a user-provided locale; use its compiled data as-is.
                    temporary.deleteRecursively()
                    if (!complete(target)) {
                        onFallback()
                        return@withLock fallback(language)
                    }
                } else check(temporary.renameTo(target))
            }
            val encoding = source.substringBefore('@') + ".UTF-8" +
                source.substringAfter('@', "").takeIf { it.isNotEmpty() }?.let { "@$it" }.orEmpty()
            mapOf("LANG" to encoding, "LANGUAGE" to (listOf(source) + language.split(':')).distinct().joinToString(":"),
                "LC_MESSAGES" to encoding)
        }
    }

    companion object {
        private fun complete(directory: File): Boolean =
            listOf("LC_CTYPE", "LC_TIME", "LC_MESSAGES/SYS_LC_MESSAGES").all { File(directory, it).isFile }

        fun create(supervisor: RuntimeSupervisor, rootfs: () -> File, systemLocale: () -> Locale,
            onFallback: () -> Unit = {}): GuestLocaleConfiguration = GuestLocaleConfiguration(
            rootfs, systemLocale, compile = { argv ->
                val outcome = supervisor.launchProvisionCommand(argv, timeoutMs = 30_000)
                outcome is LaunchOutcome.Completed && outcome.exit.exitCode == 0 && outcome.exit.signal == null
            }, onFallback = onFallback)

        internal fun sourceName(locale: Locale, supported: Set<String>): String? {
            val language = locale.language
            val country = locale.country.ifEmpty {
                when (language) {
                    "zh" -> if (locale.script == "Hant") "TW" else "CN"
                    "en" -> "US"
                    "ja" -> "JP"
                    "ko" -> "KR"
                    else -> language.uppercase(Locale.ROOT)
                }
            }
            val exact = "${language}_$country"
            val scriptVariant = if (locale.script == "Latn") "$exact@latin" else null
            val chineseFallback = if (language == "zh") {
                if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "zh_TW" else "zh_CN"
            } else null
            return when {
                scriptVariant in supported -> scriptVariant
                exact in supported -> exact
                chineseFallback in supported -> chineseFallback
                language in supported -> language
                locale.script == "Latn" -> supported.sorted().firstOrNull {
                    it.startsWith("${language}_") && it.endsWith("@latin")
                } ?: supported.sorted().firstOrNull { it.startsWith("${language}_") && '@' !in it }
                else -> supported.sorted().firstOrNull { it.startsWith("${language}_") && '@' !in it }
            }
        }

        internal fun languagePriority(locale: Locale): String {
            val region = if (locale.language == "zh" && locale.country !in setOf("CN", "TW", "HK", "SG")) {
                if (locale.script == "Hant" || locale.country == "MO") "TW" else "CN"
            } else locale.country
            return listOfNotNull(region.takeIf { it.isNotEmpty() }?.let { "${locale.language}_$it" },
                locale.language.takeIf { it.isNotEmpty() }).distinct().joinToString(":")
        }

        private fun fallback(language: String) = mapOf(
            "LANG" to "C.UTF-8", "LANGUAGE" to language, "LC_MESSAGES" to "C.UTF-8")
    }
}
