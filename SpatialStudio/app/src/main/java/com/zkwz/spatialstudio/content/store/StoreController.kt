package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.AppEntry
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
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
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
    val checkingRecovery: Boolean = false,
    internal val commitSubmitted: Boolean = false,
    internal val requestToken: Long = 0,
) {
    val awaitingConfirm: Boolean get() = phase == "AwaitingConfirmation" && plan != null
    val inFlight: Boolean
        get() = kind != Kind.NONE && phase !in TERMINAL_PHASES
    val canCancel: Boolean
        get() = inFlight && !cancelRequested && phase in setOf(
            "Planning",
            "Resolving",
            "AwaitingConfirmation",
            "Downloading",
            "Verifying",
            "Committing",
            "PostProcessing",
        )

    enum class Kind { NONE, INSTALL, REMOVE, SYSUPGRADE }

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
    private val rootfs: RootfsManager,
    private val scope: CoroutineScope,
    val iconDecoder: StoreIconDecoder,
) {
    private val transactions = StoreTransactions(
        scope = scope,
        ready = ::ensurePackageReady,
        commit = packages::commit,
        cancel = packages::cancel,
        snapshot = packages::getTx,
        afterCommit = {
            // Full upgrade can restore bwrap: restage the managed shim before reindexing.
            check(provisioner.ensureProvisioned())
            check(launcher.ensurePackageService())
            withContext(Dispatchers.IO) { catalog.refresh() }
        },
    )
    val tx: StateFlow<StoreTxState> = transactions.tx

    fun refreshCatalog() {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { catalog.refresh() }
            }
        }
    }

    fun open(item: StoreItemSnapshot) {
        scope.launch { openSuspend(item) }
    }

    fun requestInstall(item: StoreItemSnapshot) {
        if (item.action != StoreAction.INSTALL) return
        startPlan(StoreTxState.Kind.INSTALL, item) {
            val names = item.packageNames.toList()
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
        if (item.packageNames.any { it in PROTECTED_PACKAGES }) {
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

    fun requestSysupgrade() {
        startPlan(StoreTxState.Kind.SYSUPGRADE, null) { packages.planSysupgrade() }
    }

    fun confirmPlan() = transactions.confirm()
    fun cancelOrDismiss() = transactions.cancelOrDismiss()
    fun dismiss() = transactions.dismiss()
    fun retryReindex() = transactions.retryReindex()
    fun checkTransaction() = transactions.checkTransaction()

    fun resolveIconFile(item: StoreItemSnapshot): File? {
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

    private suspend fun openSuspend(item: StoreItemSnapshot) {
        val entry = launcherFor(item)
        if (entry == null) {
            transactions.reject(StoreTxState.Kind.NONE, item, "安装完成，未找到可启动入口")
            return
        }
        compositor.start()
        supervisor.startSession()
        if (!provisioner.ensureProvisioned()) return
        provisioner.ensureKeyringReady()
        if (entry.source == AppSource.BUILTIN) {
            launcher.launchTerminal()
            provisioner.ensureGpuProvisioned()
            return
        }
        if (!provisioner.ensureGpuProvisioned()) return
        launcher.launchApp(
            ChromiumLaunch.adjust(entry.argv, rootfs.liveRootfsDir()),
            entry.env,
        )
    }

    private fun launcherFor(item: StoreItemSnapshot): AppEntry? {
        val snap = catalog.snapshot
        return (snap.installed + snap.discover).firstOrNull { entry ->
            entry.desktopId == item.desktopId || entry.appId == item.appId
        }
    }

    private suspend fun ensurePackageReady(): Boolean {
        compositor.start()
        if (!supervisor.startSession()) return false
        if (!provisioner.ensureProvisioned()) return false
        if (!provisioner.ensureKeyringReady()) return false
        return launcher.ensurePackageService()
    }

    companion object {
        val PROTECTED_PACKAGES = setOf(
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

        fun eventLabel(event: PkgEvent): String {
            val pkg = event.packageName
            val phase = when (event.phase) {
                "Downloading" -> "正在下载"
                "Verifying" -> "正在校验"
                "Committing" -> "正在安装"
                "Reindexing" -> "正在重建目录"
                else -> event.phase.ifEmpty { "处理中" }
            }
            val pct = event.percent?.let { " · $it%" }.orEmpty()
            return if (pkg.isBlank()) "$phase$pct" else "$phase $pkg$pct"
        }
    }
}
