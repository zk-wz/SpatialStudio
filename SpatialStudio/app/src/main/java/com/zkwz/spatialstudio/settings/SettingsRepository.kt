package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

enum class HomeStartPage { INSTALLED, DISCOVER }
data class AppPreferences(
    val startPage: HomeStartPage = HomeStartPage.INSTALLED,
    val defaultCategory: StoreCategory = StoreCategory.ALL,
    val linuxFontSize: GuestFontSize = GuestFontSize.SMALL,
)
data class SettingsSnapshot(
    val values: AppPreferences = AppPreferences(),
    val ready: Boolean = false,
    val writable: Boolean = false,
    val message: String? = null,
)

interface SettingsStorage {
    fun read(): String?
    /** Return only when the complete replacement can be read back. */
    fun write(contents: String)
}

internal data class DecodedSettings(
    val values: AppPreferences,
    val document: JSONObject,
    val issue: String? = null,
    val writable: Boolean = true,
)

internal object SettingsCodec {
    const val MAX_BYTES = 16 * 1024
    fun decode(text: String?): DecodedSettings {
        if (text == null) return DecodedSettings(AppPreferences(), JSONObject())
        return try {
            require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
            var depth = 0; var quoted = false; var escaped = false
            for (c in text) {
                if (quoted) {
                    if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
                } else when (c) {
                    '"' -> quoted = true
                    '{', '[' -> { depth++; require(depth <= 8) }
                    '}', ']' -> depth--
                }
            }
            val parser = JSONTokener(text)
            val doc = parser.nextValue() as? JSONObject ?: error("object required")
            require(parser.nextClean() == '\u0000')
            val version = doc.opt("schemaVersion")
            if (version !is Int || version != 1) {
                DecodedSettings(AppPreferences(), doc, "unsupported_schema", writable = false)
            } else {
                val home = HomeStartPage.entries.firstOrNull { it.name == doc.opt("home.startPage") }
                val category = StoreCategory.entries.firstOrNull { it.name == doc.opt("store.defaultCategory") }
                val storedFont = doc.opt("linux.fontSize")
                // This schema previously offered a larger tier; keep its saved preference usable.
                val font = if (storedFont == "EXTRA_LARGE" ||
                    (!doc.has("linux.uiScaleRevision") && storedFont == "MEDIUM")) GuestFontSize.LARGE
                    else GuestFontSize.entries.firstOrNull { it.name == storedFont }
                DecodedSettings(
                    AppPreferences(home ?: HomeStartPage.INSTALLED, category ?: StoreCategory.ALL, font ?: GuestFontSize.SMALL), doc,
                    if (home == null || category == null || (doc.has("linux.fontSize") && font == null)) "field_fallback" else null,
                )
            }
        } catch (_: Exception) {
            DecodedSettings(AppPreferences(), JSONObject(), "malformed")
        }
    }

    fun encode(values: AppPreferences, previous: JSONObject): String = JSONObject(previous.toString())
        .put("schemaVersion", 1)
        .put("home.startPage", values.startPage.name)
        .put("store.defaultCategory", values.defaultCategory.name)
        .put("linux.fontSize", values.linuxFontSize.name)
        .put("linux.uiScaleRevision", 2)
        .toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) }
}

/** Application-owned preferences. IO and writes are serialized; UI state is never the storage. */
class SettingsRepository(
    private val storage: SettingsStorage,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val report: (String) -> Unit = {},
) {
    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    private val state = MutableStateFlow(SettingsSnapshot())
    private var document = JSONObject()
    val snapshot = state.asStateFlow()
    private val fontSavingState = MutableStateFlow(false)
    val fontSaving = fontSavingState.asStateFlow()
    @Volatile private var fontSaveSucceeded = true

    /** Reserve synchronously so restart/navigation cannot overtake a queued save. */
    fun saveLinuxFontSize(value: GuestFontSize): Deferred<Boolean> {
        if (!fontSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        fontSaveSucceeded = false
        return scope.async(io) {
            setLinuxFontSize(value).also { fontSaveSucceeded = it }
        }.also { it.invokeOnCompletion { fontSavingState.value = false } }
    }

    suspend fun awaitFontSave(): Boolean {
        fontSaving.first { !it }
        loaded.await()
        return fontSaveSucceeded && snapshot.value.writable
    }

    init {
        scope.launch(io) {
            try { mutex.withLock { loadLocked() } }
            finally { loaded.complete(Unit) }
        }
    }

    suspend fun reload() { loaded.await(); withContext(io) { mutex.withLock { loadLocked() } } }
    suspend fun setStartPage(value: HomeStartPage) = update { it.copy(startPage = value) }
    suspend fun setDefaultCategory(value: StoreCategory) = update { it.copy(defaultCategory = value) }
    suspend fun preferences(): AppPreferences { loaded.await(); return state.value.values }
    suspend fun setLinuxFontSize(value: GuestFontSize) = update("已保存，可点击重启应用立即应用设置") {
        it.copy(linuxFontSize = value)
    }.also { fontSaveSucceeded = it }

    private fun loadLocked() {
        try {
            val decoded = SettingsCodec.decode(storage.read())
            document = decoded.document
            state.value = SettingsSnapshot(decoded.values, ready = true, writable = decoded.writable,
                message = when (decoded.issue) {
                    "unsupported_schema" -> "当前版本无法修改这份设置，已使用默认偏好；原文件保留"
                    null -> null
                    else -> "部分设置无法读取，已使用默认值；保存前不会覆盖原文件"
                })
            decoded.issue?.let { report(it) }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            state.value = state.value.copy(ready = true, writable = false, message = "无法读取设置，请重试")
            report("read_failed")
        }
    }

    private suspend fun update(message: String = "已保存，下次重新打开应用中心时生效", change: (AppPreferences) -> AppPreferences): Boolean {
        loaded.await()
        return withContext(io) {
            mutex.withLock {
                val old = state.value
                if (!old.writable) return@withLock false
                try {
                    val next = change(old.values)
                    val encoded = SettingsCodec.encode(next, document)
                    storage.write(encoded)
                    document = JSONObject(encoded)
                    state.value = old.copy(values = next, message = message)
                    true
                } catch (e: CancellationException) { throw e
                } catch (_: Exception) {
                    state.value = old.copy(message = "保存失败，偏好未更改，请重试")
                    report("save_failed")
                    false
                }
            }
        }
    }
}
