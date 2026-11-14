package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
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

enum class CapabilityInstallPhase { IDLE, CHECKING, CONFIRMATION, INSTALLING, FAILED }
data class CapabilityInstallState(
    val request: Long = 0, val phase: CapabilityInstallPhase = CapabilityInstallPhase.IDLE,
    val requirements: List<CapabilityRequirement> = emptyList(),
    val progress: InitializationSnapshot = InitializationSnapshot(),
) { val running get() = phase in setOf(CapabilityInstallPhase.CHECKING, CapabilityInstallPhase.INSTALLING) }

/** Consent is for capabilities only. Successful installation never resumes the original app action. */
class AdditionalCapabilityWorkflow(
    private val scope: CoroutineScope,
    private val ready: suspend (CapabilityRequirement) -> Boolean,
    private val install: suspend (CapabilityRequirement, (InitializationSnapshot) -> Unit) -> Unit,
    private val report: (String, String) -> Unit = { _, _ -> },
) {
    private val serial = AtomicLong()
    private val mutex = Mutex()
    private val state = MutableStateFlow(CapabilityInstallState())
    val snapshot = state.asStateFlow()

    suspend fun checkAndRequest(requirements: List<CapabilityRequirement>): Boolean {
        if (requirements.isEmpty()) return true
        if (!mutex.tryLock()) return false
        try {
            if (state.value.phase != CapabilityInstallPhase.IDLE) return false
            val request = serial.incrementAndGet()
            state.value = CapabilityInstallState(request, CapabilityInstallPhase.CHECKING, requirements.toList())
            val missing = withContext(Dispatchers.IO) { requirements.filter { !ready(it) } }
            state.value = if (missing.isEmpty()) CapabilityInstallState(request)
                else CapabilityInstallState(request, CapabilityInstallPhase.CONFIRMATION, missing)
            return missing.isEmpty()
        } catch (cancelled: CancellationException) { state.value = CapabilityInstallState(); throw cancelled
        } catch (failure: Exception) {
            report("error", reason(failure))
            state.value = state.value.copy(phase = CapabilityInstallPhase.FAILED)
            return false
        } finally { mutex.unlock() }
    }

    fun dismiss(request: Long) {
        val current = state.value
        if (current.request == request && !current.running) state.compareAndSet(current, CapabilityInstallState(request))
    }

    fun confirm(request: Long) {
        val current = state.value
        if (current.request != request || current.phase !in setOf(CapabilityInstallPhase.CONFIRMATION, CapabilityInstallPhase.FAILED)) return
        if (!state.compareAndSet(current, current.copy(phase = CapabilityInstallPhase.INSTALLING))) return
        scope.launch(Dispatchers.IO) {
            try {
                report("begin", "")
                for (requirement in current.requirements) {
                    if (!ready(requirement)) install(requirement) { progress ->
                        val active = state.value
                        if (active.request == request && active.phase == CapabilityInstallPhase.INSTALLING)
                            state.compareAndSet(active, active.copy(progress = progress))
                    }
                    check(ready(requirement)) { "Capability postcondition failed" }
                }
                state.value = CapabilityInstallState(request)
                report("ok", "")
            } catch (cancelled: CancellationException) {
                state.value = current.copy(phase = CapabilityInstallPhase.FAILED); throw cancelled
            } catch (failure: Exception) {
                report("error", reason(failure))
                state.value = current.copy(phase = CapabilityInstallPhase.FAILED)
            }
        }
    }

    private fun reason(failure: Exception): String =
        (failure as? com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected)?.reason?.name ?: failure.javaClass.simpleName
}
