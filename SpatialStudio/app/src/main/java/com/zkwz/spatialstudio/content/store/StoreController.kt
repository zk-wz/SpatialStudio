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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
) {
    val awaitingConfirm: Boolean get() = phase == "AwaitingConfirmation" && plan != null
    val inFlight: Boolean
        get() = kind != Kind.NONE && phase !in TERMINAL_PHASES
    val canCancel: Boolean
        get() = inFlight && phase in setOf(
            "Planning",
            "Resolving",
            "AwaitingConfirmation",
            "Downloading",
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
    private val _tx = MutableStateFlow(StoreTxState.EMPTY)
    val tx: StateFlow<StoreTxState> = _tx.asStateFlow()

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
            _tx.value = StoreTxState(
                kind = StoreTxState.Kind.REMOVE,
                item = item,
                phase = "Failed",
                error = "系统组件不能卸载",
                message = "系统组件不能卸载",
            )
            return
        }
        val names = item.packageNames.toList()
        if (names.isEmpty()) {
            _tx.value = StoreTxState(
                kind = StoreTxState.Kind.REMOVE,
                item = item,
                phase = "Failed",
                error = "没有关联包名",
                message = "没有关联包名",
            )
            return
        }
        startPlan(StoreTxState.Kind.REMOVE, item) { packages.planRemove(names) }
    }

    fun requestSysupgrade() {
        startPlan(StoreTxState.Kind.SYSUPGRADE, null) { packages.planSysupgrade() }
    }

    fun confirmPlan() {
        val current = _tx.value
        val plan = current.plan ?: return
        if (!current.awaitingConfirm) return
        scope.launch {
            _tx.value = current.copy(phase = "Downloading", message = "正在提交…", error = null)
            when (val result = packages.commit(plan) { event ->
                _tx.value = _tx.value.copy(
                    event = event,
                    phase = event.phase.ifEmpty { _tx.value.phase },
                    message = eventLabel(event),
                )
            }) {
                is PkgResult.Ok -> {
                    // bubblewrap/glycin packages restore /usr/bin/bwrap; restage the shim.
                    provisioner.ensureProvisioned()
                    launcher.ensurePackageService()
                    withContext(Dispatchers.IO) { catalog.refresh() }
                    _tx.value = _tx.value.copy(
                        phase = "Completed",
                        message = "已完成",
                        error = null,
                        plan = null,
                    )
                }
                is PkgResult.Err -> {
                    _tx.value = _tx.value.copy(
                        phase = "Failed",
                        error = "${result.code.code}: ${result.detail}",
                        message = "失败 ${result.code.code}",
                    )
                }
            }
        }
    }

    fun cancelOrDismiss() {
        val current = _tx.value
        if (current.awaitingConfirm || current.phase == "Planning") {
            _tx.value = StoreTxState.EMPTY
            return
        }
        if (!current.canCancel) {
            if (current.phase in StoreTxState.TERMINAL_PHASES) {
                _tx.value = StoreTxState.EMPTY
            }
            return
        }
        val txId = current.plan?.tx
        if (txId.isNullOrBlank()) {
            _tx.value = StoreTxState.EMPTY
            return
        }
        scope.launch {
            when (val result = packages.cancel(txId)) {
                is PkgResult.Ok -> {
                    _tx.value = if (result.value) {
                        current.copy(deferredCancel = true, message = "将在安全点取消")
                    } else {
                        current.copy(phase = "Cancelled", message = "已取消", plan = null)
                    }
                }
                is PkgResult.Err -> {
                    _tx.value = current.copy(
                        error = "${result.code.code}: ${result.detail}",
                        message = "无法取消",
                    )
                }
            }
        }
    }

    fun dismiss() {
        val phase = _tx.value.phase
        if (phase in StoreTxState.TERMINAL_PHASES || _tx.value.awaitingConfirm) {
            _tx.value = StoreTxState.EMPTY
        }
    }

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
        if (_tx.value.inFlight) return
        _tx.value = StoreTxState(
            kind = kind,
            item = item,
            phase = "Planning",
            message = "正在解析依赖…",
        )
        scope.launch {
            val ready = ensurePackageReady()
            if (!ready) {
                _tx.value = _tx.value.copy(
                    phase = "Failed",
                    error = "无法准备包服务",
                    message = "无法准备包服务",
                )
                return@launch
            }
            when (val result = op()) {
                is PkgResult.Ok -> {
                    _tx.value = _tx.value.copy(
                        plan = result.value,
                        phase = "AwaitingConfirmation",
                        message = planSummary(result.value),
                        error = null,
                    )
                }
                is PkgResult.Err -> {
                    _tx.value = _tx.value.copy(
                        phase = "Failed",
                        error = "${result.code.code}: ${result.detail}",
                        message = "计划失败 ${result.code.code}",
                    )
                }
            }
        }
    }

    private suspend fun openSuspend(item: StoreItemSnapshot) {
        val entry = launcherFor(item)
        if (entry == null) {
            _tx.value = StoreTxState(
                item = item,
                phase = "Failed",
                error = "安装完成，未找到可启动入口",
                message = "未找到可启动入口",
            )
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
        supervisor.startSession()
        if (!provisioner.ensureProvisioned()) return false
        provisioner.ensureKeyringReady()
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
