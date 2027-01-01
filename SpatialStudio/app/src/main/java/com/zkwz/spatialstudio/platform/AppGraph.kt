package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.catalog.CatalogStore
import com.zkwz.spatialstudio.benchmark.BenchmarkKitDeployer
import com.zkwz.spatialstudio.content.store.StoreController
import com.zkwz.spatialstudio.pkgman.PackageClient
import com.zkwz.spatialstudio.compositor.CompositorHost
import com.zkwz.spatialstudio.compositor.XkbManager
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.media.MediaLibrary

/**
 * Composition root: the single graph of process-owned services. Constructed in
 * `SpatialApplication.onCreate`; every consumer receives it by parameter (or
 * resolves it through the application for Activities/receivers).
 */
class AppGraph(
    val windowHost: SpatialWindowHost,
    val rootfsManager: RootfsManager,
    val supervisor: RuntimeSupervisor,
    val compositorHost: CompositorHost,
    val xkbManager: XkbManager,
    val provisioner: GuestProvisioner,
    val launcher: GuestAppLauncher,
    val catalog: CatalogStore,
    val packageClient: PackageClient,
    val storeController: StoreController,
    val installedWineVersion: kotlinx.coroutines.flow.Flow<Result<String?>>,
    val wineUpdate: WineUpdate,
    val storeDirectoryUpdate: com.zkwz.spatialstudio.content.store.StoreDirectoryUpdate,
    val benchmarkKitDeployer: BenchmarkKitDeployer,
    val mediaLibrary: MediaLibrary,
    val tools: com.zkwz.spatialstudio.content.tools.RuntimeTools,
    val settings: com.zkwz.spatialstudio.settings.SettingsRepository,
    val fileAccess: com.zkwz.spatialstudio.storage.FileAccessController,
    val microphone: MicrophoneAccess,
    val resourceCache: com.zkwz.spatialstudio.resourcecache.ResourceCacheController,
    val recentApps: com.zkwz.spatialstudio.content.onboarding.RecentAppsStore,
    val recentFiles: com.zkwz.spatialstudio.content.onboarding.RecentFilesStore,
    val onboarding: com.zkwz.spatialstudio.content.onboarding.OnboardingStore,
    /** App-lifetime scope for UI-triggered long tasks (provision/launch):
     *  survives navigation and composition disposal (Compose
     *  rememberCoroutineScope 会在页面离开组合时取消——release 验收实测
     *  "rememberCoroutineScope left the composition" 打断 GPU provision)。 */
    val appScope: kotlinx.coroutines.CoroutineScope,
) {
    internal val appImages get() = storeController.appImages
    internal val backgroundApps = com.zkwz.spatialstudio.windowhost.BackgroundApps(
        com.zkwz.spatialstudio.supervisor.GuestStatusNotifier(supervisor, appScope), windowHost.registry,
    )
    internal val shortcutInstaller = ShortcutInstaller(this)
    internal val shortcutOpens = ShortcutOpens(this)
}
