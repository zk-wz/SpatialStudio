package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreDirectoryEntry
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class StoreDirectoryUpdateStage { IDLE, CHECKING, AVAILABLE, CURRENT, APPLYING, UPDATED, FAILED, TOO_SOON }

internal data class StoreDirectoryUpdateState(
    val stage: StoreDirectoryUpdateStage = StoreDirectoryUpdateStage.IDLE,
    val nextCheckAt: Long = 0,
)

class StoreDirectoryUpdate internal constructor(
    nextCheckAt: Long,
    private val saveNextCheckAt: (Long) -> Unit,
    private val scope: CoroutineScope,
    private val source: StoreDirectorySource,
    private val applyDirectory: (List<StoreDirectoryEntry>, String?) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val checkIntervalMillis: Long = CHECK_INTERVAL_MILLIS,
) {
    private val mutable = MutableStateFlow(StoreDirectoryUpdateState(nextCheckAt = if (checkIntervalMillis == 0L) 0L else nextCheckAt))
    internal val state = mutable.asStateFlow()
    private var activeHash: String? = null
    private var pending: StoreDirectorySnapshot? = null
    private val restored = scope.async {
        val snapshot = try { source.restore() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        if (snapshot != null) {
            activeHash = snapshot.hash
            applyDirectory(snapshot.entries, snapshot.catalogVersion)
        }
    }

    internal fun remainingMillis(): Long = (state.value.nextCheckAt - now()).coerceAtLeast(0)

    @Synchronized
    internal fun request() {
        if (state.value.stage != StoreDirectoryUpdateStage.IDLE) return
        if (remainingMillis() > 0) {
            mutable.value = state.value.copy(stage = StoreDirectoryUpdateStage.TOO_SOON)
            return
        }
        val deadline = if (checkIntervalMillis == 0L) 0L else now() + checkIntervalMillis
        saveNextCheckAt(deadline)
        mutable.value = StoreDirectoryUpdateState(StoreDirectoryUpdateStage.CHECKING, deadline)
        scope.launch {
            try {
                restored.await()
                val candidate = source.check(activeHash)
                synchronized(this@StoreDirectoryUpdate) {
                    pending = candidate
                    mutable.value = if (candidate == null) StoreDirectoryUpdateState(StoreDirectoryUpdateStage.CURRENT, deadline)
                    else StoreDirectoryUpdateState(StoreDirectoryUpdateStage.AVAILABLE, deadline)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.STORE_DIRECTORY_UPDATE,
                    result = "error", fields = mapOf("stage" to "check", "exception" to failure.javaClass.simpleName,
                        "cause" to (failure.cause?.javaClass?.simpleName ?: "none")))
                mutable.value = StoreDirectoryUpdateState(StoreDirectoryUpdateStage.FAILED, deadline)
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
                applyDirectory(candidate.entries, candidate.catalogVersion)
                activeHash = candidate.hash
                expected.copy(stage = StoreDirectoryUpdateStage.UPDATED)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                expected.copy(stage = StoreDirectoryUpdateStage.FAILED)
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

    private companion object {
        const val CHECK_INTERVAL_MILLIS = 5 * 60 * 1000L
    }
}
