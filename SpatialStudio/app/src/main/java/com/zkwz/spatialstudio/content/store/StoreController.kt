package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.content.tools.SessionStopWorkflow
import com.zkwz.spatialstudio.content.tools.SessionStopResult
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowState
import com.zkwz.spatialstudio.catalog.AppSource
import com.zkwz.spatialstudio.catalog.CatalogStore
import com.zkwz.spatialstudio.catalog.ChromiumLaunch
import com.zkwz.spatialstudio.catalog.IconKind
import com.zkwz.spatialstudio.catalog.IconPath
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.compositor.CompositorHost
import com.zkwz.spatialstudio.pkgman.PackageClient
import com.zkwz.spatialstudio.pkgman.PkgEvent
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import java.io.File
import com.zkwz.spatialstudio.supervisor.SessionState
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StoreTxState(
    val kind: Kind = Kind.NONE,
    val item: StoreItemSnapshot? = null,
    val plan: PkgPlan? = null,
    val phase: String = "Idle",
    val event: PkgEvent? = null,
    val message: String = "",
    val error: String? = null,
    val deferredCancel: Boolean = false,
    val cancelRequested: Boolean = false,
    val reindexFailed: Boolean = false,
    val dataCleanupAttempted: Boolean = false,
    val dataCleanupFailed: Boolean = false,
    val checkingRecovery: Boolean = false,
    internal val commitSubmitted: Boolean = false,
    internal val requestToken: Long = 0,
) {
    val inFlight: Boolean
        get() = kind != Kind.NONE && phase !in TERMINAL_PHASES
    val canCancel: Boolean
        get() = inFlight && !cancelRequested && phase in setOf(
            "Planning",
            "Resolving",
            "ReadyToCommit",
            "Downloading",
            "Verifying",
            "Committing",
            "PostProcessing",
        )

    enum class Kind { NONE, INSTALL, REMOVE, REMOVE_DATA, RESET, SYSUPGRADE;
        val removesPackage: Boolean get() = this == REMOVE || this == REMOVE_DATA
    }

    companion object {
        val TERMINAL_PHASES = setOf("Idle", "Completed", "Failed", "Cancelled")
        val EMPTY = StoreTxState()
    }
}

/**
 * Store actions live on the app-lifetime scope so page switches cannot cancel
 * a package transaction or GPU provision. Compose never owns this object.
 */
