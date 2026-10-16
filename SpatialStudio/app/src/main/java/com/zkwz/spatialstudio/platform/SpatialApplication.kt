package com.zkwz.spatialstudio.platform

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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

class SpatialApplication : Application(), SpatialWindowHostProvider {
    val imageDecoder by lazy {
        com.zkwz.spatialstudio.image.HostImageDecoder(this, HostImageDecodeService::class.java, NativeBridge::nativeImageValidate, report = { event, fields ->
            StructuredLog.event(LogLevel.INFO, Component.RUNTIME_SUPERVISOR, event, fields = fields)
        })
    }
    private var imageSocketBroker: com.zkwz.spatialstudio.image.ImageSocketBroker? = null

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

    override val windowHost: SpatialWindowHost
        get() = graph.windowHost

    override val surfaceSink: com.zkwz.spatialstudio.windowhost.LinuxSurfaceSink?
        get() = graph.compositorHost

    override val linuxSoftKeyboardOnClick: kotlinx.coroutines.flow.Flow<Boolean>
        get() = graph.settings.snapshot.filter { it.ready }
            .map { it.values.linuxSoftKeyboardOnClick }.distinctUntilChanged()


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

            // 5b. rootfs manager (atomic install/verify/provision) + recovery
            val rootfsManager = RootfsManager.create(
                paths = RootfsPaths(File(filesDir, "linux")),
                extractor = JniRootfsExtractor(),
                guestInitSource = File(applicationInfo.nativeLibraryDir, "libspatial_guestinit.so"),
                openAsset = { openRootfsAssetFd() },
                assetStartOffset = { rootfsAssetStartOffset },
                closeAssetFd = { fd -> runCatching { ParcelFileDescriptor.adoptFd(fd).close() } },
                availableBytes = {
                    val fs = StatFs(filesDir.absolutePath)
                    fs.availableBytes
                },
                openOverlayAsset = { openGuestBaseAssetFd() },
                overlayAssetStartOffset = { guestBaseAssetStartOffset },
                overlayBytes = { guestBaseAssetBytes },
                prepareSharedFonts = com.zkwz.spatialstudio.rootfs.SharedFontProvisioner { name ->
                    assets.open("shared-fonts/$name")
                }::ensureInstalled,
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
                    assets.open("appcenter/catalog-public.der").use { it.readBytes() },
                    assets.open("appcenter/repository.asc").use { it.readBytes() },
                    File(filesDir,"appcenter/high-water.json"),
                )
            } else null
            val settings = com.zkwz.spatialstudio.settings.SettingsRepository(
                com.zkwz.spatialstudio.settings.AtomicSettingsStorage(File(filesDir, "settings-v1.json")),
                appScope,
                report = { reason -> StructuredLog.event(
                    LogLevel.WARN, Component.APP_SHELL, Events.SETTINGS_STATE,
                    result = "error", fields = mapOf("reason" to reason),
                ) },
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
                projectListing = {
                    val components = projectRepository?.applications.orEmpty().map { app ->
                        val profile = app.profile
                        com.zkwz.spatialstudio.catalog.StoreComponent(
                            componentId = app.appId, origin = "spatial-testing", metadataVersion = "1", type = "desktop-application",
                            names = com.zkwz.spatialstudio.catalog.LocalizedText(mapOf("" to app.name)),
                            summaries = com.zkwz.spatialstudio.catalog.LocalizedText.EMPTY,
                            descriptionHtml = com.zkwz.spatialstudio.catalog.LocalizedText.EMPTY,
                            categories = profile.categories,
                            keywordsByLang = emptyMap(), iconRefs = emptyList(),
                            packageNames = setOf(app.packageName), launchableDesktopIds = setOf(app.desktopId),
                            homepage = profile.homepage,
                            license = profile.license,
                        )
                    }
                    com.zkwz.spatialstudio.catalog.ProjectListing(components,
                        if (projectRepository != null) projectRepository.error else "本构建未配置项目应用中心", projectRepository?.releaseId.orEmpty())
                },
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
            val provisioner = com.zkwz.spatialstudio.supervisor.GuestProvisioner(
                supervisor = supervisor,
                rootfsDir = {
                    RootfsPaths(File(filesDir, "linux"))
                        .rootfsDir(rootfsManager.installedVersion())
                },
                readTestClient = { name -> readGuestBinAsset(name) },
                readGpuProbe = { name -> readGpuProbeAsset(name) },
                readMesaAsset = { readMesaAsset() },
                prepareApplicationDefaults = rootfsManager::ensureApplicationDefaults,
            )
            val fontConfiguration = com.zkwz.spatialstudio.supervisor.GuestFontConfiguration()
            val guestLocale = com.zkwz.spatialstudio.supervisor.GuestLocaleConfiguration.create(supervisor,
                rootfs = { RootfsPaths(File(filesDir, "linux")).rootfsDir(rootfsManager.installedVersion()) },
                systemLocale = { resources.configuration.locales[0] },
                onFallback = { StructuredLog.event(LogLevel.WARN, Component.APP_SHELL,
                    Events.SETTINGS_STATE, result = "degraded", fields = mapOf("reason" to "guest_locale_unavailable")) },
            )
            val launcher = com.zkwz.spatialstudio.supervisor.GuestAppLauncher(supervisor,
                languageEnvironment = guestLocale::environment,
                codecEnvironment = { codecBroker.environment() }) {
                fontConfiguration.environment(settings.preferences().linuxFontSize)
            }
            WindowNameController(windowHost, catalog, launcher, supervisor).start(appScope)
            val packageClient = com.zkwz.spatialstudio.pkgman.PackageClient {
                File(filesDir, "linux/runtime/package.sock")
            }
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
                    installRootfs = {
                        val manifest = try {
                            assets.open("rootfs/rootfs-manifest.json").bufferedReader().use {
                                com.zkwz.spatialstudio.rootfs.RootfsManifest.parse(it.readText())
                            }
                        } catch (e: Exception) {
                            StructuredLog.event(LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                                result = "error", errorCode = com.zkwz.spatialstudio.runtime.api.ErrorCode.ROOTFS_MANIFEST_INVALID,
                                fields = mapOf("reason" to "manifest_unavailable"))
                            throw e
                        }
                        rootfsManager.install(manifest, force = true)
                    },
                    refreshAfterInstall = { catalog.refreshAfterRootfsChange() },
                ),
                appScope = appScope,
            )


            // 6. PICO spatial app entry (SpatialApp.initialize + DSL scope)
            launch { mainApp(this, graph) }

            appScope.launch {
                supervisor.state.collect { state ->
                    if (state != com.zkwz.spatialstudio.supervisor.SessionState.RUNNING &&
                        state != com.zkwz.spatialstudio.supervisor.SessionState.STARTING && codecBrokerDelegate.isInitialized()) {
                        codecBroker.close()
                    }
                }
            }

            // 7. supervisor startup recovery on the app scope (suspend)
            appScope.launch { supervisor.onAppStartRecovery() }

            // 8. ready
            StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, Events.SPATIAL_APP_READY, result = "ok")
        }
    }

    /**
     * Opens the packaged rootfs zstd asset and returns a detached fd
     * (ownership moves to the caller; close via closeAssetFd).
     * Returns -1 when the asset was not bundled (asset-less dev builds).
     */
    private fun openRootfsAssetFd(): Int {
        return try {
            val names = assets.list("rootfs") ?: return -1
            val zstName = names.firstOrNull { it.endsWith(".tar.zst") } ?: return -1
            val pfd = assets.openFd("rootfs/$zstName")
            rootfsAssetStartOffset = pfd.startOffset
            val fd = pfd.parcelFileDescriptor.detachFd()
            pfd.close() // detached: wrapper close is a no-op on the fd
            fd
        } catch (e: Exception) {
            -1
        }
    }

    /**
     * Streams the packaged xkb asset (xkb.tar.zst) into a cache file and
     * returns a detached fd over that file. The raw APK fd is unreliable for
     * assets (offset semantics differ across Android releases); the one-time
     * copy is 365 KB.
     */
    private fun openXkbAssetFd(): Int {
        return try {
            val cache = File(filesDir, "xkb-cache.tar.zst")
            assets.open("xkb.tar.zst").use { input ->
                cache.outputStream().use { out -> input.copyTo(out) }
            }
            ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY)
                .detachFd()
        } catch (e: Exception) {
            -1
        }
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

    /**
     * Reads the packaged Mesa prefix (mesa-asset/gpu-mesa.tar.zst) for the
     * GPU provision step (staged into the guest /opt and extracted there).
     */
    private fun readMesaAsset(): ByteArray? {
        return try {
            assets.open("gpu-mesa.tar.zst").use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Opens the packaged guest-base overlay (foot/yay/fonts/base-devel).
     * Returns -1 when the asset was not bundled.
     */
    private fun openGuestBaseAssetFd(): Int {
        return try {
            val pfd = assets.openFd("guest-base.tar.zst")
            guestBaseAssetStartOffset = pfd.startOffset
            guestBaseAssetBytes = pfd.length.coerceAtLeast(0L)
            val fd = pfd.parcelFileDescriptor.detachFd()
            pfd.close()
            fd
        } catch (e: Exception) {
            -1
        }
    }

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
