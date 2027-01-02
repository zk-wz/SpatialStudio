package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.windowhost.ScreenshotPreferences
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import com.zkwz.spatialstudio.windowhost.InputShortcuts
import com.zkwz.spatialstudio.windowhost.QuickInputEntry
import com.zkwz.spatialstudio.windowhost.QuickInputTable
import org.json.JSONArray
import com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction
import com.zkwz.spatialstudio.windowhost.MouseWheelMode
import com.zkwz.spatialstudio.windowhost.TouchpadScrollSpeed
import com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode
import com.zkwz.spatialstudio.windowhost.LinuxInputMethod
import com.zkwz.spatialstudio.windowhost.InputMethodSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.roundToInt
import com.zkwz.spatialstudio.translation.TranslationPreferences
import com.zkwz.spatialstudio.translation.TranslationAction
import com.zkwz.spatialstudio.translation.TranslationProvider
import com.zkwz.spatialstudio.translation.TranslationLanguage

internal fun microphoneVolumeStep(percent: Float): Int = (percent / 10f).roundToInt() * 10

data class AppPreferences(
    val linuxFontSize: GuestFontSize = GuestFontSize.MEDIUM,
    val displayLanguage: DisplayLanguage? = null,
    val linuxKeyboardMode: LinuxKeyboardMode = InputMethodSettings.DEFAULT_SHARED_KEYBOARD,
    val linuxTouchpadScrollPercent: Int = TouchpadScrollSpeed.DEFAULT,
    val linuxInputMethod: LinuxInputMethod = InputMethodSettings.DEFAULT_SHARED_METHOD,
    val linuxBuiltinInputMethod: String = InputMethodSettings.DEFAULT_BUILTIN,
    val linuxInputMethodScalePercent: Int = InputMethodSettings.DEFAULT_SCALE,
    val screenshot: ScreenshotPreferences = ScreenshotPreferences(),
    val translation: TranslationPreferences = TranslationPreferences(),
    val desktop: com.zkwz.spatialstudio.windowhost.DesktopPreferences = com.zkwz.spatialstudio.windowhost.DesktopPreferences(),
    val windowHandProtection: Boolean = false,
    val windowDragScroll: Boolean = false,
    val fileBrowser: com.zkwz.spatialstudio.windowhost.FileBrowserPreferences = com.zkwz.spatialstudio.windowhost.FileBrowserPreferences(),
    val immersiveGazeCursorEnabled: Boolean = false,
    val immersiveKeyboardEntryVisible: Boolean = InputMethodSettings.DEFAULT_IMMERSIVE_KEYBOARD_ENTRY_VISIBLE,
    val mouseWheelMode: MouseWheelMode = MouseWheelMode.WINDOWS,
    val navigationQuickActions: List<com.zkwz.spatialstudio.windowhost.NavigationQuickAction> = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.defaultPinned,
    val microphoneVolumePercent: Int = 100,
    val inputShortcuts: InputShortcuts = InputShortcuts(),
) {
    internal val toolBindings get() = ScreenshotShortcutAction.entries.map { screenshot.shortcut(it)?.wireValue } +
        translation.bindings.values
    internal fun navigationShortcutInUse(binding: String) =
        binding in desktop.shortcuts.values || inputShortcuts.bindings.any { it.wireValue == binding }

    internal fun shortcutInUse(candidate: KeyboardShortcut) =
        candidate.wireValue in toolBindings || navigationShortcutInUse(candidate.wireValue)

    val linuxSoftKeyboardOnClick: Boolean get() = linuxKeyboardMode.showsShortcut
}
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
                val storedFont = doc.opt("linux.fontSize")
                val font = GuestFontSize.entries.firstOrNull { it.name == storedFont }
                val storedMethod = doc.opt("linux.inputMethod") ?: InputMethodSettings.DEFAULT_SHARED_METHOD.wireValue
                val requestedMethod = LinuxInputMethod.entries.firstOrNull { it.wireValue == storedMethod }
                    ?: LinuxInputMethod.SYSTEM
                val storedKeyboard = doc.opt("linux.keyboardMode")
                val keyboard = when {
                    storedKeyboard != null -> LinuxKeyboardMode.entries.firstOrNull { it.wireValue == storedKeyboard }
                        ?: LinuxKeyboardMode.HIDDEN
                    // Preserve an explicit system IME when no keyboard was saved with it.
                    requestedMethod == LinuxInputMethod.SYSTEM -> LinuxKeyboardMode.HIDDEN
                    else -> InputMethodSettings.DEFAULT_SHARED_KEYBOARD
                }
                val method = InputMethodSettings.effectiveMethod(keyboard, requestedMethod)
                val keyboardEntry = doc.opt("shell.keyboardEntryVisible") ?: InputMethodSettings.DEFAULT_IMMERSIVE_KEYBOARD_ENTRY_VISIBLE
                val translationBindings = readTranslationBindings(doc)
                val screenshotDefaults = ScreenshotPreferences()
                val reservedShortcuts = listOf(
                    readShortcut(doc, "screenshot.capture", screenshotDefaults.capture)?.wireValue,
                    readShortcut(doc, "screenshot.pin", screenshotDefaults.pin)?.wireValue,
                    readShortcut(doc, "screenshot.closeAll", screenshotDefaults.closeAll)?.wireValue,
                ) + translationBindings.values
                val desktop = DesktopPreferencesCodec.decode(doc, reservedShortcuts)
                DecodedSettings(
                    AppPreferences(font ?: GuestFontSize.MEDIUM,
                        DisplayLanguage.entries.firstOrNull { it.tag == doc.opt("app.language") }, keyboard,
                        (doc.opt("linux.touchpadScrollPercent") as? Int)?.takeIf(TouchpadScrollSpeed::isValid) ?: TouchpadScrollSpeed.DEFAULT,
                        method, (doc.opt("linux.builtinInputMethod") as? String)?.takeIf(InputMethodSettings::validId) ?: InputMethodSettings.DEFAULT_BUILTIN,
                        (doc.opt("linux.inputMethodScalePercent") as? Int)?.takeIf(InputMethodSettings::validScale) ?: InputMethodSettings.DEFAULT_SCALE,
                        screenshot = ScreenshotPreferences(
                            enabled = doc.opt("screenshot.enabled") != false,
                            capture = readShortcut(doc, "screenshot.capture", ScreenshotPreferences().capture),
                            pin = readShortcut(doc, "screenshot.pin", ScreenshotPreferences().pin),
                            closeAll = readShortcut(doc, "screenshot.closeAll", ScreenshotPreferences().closeAll)),
                        translation = TranslationPreferences(
                            enabled = doc.opt("translation.enabled") != false,
                            providers = if (!doc.has("translation.providers")) TranslationProvider.entries.toSet() else
                                (doc.optJSONArray("translation.providers") ?: org.json.JSONArray()).let { rows ->
                                    TranslationProvider.entries.filter { provider -> (0 until rows.length()).any { rows.opt(it) == provider.name } }.toSet()
                                },
                            bindings = translationBindings,
                            defaultSource = TranslationLanguage.fromCode(doc.opt("translation.defaultSource") as? String),
                            defaultTarget = TranslationLanguage.fromCode(doc.opt("translation.defaultTarget") as? String)),
                        desktop = desktop.value,
                        inputShortcuts = readInputShortcuts(doc, reservedShortcuts + desktop.value.shortcuts.values),
                        windowHandProtection = doc.opt("window.handProtectionMode") as? Boolean ?: false,
                        fileBrowser = com.zkwz.spatialstudio.windowhost.FileBrowserPreferences(
                            showHidden = doc.opt("files.showHidden") == true,
                            quickAccess = (doc.optJSONArray("files.quickAccess") ?: org.json.JSONArray()).let { rows ->
                                com.zkwz.spatialstudio.windowhost.FileBrowserPreferences.paths((0 until rows.length().coerceAtMost(64)).mapNotNull { rows.opt(it) as? String })
                            }),
                        immersiveGazeCursorEnabled = doc.opt("shell.gazeCursorEnabled") as? Boolean ?: false,
                        immersiveKeyboardEntryVisible = keyboardEntry == true,
                        mouseWheelMode = if (doc.opt("input.mouseWheelMode") == MouseWheelMode.MAC.wireValue)
                            MouseWheelMode.MAC else MouseWheelMode.WINDOWS,
                        microphoneVolumePercent = microphoneVolumeStep(doc.optInt("input.microphoneVolumePercent", 100).coerceIn(0, 200).toFloat()),
                        navigationQuickActions = readNavigationQuickActions(doc)), doc,
                    if (doc.has("linux.fontSize") && font == null) "field_fallback" else desktop.issue,
                )
            }
        } catch (_: Exception) {
            DecodedSettings(AppPreferences(), JSONObject(), "malformed")
        }
    }

    private fun readShortcut(doc: JSONObject, key: String, default: KeyboardShortcut?): KeyboardShortcut? =
        if (!doc.has(key)) default else if (doc.isNull(key) || doc.opt(key) == "") null else
            (doc.opt(key) as? String)?.let(KeyboardShortcut::parse) ?: default

    /** Introducing translation must preserve existing screenshot bindings, including customized Alt keys. */
    private fun readTranslationBindings(doc: JSONObject): Map<TranslationAction, String?> {
        val screenshots = ScreenshotPreferences()
        val used = listOf(
            readShortcut(doc, "screenshot.capture", screenshots.capture)?.wireValue,
            readShortcut(doc, "screenshot.pin", screenshots.pin)?.wireValue,
            readShortcut(doc, "screenshot.closeAll", screenshots.closeAll)?.wireValue,
        ).filterNotNull().toMutableSet()
        return TranslationAction.entries.associateWith { action ->
            val binding = readShortcut(doc, "translation.${action.name.lowercase()}",
                TranslationPreferences.defaultBindings[action]?.let(KeyboardShortcut::parse))?.wireValue
            binding?.takeIf { used.add(it) }
        }
    }

    private fun readInputShortcuts(doc: JSONObject, reserved: Collection<String?>): InputShortcuts {
        val defaults = InputShortcuts()
        // Existing custom shortcuts take precedence over newly introduced defaults.
        val used = reserved.filterNotNull().toMutableSet()
        fun binding(key: String, default: KeyboardShortcut?) =
            readShortcut(doc, key, default)?.takeIf { used.add(it.wireValue) }
        val rows = doc.optJSONArray("quickInput.entries")
        return InputShortcuts(
            scrollEnabled = doc.opt("scroll.enabled") == true,
            up = binding("scroll.up", defaults.up),
            down = binding("scroll.down", defaults.down),
            quickInputEnabled = doc.opt("quickInput.enabled") == true,
            prefix = binding("quickInput.prefix", defaults.prefix),
            table = QuickInputTable(
                listCode = doc.opt("quickInput.listCode") as? String ?: defaults.table.listCode,
                listEnabled = doc.opt("quickInput.listEnabled") as? Boolean ?: defaults.table.listEnabled,
                entries = if (rows == null) defaults.table.entries else List(rows.length()) { index ->
                    val row = rows.optJSONObject(index)
                    QuickInputEntry(row?.opt("code") as? String ?: "", row?.opt("text") as? String ?: "",
                        row?.opt("enabled") != false)
                },
            ),
        )
    }

    private fun readNavigationQuickActions(doc: JSONObject): List<com.zkwz.spatialstudio.windowhost.NavigationQuickAction> {
        val rows = doc.optJSONArray("shell.navigationQuickActions")
            ?: return com.zkwz.spatialstudio.windowhost.NavigationQuickAction.defaultPinned
        val actions = (0 until rows.length()).mapNotNull { index ->
            (rows.opt(index) as? String)?.let(com.zkwz.spatialstudio.windowhost.NavigationQuickAction::fromWire)
        }
        return com.zkwz.spatialstudio.windowhost.NavigationQuickAction.ordered(actions)
    }

    fun encode(values: AppPreferences, previous: JSONObject): String = JSONObject(previous.toString())
        .put("shell.gazeCursorEnabled", values.immersiveGazeCursorEnabled)
        .put("shell.keyboardEntryVisible", values.immersiveKeyboardEntryVisible)
        .put("shell.navigationQuickActions", org.json.JSONArray(com.zkwz.spatialstudio.windowhost.NavigationQuickAction.ordered(values.navigationQuickActions).map { it.wireValue }))
        .put("shell.desktop", DesktopPreferencesCodec.encode(values.desktop, previous))
        .put("schemaVersion", 1)
        .put("linux.fontSize", values.linuxFontSize.name)
        .put("linux.keyboardMode", values.linuxKeyboardMode.wireValue)
        .put("screenshot.enabled", values.screenshot.enabled)
        .put("screenshot.capture", values.screenshot.capture?.wireValue ?: JSONObject.NULL)
        .put("screenshot.pin", values.screenshot.pin?.wireValue ?: JSONObject.NULL)
        .put("screenshot.closeAll", values.screenshot.closeAll?.wireValue ?: JSONObject.NULL)
        .put("scroll.enabled", values.inputShortcuts.scrollEnabled)
        .put("scroll.up", values.inputShortcuts.up?.wireValue ?: JSONObject.NULL)
        .put("scroll.down", values.inputShortcuts.down?.wireValue ?: JSONObject.NULL)
        .put("quickInput.enabled", values.inputShortcuts.quickInputEnabled)
        .put("quickInput.prefix", values.inputShortcuts.prefix?.wireValue ?: JSONObject.NULL)
        .put("quickInput.listCode", values.inputShortcuts.table.listCode)
        .put("quickInput.listEnabled", values.inputShortcuts.table.listEnabled)
        .put("quickInput.entries", JSONArray(values.inputShortcuts.table.entries.map { entry ->
            JSONObject().put("code", entry.code).put("text", entry.text).put("enabled", entry.enabled)
        }))
        .put("translation.defaultSource", values.translation.defaultSource.code)
        .put("translation.defaultTarget", values.translation.defaultTarget.code)
        .put("translation.enabled", values.translation.enabled)
        .put("translation.providers", org.json.JSONArray(TranslationProvider.entries.filter { it in values.translation.providers }.map { it.name }))
        .apply { TranslationAction.entries.forEach { action -> put("translation.${action.name.lowercase()}", values.translation.binding(action) ?: JSONObject.NULL) } }
        .put("files.showHidden", values.fileBrowser.showHidden)
        .put("files.quickAccess", org.json.JSONArray(values.fileBrowser.quickAccess))
        .put("window.handProtectionMode", values.windowHandProtection)
        .apply {
            remove("window.dragScrollMode")
            remove("window.handProtection")
            remove("window.handProtectionDefaultLocked")
            remove("window.dragScroll")
            remove("window.dragScroll.defaultEnabled")
            remove("window.dragScroll.rememberApplications")
            remove("window.dragScroll.applicationModes")
        }
        .put("input.microphoneVolumePercent", values.microphoneVolumePercent)
        .put("input.mouseWheelMode", values.mouseWheelMode.wireValue)
        .put("linux.touchpadScrollPercent", values.linuxTouchpadScrollPercent)
        .put("linux.inputMethod", values.linuxInputMethod.wireValue)
        .put("linux.builtinInputMethod", values.linuxBuiltinInputMethod)
        .put("linux.inputMethodScalePercent", values.linuxInputMethodScalePercent)
        .apply { if (values.displayLanguage == null) remove("app.language") else put("app.language", values.displayLanguage.tag) }
        .toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) }
}