class StoreController(
    private val catalog: CatalogStore,
    private val packages: PackageClient,
    private val launcher: GuestAppLauncher,
    private val provisioner: GuestProvisioner,
    private val supervisor: RuntimeSupervisor,
    private val compositor: CompositorHost,
    private val windowHost: SpatialWindowHost,
    private val rootfs: RootfsManager,
    private val scope: CoroutineScope,
    val iconDecoder: StoreIconDecoder,
    private val projectRepository: com.zkwz.spatialstudio.pkgman.ProjectRepository? = null,
    private val settingsSaved: suspend () -> Boolean = { true },
    private val homeDirectory: File? = null,
    private val recentApps: com.zkwz.spatialstudio.content.onboarding.RecentAppsStore? = null,
    private val defaultFileAssociation: suspend (String) -> String? = { null },
) {
    private val transactions = StoreTransactions(
        scope = scope,
        ready = ::ensurePackageReady,
        commit = packages::commit,
        beforeCommit = { plan ->
            if (tx.value.kind.removesPackage) {
                if (tx.value.kind == StoreTxState.Kind.REMOVE_DATA) {
                    val item = checkNotNull(tx.value.item)
                    val policy = checkNotNull(catalog.applicationDataPolicy(item))
                    check(plan.removes.any { it.name == policy.packageName && it.version == item.version })
                    withContext(Dispatchers.IO) { requireDataStopped(policy) }
                }
            } else {
                val repository = checkNotNull(projectRepository)
                withContext(Dispatchers.IO) {
                    val use = checkNotNull(rootfs.tryAcquireUse())
                    use.use { repository.validatePreparedPlan(checkNotNull(rootfs.liveRootfsDir()), plan) { tx.value.cancelRequested } }
                }
            }
        },
        afterDataCommit = { state ->
            val item = checkNotNull(state.item)
            clearApplicationData(item)
        },
        cancel = packages::cancel,
        snapshot = packages::getTx,
        afterCommit = {
            // Refresh wrappers and retire legacy sandbox shims after package changes.
            check(provisioner.ensureProvisioned())
            check(launcher.ensurePackageService())
            withContext(Dispatchers.IO) { catalog.refresh() }
        },
    )
    val tx: StateFlow<StoreTxState> = transactions.tx
    // Browsing preference lasts for this Application instance and is never persisted or saved in an Activity.
    private val installedOnlyState = MutableStateFlow(false)
    val installedOnly: StateFlow<Boolean> = installedOnlyState.asStateFlow()
    fun setInstalledOnly(value: Boolean) { installedOnlyState.value = value }

    val applicationData = ApplicationDataConfirmation { request ->
        if (request.action == ApplicationDataAction.REMOVE_DATA) requestRemove(request.item, clearData = true)
        else transactions.reset(request.item) { clearApplicationData(request.item) }
    }

    fun dataPolicy(item: StoreItemSnapshot) = catalog.applicationDataPolicy(item)

    fun requestDataAction(item: StoreItemSnapshot, action: ApplicationDataAction) {
        if (tx.value.inFlight || dataPolicy(item) == null) return
        applicationData.request(item, action)
    }

    private fun requireDataStopped(policy: com.zkwz.spatialstudio.catalog.ApplicationDataPolicy) {
        val appIds = catalog.windowApplications.value.filter { it.packageName == policy.packageName }.map { it.appId }.toSet()
        check(startingApps.value.none { it in policy.desktopIds })
        check(windowHost.registry.windows.value.values.none {
            it.state != WindowState.CLOSED && it.appId in appIds
        }) { "Application windows must be closed" }
        com.zkwz.spatialstudio.rootfs.ApplicationDataProcesses().requireStopped(
            checkNotNull(rootfs.liveRootfsDir()), policy.processPaths)
    }

    private suspend fun clearApplicationData(item: StoreItemSnapshot) = withContext(Dispatchers.IO) {
        val policy = checkNotNull(dataPolicy(item))
        val use = checkNotNull(rootfs.tryAcquireUse())
        use.use {
            if (tx.value.kind == StoreTxState.Kind.RESET) {
                catalog.refresh()
                val actual = catalog.store.value.installed.single { it.desktopId == item.desktopId }
                check(actual.version == item.version && dataPolicy(actual) == policy)
            }
            requireDataStopped(policy)
            com.zkwz.spatialstudio.rootfs.ApplicationDataCleaner(checkNotNull(homeDirectory)).clear(policy.homePaths)
        }
    }
    val applicationRestart = com.zkwz.spatialstudio.content.tools.ApplicationRestartWorkflow(scope, restart = {
        if (!settingsSaved()) {
            com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.SETTINGS_NOT_SAVED
        } else transactions.withMaintenance {
            var permit = 0L
            val stopped = supervisor.stopSession(
                finish = { confirmed -> compositor.finishSessionStop(permit, confirmed) },
            ) {
                // This path is entered only by the fresh "all work saved" confirmation.
                permit = compositor.beginSessionStop(discardWindows = true)
                permit > 0
            }
            when {
                !stopped -> com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.STOP_UNCONFIRMED
                windowHost.restartLauncher() -> com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.RESTARTED
                else -> com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.REOPEN_FAILED
            }
        } ?: com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.BUSY
    }, report = { request, result ->
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
            com.zkwz.spatialstudio.diagnostics.Component.APP_SHELL,
            com.zkwz.spatialstudio.diagnostics.Events.APP_RESTART,
            result = when (result) {
                null -> "started"
                com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.RESTARTED -> "ok"
                else -> "error"
            },
            fields = mapOf("request" to request.toString(), "outcome" to (result?.name ?: "pending")),
        )
    })
    val sessionStop = SessionStopWorkflow(
        scope = scope,
        windows = {
            windowHost.registry.windows.value.values.filter {
                it.contentSource == WindowContentSource.LINUX && it.state != WindowState.CLOSED
            }.map { it.windowId }
        },
        requestClose = { withContext(Dispatchers.Main.immediate) { compositor.requestApplicationClose(it) } },
        stop = { canStop ->
            transactions.withMaintenance {
                var windowResult: SessionStopResult? = null
                var permit = 0L
                val stopped = supervisor.stopSession(
                    finish = { confirmed -> compositor.finishSessionStop(permit, confirmed) },
                ) {
                    // Assign before any cancellable dispatcher handoff, so finally owns cleanup.
                    permit = compositor.beginSessionStop()
                    windowResult = when {
                        permit < 0 -> SessionStopResult.WINDOWS_OPEN
                        permit == 0L -> SessionStopResult.WINDOW_STATE_UNKNOWN
                        // Drain earlier posted window lifecycle callbacks before checking Host state.
                        compositor.confirmHostWindowsClosed(canStop) -> null
                        else -> SessionStopResult.WINDOWS_OPEN
                    }
                    windowResult == null
                }
                when {
                    windowResult != null -> windowResult!!
                    stopped -> SessionStopResult.STOPPED
                    else -> SessionStopResult.UNCONFIRMED
                }
            } ?: SessionStopResult.PACKAGE_BUSY
        },
    )
    private val launches = StoreLaunches(scope)
    val launchFeedback = launches.feedback
    val startingApps = launches.starting
    fun dismissLaunchFeedback(request: Long) = launches.dismiss(request)

    fun showWindow(windowId: com.zkwz.spatialstudio.runtime.api.WindowId): Boolean {
        val requested = windowHost.restoreWindow(windowId)
        if (!requested) launches.notify("无法显示窗口，请稍后重试")
        return requested
    }

    fun refreshCatalog() { scope.launch { runCatching { refreshCatalogNow() } } }

    suspend fun refreshCatalogNow() = withContext(Dispatchers.IO) {
        catalog.refresh()
    }

    fun open(item: StoreItemSnapshot): Deferred<StoreLaunchResult> =
        submitLaunch(item.desktopId) { openSuspend(item) }

    /** Opens a user-visible path through the guest's default handler; used by Home recents. */
    fun openGuestPath(guestPath: String, desktopId: String? = null): Deferred<StoreLaunchResult> =
        submitLaunch("path:$guestPath") {
            prepareAndLaunch(builtin = false) {
                // Use the same MIME/desktop resolver as Thunar. xdg-open's generic
                // fallback can launch a browser when its external file probe fails.
                val resolvedId = desktopId ?: defaultFileAssociation(guestPath)
                val desktop = resolvedId?.let { id -> withContext(Dispatchers.IO) { catalog.fileApplications(force = true).singleOrNull { it.desktopId == id } } }
                require(desktopId == null || desktop != null) { "selected application is no longer installed" }
                val configured = desktop?.launchEntry
                if (configured != null) {
                    launcher.launchAppResult(ChromiumLaunch.adjust(checkNotNull(desktop).commandForFile(guestPath), rootfs.liveRootfsDir()), configured.env,
                        com.zkwz.spatialstudio.supervisor.GuestApplicationName(configured.appId, configured.name, configured.terminal))
                } else {
                    val argv = if (desktop == null) listOf("/usr/bin/gio", "open", "--", guestPath)
                        else desktop.commandForFile(guestPath)
                    launcher.launchAppResult(argv)
                }
            }
        }

    suspend fun fileAssociation(path: String, service: com.zkwz.spatialstudio.supervisor.GuestFileAssociations, desktopId: String? = null): com.zkwz.spatialstudio.supervisor.GuestFileAssociation? =
        supervisor.withRuntimeUse {
            compositor.start()
            if (supervisor.state.value != SessionState.RUNNING && !supervisor.startSession() && supervisor.state.value != SessionState.RUNNING) return@withRuntimeUse emptyList<com.zkwz.spatialstudio.supervisor.GuestFileAssociation>()
            if (desktopId != null && withContext(Dispatchers.IO) { catalog.fileApplications(force = true).none { it.desktopId == desktopId } }) return@withRuntimeUse emptyList()
            listOfNotNull(service.resolve(path, desktopId, prepare = provisioner::ensureProvisioned))
        }?.firstOrNull()

    fun requestInstall(item: StoreItemSnapshot) {
        if (item.action != StoreAction.INSTALL) return
        if (com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.none { it.appId == item.appId && it.desktopId == item.desktopId && item.packageNames == setOf(it.packageName) }) {
            transactions.reject(StoreTxState.Kind.INSTALL,item,"应用不在当前项目分发目录中")
            return
        }
        startPlan(StoreTxState.Kind.INSTALL, item) {
            val profile = com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.single { it.desktopId == item.desktopId }
            val names = com.zkwz.spatialstudio.pkgman.CandidateProfiles.installationPackages(profile)
            if (names.isEmpty()) {
                PkgResult.Err(
                    com.zkwz.spatialstudio.runtime.api.ErrorCode.PKG_COMMIT_FAILED,
                    "没有关联包名",
                )
            } else {
                packages.planInstall(names)
            }
        }
    }

    fun requestRemove(item: StoreItemSnapshot, clearData: Boolean = false) {
        if (clearData && dataPolicy(item) == null) return
        if (windowHost.registry.windows.value.values.any { it.appId == item.appId && it.state != WindowState.CLOSED }) {
            transactions.reject(StoreTxState.Kind.REMOVE,item,"请先关闭该应用的所有窗口")
            return
        }
        if (item.source == com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN || item.packageNames.any { it in PROTECTED_PACKAGES }) {
            transactions.reject(StoreTxState.Kind.REMOVE, item, "系统组件不能卸载")
            return
        }
        val names = item.packageNames.toList()
        if (names.isEmpty()) {
            transactions.reject(StoreTxState.Kind.REMOVE, item, "没有关联包名")
            return
        }
        startPlan(if (clearData) StoreTxState.Kind.REMOVE_DATA else StoreTxState.Kind.REMOVE, item) { packages.planRemove(names) }
    }

    fun cancelOrDismiss() = transactions.cancelOrDismiss()
    fun dismiss() = transactions.dismiss()
    fun retryReindex() = transactions.retryReindex()
    fun checkTransaction() = transactions.checkTransaction()

    fun resolveIconFile(item: StoreItemSnapshot): File? {
        catalog.resolveDesktopIcon(item)?.let { return it }
        val root = rootfs.liveRootfsDir() ?: return null
        val metadata = File(root, "usr/share/swcatalog").toPath()
        val cached = item.iconRefs.filter { it.kind == IconKind.CACHED }
        val preferred = cached.maxByOrNull { it.width } ?: return null
        val path = IconPath.resolvePreferred(metadata, preferred.origin, preferred.fileName)
            ?: IconPath.resolve(
                metadata,
                preferred.origin,
                preferred.width,
                preferred.height,
                preferred.fileName,
            )
        return path?.toFile()
    }

    fun iconCacheKey(item: StoreItemSnapshot, file: File): String =
        "${item.generation.metadataHash}:${item.id}:${file.name}:${file.length()}:${file.lastModified()}"

    private fun startPlan(
        kind: StoreTxState.Kind,
        item: StoreItemSnapshot?,
        op: suspend () -> PkgResult<PkgPlan>,
    ) {
        transactions.plan(kind, item, op)
    }

    private fun submitLaunch(key: String, operation: suspend () -> StoreLaunchResult): Deferred<StoreLaunchResult> {
        if (applicationRestart.snapshot.value.running ||
            tx.value.inFlight && tx.value.kind in setOf(StoreTxState.Kind.REMOVE_DATA, StoreTxState.Kind.RESET)) {
            return kotlinx.coroutines.CompletableDeferred(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.MAINTENANCE))
        }
        val use = supervisor.tryAcquireRuntimeUse()
        return launches.submit(key = key, lease = use) {
            if (use == null) StoreLaunchResult.Rejected(StoreLaunchResult.Reason.MAINTENANCE)
            else operation()
        }
    }

    fun openTerminal(): Deferred<StoreLaunchResult> = submitLaunch("spatialdesktop-terminal.desktop") {
        prepareAndLaunch(true, launcher::launchTerminalResult)
    }

    private suspend fun openSuspend(item: StoreItemSnapshot): StoreLaunchResult {
        val entry = withContext(Dispatchers.IO) { catalog.resolveInstalledLauncher(item) }
            ?: return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.ENTRY)
        if (entry.source == AppSource.BUILTIN && entry.backend == com.zkwz.spatialstudio.catalog.BackendPolicy.HOST_FILES) {
            val result = withContext(Dispatchers.Main) { StoreLaunchResult.HostWindow(windowHost.openFileManager(title = entry.name)) }
            recentApps?.record(item.desktopId)
            return result
        }
        if (entry.source == AppSource.BUILTIN && entry.backend == com.zkwz.spatialstudio.catalog.BackendPolicy.HOST_MEDIA) {
            val result = withContext(Dispatchers.Main) { StoreLaunchResult.HostWindow(windowHost.openMediaLibrary(entry.name)) }
            recentApps?.record(item.desktopId)
            return result
        }
        val builtin = entry.source == AppSource.BUILTIN
        val result = prepareAndLaunch(builtin) {
            if (builtin) launcher.launchTerminalResult()
            else launcher.launchAppResult(ChromiumLaunch.adjust(entry.argv, rootfs.liveRootfsDir()), entry.env,
                com.zkwz.spatialstudio.supervisor.GuestApplicationName(entry.appId, entry.name, entry.terminal))
        }
        if (result is StoreLaunchResult.Command &&
            result.outcome !is LaunchOutcome.Failed && result.outcome !is LaunchOutcome.NotRunning) {
            recentApps?.record(item.desktopId)
        }
        return result
    }

    private suspend fun prepareAndLaunch(
        builtin: Boolean, launch: suspend () -> LaunchOutcome,
    ): StoreLaunchResult {
        val result = prepareStoreLaunch(
            builtin = builtin,
            session = {
                compositor.start()
                supervisor.state.value == SessionState.RUNNING || supervisor.startSession() ||
                    supervisor.state.value == SessionState.RUNNING
            },
            provision = provisioner::ensureProvisioned,
            keyring = provisioner::ensureKeyringReady,
            gpu = { provisioner.isGpuReady() || (prepareProjectRepository() && provisioner.ensureGpuProvisioned()) },
            launch = launch,
        )
        // A delayed background task must not resurrect a session stopped after terminal launch.
        if (builtin && result is StoreLaunchResult.Command) scope.launch {
            supervisor.withRuntimeUse {
                if (supervisor.state.value == SessionState.RUNNING && projectRepository != null &&
                    java.io.File(rootfs.liveRootfsDir(),"etc/spatialdesktop/appcenter-source").isFile) provisioner.ensureGpuProvisioned()
            }
        }
        return result
    }

    private suspend fun ensurePackageReady(): Boolean {
        compositor.start()
        if (supervisor.state.value != SessionState.RUNNING && !supervisor.startSession() &&
            supervisor.state.value != SessionState.RUNNING) return false
        if (!provisioner.ensureProvisioned()) return false
        if (!provisioner.ensureKeyringReady()) return false
        if (!tx.value.kind.removesPackage && !prepareProjectRepository()) return false
        return launcher.ensurePackageService()
    }

    private suspend fun prepareProjectRepository(): Boolean {
        val repository = projectRepository ?: throw StorePreparationException("服务连接失败，请检查网络连接后重试")
        val prepared = withContext(Dispatchers.IO) {
            val use = rootfs.tryAcquireUse() ?: return@withContext false
            val profile = tx.value.item?.takeIf { tx.value.kind == StoreTxState.Kind.INSTALL }?.let { item ->
                com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.single { it.desktopId == item.desktopId }
            }
            use.use { rootfs.liveRootfsDir()?.let { repository.prepare(it, profile?.appId, profile?.version, cancelled = { tx.value.cancelRequested }, progress = transactions::preparationProgress) } ?: false }
        }
        if (!prepared) throw StorePreparationException(repository.error ?: "安装包下载或校验失败")
        return provisioner.ensureProjectRepository(repository.guestRepository,repository.repositoryKey,repository.fingerprint)
    }

    companion object {
        val PROTECTED_PACKAGES = setOf(
            com.zkwz.spatialstudio.pkgman.CandidateProfiles.entryPolicyPackage,
            "spatialstudio-files",
            "pacman",
            "glibc",
            "filesystem",
            "bash",
            "archlinux-keyring",
            "archlinuxarm-keyring",
            "archlinux-appstream-data",
            "foot",
            "foot-terminfo",
        )

        fun planSummary(plan: PkgPlan): String {
            val download = if (plan.unknownSizes || plan.downloadBytes <= 0L) {
                "下载量未知"
            } else {
                "下载 ${plan.downloadBytes / (1024 * 1024)} MiB"
            }
            val install = if (plan.unknownSizes || plan.installBytes <= 0L) {
                "安装体积未知"
            } else {
                "安装 ${plan.installBytes / (1024 * 1024)} MiB"
            }
            return "新增 ${plan.adds.size} · 升级 ${plan.upgrades.size} · 删除 ${plan.removes.size} · $download · $install"
        }

        fun eventLabel(event: PkgEvent, kind: StoreTxState.Kind = StoreTxState.Kind.INSTALL): String {
            val pkg = event.packageName
            val phase = when (event.phase) {
                "Downloading" -> "正在下载"
                "Verifying" -> "正在校验"
                "Committing" -> if (kind.removesPackage) "正在卸载" else "正在安装"
                "Reindexing" -> "正在重建目录"
                else -> event.phase.ifEmpty { "处理中" }
            }
            val pct = event.percent?.let { " · $it%" }.orEmpty()
            return if (pkg.isBlank()) "$phase$pct" else "$phase $pkg$pct"
        }
    }
}
