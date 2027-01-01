package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.content.store.MANUAL_COOLDOWN_MILLIS
import com.zkwz.spatialstudio.content.store.updateCheckDue
import com.zkwz.spatialstudio.content.tools.AdditionalCapabilityWorkflow
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal enum class WineUpdateStage { IDLE, CHECKING, OFFER, FAILED }

internal data class WineUpdateState(val nextCheckAt: Long, val stage: WineUpdateStage = WineUpdateStage.IDLE)

internal interface WineUpdateSource {
    val targetVersion: String
    /** False when no manifest is served for this workbench. Other request failures throw. */
    fun refresh(): Boolean
}

/** Metadata checks can overlap the catalog request. Only the home page presents an automatic offer. */
class WineUpdate internal constructor(
    private val scope: CoroutineScope,
    private val source: WineUpdateSource,
    private val workflow: AdditionalCapabilityWorkflow,
    nextCheckAt: Long,
    private val saveNextCheckAt: (Long) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var pending: Deferred<Result<Boolean>>? = null
    private val mutable = MutableStateFlow(WineUpdateState(nextCheckAt))
    internal val state = mutable.asStateFlow()
    internal val targetVersion: String get() = source.targetVersion

    internal fun checkIfDue() = check(automatic = true)
    internal fun request() = check(automatic = false)

    /** Use the active manifest for first install. Only checking for updates needs a network cooldown. */
    internal fun requestInstall() {
        scope.launch { offer(automatic = false) }
    }

    @Synchronized private fun check(automatic: Boolean) {
        val previous = state.value
        val now = clock()
        if (previous.stage == WineUpdateStage.CHECKING || previous.stage == WineUpdateStage.FAILED ||
            !updateCheckDue(now, previous.nextCheckAt, automatic)) return
        val refresh = startRefresh(now)
        scope.launch {
            val result = refresh.await()
            if (!automatic && result.isSuccess) {
                workflow.snapshot.first { it.phase == CapabilityInstallPhase.IDLE }
                if (synchronized(this@WineUpdate) { pending !== refresh }) return@launch
                offer(automatic = false)
            }
            synchronized(this@WineUpdate) {
                if (pending !== refresh) return@launch
                pending = null
                val stage = when {
                    !automatic && result.isFailure -> WineUpdateStage.FAILED
                    automatic && result.getOrNull() == true -> WineUpdateStage.OFFER
                    else -> WineUpdateStage.IDLE
                }
                mutable.value = state.value.copy(stage = stage)
            }
        }
    }

    private fun startRefresh(now: Long): Deferred<Result<Boolean>> {
        val next = now + MANUAL_COOLDOWN_MILLIS
        saveNextCheckAt(next)
        mutable.value = WineUpdateState(next, WineUpdateStage.CHECKING)
        return scope.async {
            try {
                Result.success(source.refresh())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }.also { pending = it }
    }

    /** The install prompt owns this result, including a refresh already in flight. */
    internal suspend fun refreshForInstall() {
        val refresh = synchronized(this) {
            val work = pending ?: startRefresh(clock())
            pending = null
            work
        }
        try {
            refresh.await().getOrThrow()
        } finally {
            mutable.value = WineUpdateState(state.value.nextCheckAt)
        }
    }

    internal fun presentOnHome(expected: WineUpdateState) {
        if (expected.stage == WineUpdateStage.OFFER && mutable.compareAndSet(expected, WineUpdateState(expected.nextCheckAt))) {
            scope.launch {
                workflow.snapshot.first { it.phase == CapabilityInstallPhase.IDLE }
                if (state.value == WineUpdateState(expected.nextCheckAt)) offer(automatic = true)
            }
        }
    }

    private suspend fun offer(automatic: Boolean) {
        workflow.checkAndRequest(listOf(CapabilityRequirement("wine", targetVersion)),
            appName = "Wine", standalone = true, automatic = automatic)
    }

    internal fun dismissFailure() {
        val current = state.value
        if (current.stage == WineUpdateStage.FAILED) mutable.compareAndSet(current, WineUpdateState(current.nextCheckAt))
    }
}
