package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import com.zkwz.spatialstudio.rootfs.EnvironmentVersion
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class CapabilityAvailability(val currentVersion: String?, val upgradeTarget: String? = null) {
    fun satisfies(requirement: CapabilityRequirement): Boolean = currentVersion?.let {
        EnvironmentVersion.parse(it) >= EnvironmentVersion.parse(requirement.minVersion)
    } == true
}

enum class CapabilityInstallPhase {
    IDLE, CHECKING, WINE_OUTDATED, WINE_CHECK_FAILED, CONFIRMATION, INSTALLING, CONTINUING, STORE_UPDATE_REQUIRED, FAILED, CURRENT
}
data class CapabilityInstallState(
    val request: Long = 0, val phase: CapabilityInstallPhase = CapabilityInstallPhase.IDLE,
    val requirements: List<CapabilityRequirement> = emptyList(),
    val progress: InitializationSnapshot = InitializationSnapshot(),
    val appName: String = "",
    val currentVersions: Map<String, String?> = emptyMap(),
    val wineTarget: String? = null,
    val appId: String = "",
    val failureReason: String? = null,
    val standalone: Boolean = false,
) { val running get() = phase in setOf(CapabilityInstallPhase.CHECKING, CapabilityInstallPhase.INSTALLING, CapabilityInstallPhase.CONTINUING) }

