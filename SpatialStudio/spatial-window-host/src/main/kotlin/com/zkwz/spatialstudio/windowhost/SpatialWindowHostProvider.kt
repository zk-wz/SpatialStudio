package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * App-level accessor for Activities/receivers that cannot receive the
 * composition-root graph directly. Implemented by `SpatialApplication`.
 */
interface SpatialWindowHostProvider {
    val guestHomePath: String get() = "/home"
    val guestHomeDirectory: java.io.File? get() = null
    val immersiveEnvironments: WorkspaceEnvironmentSource? get() = null

    @Composable
    fun NavigationAppShortcuts(enabled: Boolean, openAppCenter: () -> Unit)

    @Composable
    fun ImmersiveSettingsContent(windowId: WindowId)

    @androidx.compose.runtime.Composable
    fun ImmersiveAppCenterContent(windowId: WindowId, openAdvanced: () -> Unit)

    @Composable
    fun ImmersiveWidgetsContent(windowId: WindowId)

    @Composable
    fun ImmersiveModelPlacementContent(windowId: WindowId, state: ModelPlacementState,
        place: (PlacementModel) -> Unit, importModel: (java.io.File, PlacementFileFormat) -> Unit,
        deleteModel: (PlacementModel.Imported) -> Unit, saveWorld: (String) -> Unit, importWorld: (String) -> Unit, toggleWorldDeleteMode: () -> Unit, deleteWorld: (String) -> Unit,
        passthroughState: PassthroughRegionControlState, togglePassthrough: () -> Unit,
        identifyPassthrough: (Long) -> Unit, deletePassthrough: (Long) -> Unit)

    val translationPreferences: com.zkwz.spatialstudio.translation.TranslationPreferences get() = com.zkwz.spatialstudio.translation.TranslationPreferences()
    val translationSettings: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.translation.TranslationPreferences>
        get() = kotlinx.coroutines.flow.flowOf(translationPreferences)
    val translationService: com.zkwz.spatialstudio.translation.TranslationService? get() = null

    val screenshotPreferences: ScreenshotPreferences get() = ScreenshotPreferences()
    val desktopPreferences: DesktopPreferences get() = DesktopPreferences()
    val desktopSettings: kotlinx.coroutines.flow.Flow<DesktopPreferences>
        get() = kotlinx.coroutines.flow.flowOf(desktopPreferences)
    /** Debug surface panel: persist a tuned distance/curvature and apply it on the next frame. */
    fun setDesktopPreferences(value: DesktopPreferences) {}

    /** Explicit image paste only; the app supplies its shared isolated decoder. */
    fun decodeScreenshotClipboardImage(bytes: ByteArray): android.graphics.Bitmap? = null

    /** Open a file through the user's normal desktop association. The path is the shared browser namespace. */
    fun openManagedFile(path: String, complete: (Boolean) -> Unit) { complete(false) }

    val fileBrowserPreferences: kotlinx.coroutines.flow.Flow<FileBrowserPreferences>
        get() = kotlinx.coroutines.flow.flowOf(FileBrowserPreferences())
    fun saveFileBrowserHidden(value: Boolean, complete: (Boolean) -> Unit) { complete(false) }
    fun editFileQuickAccess(path: String, add: Boolean, complete: (Boolean) -> Unit) { complete(false) }
    fun managedFileApplications(path: String, complete: (List<FileOpenApplication>?) -> Unit) { complete(null) }
    fun setManagedFileDefault(path: String, desktopId: String, complete: (Boolean) -> Unit) { complete(false) }
    fun openManagedFileWith(path: String, desktopId: String, complete: (Boolean) -> Unit) { complete(false) }

    val windowHost: SpatialWindowHost

    val chineseInput: ChineseInputController? get() = null
    val linuxInputMethod: kotlinx.coroutines.flow.Flow<LinuxInputMethod>
        get() = kotlinx.coroutines.flow.flowOf(LinuxInputMethod.SYSTEM)
    val selectedLinuxInputMethod: kotlinx.coroutines.flow.Flow<LinuxInputMethod>
        get()=linuxInputMethod
    fun selectSharedInputMethod(method: LinuxInputMethod) {}

    /** Surface + input sink for the Linux window (null = compositor absent). */
    val surfaceSink: LinuxSurfaceSink?
        get() = null

    /** App-owned preference; never changes the system IME or keyboard settings. */
    val linuxSoftKeyboardOnClick: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)

    val linuxKeyboardMode: kotlinx.coroutines.flow.Flow<LinuxKeyboardMode>
        get() = kotlinx.coroutines.flow.flowOf(LinuxKeyboardMode.HIDDEN)

    val windowHandProtectionDefaultLocked: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)

    val windowHandProtection: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)

    val navigationQuickState: kotlinx.coroutines.flow.Flow<NavigationQuickState>
        get() = kotlinx.coroutines.flow.flowOf(NavigationQuickState())
    fun setNavigationQuickAction(action: NavigationQuickAction, pinned: Boolean) {}
    fun setImmersiveKeyboardEntryVisible(value: Boolean) {}

    /** Immersive gaze indicator toggle; never affects pointer targets. */
    val immersiveGazeCursorEnabled: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(true)
    /** Persists the visual gaze indicator; navigation display controls and Settings share this value. */
    fun setImmersiveGazeCursorEnabled(value: Boolean) {}

    /**
     * Free-window bottom bar: false reveals it only on approach, true keeps it expanded.
     * Navigation display controls use the same persistent switch.
     */
    val immersiveFreeChromeAlwaysVisible: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)
    fun setImmersiveFreeChromeAlwaysVisible(value: Boolean) {}

    /** Feature availability; each content window still owns its active scroll mode. */
    val windowDragScroll: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(true)

    val dragScrollPreferences: kotlinx.coroutines.flow.Flow<DragScrollPreferences>
        get() = kotlinx.coroutines.flow.flowOf(DragScrollPreferences())

    fun rememberApplicationDragScrollMode(appId: String, enabled: Boolean) {}

    val linuxTouchpadScrollPercent: kotlinx.coroutines.flow.Flow<Int>
        get() = kotlinx.coroutines.flow.flowOf(TouchpadScrollSpeed.DEFAULT)
}
