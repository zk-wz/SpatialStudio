package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.catalog.fileApplicationChoices
import kotlinx.coroutines.sync.withLock

import android.app.Application
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.runtime.Composable
import com.pico.spatial.ui.foundation.dsl.launch
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.benchmark.BenchmarkAssetLister
import com.zkwz.spatialstudio.benchmark.BenchmarkAssetOpener
import com.zkwz.spatialstudio.benchmark.BenchmarkKitDeployer
import com.zkwz.spatialstudio.JniRootfsExtractor
import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.JsonlFileSink
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.LogcatSink
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.mainApp
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.rootfs.RootfsPaths
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider
import com.zkwz.spatialstudio.windowhost.ChildWindowFrameConfig
import com.zkwz.spatialstudio.windowhost.WindowContainerRegistry
import com.zkwz.spatialstudio.media.MediaLibrary
import com.zkwz.spatialstudio.content.store.StoreController
import com.zkwz.spatialstudio.content.store.StoreIconDecoder
import com.zkwz.spatialstudio.content.ImmersiveAppCenterWindow
import com.zkwz.spatialstudio.content.ImmersiveSettingsWindow
import com.zkwz.spatialstudio.content.ImmersiveModelPlacementWindow
import com.zkwz.spatialstudio.windowhost.PassthroughRegionControlState
import com.zkwz.spatialstudio.windowhost.PlacementModel
import com.zkwz.spatialstudio.windowhost.PlacementFileFormat
import com.zkwz.spatialstudio.windowhost.ModelPlacementState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

class SpatialApplication : Application(), SpatialWindowHostProvider, com.zkwz.spatialstudio.media.GuestMediaHomeProvider {
    val resourceCache by lazy { com.zkwz.spatialstudio.resourcecache.ResourceCacheController(this, appScope) }
    override val immersiveEnvironments by lazy { com.zkwz.spatialstudio.content.environments.SpatialEnvironmentController(this, appScope, resourceCache) }

    private lateinit var navigationShortcutOrder: com.zkwz.spatialstudio.content.store.NavigationShortcutOrder

    @Composable
    override fun NavigationAppShortcuts(enabled: Boolean, openAppCenter: () -> Unit) {
        com.zkwz.spatialstudio.content.store.NavigationAppShortcuts(graph, navigationShortcutOrder, enabled, openAppCenter)
    }

    @Composable
    override fun NavigationOnboardingShortcut(enabled: Boolean, reducedMotion: Boolean, iconBounds: (androidx.compose.ui.geometry.Rect) -> Unit, openDemo: () -> Unit) {
        com.zkwz.spatialstudio.content.store.NavigationOnboardingShortcut(enabled, reducedMotion, iconBounds, openDemo)
    }

    @Composable
    override fun NavigationWidgetShortcuts(enabled: Boolean, reducedMotion: Boolean) {
        com.zkwz.spatialstudio.content.store.NavigationWidgetShortcuts(graph, enabled, reducedMotion)
    }

    @Composable
    override fun ImmersiveAppCenterContent(windowId: WindowId, openAdvanced: () -> Unit, onboarding: com.zkwz.spatialstudio.windowhost.AppCenterOnboarding?) {
        ImmersiveAppCenterWindow(graph, windowId, openAdvanced,onboarding)
    }

    @Composable
    override fun ImmersiveSettingsContent(windowId: WindowId) {
        ImmersiveSettingsWindow(graph, windowId)
    }

    @Composable
    override fun ImmersiveModelPlacementContent(windowId: WindowId, state: ModelPlacementState,
        placePracticeCuboid: () -> Unit, placeImported: (PlacementModel.Imported) -> Unit,
        importModel: (java.io.File, PlacementFileFormat) -> Unit, deleteModel: (PlacementModel.Imported) -> Unit, clearWorld: () -> Unit, saveWorld: (String) -> Unit, importWorld: (String) -> Unit, toggleWorldDeleteMode: () -> Unit, deleteWorld: (String) -> Unit, passthroughState: PassthroughRegionControlState, togglePassthrough: () -> Unit,
        identifyPassthrough: (Long) -> Unit, deletePassthrough: (Long) -> Unit, onboarding: com.zkwz.spatialstudio.windowhost.EnvironmentOnboarding?) {
        ImmersiveModelPlacementWindow(graph, windowId, state, immersiveEnvironments, placePracticeCuboid, placeImported, importModel, deleteModel, clearWorld, saveWorld, importWorld, toggleWorldDeleteMode, deleteWorld, passthroughState, togglePassthrough, identifyPassthrough, deletePassthrough,onboarding)
    }

