package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreDirectoryEntry
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal const val MANUAL_COOLDOWN_MILLIS = 30_000L
private const val AUTO_INTERVAL_MILLIS = 60 * 60 * 1_000L

internal fun updateCheckDue(at: Long, nextCheckAt: Long, automatic: Boolean): Boolean {
    val lastCheckAt = nextCheckAt - MANUAL_COOLDOWN_MILLIS
    return at >= nextCheckAt && (!automatic || nextCheckAt == 0L || at - lastCheckAt >= AUTO_INTERVAL_MILLIS)
}

internal enum class StoreDirectoryUpdateStage { IDLE, CHECKING, AVAILABLE, CURRENT, APPLYING, UPDATED, FAILED, APPLY_FAILED }

internal data class StoreDirectoryIdentity(
    val appId: String,
    val desktopId: String,
    val packageNames: Set<String>,
)

internal data class StoreDirectoryUpdateState(
    val stage: StoreDirectoryUpdateStage = StoreDirectoryUpdateStage.IDLE,
    val nextCheckAt: Long = 0,
    val addedEntries: Set<StoreDirectoryIdentity> = emptySet(),
    val fromSettings: Boolean = false,
)

class StoreDirectoryUpdate internal constructor(
    nextCheckAt: Long,
    private val saveNextCheckAt: (Long) -> Unit,
    private val scope: CoroutineScope,
    private val source: StoreDirectorySource,
    private val applyDirectory: (List<StoreDirectoryEntry>, String?) -> Unit,
    private val localPackages: Set<String> = emptySet(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutable = MutableStateFlow(StoreDirectoryUpdateState(nextCheckAt = nextCheckAt))
    internal val state = mutable.asStateFlow()
    private val firstOpen = CompletableDeferred<Unit>()
    private var activeHash: String? = null
    private var activeEntries: Set<StoreDirectoryIdentity>? = null
    private var pending: StoreDirectorySnapshot? = null
    private val restored = scope.async {
        val snapshot = try { source.restore() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        if (snapshot != null) applySnapshot(snapshot)
    }

    private fun applySnapshot(snapshot: StoreDirectorySnapshot): Set<StoreDirectoryIdentity> {
        val previous = activeEntries
        val current = snapshot.entries.asSequence()
            .filterNot { it.packageNames.any(localPackages::contains) }
            .map { StoreDirectoryIdentity(it.appId, it.desktopId, it.packageNames) }
            .toSet()
        applyDirectory(snapshot.entries, snapshot.catalogVersion)
        activeHash = snapshot.hash
        activeEntries = current
        // The first confirmed catalog establishes the baseline for subsequent updates.
        return if (previous == null) emptySet() else current - previous
    }

    internal fun remainingMillis(): Long = (state.value.nextCheckAt - now()).coerceAtLeast(0)

    internal fun request(fromSettings: Boolean = false) = startCheck(automatic = false, fromSettings = fromSettings)

    internal fun checkIfDue() {
        startCheck(automatic = true)
        firstOpen.complete(Unit)
    }

    internal suspend fun awaitOpeningCheck() {
        firstOpen.await()
        state.first { it.stage == StoreDirectoryUpdateStage.IDLE }
    }

    @Synchronized
    private fun startCheck(automatic: Boolean, fromSettings: Boolean = false) {
        val at = now()
        val current = state.value
        if (current.stage != StoreDirectoryUpdateStage.IDLE || !updateCheckDue(at, current.nextCheckAt, automatic)) return
        val deadline = at + MANUAL_COOLDOWN_MILLIS
        saveNextCheckAt(deadline)
        mutable.value = StoreDirectoryUpdateState(StoreDirectoryUpdateStage.CHECKING, deadline, fromSettings = fromSettings)
        scope.launch {
            try {
                restored.await()
                val candidate = source.check(activeHash)
                synchronized(this@StoreDirectoryUpdate) {
                    pending = candidate
                    val stage = when {
                        candidate != null -> StoreDirectoryUpdateStage.AVAILABLE
                        automatic -> StoreDirectoryUpdateStage.IDLE
                        else -> StoreDirectoryUpdateStage.CURRENT
                    }
                    mutable.value = StoreDirectoryUpdateState(stage, deadline, fromSettings = fromSettings)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.STORE_DIRECTORY_UPDATE,
                    result = "error", fields = mapOf("stage" to "check", "exception" to failure.javaClass.simpleName,
                        "cause" to (failure.cause?.javaClass?.simpleName ?: "none")))
                val stage = if (automatic) StoreDirectoryUpdateStage.IDLE else StoreDirectoryUpdateStage.FAILED
                mutable.value = StoreDirectoryUpdateState(stage, deadline, fromSettings = fromSettings)
            }
        }
    }

    @Synchronized
    internal fun confirm(expected: StoreDirectoryUpdateState) {
        if (state.value != expected || expected.stage != StoreDirectoryUpdateStage.AVAILABLE) return
        val candidate = pending ?: return
        pending = null
        mutable.value = expected.copy(stage = StoreDirectoryUpdateStage.APPLYING)
        scope.launch {
            mutable.value = try {
                source.save(candidate)
                val additions = applySnapshot(candidate)
                expected.copy(stage = StoreDirectoryUpdateStage.UPDATED, addedEntries = additions)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                expected.copy(stage = StoreDirectoryUpdateStage.APPLY_FAILED)
            }
        }
    }

    @Synchronized
    internal fun dismiss(expected: StoreDirectoryUpdateState) {
        if (state.value == expected) {
            pending = null
            mutable.value = StoreDirectoryUpdateState(nextCheckAt = expected.nextCheckAt)
        }
    }
}
