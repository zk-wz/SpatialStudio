package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.catalog.fileApplicationChoices
import kotlinx.coroutines.sync.withLock

import android.app.Application
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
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
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider
import com.zkwz.spatialstudio.windowhost.ChildWindowFrameConfig
import com.zkwz.spatialstudio.windowhost.WindowContainerRegistry
import com.zkwz.spatialstudio.media.MediaLibrary
import com.zkwz.spatialstudio.content.store.StoreController
import com.zkwz.spatialstudio.content.store.StoreIconDecoder
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

class SpatialApplication : Application(), SpatialWindowHostProvider {
    val resourceCache by lazy { com.zkwz.spatialstudio.resourcecache.ResourceCacheController(this, appScope) }
    override val immersiveEnvironments by lazy { com.zkwz.spatialstudio.content.environments.SpatialEnvironmentController(this, appScope, resourceCache) }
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
                val cached = cachedFileChoices?.takeIf { it.first == applications }?.second
                val installed = graph.catalog.store.value.installed.associateBy { it.desktopId }
                val choices = cached ?: applications.map { application ->
                    val item = installed[application.desktopId]
                    val file = item?.let(graph.storeController::resolveIconFile)
                    val localIcon = if (file != null && item != null) graph.storeController.iconDecoder.decodeFile(file,
                        "open-with:${graph.storeController.iconCacheKey(item,file)}:96", 96) else null
                    val bundled = if (item != null && item.source != com.zkwz.spatialstudio.catalog.StoreSource.LOCAL)
                        com.zkwz.spatialstudio.content.store.bundledStoreIcon(application.desktopId) else null
                    val realIcon = localIcon ?: bundled?.let(::renderFileApplicationIcon)
                    com.zkwz.spatialstudio.windowhost.FileOpenApplication(application.desktopId, application.name,
                        realIcon ?: renderFileApplicationIcon(com.zkwz.spatialstudio.R.drawable.store_generic), realIcon == null)
                }
                cachedFileChoices = applications to choices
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

    lateinit var graph: AppGraph
        private set

    override val screenshotPreferences: com.zkwz.spatialstudio.windowhost.ScreenshotPreferences
        get() = graph.settings.snapshot.value.let { if (it.ready) it.values.screenshot else com.zkwz.spatialstudio.windowhost.ScreenshotPreferences(enabled = false) }
    override val desktopPreferences get() = graph.settings.snapshot.value.values.desktop
    override val desktopSettings get() = graph.settings.snapshot.filter { it.ready }.map { it.values.desktop }.distinctUntilChanged()
    override fun setDesktopPreferences(value: com.zkwz.spatialstudio.windowhost.DesktopPreferences) {
        graph.settings.saveDesktopPreferences(value)
    }