    override val translationService by lazy { com.zkwz.spatialstudio.translation.TranslationService(com.zkwz.spatialstudio.translation.TranslationCredentials(this)) }
    override val translationPreferences get() = graph.settings.snapshot.value.values.translation
    override val translationSettings get() = graph.settings.snapshot.filter { it.ready }.map { it.values.translation }.distinctUntilChanged()
    override val fileBrowserPreferences: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.FileBrowserPreferences>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.fileBrowser }.distinctUntilChanged()

    override fun saveFileBrowserHidden(value: Boolean, complete: (Boolean) -> Unit) {
        graph.appScope.launch { complete(graph.settings.saveFileBrowserHidden(value).await()) }
    }
    override fun editFileQuickAccess(path: String, add: Boolean, complete: (Boolean) -> Unit) {
        graph.appScope.launch(Dispatchers.IO) {
            val success = runCatching {
                val repository = com.zkwz.spatialstudio.windowhost.androidFileRepository(this@SpatialApplication)
                val key = if (add) repository.pathFor(repository.directory(repository.openPath(path))) else path
                graph.settings.editFileQuickAccess(key, add).await()
            }.getOrDefault(false)
            kotlinx.coroutines.withContext(Dispatchers.Main) { complete(success) }
        }
    }
    private val fileAssociations by lazy { com.zkwz.spatialstudio.supervisor.GuestFileAssociations(this, graph.launcher) }
    private fun managedGuestPath(path: String): String {
        val repository = com.zkwz.spatialstudio.windowhost.androidFileRepository(this)
        val actual = repository.openPath(path)
        val file = repository.resolve(actual)
        return if (actual == repository.homePath || actual.startsWith(repository.homePath + "/")) actual else "/mnt/android" + file.path
    }
    override fun setManagedFileDefault(path: String, desktopId: String, complete: (Boolean) -> Unit) {
        graph.appScope.launch(Dispatchers.IO) {
            val saved = runCatching { graph.storeController.fileAssociation(managedGuestPath(path), fileAssociations, desktopId)?.desktopId == desktopId }.getOrDefault(false)
            kotlinx.coroutines.withContext(Dispatchers.Main) { complete(saved) }
        }
    }
    private val fileChoicesGate = kotlinx.coroutines.sync.Mutex()
    private var cachedFileChoices: Pair<List<com.zkwz.spatialstudio.catalog.InstalledFileApplication>, List<com.zkwz.spatialstudio.windowhost.FileOpenApplication>>? = null
    override fun managedFileApplications(path: String, complete: (List<com.zkwz.spatialstudio.windowhost.FileOpenApplication>?) -> Unit) {
        graph.appScope.launch(Dispatchers.IO) {
            val choices = runCatching {
                val association = graph.storeController.fileAssociation(managedGuestPath(path), fileAssociations)
                val applications = graph.catalog.fileApplications(metadataGeneration = association?.generation).filter { association == null || it.desktopId in association.availableDesktopIds }
                    .fileApplicationChoices(association?.desktopId)
                fileChoicesGate.withLock {
                    val choices = cachedFileChoices?.takeIf { it.first == applications }?.second ?: run {
                        val installed = graph.catalog.store.value.installed.associateBy { it.desktopId }
                        var generic: android.graphics.Bitmap? = null
                        applications.map { application ->
                            val item = installed[application.desktopId]
                            val file = item?.let(graph.storeController::resolveIconFile)
                            val localIcon = if (file != null && item != null) graph.storeController.iconDecoder.decodeFile(file,
                                "open-with:${graph.storeController.iconCacheKey(item,file)}:96", 96) else null
                            val bundled = if (item != null && item.source != com.zkwz.spatialstudio.catalog.StoreSource.LOCAL)
                                com.zkwz.spatialstudio.content.store.bundledStoreIcon(application.desktopId) else null
                            val realIcon = item?.iconPngBase64?.let { graph.storeController.iconDecoder.decodeDirectory(it, 96) }
                                ?: localIcon ?: bundled?.let(::renderFileApplicationIcon)
                            val icon = realIcon ?: generic ?: renderFileApplicationIcon(com.zkwz.spatialstudio.R.drawable.store_generic).also { generic = it }
                            com.zkwz.spatialstudio.windowhost.FileOpenApplication(application.desktopId, application.name, icon, realIcon == null)
                        }.also { cachedFileChoices = applications to it }
                    }
                    choices.map { it.copy(isDefault = it.desktopId == association?.desktopId) }.sortedByDescending { it.isDefault }
                }
            }.getOrNull()
            kotlinx.coroutines.withContext(Dispatchers.Main) { complete(choices) }
        }
    }
    private fun renderFileApplicationIcon(resourceId: Int): android.graphics.Bitmap? = runCatching {
        val drawable = requireNotNull(androidx.core.content.res.ResourcesCompat.getDrawable(resources, resourceId, null))
        val bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(96f / width, 96f / height)
        val actualWidth = (width * scale).toInt().coerceAtLeast(1)
        val actualHeight = (height * scale).toInt().coerceAtLeast(1)
        val left = (96 - actualWidth) / 2; val top = (96 - actualHeight) / 2
        drawable.setBounds(left, top, left + actualWidth, top + actualHeight)
        drawable.draw(android.graphics.Canvas(bitmap))
        bitmap
    }.getOrNull()
    override fun openManagedFileWith(path: String, desktopId: String, complete: (Boolean) -> Unit) = openManagedFile(path, desktopId, complete)
    override fun openManagedFile(path: String, complete: (Boolean) -> Unit) {
        openManagedFile(path, null, complete)
    }

    private fun openManagedFile(path: String, desktopId: String?, complete: (Boolean) -> Unit) {
        if (!::graph.isInitialized) { complete(false); return }
        graph.appScope.launch(Dispatchers.IO) {
            val opened = runCatching {
                val guest = managedGuestPath(path)
                when (val result = graph.storeController.openGuestPath(guest, desktopId).await()) {
                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.Rejected -> false
                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.HostWindow -> true
                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.Command -> when (val outcome = result.outcome) {
                        is com.zkwz.spatialstudio.supervisor.LaunchOutcome.Completed -> outcome.exit.exitCode == 0 && outcome.exit.signal == null
                        is com.zkwz.spatialstudio.supervisor.LaunchOutcome.TimedOut -> true
                        else -> false
                    }
                }
            }.getOrDefault(false)
            kotlinx.coroutines.withContext(Dispatchers.Main) { complete(opened) }
        }
    }

    val imageDecoder by lazy {
        com.zkwz.spatialstudio.image.HostImageDecoder(this, HostImageDecodeService::class.java, NativeBridge::nativeImageValidate, report = { event, fields ->
            StructuredLog.event(LogLevel.INFO, Component.RUNTIME_SUPERVISOR, event, fields = fields)
        })
    }
    private var imageSocketBroker: com.zkwz.spatialstudio.image.ImageSocketBroker? = null
    override var chineseInput: com.zkwz.spatialstudio.windowhost.ChineseInputController? = null
        private set

    private var hostOpenBroker: com.zkwz.spatialstudio.supervisor.HostOpenBroker? = null

    @Synchronized
    fun startImageSocketBroker() {
        if (imageSocketBroker == null) imageSocketBroker = com.zkwz.spatialstudio.image.ImageSocketBroker(File(filesDir, "linux/runtime/image-decode.sock"), imageDecoder)
    }

    private val codecBrokerDelegate = lazy {
        com.zkwz.spatialstudio.codec.HostCodecBroker(Process.myUid()) { event, fields ->
            StructuredLog.event(LogLevel.INFO, Component.RUNTIME_SUPERVISOR, event, fields = fields.mapValues { it.value.toString() })
        }
    }

    private val codecBroker by codecBrokerDelegate

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val guestHomePath: String get() = if (::graph.isInitialized) graph.supervisor.account()?.home ?: "/home" else "/home"
    override val guestHomeDirectory: File? get() = if (::graph.isInitialized) graph.rootfsManager.homeDirectory(graph.supervisor.account()) else null
    override val guestSpectrum get() = graph.compositorHost.guestSpectrum
    override val backgroundApps get() = graph.backgroundApps

    @androidx.compose.runtime.Composable
    override fun BackgroundAppIcon(item: com.zkwz.spatialstudio.runtime.api.GuestTrayItem, requestFrame: () -> Unit) {
        com.zkwz.spatialstudio.content.store.TrayAppIcon(graph, item, requestFrame)
    }
    override val guestMedia by lazy { com.zkwz.spatialstudio.supervisor.GuestMprisMedia(graph.supervisor, appScope, ::decodeArtwork) }
    lateinit var graph: AppGraph
        private set

    override val inputShortcuts get() = graph.settings.snapshot.value.values.inputShortcuts
    override val screenshotPreferences: com.zkwz.spatialstudio.windowhost.ScreenshotPreferences
        get() = graph.settings.snapshot.value.let { if (it.ready) it.values.screenshot else com.zkwz.spatialstudio.windowhost.ScreenshotPreferences(enabled = false) }
    override val desktopPreferences get() = graph.settings.snapshot.value.values.desktop
    override val desktopSettings get() = graph.settings.snapshot.filter { it.ready }.map { it.values.desktop }.distinctUntilChanged()
    override fun setDesktopPreferences(value: com.zkwz.spatialstudio.windowhost.DesktopPreferences) {
        graph.settings.saveDesktopPreferences(value)
    }

    private val pngSignature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    override fun decodeScreenshotClipboardImage(bytes: ByteArray) = decodeClipboardPixels(bytes, pngOnly = true)
    override fun decodeNoteClipboardImage(bytes: ByteArray) = decodeClipboardPixels(bytes, pngOnly = false)

    private inline fun <T> withImageInput(
        bytes: ByteArray, pngOnly: Boolean, decode: (ParcelFileDescriptor, Boolean) -> T,
    ): T? {
        if (bytes.size !in 8..(16 * 1024 * 1024)) return null
        val png = pngSignature.indices.all { bytes[it] == pngSignature[it] }
        if (pngOnly && !png) return null
        return ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(bytes)).use { decode(it, png) }
    }

    private fun decodeArtwork(bytes: ByteArray): GuestMediaArtwork? =
        withImageInput(bytes, pngOnly = false) { encoded, png ->
            imageDecoder.decodeArtwork(encoded, png).use { decoded ->
                check(decoded.width.toLong() * decoded.height <= 20_000_000L)
                NativeBridge.nativeImageReadArtwork(decoded.fd.fd)?.let { GuestMediaArtwork(decoded.width, decoded.height, it) }
            }
        }

    private fun decodeClipboardPixels(bytes: ByteArray, pngOnly: Boolean): android.graphics.Bitmap? =
        withImageInput(bytes, pngOnly) { encoded, png ->
            (if (png) imageDecoder.decode(encoded, 1) else imageDecoder.decodeClipboardRaster(encoded)).use { decoded ->
                check(decoded.width.toLong() * decoded.height <= 20_000_000L)
                android.graphics.Bitmap.createBitmap(decoded.width, decoded.height, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
                    try {
                        check(bitmap.rowBytes == decoded.stride)
                        check(NativeBridge.nativeImageReadPixels(decoded.fd.fd, bitmap))
                    } catch (failure: Throwable) {
                        bitmap.recycle()
                        throw failure
                    }
                }
            }
        }

    override val windowHost: SpatialWindowHost
        get() = graph.windowHost

    override val surfaceSink: com.zkwz.spatialstudio.windowhost.LinuxSurfaceSink?
        get() = graph.compositorHost

    override val selectedLinuxInputMethod: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.LinuxInputMethod>
        get() = combine(graph.settings.snapshot.filter {it.ready},graph.windowHost.workspace.state) {settings,workspace ->
            workspace.inputMethod(settings.values.linuxInputMethod)
        }.distinctUntilChanged()
    override val linuxInputMethod: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.LinuxInputMethod>
        get() = combine(selectedLinuxInputMethod,graph.windowHost.workspace.state,graph.windowHost.sharedKeyboardInputOverride) {selected,workspace,override ->
            if(workspace.usesImmersiveInput)selected else override.inputMethod(selected)
        }.distinctUntilChanged()
    override fun selectSharedInputMethod(method: com.zkwz.spatialstudio.windowhost.LinuxInputMethod) {
        graph.settings.saveLinuxInputMethod(method)
    }

    override val linuxSoftKeyboardOnClick: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }
            .map { it.values.linuxSoftKeyboardOnClick }.distinctUntilChanged()

    private val pcKeyboardSupport by lazy { com.zkwz.spatialstudio.windowhost.PicoPcKeyboardSupport(this) }

    override val linuxKeyboardMode: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode>
        get() = combine(graph.settings.snapshot.filter {it.ready},graph.windowHost.workspace.state) {settings,workspace ->
            if(workspace.usesImmersiveInput)return@combine if(settings.values.immersiveKeyboardEntryVisible)
                com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.STANDARD else com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.HIDDEN
            val mode=settings.values.linuxKeyboardMode
            if(mode==com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.FULL &&
                workspace.mode!=com.zkwz.spatialstudio.windowhost.WorkspaceMode.IMMERSIVE && !pcKeyboardSupport.canRequestInput())
                com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.HIDDEN else mode
        }.distinctUntilChanged()

    override val windowHandProtection: kotlinx.coroutines.flow.Flow<Boolean> by lazy {
        graph.settings.snapshot.filter { it.ready }.map { it.values.windowHandProtection }.distinctUntilChanged()
    }

    override val navigationQuickState: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.NavigationQuickState>
        get() = combine(graph.settings.snapshot, graph.settings.keyboardSaving,
            graph.settings.immersiveGazeCursorSaving) { snapshot, keyboardSaving, gazeSaving ->
            val editable = snapshot.ready && snapshot.writable
            val values = snapshot.values
            com.zkwz.spatialstudio.windowhost.NavigationQuickState(
                pinned = values.navigationQuickActions, editable = editable,
                keyboardVisible = values.immersiveKeyboardEntryVisible, keyboardEditable = editable && !keyboardSaving,
                gazeCursorEnabled = values.immersiveGazeCursorEnabled, gazeEditable = editable && !gazeSaving)
        }.distinctUntilChanged()

    override fun setNavigationQuickAction(action: com.zkwz.spatialstudio.windowhost.NavigationQuickAction, pinned: Boolean) {
        graph.settings.setNavigationQuickAction(action, pinned)
    }

    override fun setImmersiveKeyboardEntryVisible(value: Boolean) {
        graph.settings.saveImmersiveKeyboardEntryVisible(value)
    }

    override val immersiveGazeCursorEnabled: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.immersiveGazeCursorEnabled }.distinctUntilChanged()

    override fun setImmersiveGazeCursorEnabled(value: Boolean) {
        graph.settings.saveImmersiveGazeCursorEnabled(value)
    }

    override val windowDragScroll: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.windowDragScroll }.distinctUntilChanged()

    override fun setWindowDragScrollEnabled(value: Boolean) {
        graph.settings.saveWindowDragScroll(value)
    }

    override val mouseWheelMode get() = graph.settings.snapshot.value.values.mouseWheelMode
    override val linuxTouchpadScrollPercent: kotlinx.coroutines.flow.Flow<Int>
        get() = graph.settings.snapshot.filter { it.ready }
            .map { it.values.linuxTouchpadScrollPercent }.distinctUntilChanged()


    private fun childProcessLimitingEnabled(): Boolean = runCatching {
        val override = android.provider.Settings.Global.getString(
            contentResolver, "settings_enable_monitor_phantom_procs",
        )
        if (override.isNullOrEmpty()) NativeBridge.nativeChildProcessLimitingEnabled()
        else override.equals("true", ignoreCase = true)
    }.getOrDefault(false)

    override fun onCreate() {
        super.onCreate()
        // Isolated decoders have no private files, SRT or PICO lifecycle.
        if (Process.isIsolated()) {
            NativeBridge.nativeVersion()
            return
        }

        // 1. session identity
        val sessionId = Ids.newSessionId()

        // 2. structured logging first, before any other subsystem.
        //    Verbosity follows the build type: debug passes DEBUG-level events,
        //    release drops them at the channel gate (one ordinal comparison).
        StructuredLog.init(
            sessionId,
            LogcatSink(),
            JsonlFileSink(File(filesDir, "logs")),
            monotonicNow = { SystemClock.elapsedRealtimeNanos() },
            pidProvider = { Process.myPid() },
            filesDirPrefix = filesDir.absolutePath,
            minLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.INFO,
        )

        // 2b. native tracing bridge (logcat INFO+ + rolling native JSONL in the
        //     same logs dir as the Kotlin sink; idempotent, never crashes us).
        try {
            NativeBridge.nativeInitLogging(
                File(filesDir, "logs").absolutePath,
                if (BuildConfig.DEBUG) "debug" else "info",
            )
        } catch (e: UnsatisfiedLinkError) {
            StructuredLog.event(
                LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.NATIVE_LIBRARY_LOADED,
                result = "error", errorCode = ErrorCode.NATIVE_LOAD_FAILED,
                fields = mapOf("detail" to (e.message ?: ""), "scope" to "nativeInitLogging"),
            )
        }

        // 3-8. cold start span
        StructuredLog.span(Component.APP_SHELL, Events.APP_COLD_START) {
            // 4. native bridge load (never crash the app on failure)
            try {
                val version = NativeBridge.nativeVersion()
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.NATIVE_LIBRARY_LOADED,
                    result = "ok", fields = mapOf("nativeVersion" to version),
                )
            } catch (e: UnsatisfiedLinkError) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.NATIVE_LIBRARY_LOADED,
                    result = "error", errorCode = ErrorCode.NATIVE_LOAD_FAILED,
                    fields = mapOf("detail" to (e.message ?: "")),
                )
            }

            // 5. window host (registry + PICO container adapter)
            val windowHost = SpatialWindowHost(
                this,
                WindowContainerRegistry(),
                sessionId,
                ChildWindowFrameConfig(BuildConfig.CHILD_WINDOW_TRANSPARENT_EDGE_DP),
            )

            remoteEnvironment = RemoteEnvironment(this, resourceCache)
            resourceCache.installedResourcesBusy = { ::graph.isInitialized && (graph.tools.rootfsInstall.snapshot.value.running ||
                graph.storeController.additionalCapabilities?.snapshot?.value?.running == true) }
            resourceCache.retainedSceneDigests = {
                val state = immersiveEnvironments.state.value
                state.choices.filter { it.id == state.activeId || it.id == state.pendingId || it.id == state.candidate?.choice?.id }
                    .map { it.sha256 }.toSet()
            }
            // 5b. rootfs manager (atomic install/verify/provision) + recovery
            val integration = java.util.concurrent.atomic.AtomicReference(
                com.zkwz.spatialstudio.pkgman.CandidateProfiles.desktopIntegration)
            fun refreshDesktopLaunchers(root: File) {
                com.zkwz.spatialstudio.rootfs.DesktopIntegration.ensure(
                    root, integration.get(), com.zkwz.spatialstudio.supervisor.desktopLaunchEnvironment(assets, root)
                )
            }
            val rootfsManager = RootfsManager.create(
                paths = RootfsPaths(File(filesDir, "linux")),
                extractor = JniRootfsExtractor(),
                guestInitSource = File(applicationInfo.nativeLibraryDir, "libspatial_guestinit.so"),
                deferEnvironment = true,
                openAsset = { remoteEnvironment.rootfsFd() },
                assetStartOffset = { 0L },
                closeAssetFd = { fd -> runCatching { ParcelFileDescriptor.adoptFd(fd).close() } },
                availableBytes = {
                    val fs = StatFs(filesDir.absolutePath)
                    fs.availableBytes
                },
                prepareOverlay = { progress ->
                    val id = remoteEnvironment.patches.first().getJSONObject("metadata").getString("id")
                    remoteEnvironment.prepare(id, progress)
                    remoteEnvironment.activate(id)
                },
                openOverlayAsset = { remoteEnvironment.fileFd("guest-base.tar.zst") },
                overlayAssetStartOffset = { 0L },
                overlayBytes = { remoteEnvironment.patches.first().getJSONObject("artifact").getLong("overlayExpandedBytes") },
                prepareSharedFonts = com.zkwz.spatialstudio.rootfs.SharedFontProvisioner { name ->
                    remoteEnvironment.payload.open("shared-fonts/$name")
                }::ensureInstalled,
                initializeBaseline = { root ->
                    com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                        .initialize(remoteEnvironment.selection.getString("baselineVersion"))
                },
                managedUpdatesAllowed = { root ->
                    if (root.name == "staging" || remoteEnvironment.patchInProgress) true
                    else {
                        val known = remoteEnvironment.selection.getJSONArray("knownVersions")
                        com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                            .read((0 until known.length()).map(known::getString).toSet()) != null
                    }
                },
                prepareDesktopIntegration = { root ->
                    com.zkwz.spatialstudio.rootfs.HostApplications.ensureInstalled(root)
                    refreshDesktopLaunchers(root)
                },
            )
            rootfsManager.onStartupRecovery()
            try {
                startImageSocketBroker()
            } catch (failure: Exception) {
                StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", fields = mapOf("scope" to "image-decoder-broker", "reason" to failure.javaClass.simpleName))
            }
            StructuredLog.event(
                LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "ok", fields = mapOf(
                    "state" to rootfsManager.currentState().name,
                    "version" to rootfsManager.installedVersion(),
                ),
            )

            // 5c. runtime supervisor (single SRT session) + recovery
            val supervisor = RuntimeSupervisor.create(this, rootfsManager)

            val localAppCenter = if (BuildConfig.DEBUG && assets.list("appcenter")?.contains("config.json") == true)
                assets.open("appcenter/config.json").use { it.readBytes() } else null
            val publicDirectory = assets.open("appcenter/public-catalog.json").use { it.readBytes() }
            val otaOrigin = assets.open("appcenter/ota-origin.txt").bufferedReader().use { it.readText().trim() }
            val directoryRepository = com.zkwz.spatialstudio.content.store.StoreDirectoryRepository(
                otaOrigin, File(filesDir, "appcenter-ota.catalog"), publicDirectory)
            val projectRepository = com.zkwz.spatialstudio.pkgman.ProjectRepository(
                localAppCenter, { directoryRepository.currentBody }, otaOrigin,
            )
            val settings = com.zkwz.spatialstudio.settings.SettingsRepository(
                com.zkwz.spatialstudio.settings.AtomicSettingsStorage(File(filesDir, "settings-v1.json")),
                appScope,
                report = { reason -> StructuredLog.event(
                    LogLevel.WARN, Component.APP_SHELL, Events.SETTINGS_STATE,
                    result = "error", fields = mapOf("reason" to reason),
                ) },
                canRequestFullKeyboard = {
                    graph.windowHost.workspace.state.value.mode==com.zkwz.spatialstudio.windowhost.WorkspaceMode.IMMERSIVE ||
                        pcKeyboardSupport.canRequestInput()
                },
            )
            val catalogLocale = {
                val language = settings.snapshot.value.values.displayLanguage
                    ?: com.zkwz.spatialstudio.settings.DisplayLanguage.forSystem(resources.configuration.locales[0])
                if (language == com.zkwz.spatialstudio.settings.DisplayLanguage.CHINESE) "zh_CN" else "en_US"
            }
            val catalog = com.zkwz.spatialstudio.catalog.CatalogStore(
                rootfsDir = {
                    RootfsPaths(File(filesDir, "linux"))
                        .rootfsDir(rootfsManager.installedVersion())
                },
                homeDir = { rootfsManager.homeDirectory(supervisor.account()) ?: File(filesDir, "linux/home") },
                guestHome = { supervisor.account()?.home ?: "/home" },
                locale = catalogLocale,
                policyFile = File(filesDir, "installed-launches.json"),
                desktopEnvironments = { environments, associations ->
                    val config = org.json.JSONObject(com.zkwz.spatialstudio.pkgman.CandidateProfiles.desktopIntegration)
                        .put("environments", environments).put("associations", associations).toString()
                    integration.set(config)
                    rootfsManager.liveRootfsDir()?.let(::refreshDesktopLaunchers)
                },
                userConfigFile = { File(filesDir, "catalog-user.json") },
                acquireRootfsUse = rootfsManager::tryAcquireUse,
            )

            if (projectRepository.debugPackages.isNotEmpty()) appScope.launch {
                val local = android.util.AtomicFile(File(filesDir, "appcenter-usb.json"))
                val rows = try {
                    val body = projectRepository.debugDirectory()
                    val entries = directoryRepository.entries(org.json.JSONObject(body.toString(Charsets.UTF_8)))
                    val output = local.startWrite()
                    try {
                        output.write(body)
                        local.finishWrite(output)
                    } catch (failure: java.io.IOException) {
                        local.failWrite(output)
                        throw failure
                    }
                    entries
                } catch (failure: Exception) {
                    StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.STORE_DIRECTORY_UPDATE,
                        result = "error", fields = mapOf("stage" to "usb", "exception" to failure.javaClass.simpleName))
                    if (!local.baseFile.isFile) return@launch
                    directoryRepository.entries(org.json.JSONObject(local.readFully().toString(Charsets.UTF_8)))
                }
                catalog.replaceLocalDirectory(rows.filter { it.packageNames.any(projectRepository.debugPackages::contains) })
            }

            // 5d. compositor host (Wayland server + EGL) + xkb data manager
            val xkbDir = File(filesDir, "xkb")
            val xkbManager = com.zkwz.spatialstudio.compositor.XkbManager(
                xkbDir = xkbDir,
                archive = {
                    try {
                        remoteEnvironment.payload.file("xkb.tar.zst")
                    } catch (_: java.io.FileNotFoundException) {
                        File(filesDir, "xkb-cache.tar.zst").takeIf {
                            it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath())
                        }
                    }
                },
            )
            val microphone = MicrophoneAccess(this, supervisor, appScope, settings)
            val compositorHost = com.zkwz.spatialstudio.compositor.CompositorHost(
                guestRecording = { microphone.guestRecording },
                windowHost = windowHost,
                config = com.zkwz.spatialstudio.compositor.CompositorStartConfig(
                    socketDir = File(filesDir, "linux/runtime").absolutePath,
                    xkbConfigRoot = xkbDir.absolutePath,
                    readbackEnabled = BuildConfig.DEBUG,
                    sessionId = sessionId.raw,
                ),
                xkbManager = xkbManager,
                launchLookup = { pid ->
                    supervisor.guests.value.firstOrNull { it.guestPid == pid }?.launchId?.raw
                },
                stopLaunch = { launchId ->
                    appScope.launch {
                        supervisor.stopLaunch(com.zkwz.spatialstudio.runtime.api.LaunchId(launchId))
                    }
                },
                fixedWindowResizeLookup = catalog::usesFixedWindowResize,
            )
            val packageClient = com.zkwz.spatialstudio.pkgman.PackageClient {
                File(filesDir, "linux/runtime/package.sock")
            }
            val provisioner = com.zkwz.spatialstudio.supervisor.GuestProvisioner(
                supervisor = supervisor,
                rootfsDir = {
                    RootfsPaths(File(filesDir, "linux"))
                        .rootfsDir(rootfsManager.installedVersion())
                },
                readGuestBin = ::readGuestBinAsset,
                // Historical 261105 installs its own driver; only a committed incremental
                // payload changes the expected identity for subsequent preparation.
                mesaProvision = {
                    val metadata = try { remoteEnvironment.payload.file("gpu-provision.json") }
                        catch (_: java.io.FileNotFoundException) { null }
                    if (metadata == null) com.zkwz.spatialstudio.supervisor.GuestProvisioner.MESA_BASELINE
                    else {
                        check(metadata.length() in 1..4096)
                        val body = org.json.JSONObject(metadata.readText())
                        check(body.getInt("schemaVersion") == 1)
                        com.zkwz.spatialstudio.supervisor.GuestProvisioner.mesaForPayload(
                            body.getString("version"), body.getString("revision"))
                    }
                },
                openMesaAsset = {
                    val root = rootfsManager.liveRootfsDir()
                    val known = remoteEnvironment.selection.getJSONArray("knownVersions")
                    if (root != null && (remoteEnvironment.patchInProgress ||
                        com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                            .read((0 until known.length()).map(known::getString).toSet()) != null)) openMesaAsset() else null
                },
                prepareApplicationDefaults = rootfsManager::ensureApplicationDefaults,
                environmentUpdatesAllowed = {
                    val root = rootfsManager.liveRootfsDir()
                    val known = remoteEnvironment.selection.getJSONArray("knownVersions")
                    remoteEnvironment.patchInProgress || (root != null &&
                        com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                            .read((0 until known.length()).map(known::getString).toSet()) != null)
                },

            )
            val fontConfiguration = com.zkwz.spatialstudio.supervisor.GuestFontConfiguration()
            val guestLocale = com.zkwz.spatialstudio.supervisor.GuestLocaleConfiguration.create(supervisor,
                rootfs = { RootfsPaths(File(filesDir, "linux")).rootfsDir(rootfsManager.installedVersion()) },
                systemLocale = { resources.configuration.locales[0] },
                onFallback = { StructuredLog.event(LogLevel.WARN, Component.APP_SHELL,
                    Events.SETTINGS_STATE, result = "degraded", fields = mapOf("reason" to "guest_locale_unavailable")) },
            )
            val credentialSession = com.zkwz.spatialstudio.supervisor.GuestCredentialSession(this, supervisor, remoteEnvironment.payload::open)
            val guestIme = com.zkwz.spatialstudio.supervisor.GuestImeSession(File(filesDir, "linux/runtime"), remoteEnvironment.payload::open, supervisor,
                helperAsset = { assets.open("guest-bin/spatial-ime-helper") })
            compositorHost.qtOutput = guestIme::sendQt
            compositorHost.qtDelete = guestIme::deleteQt
            val launcher = com.zkwz.spatialstudio.supervisor.GuestAppLauncher(supervisor,
                prepareQtInput = {
                    guestIme.prepareQt(appScope, compositorHost::qtEditor)
                },
                languageEnvironment = guestLocale::environment,
                usesChromium = { argv -> com.zkwz.spatialstudio.catalog.ChromiumLaunch.looksLike(argv, rootfsManager.liveRootfsDir()) },
                codecEnvironment = { codecBroker.environment() },
                managedWineLauncher = provisioner::managedWineLauncherAvailable,
                ensureCredentials = credentialSession::ensureReady) {
                fontConfiguration.environment(settings.preferences().linuxFontSize)
            }
            chineseInput = com.zkwz.spatialstudio.windowhost.ChineseInputController(appScope, guestIme::exchange,
                forward = { id, scan, pressed, time ->
                    com.zkwz.spatialstudio.compositor.CompositorNative.nativeKey(id.raw, scan, pressed, time.toInt())
                },
                preedit = compositorHost::imePreedit, commit = compositorHost::imeCommitDirect,
                reportFailure = { StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.SETTINGS_STATE,
                    result = "degraded", fields = mapOf("reason" to "chinese_input_unavailable")) },
                canDiscover = { supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING },
                canPrepareEditor = { supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING },
                prepareRunningHostInput = {
                    supervisor.withRuntimeUse {
                        supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING
                    } == true
                },
                prepareHostInput = {
                    check(supervisor.withRuntimeUse {
                        supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING ||
                            supervisor.startSession() || supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING
                    } == true) { "input method session unavailable" }
                })
            compositorHost.chineseInput = chineseInput
            appScope.launch(Dispatchers.Main.immediate) {
                combine(settings.snapshot.filter {it.ready}.map {it.values},windowHost.workspace.state,windowHost.sharedKeyboardInputOverride) {preferences,workspace,override ->
                    Triple(preferences,workspace,override)
                }.distinctUntilChanged().collect { (preferences,workspace,override) ->
                    chineseInput?.setFullKeyboard(preferences.linuxKeyboardMode == com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.FULL &&
                        (workspace.mode==com.zkwz.spatialstudio.windowhost.WorkspaceMode.IMMERSIVE || pcKeyboardSupport.canRequestInput()))
                    val selected=workspace.inputMethod(preferences.linuxInputMethod)
                    val method = if (workspace.usesImmersiveInput) selected else override.inputMethod(selected)
                    windowHost.setShortcutInputMethod(method)
                    chineseInput?.configure(method, workspace.builtinInputMethod(preferences.linuxBuiltinInputMethod), preferences.linuxInputMethodScalePercent)
                }
            }
            WindowNameController(windowHost, catalog, launcher, supervisor).start(appScope)
            val recentApps = com.zkwz.spatialstudio.content.onboarding.RecentAppsStore(
                File(filesDir, "recent-apps.json"), appScope,
            )
            val recentFiles = com.zkwz.spatialstudio.content.onboarding.RecentFilesStore(
                home = { rootfsManager.homeDirectory(supervisor.account()) ?: File(filesDir, "linux/home") },
                guestHome = { supervisor.account()?.home ?: "/home" },
                external = android.os.Environment.getExternalStorageDirectory(),
            )
            val onboarding = com.zkwz.spatialstudio.content.onboarding.OnboardingStore(
                File(filesDir, "onboarding-completed"),
            )
            val environmentPatchWrites = kotlinx.coroutines.sync.Mutex()
            val generalInstaller = GeneralEnvironmentInstaller(filesDir, rootfsManager, remoteEnvironment,
                provisioner, supervisor, launcher, environmentPatchWrites)
            val wineSource = WineManifestRepository(this, otaOrigin, resourceCache, remoteEnvironment.transferQueue)
            val wineInstaller = WineCapabilityInstaller(filesDir, rootfsManager, wineSource.bundled, provisioner, launcher,
                refreshCatalog = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { catalog.refresh() } },
                english = { resources.configuration.locales[0].language != "zh" }, writes = environmentPatchWrites)
            val requirementInstaller = ApplicationRequirementInstaller(filesDir, rootfsManager, remoteEnvironment,
                generalInstaller, wineInstaller, refreshCatalog = { version ->
                    catalog.refreshAfterRootfsChange()
                    graph.tools.rootfsInstall.onSystemUpgrade(version)
                },
                english = { resources.configuration.locales[0].language != "zh" })
            val capabilities = com.zkwz.spatialstudio.content.tools.AdditionalCapabilityWorkflow(appScope,
                inspect = requirementInstaller::inspect, install = requirementInstaller::install,
                selectWine = { wineInstaller.selectManifest(wineSource.current) },
                refreshWine = { graph.wineUpdate.refreshForInstall() },
                report = { result, reason -> StructuredLog.event(
                    if (result == "error") LogLevel.ERROR else LogLevel.INFO,
                    Component.ROOTFS_MANAGER, Events.ENVIRONMENT_PATCH_STEP, result = result,
                    fields = mapOf("phase" to "application-requirement", "reason" to reason)) })
            val storeController = StoreController(
                catalog = catalog,
                contentResolver = contentResolver,
                packages = packageClient,
                launcher = launcher,
                provisioner = provisioner,
                supervisor = supervisor,
                compositor = compositorHost,
                windowHost = windowHost,
                rootfs = rootfsManager,
                scope = appScope,
                iconDecoder = StoreIconDecoder(),
                projectRepository = projectRepository,
                settingsSaved = settings::awaitFontSave,
                onApplicationRestarted = settings::markFontRestarted,
                homeDirectory = File(filesDir, "linux/home"),
                recentApps = recentApps,
                defaultFileAssociation = { path -> fileAssociations.resolve(path)?.desktopId },
                additionalCapabilities = capabilities,
                childProcessLimitingEnabled = ::childProcessLimitingEnabled,
            )
            val benchmarkKitDeployer = BenchmarkKitDeployer(
                homeDirectory = { rootfsManager.homeDirectory(supervisor.account()) ?: File(filesDir, "linux/home") },
                listAssets = BenchmarkAssetLister { path -> assets.list(path)?.toList().orEmpty() },
                openAsset = BenchmarkAssetOpener { path -> assets.open(path) },
            )
            val mediaLibrary = MediaLibrary(appFilesRoot = filesDir, homeDirectory = { rootfsManager.homeDirectory(supervisor.account()) ?: File(filesDir, "linux/home") })
            graph = AppGraph(
                windowHost, rootfsManager, supervisor, compositorHost, xkbManager,
                fileAccess = com.zkwz.spatialstudio.storage.createFileAccess(this),
                microphone = microphone,
                resourceCache = resourceCache,
                recentApps = recentApps,
                recentFiles = recentFiles,
                onboarding = onboarding,
                settings = settings,
                provisioner = provisioner,
                launcher = launcher,
                catalog = catalog,
                packageClient = packageClient,
                storeController = storeController,
                installedWineVersion = capabilities.snapshot.map { it.running }.distinctUntilChanged()
                    .filter { !it }.map { runCatching(wineInstaller::currentVersion) }.flowOn(Dispatchers.IO),
                wineUpdate = getSharedPreferences("wine-update-" + BuildConfig.VERSION_NAME, MODE_PRIVATE).let { preferences ->
                    WineUpdate(appScope, wineSource, capabilities,
                        nextCheckAt = preferences.getLong("nextCheckAt", 0),
                        saveNextCheckAt = { preferences.edit().putLong("nextCheckAt", it).apply() })
                },
                storeDirectoryUpdate = directoryRepository.let { source ->
                    val preferences = getSharedPreferences("store-directory-update", MODE_PRIVATE)
                    com.zkwz.spatialstudio.content.store.StoreDirectoryUpdate(
                        nextCheckAt = preferences.getLong("nextCheckAt", 0),
                        saveNextCheckAt = { preferences.edit().putLong("nextCheckAt", it).apply() },
                        scope = appScope,
                        source = source,
                        localPackages = projectRepository.debugPackages,
                        applyDirectory = { entries, version ->
                            catalog.replaceDownloadDirectory(entries, version)
                            cachedFileChoices = null
                        },
                    )
                },
                benchmarkKitDeployer = benchmarkKitDeployer,
                mediaLibrary = mediaLibrary,
                tools = com.zkwz.spatialstudio.content.tools.RuntimeTools(
                    appScope,
                    clearApplicationData = {
                        getSystemService(android.app.ActivityManager::class.java)?.clearApplicationUserData() == true
                    },
                    downloadImage = { progress ->
                        check(rootfsManager.currentState() == com.zkwz.spatialstudio.rootfs.RootfsState.ABSENT) {
                            "Existing or interrupted environment must not be overwritten"
                        }
                        remoteEnvironment.downloadRootfs(progress)
                    },
                    installRootfs = { progress ->
                        val manifest = remoteEnvironment.prepareExtraction(progress)
                        val result = rootfsManager.install(manifest, force = false, progress = progress)
                        if (!result.ok) remoteEnvironment.stop()
                        result
                    },
                    refreshAfterInstall = {
                        environmentDownloads.awaitForeground(com.zkwz.spatialstudio.rootfs.InitializationReporter.None)
                        catalog.refreshAfterRootfsChange()
                    },
                    prepareOwnsOverlay = true,
                    checkEnvironmentUpdate = {
                        val root = checkNotNull(rootfsManager.liveRootfsDir())
                        val rows = remoteEnvironment.selection.getJSONArray("knownVersions")
                        val known = (0 until rows.length()).map(rows::getString).toSet()
                        val ledger = com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                        val current = ledger.requireVersion(known)
                        val target = remoteEnvironment.selection.getString("targetVersion")
                        if (com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(current) <
                            com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(target))
                            com.zkwz.spatialstudio.content.tools.PendingEnvironmentUpdate(current, target,
                                canUseCurrent = current != remoteEnvironment.selection.getString("baselineVersion"))
                        else null
                    },
                    validateExistingEnvironment = { expected ->
                        val root = checkNotNull(rootfsManager.liveRootfsDir())
                        val rows = remoteEnvironment.selection.getJSONArray("knownVersions")
                        val known = (0 until rows.length()).map(rows::getString).toSet()
                        val ledger = com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                        val current = ledger.requireVersion(known)
                        if (current != expected || current == remoteEnvironment.selection.getString("baselineVersion"))
                            throw com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected(
                                com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejection.RECORD_MISMATCH)
                    },
                    validateEnvironment = {
                        val root = checkNotNull(rootfsManager.liveRootfsDir())
                        val rows = remoteEnvironment.selection.getJSONArray("knownVersions")
                        val known = (0 until rows.length()).map(rows::getString).toSet()
                        val ledger = com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                        try {
                            ledger.requireTarget(known, remoteEnvironment.selection.getString("targetVersion"))
                        } catch (failure: com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected) {
                            StructuredLog.event(LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ENVIRONMENT_VERSION_CHECK,
                                result = "error", fields = mapOf("reason" to failure.reason.name, "step" to "completion"))
                            throw failure
                        }
                    },
                    progressPlan = {
                        val plan = assets.open("environment-patches/progress-plan.json").bufferedReader().use { it.readText() }
                        com.zkwz.spatialstudio.rootfs.InitializationProgress.parsePlan(plan,
                            resources.configuration.locales[0].language != "zh")
                    },
                    prepareApplications = { progress -> generalInstaller.prepare(progress) },
                ),
                appScope = appScope,
            )


            navigationShortcutOrder = com.zkwz.spatialstudio.content.store.NavigationShortcutOrder(
                getSharedPreferences("navigation-app-shortcuts", MODE_PRIVATE), graph)
            hostOpenBroker = com.zkwz.spatialstudio.supervisor.HostOpenBroker(File(filesDir, "linux/runtime/host-open.sock"), open = { request ->
                when (request.application) {
                    "com.zkwz.spatialstudio.player" -> {
                        val sources = com.zkwz.spatialstudio.media.androidMediaSources(this)
                        val source = request.file?.let { guestMediaSource(it, sources) }
                        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(5000) { kotlinx.coroutines.withContext(Dispatchers.Main) {
                            if (source == null) {
                                val title = com.zkwz.spatialstudio.catalog.catalogDisplayText(
                                    "spatialstudio-player.desktop", "name", catalogLocale(), "空间工作台播放器")
                                windowHost.openMediaLibrary(title).raw
                            } else windowHost.openMediaPlayer(sources.relative(source), source.name).raw
                        } } }
                    }
                    "com.zkwz.spatialstudio.files" -> {
                        val files = com.zkwz.spatialstudio.windowhost.androidFileRepository(this)
                        val path = request.file?.let { value ->
                            val translated = if (value.startsWith("/mnt/android/")) value.removePrefix("/mnt/android") else value
                            files.normalize(translated).also { require(it == translated); files.directory(it) }
                        } ?: files.homePath
                        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(5000) { kotlinx.coroutines.withContext(Dispatchers.Main) {
                            windowHost.openFileManager(path).raw
                        } } }
                    }
                    else -> throw IllegalArgumentException("unknown Host application")
                }
            }, report = { event, fields ->
                StructuredLog.event(LogLevel.INFO, Component.RUNTIME_SUPERVISOR, event, fields = fields)
            })

            // 6. PICO spatial app entry (SpatialApp.initialize + DSL scope)
            if (rootfsManager.snapshot.value.state == com.zkwz.spatialstudio.rootfs.RootfsState.READY) {
                graph.tools.rootfsInstall.prepareExisting()
            }
            // Evaluate once when the workbench becomes visible, independently of the restored page.
            appScope.launch {
                environmentDownloads.visible.collectLatest { visible ->
                    if (!visible) return@collectLatest
                    combine(onboarding.completed, onboarding.showPermissions, graph.tools.rootfsInstall.snapshot) {
                        onboarded, permissions, install -> onboarded && !permissions && install.canContinue
                    }.first { it }
                    graph.storeDirectoryUpdate.checkIfDue()
                    graph.wineUpdate.checkIfDue()
                }
            }
            // Cold-start recovery and prewarm share the app lifetime; no app/window is launched here.
            LinuxStartupWarmup(this, graph).start()
            launch { mainApp(this, graph, onboarding) }

            appScope.launch {
                supervisor.state.collect { state ->
                    if (state == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING) {
                        launcher.prepareSessionCredentials()
                    }
                    if (state != com.zkwz.spatialstudio.supervisor.SessionState.RUNNING &&
                        state != com.zkwz.spatialstudio.supervisor.SessionState.STARTING) {
                        kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {chineseInput?.runtimeStopped()}
                        guestIme.disconnect()
                        kotlinx.coroutines.withContext(Dispatchers.Main.immediate) { compositorHost.qtEditor(null) }
                        credentialSession.disconnect()
                        if (codecBrokerDelegate.isInitialized()) codecBroker.close()
                    }
                }
            }

            // 8. ready
            StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, Events.SPATIAL_APP_READY, result = "ok")
        }
    }

    internal val environmentDownloads by lazy { EnvironmentDownloads(this) }
    private lateinit var remoteEnvironment: RemoteEnvironment

    private fun readGuestBinAsset(name: String): ByteArray? {
        return try {
            assets.open("guest-bin/$name").use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    private fun openMesaAsset(): java.io.InputStream? = try {
        remoteEnvironment.payload.open("gpu-mesa.tar.zst")
    } catch (_: Exception) { null }
}
