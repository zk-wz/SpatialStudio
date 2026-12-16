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
import java.util.concurrent.ConcurrentHashMap
import com.zkwz.spatialstudio.supervisor.SessionState
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class LockRepairFailure { IN_USE, INSPECTION_UNAVAILABLE, LOCK_CHANGED, PERMISSION_DENIED, SERVICE_UNAVAILABLE, RECOVERY_REQUIRED, IO_ERROR }
enum class StoreRetryAction { NONE, RETRY, RECONNECT, REPLAN, REDOWNLOAD }

internal data class ChildProcessLimitReminder(val desktopId: String, val appName: String)

private const val CHILD_PROCESS_LIMIT_QUERY_TIMEOUT_MS = 250L

data class StoreTxState(
    val kind: Kind = Kind.NONE,
    val item: StoreItemSnapshot? = null,
    val plan: PkgPlan? = null,
    val phase: String = "Idle",
    val event: PkgEvent? = null,
    val message: String = "",
    val error: String? = null,
    internal val downloadingArchive: Boolean = false,
    val deferredCancel: Boolean = false,
    val cancelRequested: Boolean = false,
    val reindexFailed: Boolean = false,
    val checkingRecovery: Boolean = false,
    internal val commitSubmitted: Boolean = false,
    internal val requestToken: Long = 0,
    val lockRepairFailure: LockRepairFailure? = null,
    val retryAction: StoreRetryAction = StoreRetryAction.NONE,
    val failureDetail: String? = null,
    internal val failureCode: com.zkwz.spatialstudio.runtime.api.ErrorCode? = null,
    internal val repairAttempted: Boolean = false,
    internal val repairFiles: Boolean = false,
) {
    val inFlight: Boolean
        get() = kind != Kind.NONE && phase !in TERMINAL_PHASES
    internal val canCancelDownload: Boolean
        get() = kind == Kind.INSTALL && phase == "Planning" && downloadingArchive && !cancelRequested
    internal val canRetryPlanRelease: Boolean
        get() = phase == "ReadyToCommit" && error != null && !cancelRequested
    internal val canCancel: Boolean
        get() = inFlight && !cancelRequested && phase in setOf(
            "Planning",
            "Resolving",
            "ReadyToCommit",
            "Downloading",
            "Verifying",
            "LoadingPackages",
            "PreparingInstall",
            "Committing",
            "PostProcessing",
        )

    enum class Kind { NONE, INSTALL, REMOVE, SYSUPGRADE;
        val removesPackage: Boolean get() = this == REMOVE
    }

    companion object {
        val TERMINAL_PHASES = setOf("Idle", "Completed", "Failed", "Cancelled", "LockRepaired")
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
    private val onApplicationRestarted: () -> Unit = {},
    private val homeDirectory: File? = null,
    private val recentApps: com.zkwz.spatialstudio.content.onboarding.RecentAppsStore? = null,
    private val defaultFileAssociation: suspend (String) -> String? = { null },
    val additionalCapabilities: com.zkwz.spatialstudio.content.tools.AdditionalCapabilityWorkflow? = null,
    private val childProcessLimitingEnabled: () -> Boolean = { false },
) {
    private val checkedChildProcessLimitApps = ConcurrentHashMap.newKeySet<String>()
    private val childProcessLimitReminderState = MutableStateFlow<List<ChildProcessLimitReminder>>(emptyList())
    internal val childProcessLimitReminders = childProcessLimitReminderState.asStateFlow()

    internal fun dismissChildProcessLimitReminder(desktopId: String) {
        childProcessLimitReminderState.update { notices -> notices.filterNot { it.desktopId == desktopId } }
    }

    private fun checkChildProcessLimitFor(item: StoreItemSnapshot) {
        if (!item.resourceIntensive || !checkedChildProcessLimitApps.add(item.desktopId)) return
        scope.launch {
            // A slow system call must not hold the timeout scope or the application launch open.
            val query = scope.async(Dispatchers.IO) { childProcessLimitingEnabled() }
            val limiting = try {
                withTimeoutOrNull(CHILD_PROCESS_LIMIT_QUERY_TIMEOUT_MS) { query.await() }
            } finally {
                query.cancel()
            }
            if (limiting == true) {
                childProcessLimitReminderState.update { it + ChildProcessLimitReminder(item.desktopId, item.name) }
            }
        }
    }

    private val transactions = StoreTransactions(
        scope = scope,
        ready = ::ensurePackageReady,
        commit = packages::commit,
        commitRepair = packages::commitRepair,
        beforeCommit = { plan ->
            if (!tx.value.kind.removesPackage) {
                val repository = checkNotNull(projectRepository)
                withContext(Dispatchers.IO) {
                    val use = checkNotNull(rootfs.tryAcquireUse())
                    use.use { repository.validatePreparedPlan(checkNotNull(rootfs.liveRootfsDir()), plan) { tx.value.cancelRequested } }
                }
            }
        },
        interruptDownload = {
            scope.launch(Dispatchers.IO) { projectRepository?.interruptCancelledDownload() }
        },
        cancel = packages::cancel,
        snapshot = packages::getTx,
        repairLock = packages::repairLock,
        repairInstall = packages::repairInstall,
        recovery = packages::recoveryState,
        retryPostprocessing = packages::retryPostprocessing,
        clearFailedDownload = { item -> withContext(Dispatchers.IO) {
            val use = checkNotNull(rootfs.tryAcquireUse())
            use.use { checkNotNull(projectRepository).discardFailedDownload(checkNotNull(rootfs.liveRootfsDir()), item?.appId) }
        } },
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
                windowHost.restartLauncher() -> {
                    onApplicationRestarted()
                    com.zkwz.spatialstudio.content.tools.ApplicationRestartResult.RESTARTED
                }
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
    val wineRecovery = launches.wineRecovery
    fun confirmWineRecovery(request: Long) = launches.confirmWineRecovery(request)
    fun dismissWineRecovery(request: Long) = launches.dismissWineRecovery(request)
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
        submitLaunch(item.desktopId, item.launchNotice) { _, reinitialize -> openSuspend(item, reinitialize) }

    /** Opens a user-visible path through the guest's default handler; used by Home recents. */
    fun openGuestPath(guestPath: String, desktopId: String? = null): Deferred<StoreLaunchResult> =
        submitLaunch("path:$guestPath") { showNotice, reinitialize ->
            prepareAndLaunch(builtin = false) {
                // Use the same MIME/desktop resolver as Thunar. xdg-open's generic
                // fallback can launch a browser when its external file probe fails.
                val resolvedId = desktopId ?: defaultFileAssociation(guestPath)
                val desktop = resolvedId?.let { id -> withContext(Dispatchers.IO) { catalog.fileApplications(force = true).singleOrNull { it.desktopId == id } } }
                require(desktopId == null || desktop != null) { "selected application is no longer installed" }
                val configured = desktop?.launchEntry
                if (configured != null) {
                    catalog.store.value.installed.singleOrNull {
                        it.desktopId == configured.desktopId && configured.packageName in it.packageNames
                    }?.let { application ->
                        showNotice(application.launchNotice)
                        checkChildProcessLimitFor(application)
                    }
                    launcher.launchAppResult(ChromiumLaunch.adjust(checkNotNull(desktop).commandForFile(guestPath), rootfs.liveRootfsDir()), configured.env,
                        com.zkwz.spatialstudio.supervisor.GuestApplicationName(configured.appId, configured.name, configured.terminal),
                        reinitializeWine = reinitialize)
                } else {
                    val argv = if (desktop == null) listOf("/usr/bin/gio", "open", "--", guestPath)
                        else desktop.commandForFile(guestPath)
                    launcher.launchAppResult(argv, reinitializeWine = reinitialize)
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
        if (catalog.store.value.discover.none { it.source == com.zkwz.spatialstudio.catalog.StoreSource.DOWNLOAD &&
                it.appId == item.appId && it.desktopId == item.desktopId && it.packageNames == item.packageNames &&
                it.action == StoreAction.INSTALL }) {
            transactions.reject(StoreTxState.Kind.INSTALL,item,"应用不在当前项目分发目录中")
            return
        }
        val profile = com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.singleOrNull {
            it.appId == item.appId && it.desktopId == item.desktopId && item.packageNames == setOf(it.packageName)
        }
        scope.launch {
            if (tx.value.inFlight) return@launch
            val workflow = additionalCapabilities
            if (workflow != null && !workflow.checkAndRequest(profile?.installationRequirements.orEmpty(), item.name, item.appId) {
                    installWithPrerequisitesReady(item)
                }) return@launch
            installWithPrerequisitesReady(item)
        }
    }

    private fun installWithPrerequisitesReady(item: StoreItemSnapshot) {
        startPlan(StoreTxState.Kind.INSTALL, item) {
            val profile = com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.singleOrNull {
                it.appId == item.appId && it.desktopId == item.desktopId && item.packageNames == setOf(it.packageName)
            }
            val names = profile?.let(com.zkwz.spatialstudio.pkgman.CandidateProfiles::installationPackages)
                ?: (item.packageNames.toList() + com.zkwz.spatialstudio.pkgman.CandidateProfiles.entryPolicyPackage)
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

    fun requestRemove(item: StoreItemSnapshot) {
        if (windowHost.registry.windows.value.values.any { it.appId == item.appId && it.state != WindowState.CLOSED }) {
            transactions.reject(StoreTxState.Kind.REMOVE,item,"请先关闭该应用的所有窗口")
            return
        }
        if (item.source in setOf(com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN, com.zkwz.spatialstudio.catalog.StoreSource.REGISTERED_LOCAL) || item.packageNames.any { it in PROTECTED_PACKAGES }) {
            transactions.reject(StoreTxState.Kind.REMOVE, item, "系统组件不能卸载")
            return
        }
        val names = item.packageNames.toList()
        if (names.isEmpty()) {
            transactions.reject(StoreTxState.Kind.REMOVE, item, "没有关联包名")
            return
        }
        startPlan(StoreTxState.Kind.REMOVE, item) { packages.planRemove(names) }
    }

    fun cancelDownload(request: Long) = transactions.cancelDownload(request)
    fun retryPlanRelease(request: Long) = transactions.retryPlanRelease(request)
    fun dismiss() = transactions.dismiss()
    fun dismissTransaction(request: Long) = transactions.dismiss(request)
    fun retryReindex() = transactions.retryReindex()
    fun checkTransaction() = transactions.checkTransaction()
    fun retryTransaction(request: Long) = transactions.retry(request)
    fun confirmRedownload(request: Long) = transactions.confirmRedownload(request)
    fun dismissRedownload(request: Long) = transactions.dismissRedownload(request)
    fun retryPostprocessing(request: Long) = transactions.retryPostprocessing(request)
    fun confirmInstallRepair(request: Long) = transactions.confirmInstallRepair(request)
    fun dismissInstallRepair(request: Long) = transactions.dismissInstallRepair(request)
    fun confirmLockRepair(request: Long) = transactions.repairLock(request)
    fun dismissLockRepair(request: Long) = transactions.dismissLockRepair(request)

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

    private fun submitLaunch(key: String, launchNotice: String = "", reinitializeWine: Boolean = false,
                             operation: suspend ((String) -> Unit, Boolean) -> StoreLaunchResult): Deferred<StoreLaunchResult> {
        if (applicationRestart.snapshot.value.running || windowHost.workspace.state.value.switching) {
            return kotlinx.coroutines.CompletableDeferred(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.MAINTENANCE))
        }
        val use = supervisor.tryAcquireRuntimeUse()
        return launches.submit(key = key, lease = use, launchNotice = launchNotice,
            reinitializingWine = reinitializeWine,
            retryWine = { submitLaunch(key, launchNotice, true, operation) }) { showNotice ->
            if (use == null) StoreLaunchResult.Rejected(StoreLaunchResult.Reason.MAINTENANCE)
            else operation(showNotice, reinitializeWine)
        }
    }

    private suspend fun openSuspend(item: StoreItemSnapshot, reinitializeWine: Boolean): StoreLaunchResult {
        val entry = withContext(Dispatchers.IO) { catalog.resolveInstalledLauncher(item) }
            ?: return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.ENTRY)
        val profile = com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.singleOrNull {
            it.desktopId == item.desktopId && item.packageNames == setOf(it.packageName)
        }
        val prerequisites = profile?.installationRequirements.orEmpty()
        if (prerequisites.isNotEmpty() && additionalCapabilities?.checkAndRequest(prerequisites, item.name, item.appId) != true)
            return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.CAPABILITY)
        if (entry.source == AppSource.BUILTIN && entry.backend.isHostApplication) {
            val id = withContext(Dispatchers.Main) {
                when (entry.backend) {
                    com.zkwz.spatialstudio.catalog.BackendPolicy.HOST_FILES -> windowHost.openFileManager(title = entry.name)
                    com.zkwz.spatialstudio.catalog.BackendPolicy.HOST_MEDIA -> windowHost.openMediaLibrary(entry.name)
                    com.zkwz.spatialstudio.catalog.BackendPolicy.HOST_TRANSLATION -> windowHost.openTranslation()
                    else -> error("Unknown host application")
                }
            } ?: return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.TRANSLATION_DISABLED)
            recentApps?.record(item.desktopId)
            return StoreLaunchResult.HostWindow(id)
        }
        val builtin = entry.source == AppSource.BUILTIN
        checkChildProcessLimitFor(item)
        val result = prepareAndLaunch(builtin) {
            if (builtin) launcher.launchTerminalResult()
            else launcher.launchAppResult(ChromiumLaunch.adjust(entry.argv, rootfs.liveRootfsDir()), entry.env,
                com.zkwz.spatialstudio.supervisor.GuestApplicationName(entry.appId, entry.name, entry.terminal),
                reinitializeWine = reinitializeWine)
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
        return if (tx.value.kind.removesPackage) launcher.ensurePackageService()
        else prepareProjectRepository(forPackageTransaction = true)
    }

    private suspend fun prepareProjectRepository(forPackageTransaction: Boolean = false): Boolean {
        val repository = projectRepository ?: throw StorePreparationException("尝试访问应用服务失败")
        val prepared = withContext(Dispatchers.IO) {
            val use = rootfs.tryAcquireUse() ?: return@withContext false
            val target = tx.value.item?.takeIf { forPackageTransaction && tx.value.kind == StoreTxState.Kind.INSTALL }
            use.use {
                rootfs.liveRootfsDir()?.let { root ->
                    if (forPackageTransaction) repository.prepare(root, target?.appId,
                        cancelled = { tx.value.cancelRequested }, progress = transactions::preparationProgress)
                    else repository.prepare(root)
                } ?: false
            }
        }
        if (forPackageTransaction && tx.value.cancelRequested) return false
        if (!prepared) throw StorePreparationException(repository.error ?: "安装包下载或校验失败")
        return if (forPackageTransaction) launcher.preparePackageServiceRepository(provisioner, repository.guestRepository)
        else provisioner.ensureProjectRepository(repository.guestRepository)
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
                "LoadingPackages" -> "正在读取安装包"
                "PreparingInstall" -> "正在准备安装"
                "Committing" -> if (kind.removesPackage) "正在卸载" else "正在安装"
                "Reindexing" -> "正在重建目录"
                else -> event.phase.ifEmpty { "处理中" }
            }
            val amount = if (event.phase == "LoadingPackages" && event.totalBytes > 0) {
                val (unit, divisor) = when {
                    event.totalBytes >= (1L shl 30) -> "GiB" to (1L shl 30)
                    event.totalBytes >= (1L shl 20) -> "MiB" to (1L shl 20)
                    event.totalBytes >= (1L shl 10) -> "KiB" to (1L shl 10)
                    else -> "B" to 1L
                }
                String.format(java.util.Locale.ROOT, " · %.2f / %.2f %s", event.bytes.toDouble() / divisor,
                    event.totalBytes.toDouble() / divisor, unit)
            } else ""
            val pct = event.percent?.let { " · $it%" }.orEmpty()
            return if (pkg.isBlank()) "$phase$amount$pct" else "$phase $pkg$amount$pct"
        }
    }
}
