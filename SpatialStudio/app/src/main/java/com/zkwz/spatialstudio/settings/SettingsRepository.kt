package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.windowhost.ScreenshotPreferences
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction
import com.zkwz.spatialstudio.windowhost.TouchpadScrollSpeed
import com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode
import com.zkwz.spatialstudio.windowhost.LinuxInputMethod
import com.zkwz.spatialstudio.windowhost.InputMethodSettings
import com.zkwz.spatialstudio.windowhost.DragScrollPreferences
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import com.zkwz.spatialstudio.translation.TranslationPreferences
import com.zkwz.spatialstudio.translation.TranslationAction
import com.zkwz.spatialstudio.translation.TranslationProvider
import com.zkwz.spatialstudio.translation.TranslationLanguage

data class AppPreferences(
    val linuxFontSize: GuestFontSize = GuestFontSize.MEDIUM,
    val displayLanguage: DisplayLanguage? = null,
    val linuxKeyboardMode: LinuxKeyboardMode = LinuxKeyboardMode.HIDDEN,
    val linuxTouchpadScrollPercent: Int = TouchpadScrollSpeed.DEFAULT,
    val linuxInputMethod: LinuxInputMethod = LinuxInputMethod.SYSTEM,
    val linuxBuiltinInputMethod: String = InputMethodSettings.DEFAULT_BUILTIN,
    val linuxInputMethodScalePercent: Int = InputMethodSettings.DEFAULT_SCALE,
    val screenshot: ScreenshotPreferences = ScreenshotPreferences(),
    val translation: TranslationPreferences = TranslationPreferences(),
    val desktop: com.zkwz.spatialstudio.windowhost.DesktopPreferences = com.zkwz.spatialstudio.windowhost.DesktopPreferences(),
    val windowHandProtection: Boolean = false,
    val windowHandProtectionDefaultLocked: Boolean = false,
    val windowDragScroll: Boolean = true,
    val windowDragScrollDefaultEnabled: Boolean = false,
    val windowDragScrollRememberApplications: Boolean = false,
    val windowDragScrollApplicationModes: Map<String, Boolean> = emptyMap(),
    val fileBrowser: com.zkwz.spatialstudio.windowhost.FileBrowserPreferences = com.zkwz.spatialstudio.windowhost.FileBrowserPreferences(),
    val resourceCacheEnabled: Boolean = true,
    val immersiveGazeCursorEnabled: Boolean = true,
    /** Free-window bottom bar: false reveals on approach, true keeps it expanded. */
    val immersiveFreeChromeAlwaysVisible: Boolean = false,
    val immersiveKeyboardEntryVisible: Boolean = linuxKeyboardMode.showsShortcut,
    val navigationQuickActions: List<com.zkwz.spatialstudio.windowhost.NavigationQuickAction> = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.defaultPinned,
) {
    val linuxSoftKeyboardOnClick: Boolean get() = linuxKeyboardMode.showsShortcut
    val dragScroll: DragScrollPreferences get() = DragScrollPreferences(windowDragScroll,
        windowDragScrollDefaultEnabled, windowDragScrollRememberApplications, windowDragScrollApplicationModes)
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
                // This schema previously offered a larger tier; keep its saved preference usable.
                val font = if (storedFont == "EXTRA_LARGE" ||
                    (!doc.has("linux.uiScaleRevision") && storedFont == "MEDIUM")) GuestFontSize.LARGE
                    else GuestFontSize.entries.firstOrNull { it.name == storedFont }
                val keyboard = if (doc.has("linux.keyboardMode")) LinuxKeyboardMode.entries.firstOrNull {
                    it.wireValue == doc.opt("linux.keyboardMode")
                } ?: LinuxKeyboardMode.HIDDEN else if (doc.opt("linux.softKeyboardOnClick") == true)
                    LinuxKeyboardMode.STANDARD else LinuxKeyboardMode.HIDDEN
                val requestedMethod = LinuxInputMethod.entries.firstOrNull { it.wireValue == doc.opt("linux.inputMethod") }
                    ?: LinuxInputMethod.SYSTEM
                val method = InputMethodSettings.effectiveMethod(keyboard, requestedMethod)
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
                        windowHandProtection = doc.opt("window.handProtection") == true,
                        windowHandProtectionDefaultLocked = doc.opt("window.handProtectionDefaultLocked") == true,
                        windowDragScroll = doc.opt("window.dragScroll") as? Boolean ?: true,
                        windowDragScrollDefaultEnabled = doc.opt("window.dragScroll.defaultEnabled") == true,
                        windowDragScrollRememberApplications = doc.opt("window.dragScroll.rememberApplications") == true,
                        windowDragScrollApplicationModes = readDragScrollModes(doc),
                        fileBrowser = com.zkwz.spatialstudio.windowhost.FileBrowserPreferences(
                            showHidden = doc.opt("files.showHidden") == true,
                            quickAccess = (doc.optJSONArray("files.quickAccess") ?: org.json.JSONArray()).let { rows ->
                                com.zkwz.spatialstudio.windowhost.FileBrowserPreferences.paths((0 until rows.length().coerceAtMost(64)).mapNotNull { rows.opt(it) as? String })
                            }),
                        resourceCacheEnabled = doc.opt("cache.sharedEnabled") as? Boolean ?: true,
                        immersiveGazeCursorEnabled = doc.opt("shell.gazeCursorEnabled") as? Boolean ?: true,
                        immersiveFreeChromeAlwaysVisible = doc.opt("shell.freeChromeAlwaysVisible") as? Boolean ?: false,
                        immersiveKeyboardEntryVisible = doc.opt("shell.keyboardEntryVisible") as? Boolean ?: keyboard.showsShortcut,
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

    private fun readNavigationQuickActions(doc: JSONObject): List<com.zkwz.spatialstudio.windowhost.NavigationQuickAction> {
        val rows = doc.optJSONArray("shell.navigationQuickActions")
            ?: return com.zkwz.spatialstudio.windowhost.NavigationQuickAction.defaultPinned
        val actions = (0 until rows.length()).mapNotNull { index ->
            (rows.opt(index) as? String)?.let(com.zkwz.spatialstudio.windowhost.NavigationQuickAction::fromWire)
        }.distinct()
        // Pin was previously permanent. Introduce it once without resetting any existing choices.
        return if (doc.optInt("shell.navigationQuickActionsRevision", 1) < 2)
            (actions + com.zkwz.spatialstudio.windowhost.NavigationQuickAction.KEEP_OPEN).distinct()
        else actions
    }

    private fun readDragScrollModes(doc: JSONObject): Map<String, Boolean> {
        val modes = doc.opt("window.dragScroll.applicationModes") as? JSONObject ?: return emptyMap()
        return modes.keys().asSequence().filter { DragScrollPreferences.validAppId(it) && modes.opt(it) is Boolean }
            .take(DragScrollPreferences.MAX_APPLICATIONS).associateWith { modes.getBoolean(it) }
    }

    fun encode(values: AppPreferences, previous: JSONObject): String = JSONObject(previous.toString())
        .put("cache.sharedEnabled", values.resourceCacheEnabled)
        .put("shell.gazeCursorEnabled", values.immersiveGazeCursorEnabled)
        .put("shell.freeChromeAlwaysVisible", values.immersiveFreeChromeAlwaysVisible)
        .put("shell.keyboardEntryVisible", values.immersiveKeyboardEntryVisible)
        .put("shell.navigationQuickActions", org.json.JSONArray(values.navigationQuickActions.map { it.wireValue }))
        .put("shell.navigationQuickActionsRevision", 2)
        .put("shell.desktop", DesktopPreferencesCodec.encode(values.desktop, previous))
        .apply { remove("home.startPage"); remove("store.defaultCategory") }
        .put("schemaVersion", 1)
        .put("linux.fontSize", values.linuxFontSize.name)
        .put("linux.uiScaleRevision", 2)
        .put("linux.softKeyboardOnClick", values.linuxSoftKeyboardOnClick)
        .put("linux.keyboardMode", values.linuxKeyboardMode.wireValue)
        .put("screenshot.enabled", values.screenshot.enabled)
        .put("screenshot.capture", values.screenshot.capture?.wireValue ?: JSONObject.NULL)
        .put("screenshot.pin", values.screenshot.pin?.wireValue ?: JSONObject.NULL)
        .put("screenshot.closeAll", values.screenshot.closeAll?.wireValue ?: JSONObject.NULL)
        .put("translation.defaultSource", values.translation.defaultSource.code)
        .put("translation.defaultTarget", values.translation.defaultTarget.code)
        .put("translation.enabled", values.translation.enabled)
        .put("translation.providers", org.json.JSONArray(TranslationProvider.entries.filter { it in values.translation.providers }.map { it.name }))
        .apply { TranslationAction.entries.forEach { action -> put("translation.${action.name.lowercase()}", values.translation.binding(action) ?: JSONObject.NULL) } }
        .put("files.showHidden", values.fileBrowser.showHidden)
        .put("files.quickAccess", org.json.JSONArray(values.fileBrowser.quickAccess))
        .put("window.handProtection", values.windowHandProtection)
        .put("window.handProtectionDefaultLocked", values.windowHandProtectionDefaultLocked)
        .put("window.dragScroll", values.windowDragScroll)
        .put("window.dragScroll.defaultEnabled", values.windowDragScrollDefaultEnabled)
        .put("window.dragScroll.rememberApplications", values.windowDragScrollRememberApplications)
        .put("window.dragScroll.applicationModes", JSONObject(values.windowDragScrollApplicationModes))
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
    private val touchpadSavingState = MutableStateFlow(false)
    val touchpadSaving = touchpadSavingState.asStateFlow()
    private val screenshotSavingState = MutableStateFlow(false)
    val screenshotSaving = screenshotSavingState.asStateFlow()
    private val translationSavingState = MutableStateFlow(false)
    val translationSaving = translationSavingState.asStateFlow()
    private val dragScrollSavingState = MutableStateFlow(false)
    val dragScrollSaving = dragScrollSavingState.asStateFlow()
    private val resourceCacheSavingState = MutableStateFlow(false)
    val resourceCacheSaving = resourceCacheSavingState.asStateFlow()
    private val immersiveGazeCursorSavingState = MutableStateFlow(false)
    private val immersiveFreeChromeSavingState = MutableStateFlow(false)
    val immersiveGazeCursorSaving = immersiveGazeCursorSavingState.asStateFlow()
    val immersiveFreeChromeSaving = immersiveFreeChromeSavingState.asStateFlow()
    private val desktopSavingState = MutableStateFlow(false)
    val desktopSaving = desktopSavingState.asStateFlow()

    fun saveDesktopPreferences(value: com.zkwz.spatialstudio.windowhost.DesktopPreferences): Deferred<Boolean> =
        saveDesktop { value }

    private fun saveDesktop(change: (com.zkwz.spatialstudio.windowhost.DesktopPreferences) -> com.zkwz.spatialstudio.windowhost.DesktopPreferences): Deferred<Boolean> {
        if (!desktopSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { current ->
            val value = change(current.desktop)
            require(value.valid())
            require(value.shortcuts.values.filterNotNull().all { KeyboardShortcut.parse(it) != null })
            val reserved = ScreenshotShortcutAction.entries.map { current.screenshot.shortcut(it)?.wireValue } + current.translation.bindings.values
            for (action in com.zkwz.spatialstudio.windowhost.DesktopAction.entries) {
                val binding = value.shortcuts[action]
                if (binding != null && binding != current.desktop.shortcuts[action]) {
                    require(binding !in reserved && value.shortcuts.none { it.key != action && it.value == binding }) { "shortcut conflict" }
                }
            }
            current.copy(desktop = DesktopPreferencesCodec.resolve(value, reserved).value)
        } }.also { task -> task.invokeOnCompletion { desktopSavingState.value = false } }
    }

    fun saveDesktopShortcut(action: com.zkwz.spatialstudio.windowhost.DesktopAction, value: KeyboardShortcut?): Deferred<Boolean> =
        saveDesktop { it.withBinding(action, value?.wireValue) }

    fun saveResourceCacheEnabled(value: Boolean): Deferred<Boolean> {
        if (!resourceCacheSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(resourceCacheEnabled = value) } }
            .also { task -> task.invokeOnCompletion { resourceCacheSavingState.value = false } }
    }

    fun setNavigationQuickAction(action: com.zkwz.spatialstudio.windowhost.NavigationQuickAction, pinned: Boolean): Deferred<Boolean> =
        scope.async(io) { update { current ->
            val actions = current.navigationQuickActions
            current.copy(navigationQuickActions = if (pinned) (actions + action).distinct() else actions - action)
        } }

    fun saveImmersiveGazeCursorEnabled(value: Boolean): Deferred<Boolean> {
        if (!immersiveGazeCursorSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(immersiveGazeCursorEnabled = value) } }
            .also { task -> task.invokeOnCompletion { immersiveGazeCursorSavingState.value = false } }
    }

    fun saveImmersiveFreeChromeAlwaysVisible(value: Boolean): Deferred<Boolean> {
        if (!immersiveFreeChromeSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(immersiveFreeChromeAlwaysVisible = value) } }
            .also { task -> task.invokeOnCompletion { immersiveFreeChromeSavingState.value = false } }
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
        return saveDragScroll { it.copy(windowDragScroll = value) }
    }

    fun saveWindowDragScrollDefaultEnabled(value: Boolean) = saveDragScroll { it.copy(windowDragScrollDefaultEnabled = value) }
    fun saveWindowDragScrollRememberApplications(value: Boolean) = saveDragScroll { it.copy(windowDragScrollRememberApplications = value) }

    private fun saveDragScroll(change: (AppPreferences) -> AppPreferences): Deferred<Boolean> {
        if (!dragScrollSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update(change) }
            .also { task -> task.invokeOnCompletion { dragScrollSavingState.value = false } }
    }

    private val dragScrollRevisions = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val dragScrollRevision = java.util.concurrent.atomic.AtomicLong()

    fun saveApplicationDragScrollMode(appId: String, enabled: Boolean): Deferred<Boolean> = editApplicationDragScrollMode(appId, enabled)

    fun forgetApplicationDragScrollMode(appId: String): Deferred<Boolean> = editApplicationDragScrollMode(appId, null)

    private fun editApplicationDragScrollMode(appId: String, enabled: Boolean?): Deferred<Boolean> {
        if (!DragScrollPreferences.validAppId(appId)) return CompletableDeferred(false)
        val revision = dragScrollRevision.incrementAndGet()
        dragScrollRevisions[appId] = revision
        return scope.async(io) {
            loaded.await()
            if (enabled != null && !state.value.values.windowDragScrollRememberApplications) return@async false
            update { current ->
                if ((enabled != null && !current.windowDragScrollRememberApplications) || dragScrollRevisions[appId] != revision) current
                else {
                    require(enabled == null || appId in current.windowDragScrollApplicationModes ||
                        current.windowDragScrollApplicationModes.size < DragScrollPreferences.MAX_APPLICATIONS)
                    current.copy(windowDragScrollApplicationModes = if (enabled == null) current.windowDragScrollApplicationModes - appId
                        else current.windowDragScrollApplicationModes + (appId to enabled))
                }
            }
        }.also { task -> task.invokeOnCompletion { dragScrollRevisions.remove(appId, revision) } }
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
                next.binding(action)?.let { it != current.translation.binding(action) && it in current.desktop.shortcuts.values } == true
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
                next.shortcut(action)?.wireValue?.let { it != current.screenshot.shortcut(action)?.wireValue && it in current.desktop.shortcuts.values } == true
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

    fun saveWindowHandProtectionDefaultLocked(value: Boolean): Deferred<Boolean> {
        if (!handProtectionSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(windowHandProtectionDefaultLocked = value) } }
            .also { task -> task.invokeOnCompletion { handProtectionSavingState.value = false } }
    }

    fun saveWindowHandProtection(value: Boolean): Deferred<Boolean> {
        if (!handProtectionSavingState.compareAndSet(false, true)) return CompletableDeferred(false)
        return scope.async(io) { update { it.copy(windowHandProtection = value) } }
            .also { task -> task.invokeOnCompletion { handProtectionSavingState.value = false } }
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
            state.value = SettingsSnapshot(decoded.values, ready = true, writable = decoded.writable,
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
                    if (old.values.linuxFontSize != next.linuxFontSize) fontChanges.tryEmit(Unit)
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