    override fun decodeScreenshotClipboardImage(bytes: ByteArray): android.graphics.Bitmap? {
        if (bytes.size !in 8..(16 * 1024 * 1024) || !bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(-119,80,78,71,13,10,26,10))) return null
        return android.os.ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(bytes)).use { encoded ->
            imageDecoder.decode(encoded, 1).use { decoded ->
                check(decoded.width.toLong() * decoded.height <= 20_000_000L)
                val pixels = ByteArray(decoded.stride * decoded.height)
                var offset = 0
                while (offset < pixels.size) {
                    val count = android.system.Os.pread(decoded.fd.fileDescriptor, pixels, offset, pixels.size - offset, offset.toLong())
                    check(count > 0); offset += count
                }
                android.graphics.Bitmap.createBitmap(decoded.width, decoded.height, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
                    check(bitmap.rowBytes == decoded.stride)
                    bitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(pixels))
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

    override val windowHandProtectionDefaultLocked: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.windowHandProtectionDefaultLocked }.distinctUntilChanged()

    override val windowHandProtection: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.windowHandProtection }.distinctUntilChanged()

    override val immersiveGazeCursorEnabled: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.immersiveGazeCursorEnabled }.distinctUntilChanged()

    override fun setImmersiveGazeCursorEnabled(value: Boolean) {
        graph.settings.saveImmersiveGazeCursorEnabled(value)
    }

    override val immersiveFreeChromeAlwaysVisible: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.immersiveFreeChromeAlwaysVisible }.distinctUntilChanged()

    override fun setImmersiveFreeChromeAlwaysVisible(value: Boolean) {
        graph.settings.saveImmersiveFreeChromeAlwaysVisible(value)
    }

    override val windowDragScroll: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.windowDragScroll }.distinctUntilChanged()

    override val dragScrollPreferences: kotlinx.coroutines.flow.Flow<com.zkwz.spatialstudio.windowhost.DragScrollPreferences>
        get() = graph.settings.snapshot.filter { it.ready }.map { it.values.dragScroll }.distinctUntilChanged()

    override fun rememberApplicationDragScrollMode(appId: String, enabled: Boolean) {
        graph.settings.saveApplicationDragScrollMode(appId, enabled)
    }

    override val linuxTouchpadScrollPercent: kotlinx.coroutines.flow.Flow<Int>
        get() = graph.settings.snapshot.filter { it.ready }
            .map { it.values.linuxTouchpadScrollPercent }.distinctUntilChanged()


    override fun onCreate() {
        super.onCreate()
        // Isolated decoders have no private files, PRoot or PICO lifecycle.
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
                    com.zkwz.spatialstudio.rootfs.DesktopIntegration.ensure(root,
                        com.zkwz.spatialstudio.pkgman.CandidateProfiles.desktopIntegration)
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

            // 5c. runtime supervisor (single PRoot session) + recovery
            val supervisor = RuntimeSupervisor.create(this, rootfsManager)

            val projectRepository = if (BuildConfig.DEBUG && assets.list("appcenter")?.contains("config.json") == true) {
                com.zkwz.spatialstudio.pkgman.ProjectRepository(
                    assets.open("appcenter/config.json").use { it.readBytes() },
                )
            } else null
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
            val catalog = com.zkwz.spatialstudio.catalog.CatalogStore(
                rootfsDir = {
                    RootfsPaths(File(filesDir, "linux"))
                        .rootfsDir(rootfsManager.installedVersion())
                },
                homeDir = { File(filesDir, "linux/home") },
                locale = {
                    val language = settings.snapshot.value.values.displayLanguage
                        ?: com.zkwz.spatialstudio.settings.DisplayLanguage.forSystem(resources.configuration.locales[0])
                    if (language == com.zkwz.spatialstudio.settings.DisplayLanguage.CHINESE) "zh_CN" else "en_US"
                },
                userConfigFile = { File(filesDir, "catalog-user.json") },
                acquireRootfsUse = rootfsManager::tryAcquireUse,
            )

            // 5d. compositor host (Wayland server + EGL) + xkb data manager
            val xkbDir = File(filesDir, "xkb")
            val xkbManager = com.zkwz.spatialstudio.compositor.XkbManager(
                xkbDir = xkbDir,
                openAssetFd = { openXkbAssetFd() },
            )
            val compositorHost = com.zkwz.spatialstudio.compositor.CompositorHost(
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
                applyClipboard = { text -> applyLinuxClipboard(text) },
                backPolicyLookup = { appId ->
                    when (catalog.backBehaviorForAppId(appId)) {
                        com.zkwz.spatialstudio.catalog.BackBehavior.PICO_SYSTEM ->
                            com.zkwz.spatialstudio.windowhost.LinuxBackPolicy.PICO_SYSTEM
                        com.zkwz.spatialstudio.catalog.BackBehavior.HISTORY_ALT_LEFT ->
                            com.zkwz.spatialstudio.windowhost.LinuxBackPolicy.HISTORY_ALT_LEFT
                        com.zkwz.spatialstudio.catalog.BackBehavior.HISTORY_BROWSER_BACK ->
                            com.zkwz.spatialstudio.windowhost.LinuxBackPolicy.HISTORY_BROWSER_BACK
                    }
                },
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
                readTestClient = { name -> readGuestBinAsset(name) },
                readGpuProbe = { name -> readGpuProbeAsset(name) },
                // Historical 261105 installs its own driver; only a committed incremental
                // payload changes the expected identity for subsequent preparation.
                mesaProvision = {
                    val metadata = try { remoteEnvironment.payload.file("gpu-provision.json") }
                        catch (_: java.io.FileNotFoundException) { null }
                    if (metadata == null) com.zkwz.spatialstudio.supervisor.GuestProvisioner.MESA_BASELINE
                    else {
                        check(metadata.length() in 1..4096)
                        val body = org.json.JSONObject(metadata.readText())
                        val spec = com.zkwz.spatialstudio.supervisor.GuestProvisioner.MESA_CURRENT
                        check(body.getInt("schemaVersion") == 1 && body.getString("version") == spec.version &&
                            body.getString("revision") == spec.revision)
                        spec
                    }
                },
                readMesaAsset = {
                    val root = rootfsManager.liveRootfsDir()
                    val known = remoteEnvironment.selection.getJSONArray("knownVersions")
                    if (root != null && (remoteEnvironment.patchInProgress ||
                        com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                            .read((0 until known.length()).map(known::getString).toSet()) != null)) readMesaAsset() else null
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
            val launcher = com.zkwz.spatialstudio.supervisor.GuestAppLauncher(supervisor,
                languageEnvironment = guestLocale::environment,
                codecEnvironment = { codecBroker.environment() },
                ensureCredentials = credentialSession::ensureReady) {
                fontConfiguration.environment(settings.preferences().linuxFontSize)
            }
            val guestIme = com.zkwz.spatialstudio.supervisor.GuestImeSession(File(filesDir, "linux/runtime"), remoteEnvironment.payload::open, supervisor)
            chineseInput = com.zkwz.spatialstudio.windowhost.ChineseInputController(appScope, guestIme::exchange,
                forward = { id, scan, pressed, time ->
                    com.zkwz.spatialstudio.compositor.CompositorNative.nativeKey(id.raw, scan, pressed, time.toInt())
                },
                preedit = compositorHost::imePreedit, commit = { com.zkwz.spatialstudio.compositor.CompositorNative.nativeImeCommit(it) },
                reportFailure = { StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.SETTINGS_STATE,
                    result = "degraded", fields = mapOf("reason" to "chinese_input_unavailable")) },
                canDiscover = { supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING },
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
                    chineseInput?.configure(if(workspace.usesImmersiveInput)selected else override.inputMethod(selected), workspace.builtinInputMethod(preferences.linuxBuiltinInputMethod), preferences.linuxInputMethodScalePercent)
                }
            }
            WindowNameController(windowHost, catalog, launcher, supervisor).start(appScope)
            val recentApps = com.zkwz.spatialstudio.content.onboarding.RecentAppsStore(
                File(filesDir, "recent-apps.json"), appScope,
            )
            val recentFiles = com.zkwz.spatialstudio.content.onboarding.RecentFilesStore(
                home = File(filesDir, "linux/home"),
                external = android.os.Environment.getExternalStorageDirectory(),
            )
            val onboarding = com.zkwz.spatialstudio.content.onboarding.OnboardingStore(
                File(filesDir, "onboarding-completed"),
            )
            val wineRemote = RemoteEnvironment(this, resourceCache, "wine-patches/downloads.json", "wine", remoteEnvironment.transferQueue)
            val wineInstaller = WineCapabilityInstaller(filesDir, rootfsManager, wineRemote, provisioner,
                refreshCatalog = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { catalog.refresh() } },
                english = { resources.configuration.locales[0].language != "zh" })
            val capabilities = com.zkwz.spatialstudio.content.tools.AdditionalCapabilityWorkflow(appScope,
                ready = wineInstaller::ready, install = wineInstaller::install,
                report = { result, reason -> StructuredLog.event(
                    if (result == "error") LogLevel.ERROR else LogLevel.INFO,
                    Component.ROOTFS_MANAGER, Events.ENVIRONMENT_PATCH_STEP, result = result,
                    fields = mapOf("capability" to "wine", "phase" to "capability", "reason" to reason)) })
            val storeController = StoreController(
                catalog = catalog,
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
                homeDirectory = File(filesDir, "linux/home"),
                recentApps = recentApps,
                defaultFileAssociation = { path -> fileAssociations.resolve(path)?.desktopId },
                additionalCapabilities = capabilities,
            )
            val benchmarkKitDeployer = BenchmarkKitDeployer(
                homeDirectory = File(filesDir, "linux/home"),
                listAssets = BenchmarkAssetLister { path -> assets.list(path)?.toList().orEmpty() },
                openAsset = BenchmarkAssetOpener { path -> assets.open(path) },
            )
            val mediaLibrary = MediaLibrary(appFilesRoot = filesDir, mediaRoot = File(filesDir, "linux/home"))
            graph = AppGraph(
                windowHost, rootfsManager, supervisor, compositorHost, xkbManager,
                fileAccess = com.zkwz.spatialstudio.storage.createFileAccess(this),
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
                benchmarkKitDeployer = benchmarkKitDeployer,
                mediaLibrary = mediaLibrary,
                tools = com.zkwz.spatialstudio.content.tools.RuntimeTools(
                    appScope,
                    clearApplicationData = {
                        getSystemService(android.app.ActivityManager::class.java)?.clearApplicationUserData() == true
                    },
                    installRootfs = { progress ->
                        check(rootfsManager.currentState() == com.zkwz.spatialstudio.rootfs.RootfsState.ABSENT) {
                            "Existing or interrupted environment must not be overwritten"
                        }
                        val manifest = remoteEnvironment.downloadRootfs(progress)
                        val result = rootfsManager.install(manifest, force = false, progress = progress)
                        if (!result.ok) remoteEnvironment.stop()
                        result
                    },
                    refreshAfterInstall = { catalog.refreshAfterRootfsChange() },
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
                    prepareApplications = { progress ->
                        val root = checkNotNull(rootfsManager.liveRootfsDir())
                        val ledger = com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
                        val knownRows = remoteEnvironment.selection.getJSONArray("knownVersions")
                        val known = (0 until knownRows.length()).map(knownRows::getString).toSet()
                        val admission = ledger.inspect(known)
                        StructuredLog.event(if (admission.version == null) LogLevel.WARN else LogLevel.INFO,
                            Component.ROOTFS_MANAGER, Events.ENVIRONMENT_VERSION_CHECK,
                            result = if (admission.version == null) "rejected" else "ok",
                            fields = mapOf("reason" to (admission.rejection?.name ?: "ACCEPTED"),
                                "environment_version" to (admission.version ?: ""), "step" to "admission"))
                        var current = admission.version ?: run {
                            remoteEnvironment.stop()
                            throw com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected(checkNotNull(admission.rejection))
                        }
                        val pending = remoteEnvironment.patches.filter { row ->
                            com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(row.getJSONObject("metadata").getString("id")) >
                                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(current)
                        }
                        if (pending.isEmpty()) remoteEnvironment.stop()
                        else remoteEnvironment.prefetch(pending.map { it.getJSONObject("metadata").getString("id") }.toSet())
                        try {
                            for ((index, row) in remoteEnvironment.patches.withIndex()) {
                                val meta = row.getJSONObject("metadata"); val id = meta.getString("id")
                                val reporter = progress.forPatch(id)
                                val steps = row.getJSONObject("installPlan")
                                val progressRows = org.json.JSONObject(assets.open("environment-patches/progress-plan.json")
                                    .bufferedReader().use { it.readText() }).getJSONArray("patches").getJSONObject(index).getJSONArray("steps")
                                if (row !in pending) {
                                    for (j in 0 until progressRows.length()) {
                                        val key = progressRows.getJSONObject(j).getString("id")
                                        if (key != "catalog" || index != remoteEnvironment.patches.lastIndex) reporter.skip(key)
                                    }
                                    continue
                                }
                                val sources = meta.getJSONArray("supportedSourceVersions")
                                check((0 until sources.length()).any { sources.getString(it) == current })
                                val directory = remoteEnvironment.prepare(id, reporter)
                                var patchBegun = false
                                val beginPatch: () -> Unit = {
                                    if (!patchBegun) {
                                        remoteEnvironment.requireInstallSpace(id)
                                        ledger.begin(current, id)
                                        remoteEnvironment.patchInProgress = true
                                        patchBegun = true
                                    }
                                }
                                when (steps.getString("executor")) {
                                    "offline-initialization" -> {
                                        val modes = steps.optJSONObject("sourceModes")
                                        val mode = modes?.getString(current) ?: "initialize"
                                        val protection = if (modes != null)
                                            com.zkwz.spatialstudio.supervisor.EnvironmentPatchSource(
                                                File(directory, "payload/managed-upgrades"), current, id) else null
                                        if (mode == "initialize") {
                                            check(current == remoteEnvironment.selection.getString("baselineVersion"))
                                            check(rootfsManager.applyInitialEnvironment(reporter, beginPatch))
                                            val manifest = remoteEnvironment.payload.open("initial-apps/manifest.json").use { it.readBytes() }
                                            val applications = com.zkwz.spatialstudio.rootfs.InitialApplications(manifest) { name ->
                                                remoteEnvironment.payload.open("initial-apps/$name")
                                            }
                                            check(provisioner.ensureInitialApplications(applications, reporter, protection))
                                            reporter.begin("credentials")
                                            if (supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING) {
                                                check(launcher.prepareSessionCredentials() != com.zkwz.spatialstudio.supervisor.CredentialReadiness.UNAVAILABLE)
                                            }
                                            reporter.done("credentials")
                                        } else {
                                            check(mode == "protect-installed" && protection != null)
                                            for (j in 0 until progressRows.length()) {
                                                val key = progressRows.getJSONObject(j).getString("id")
                                                if (key !in setOf("upgrade-exclusions", "catalog")) reporter.skip(key)
                                            }
                                        }
                                        if (protection != null) {
                                            reporter.begin("upgrade-exclusions")
                                            check(provisioner.applyEnvironmentPatch(protection.directory, current, id,
                                                "upgrade-exclusions", beginPatch))
                                            reporter.done("upgrade-exclusions")
                                        }
                                    }
                                    "local-script-v1" -> {
                                        for (j in 0 until progressRows.length()) {
                                            val key = progressRows.getJSONObject(j).getString("id")
                                            if (key != "catalog") reporter.begin(key)
                                            if (key != "catalog") {
                                                check(provisioner.applyEnvironmentPatch(directory, current, id, key, beginPatch))
                                                reporter.done(key)
                                            }
                                        }
                                    }
                                    else -> error("Unsupported environment patch executor")
                                }
                                check(patchBegun) { "Patch performed no admitted operation" }
                                ledger.commit(current, id)
                                remoteEnvironment.activate(id)
                                current = id
                                remoteEnvironment.patchInProgress = false
                                if (index != remoteEnvironment.patches.lastIndex) reporter.skip("catalog")
                            }
                            ledger.requireTarget(known, remoteEnvironment.selection.getString("targetVersion"))
                        } catch (failure: Exception) { remoteEnvironment.stop(); throw failure }
                        finally { remoteEnvironment.patchInProgress = false }
                    },
                ),
                appScope = appScope,
            )


            resourceCache.bind(graph.fileAccess, settings)
            appScope.launch {
                graph.tools.rootfsInstall.snapshot.map { it.running }.distinctUntilChanged().collect { running ->
                    if (!running) resourceCache.requestAutomaticMaintenance()
                }
            }
            appScope.launch {
                capabilities.snapshot.map { it.running }.distinctUntilChanged().collect { running ->
                    if (!running) resourceCache.requestAutomaticMaintenance()
                }
            }
            hostOpenBroker = com.zkwz.spatialstudio.supervisor.HostOpenBroker(File(filesDir, "linux/runtime/host-open.sock"), open = { request ->
                when (request.application) {
                    "com.zkwz.spatialstudio.player" -> {
                        val sources = com.zkwz.spatialstudio.media.androidMediaSources(this)
                        val source = request.file?.let { guestMediaSource(it, sources) }
                        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(5000) { kotlinx.coroutines.withContext(Dispatchers.Main) {
                            if (source == null) windowHost.openMediaLibrary("SpatialStudio播放器").raw
                            else windowHost.openMediaPlayer(sources.relative(source), source.name).raw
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
            // A new installation chooses its shared resource directory before the welcome action starts transport.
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
                        credentialSession.disconnect()
                        if (codecBrokerDelegate.isInitialized()) codecBroker.close()
                    }
                }
            }

            // 7. supervisor startup recovery on the app scope (suspend)
            appScope.launch { supervisor.onAppStartRecovery() }

            // 8. ready
            StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, Events.SPATIAL_APP_READY, result = "ok")
        }
    }

    private lateinit var remoteEnvironment: RemoteEnvironment

    private fun openXkbAssetFd(): Int = try { remoteEnvironment.fileFd("xkb.tar.zst") } catch (_: Exception) {
        val cache = File(filesDir, "xkb-cache.tar.zst")
        if (cache.isFile && !java.nio.file.Files.isSymbolicLink(cache.toPath()))
            ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY).detachFd() else -1
    }

    /**
     * Reads a packaged guest test client binary (guest-bin/guest-shm-client or
     * guest-bin/guest-window-probe) for the provision step (staged into the
     * guest /usr/local/bin).
     */
    private fun readGuestBinAsset(name: String): ByteArray? {
        return try {
            assets.open("guest-bin/$name").use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Reads a packaged GPU probe binary (guest-bin/guest-vk-probe or
     * guest-bin/guest-egl-probe) for the GPU probe staging step.
     */
    private fun readGpuProbeAsset(name: String): ByteArray? {
        return try {
            assets.open("guest-bin/$name").use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    private fun readMesaAsset(): ByteArray? = try {
        remoteEnvironment.payload.open("gpu-mesa.tar.zst").use { it.readBytes() }
    } catch (_: Exception) { null }

    /**
     * Wayland → Android clipboard. Origin extra prevents the Linux window
     * from echoing the same text back (and never logs the body).
     */
    private fun applyLinuxClipboard(text: String) {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val clip = android.content.ClipData.newPlainText("linux", text)
        val extras = android.os.PersistableBundle()
        extras.putBoolean(
            com.zkwz.spatialstudio.windowhost.ClipboardBridge.ORIGIN_EXTRA,
            true,
        )
        clip.description.extras = extras
        cm.setPrimaryClip(clip)
        StructuredLog.event(
            LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
            fields = mapOf(
                "clipboard" to "set-android",
                "mime" to "text/plain",
                "bytes" to text.length.toString(),
            ),
        )
    }

    @Volatile
    var rootfsAssetStartOffset: Long = 0L
        private set

    @Volatile
    var guestBaseAssetStartOffset: Long = 0L
        private set

    @Volatile
    var guestBaseAssetBytes: Long = 0L
        private set
}