/** One app action owns consent, patch execution, recheck and at most one continuation. */
class AdditionalCapabilityWorkflow(
    private val scope: CoroutineScope,
    private val inspect: suspend (CapabilityRequirement) -> CapabilityAvailability,
    private val install: suspend (CapabilityRequirement, (InitializationSnapshot) -> Unit) -> Unit,
    private val report: (String, String) -> Unit = { _, _ -> },
    private val selectWine: () -> Unit = {},
    private val refreshWine: suspend () -> Unit = {},
) {
    private data class Pending(val request: Long, val appName: String, val appId: String,
        val requirements: List<CapabilityRequirement>, val continueInstall: (() -> Unit)?)
    private val serial = AtomicLong()
    private val mutex = Mutex()
    private val state = MutableStateFlow(CapabilityInstallState())
    @Volatile private var pending: Pending? = null
    val snapshot = state.asStateFlow()

    suspend fun checkAndRequest(requirements: List<CapabilityRequirement>, appName: String = "",
        appId: String = "", standalone: Boolean = false, automatic: Boolean = false,
        continueInstall: (() -> Unit)? = null): Boolean {
        if (!mutex.tryLock()) return false
        try {
            if (state.value.phase != CapabilityInstallPhase.IDLE) return false
            if (requirements.isEmpty()) return true
            val request = serial.incrementAndGet()
            val intent = Pending(request, appName, appId, requirements.toList(), continueInstall)
            pending = intent
            state.value = CapabilityInstallState(request, CapabilityInstallPhase.CHECKING, requirements = intent.requirements,
                appName = appName, appId = appId, standalone = standalone)
            val missing = withContext(Dispatchers.IO) {
                if (requirements.any { it.capability == "wine" }) selectWine()
                evaluate(intent)
            }
            if (automatic) {
                if (missing.none { it.second.currentVersion != null && it.second.upgradeTarget != null }) {
                    pending = null
                    state.value = CapabilityInstallState(request)
                    return missing.isEmpty()
                }
            }
            if (missing.isEmpty()) {
                pending = null
                complete(request)
                return true
            }
            val wine = missing.firstOrNull { it.first.capability == "wine" }?.second
            when {
                intent.continueInstall != null && wine?.currentVersion != null ->
                    showMissing(missing, CapabilityInstallPhase.WINE_OUTDATED)
                intent.continueInstall != null && wine != null && wine.upgradeTarget == null ->
                    refreshForInstall(intent)
                else -> showMissing(missing)
            }
            return false
        } catch (cancelled: CancellationException) {
            pending = null; state.value = CapabilityInstallState(); throw cancelled
        } catch (failure: Exception) {
            report("error", reason(failure))
            if (automatic) {
                pending = null
                state.value = CapabilityInstallState()
                return false
            }
            state.value = state.value.copy(phase = CapabilityInstallPhase.FAILED, failureReason = reason(failure))
            return false
        } finally { mutex.unlock() }
    }

    fun checkWine(expected: CapabilityInstallState) {
        val intent = pending?.takeIf { it.request == expected.request } ?: return
        if (expected.phase != CapabilityInstallPhase.WINE_OUTDATED && expected.phase != CapabilityInstallPhase.WINE_CHECK_FAILED) return
        if (state.compareAndSet(expected, expected.copy(phase = CapabilityInstallPhase.CHECKING))) {
            scope.launch(Dispatchers.IO) { refreshForInstall(intent) }
        }
    }

    private suspend fun refreshForInstall(intent: Pending) {
        try {
            refreshWine()
            selectWine()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            report("error", reason(failure))
            state.value = state.value.copy(phase = CapabilityInstallPhase.WINE_CHECK_FAILED)
            return
        }
        try {
            val missing = evaluate(intent)
            if (missing.isNotEmpty()) {
                showMissing(missing)
            } else {
                resumeInstall(intent)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            report("error", reason(failure))
            state.value = state.value.copy(phase = CapabilityInstallPhase.FAILED, failureReason = reason(failure))
        }
    }

    fun dismiss(request: Long) {
        val current = state.value
        if (current.request == request && !current.running && state.compareAndSet(current, CapabilityInstallState(request))) {
            if (pending?.request == request) pending = null
        }
    }

    fun confirm(request: Long) {
        val current = state.value
        val intent = pending?.takeIf { it.request == request } ?: return
        if (current.request != request || current.phase !in setOf(CapabilityInstallPhase.CONFIRMATION, CapabilityInstallPhase.FAILED)) return
        if (!state.compareAndSet(current, current.copy(phase = CapabilityInstallPhase.INSTALLING, failureReason = null))) return
        scope.launch(Dispatchers.IO) {
            try {
                report("begin", "")
                val before = evaluate(intent)
                if (before.any { it.second.upgradeTarget == null }) {
                    showMissing(before)
                    return@launch
                }
                for (requirement in intent.requirements) {
                    val available = inspect(requirement)
                    if (!available.satisfies(requirement)) {
                        if (available.upgradeTarget == null) {
                            showMissing(listOf(requirement to available))
                            return@launch
                        }
                        state.value = state.value.copy(requirements = listOf(requirement),
                            currentVersions = mapOf(requirement.capability to available.currentVersion))
                        install(requirement) { progress ->
                            val active = state.value
                            if (active.request == request && active.phase == CapabilityInstallPhase.INSTALLING)
                                state.compareAndSet(active, active.copy(progress = progress))
                        }
                    }
                }
                val remaining = evaluate(intent)
                if (remaining.isNotEmpty()) {
                    if (remaining.any { it.second.upgradeTarget == null }) showMissing(remaining)
                    else state.value = state.value.copy(phase = CapabilityInstallPhase.FAILED, failureReason = "TARGET_NOT_REACHED")
                    return@launch
                }
                resumeInstall(intent)
                report("ok", "")
            } catch (cancelled: CancellationException) {
                pending = null; state.value = CapabilityInstallState(request); throw cancelled
            } catch (failure: Exception) {
                report("error", reason(failure))
                state.value = state.value.copy(phase = CapabilityInstallPhase.FAILED, failureReason = reason(failure))
            }
        }
    }

    private fun resumeInstall(intent: Pending) {
        state.value = state.value.copy(phase = CapabilityInstallPhase.CONTINUING)
        pending = null
        intent.continueInstall?.invoke()
        complete(intent.request)
    }

    private fun complete(request: Long) {
        val current = state.value
        state.value = if (current.standalone) current.copy(phase = CapabilityInstallPhase.CURRENT)
            else CapabilityInstallState(request)
    }

    private suspend fun evaluate(intent: Pending): List<Pair<CapabilityRequirement, CapabilityAvailability>> =
        intent.requirements.map { it to inspect(it) }.filter { !it.second.satisfies(it.first) }

    private fun showMissing(
        missing: List<Pair<CapabilityRequirement, CapabilityAvailability>>,
        phase: CapabilityInstallPhase = if (missing.any { it.second.upgradeTarget == null })
            CapabilityInstallPhase.STORE_UPDATE_REQUIRED else CapabilityInstallPhase.CONFIRMATION,
    ) {
        state.value = state.value.copy(
            phase = phase,
            wineTarget = missing.firstOrNull { it.first.capability == "wine" }?.second?.upgradeTarget,
            requirements = missing.map { it.first },
            currentVersions = missing.associate { it.first.capability to it.second.currentVersion })
    }

    private fun reason(failure: Exception): String =
        (failure as? com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected)?.reason?.name ?: failure.javaClass.simpleName
}