/** Application-owned preferences. IO and writes are serialized; UI state is never the storage. */
class SettingsRepository(
    private val storage: SettingsStorage,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val report: (String) -> Unit = {},
    private val canRequestFullKeyboard: suspend () -> Boolean = { false },
) {
    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    private val state = MutableStateFlow(SettingsSnapshot())
    private var document = JSONObject()
    val snapshot = state.asStateFlow()
    private val fontSavingState = MutableStateFlow(false)
    val fontSaving = fontSavingState.asStateFlow()
    private val languageSavingState = MutableStateFlow(false)
    val languageSaving = languageSavingState.asStateFlow()
    private val keyboardSavingState = MutableStateFlow(false)
    val keyboardSaving = keyboardSavingState.asStateFlow()
    private val keyboardUnsupportedState = MutableStateFlow(false)
    val keyboardUnsupported = keyboardUnsupportedState.asStateFlow()
    fun dismissKeyboardUnsupported() { keyboardUnsupportedState.value = false }
    private val inputScaleSavingState = MutableStateFlow(false)
    val inputScaleSaving = inputScaleSavingState.asStateFlow()
    private val handProtectionSavingState = MutableStateFlow(false)
    val handProtectionSaving = handProtectionSavingState.asStateFlow()
    private val microphoneSavingState = MutableStateFlow(false)
    val microphoneSaving = microphoneSavingState.asStateFlow()
    private val touchpadSavingState = MutableStateFlow(false)
    val touchpadSaving = touchpadSavingState.asStateFlow()
    private val screenshotSavingState = MutableStateFlow(false)
    val screenshotSaving = screenshotSavingState.asStateFlow()
    private val translationSavingState = MutableStateFlow(false)
    val translationSaving = translationSavingState.asStateFlow()
    private val inputShortcutsSavingState = MutableStateFlow(false)
    val inputShortcutsSaving = inputShortcutsSavingState.asStateFlow()
    private val entryDraft = MutableStateFlow<QuickInputTable?>(null)
    internal val quickInputDraft = entryDraft.asStateFlow()
    private val dragScrollSavingState = MutableStateFlow(false)
    val dragScrollSaving = dragScrollSavingState.asStateFlow()
    private val immersiveGazeCursorSavingState = MutableStateFlow(false)
    val immersiveGazeCursorSaving = immersiveGazeCursorSavingState.asStateFlow()
    private val desktopSavingState = MutableStateFlow(false)

    fun saveDesktopPreferences(value: com.zkwz.spatialstudio.windowhost.DesktopPreferences): Deferred<Boolean> =
        saveDesktop { value }

    private fun saveDesktop(change: (com.zkwz.spatialstudio.windowhost.DesktopPreferences) -> com.zkwz.spatialstudio.windowhost.DesktopPreferences): Deferred<Boolean> {
        if (!desktopSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val value = change(current.desktop)
            require(value.valid())
            require(value.shortcuts.values.filterNotNull().all { KeyboardShortcut.parse(it) != null })
            val reserved = current.toolBindings + current.inputShortcuts.bindings.map { it.wireValue }
            for (action in com.zkwz.spatialstudio.windowhost.DesktopAction.entries) {
                val binding = value.shortcuts[action]
                if (binding != null && binding != current.desktop.shortcuts[action]) {
                    require(binding !in reserved && value.shortcuts.none { it.key != action && it.value == binding }) { "shortcut conflict" }
                }
            }
            current.copy(desktop = DesktopPreferencesCodec.resolve(value, reserved).value)
        } }.also { task -> task.invokeOnCompletion { desktopSavingState.value = false } }
    }

    fun setNavigationQuickAction(action: com.zkwz.spatialstudio.windowhost.NavigationQuickAction, pinned: Boolean): Deferred<Boolean> =
        scope.async(io) { update { current ->
            val actions = current.navigationQuickActions
            current.copy(navigationQuickActions = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.ordered(
                if (pinned) actions + action else actions - action))
        } }

    fun saveImmersiveGazeCursorEnabled(value: Boolean): Deferred<Boolean> {
        if (!immersiveGazeCursorSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(immersiveGazeCursorEnabled = value) } }
            .also { task -> task.invokeOnCompletion { immersiveGazeCursorSavingState.value = false } }
    }

    fun saveFileBrowserHidden(value: Boolean): Deferred<Boolean> = scope.async(io) {
        update { it.copy(fileBrowser = it.fileBrowser.copy(showHidden = value)) }
    }

    fun editFileQuickAccess(path: String, add: Boolean): Deferred<Boolean> {
        if (!com.zkwz.spatialstudio.windowhost.FileBrowserPreferences.validPath(path)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val old = current.fileBrowser.quickAccess
            require(!add || path in old || old.size < com.zkwz.spatialstudio.windowhost.FileBrowserPreferences.MAX_QUICK_ACCESS)
            current.copy(fileBrowser = current.fileBrowser.copy(quickAccess = if (add) (old + path).distinct() else old - path))
        } }
    }

    fun saveWindowDragScroll(value: Boolean): Deferred<Boolean> {
        if (!dragScrollSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(windowDragScroll = value) } }
            .also { task -> task.invokeOnCompletion { dragScrollSavingState.value = false } }
    }

    internal fun saveInputShortcuts(change: (InputShortcuts) -> InputShortcuts): Deferred<Boolean> {
        if (!inputShortcutsSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val next = change(current.inputShortcuts)
            val reserved = current.toolBindings + current.desktop.shortcuts.values
            val bindings = next.bindings
            require(bindings.distinct().size == bindings.size && bindings.none { it.wireValue in reserved }) { "shortcut conflict" }
            current.copy(inputShortcuts = next)
        } }.also { task -> task.invokeOnCompletion { inputShortcutsSavingState.value = false } }
    }

    // Keep typing responsive while one application-owned writer drains the latest edit.
    // Only the settings page sees drafts. Keyboard dispatch reads the committed snapshot.
    internal fun editQuickInput(change: (QuickInputTable) -> QuickInputTable) {
        val table = change(entryDraft.value ?: state.value.values.inputShortcuts.table)
        if (entryDraft.getAndUpdate { table } != null) return
        scope.launch(io) {
            while (true) {
                val pending = entryDraft.value ?: break
                update { it.copy(inputShortcuts = it.inputShortcuts.copy(table = pending)) }
                if (entryDraft.compareAndSet(pending, null)) break
            }
        }
    }

    fun saveScreenshotEnabled(value: Boolean) = saveScreenshot { it.copy(enabled = value) }
    fun saveScreenshotShortcut(action: ScreenshotShortcutAction, value: KeyboardShortcut?) = saveScreenshot { it.withShortcut(action, value) }
    fun resetScreenshotShortcuts() = saveScreenshot { ScreenshotPreferences(enabled = it.enabled) }
    fun saveTranslationDefaults(source: TranslationLanguage, target: TranslationLanguage) = saveTranslation { it.copy(defaultSource = source, defaultTarget = target) }
    fun saveTranslationEnabled(value: Boolean) = saveTranslation { it.copy(enabled = value) }
    fun saveTranslationProvider(provider: TranslationProvider, enabled: Boolean) = saveTranslation {
        it.copy(providers = if (enabled) it.providers + provider else it.providers - provider)
    }
    fun saveTranslationShortcut(action: TranslationAction, value: KeyboardShortcut?) = saveTranslation { it.withBinding(action, value?.wireValue) }
    fun resetTranslationShortcuts() = saveTranslation { it.copy(bindings = TranslationPreferences.defaultBindings) }
    private fun saveTranslation(change: (TranslationPreferences) -> TranslationPreferences): Deferred<Boolean> {
        if (!translationSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val next = change(current.translation)
            require(!next.hasConflicts(ScreenshotShortcutAction.entries.map { current.screenshot.shortcut(it)?.wireValue }))
            require(com.zkwz.spatialstudio.translation.TranslationAction.entries.none { action ->
                next.binding(action)?.let { it != current.translation.binding(action) &&
                    current.navigationShortcutInUse(it) } == true
            })
            val desktop = DesktopPreferencesCodec.resolve(current.desktop,
                ScreenshotShortcutAction.entries.map { current.screenshot.shortcut(it)?.wireValue } + next.bindings.values).value
            current.copy(translation = next, desktop = desktop)
        } }.also { task -> task.invokeOnCompletion { translationSavingState.value = false } }
    }
    private fun saveScreenshot(change: (ScreenshotPreferences) -> ScreenshotPreferences): Deferred<Boolean> {
        if (!screenshotSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val next = change(current.screenshot)
            require(!next.hasConflicts()) { "shortcut conflict" }
            require(!current.translation.hasConflicts(ScreenshotShortcutAction.entries.map { next.shortcut(it)?.wireValue })) { "shortcut conflict" }
            require(ScreenshotShortcutAction.entries.none { action ->
                next.shortcut(action)?.wireValue?.let { it != current.screenshot.shortcut(action)?.wireValue &&
                    current.navigationShortcutInUse(it) } == true
            })
            val desktop = DesktopPreferencesCodec.resolve(current.desktop,
                ScreenshotShortcutAction.entries.map { next.shortcut(it)?.wireValue } + current.translation.bindings.values).value
            current.copy(screenshot = next, desktop = desktop)
        } }.also { task -> task.invokeOnCompletion { screenshotSavingState.value = false } }
    }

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
    suspend fun preferences(): AppPreferences { loaded.await(); return state.value.values }
    private val fontChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val fontSizeChanges = fontChanges.asSharedFlow()
    private val fontRestartRequiredState = MutableStateFlow(false)
    val fontRestartRequired = fontRestartRequiredState.asStateFlow()

    fun markFontRestarted() { fontRestartRequiredState.value = false }

    suspend fun setLinuxFontSize(value: GuestFontSize) = update {
        it.copy(linuxFontSize = value)
    }.also { fontSaveSucceeded = it }

    fun saveDisplayLanguage(value: DisplayLanguage?): Deferred<Boolean> {
        if (!languageSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(displayLanguage = value) } }
            .also { task -> task.invokeOnCompletion { languageSavingState.value = false } }
    }

    fun saveLinuxSoftKeyboardOnClick(value: Boolean): Deferred<Boolean> {
        return saveLinuxKeyboardMode(if (value) LinuxKeyboardMode.STANDARD else LinuxKeyboardMode.HIDDEN)
    }

    fun saveLinuxKeyboardMode(value: LinuxKeyboardMode): Deferred<Boolean> {
        if (!keyboardSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) {
            if (value == LinuxKeyboardMode.FULL) {
                val supported = try { canRequestFullKeyboard() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
                if (!supported) {
                    keyboardUnsupportedState.value = true
                    report("full_keyboard_unsupported")
                    return@async false
                }
            }
            keyboardUnsupportedState.value = false
            update { it.copy(linuxKeyboardMode = value,
                linuxInputMethod = InputMethodSettings.effectiveMethod(value, it.linuxInputMethod)) }
        }
            .also { task -> task.invokeOnCompletion { keyboardSavingState.value = false } }
    }

    /** Full owns its keyboard model; this preference never requests or changes the system IME. */
    fun saveImmersiveKeyboardEntryVisible(value: Boolean): Deferred<Boolean> {
        if (!keyboardSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(immersiveKeyboardEntryVisible = value) } }
            .also { task -> task.invokeOnCompletion { keyboardSavingState.value = false } }
    }

    fun saveLinuxInputMethod(value: LinuxInputMethod, builtin: String = InputMethodSettings.DEFAULT_BUILTIN): Deferred<Boolean> {
        if (!InputMethodSettings.validId(builtin) || !keyboardSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) {
            loaded.await()
            if (!InputMethodSettings.isAllowed(state.value.values.linuxKeyboardMode, value)) return@async false
            update { current ->
                require(InputMethodSettings.isAllowed(current.linuxKeyboardMode, value))
                current.copy(linuxInputMethod = value,
                    linuxBuiltinInputMethod = if (value == LinuxInputMethod.BUILTIN) builtin else current.linuxBuiltinInputMethod)
            }
        }.also { task -> task.invokeOnCompletion { keyboardSavingState.value = false } }
    }

    fun saveLinuxInputMethodScalePercent(value: Int): Deferred<Boolean> {
        if (!InputMethodSettings.validScale(value) || !inputScaleSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(linuxInputMethodScalePercent = value) } }
            .also { task -> task.invokeOnCompletion { inputScaleSavingState.value = false } }
    }

    fun saveWindowHandProtection(value: Boolean): Deferred<Boolean> {
        if (!handProtectionSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(windowHandProtection = value) } }
            .also { task -> task.invokeOnCompletion { handProtectionSavingState.value = false } }
    }

    fun saveMouseWheelMode(mode: MouseWheelMode): Deferred<Boolean> =
        scope.async(io) { update { it.copy(mouseWheelMode = mode) } }

    fun saveMicrophoneVolumePercent(value: Int): Deferred<Boolean> {
        if (!microphoneSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(microphoneVolumePercent = value) } }
            .also { task -> task.invokeOnCompletion { microphoneSavingState.value = false } }
    }

    fun saveLinuxTouchpadScrollPercent(value: Int): Deferred<Boolean> {
        if (!TouchpadScrollSpeed.isValid(value) || !touchpadSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(linuxTouchpadScrollPercent = value) } }
            .also { task -> task.invokeOnCompletion { touchpadSavingState.value = false } }
    }

    private fun loadLocked() {
        try {
            val decoded = SettingsCodec.decode(storage.read())
            document = decoded.document
            state.value = SettingsSnapshot(decoded.values.copy(windowDragScroll = state.value.values.windowDragScroll),
                ready = true, writable = decoded.writable,
                message = when (decoded.issue) {
                    "unsupported_schema" -> "设置格式不受支持"
                    null -> null
                    else -> "已使用默认界面大小"
                })
            decoded.issue?.let { report(it) }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            state.value = state.value.copy(ready = true, writable = false, message = "无法读取设置，请重试")
            report("read_failed")
        }
    }

    private suspend fun update(change: (AppPreferences) -> AppPreferences): Boolean {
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
                    state.value = old.copy(values = next, message = null)
                    if (old.values.linuxFontSize != next.linuxFontSize) {
                        fontRestartRequiredState.value = true
                        fontChanges.tryEmit(Unit)
                    }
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
