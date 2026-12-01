package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

enum class WorkspaceMode { SHARED, IMMERSIVE }
enum class WorkspaceEntry { NAVIGATION, DESK_NOTE }
data class WorkspaceSnapshot(
    val mode: WorkspaceMode = WorkspaceMode.SHARED,
    val switching: Boolean = false,
    val target: WorkspaceMode? = null,
    val error: Boolean = false,
    val immersiveInputMethod: LinuxInputMethod = LinuxInputMethod.BUILTIN,
    val immersiveBuiltinInputMethod: String = InputMethodSettings.DEFAULT_BUILTIN,
) {
    val usesImmersiveInput get()=mode==WorkspaceMode.IMMERSIVE || switching && target==WorkspaceMode.IMMERSIVE
    fun inputMethod(shared: LinuxInputMethod)=if(usesImmersiveInput)immersiveInputMethod else shared
    fun builtinInputMethod(shared: String)=if(usesImmersiveInput)immersiveBuiltinInputMethod else shared
}

/** Application-owned transaction; confirmation is supplied by the UI, never inferred from elapsed time. */
class WorkspaceController internal constructor(private val host: SpatialWindowHost, context: Context) {
    internal var inputSource by mutableStateOf(WorkspaceInputSource.SPATIAL);private set
    internal fun recordInputSource(value: WorkspaceInputSource) {inputSource=value}
    private val mutable = MutableStateFlow(WorkspaceSnapshot())
    val state: StateFlow<WorkspaceSnapshot> = mutable
    internal var presenter: ImmersiveWindowPresenter? = null
    fun selectImmersiveInputMethod(method: LinuxInputMethod, builtinId: String? = null) {
        require(method!=LinuxInputMethod.SYSTEM) {"PICO input method is disabled in Full Space"}
        val current=mutable.value
        mutable.value=current.copy(immersiveInputMethod=method,
            immersiveBuiltinInputMethod=builtinId?:current.immersiveBuiltinInputMethod)
    }
    internal val accessories = ShellAccessories()
    private val ready = MutableStateFlow(false)
    val presentationReady: StateFlow<Boolean> = ready.asStateFlow()
    internal val metadata = WindowMetadataStore { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }.also(ShellMetadata::register)
    // Only the last committed public mode survives a process restart, never live window IDs.
    private val layoutMemory = context.getSharedPreferences("workspace-layout", Context.MODE_PRIVATE)
    var completedOnboardingTasks by mutableStateOf(layoutMemory.getStringSet("onboarding-completed-tasks", null)?.toSet() ?: emptySet())
        private set
    fun markOnboardingCompleted(taskId: String) {
        completedOnboardingTasks = completedOnboardingTasks + taskId
        layoutMemory.edit().putStringSet("onboarding-completed-tasks", completedOnboardingTasks).apply()
    }
    private var onboardingEveryEntry by mutableStateOf(layoutMemory.getBoolean("play-onboarding-every-entry", true))
    val playOnboardingEveryEntry get() = onboardingEveryEntry
    fun updateOnboardingReplay(value: Boolean) {
        onboardingEveryEntry = value
        layoutMemory.edit().putBoolean("play-onboarding-every-entry", value).apply()
    }
    internal val desktop = ShellDesktop(
        initialMode = ShellDesktopMode.restorePublicMode(layoutMemory.getString("mode", null)),
        onModeCommitted = { mode ->
            if (mode.isPublicMode) layoutMemory.edit().putString("mode", mode.name).apply()
        },
    ) { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }
    internal fun presentation(id: WindowId): ShellPresentationMemory? = metadata.get(id, ShellMetadata.presentation)
    internal fun rememberPresentation(id: WindowId, value: ShellPresentationMemory): Boolean =
        metadata.commit(metadata.revision, listOf(WindowMetadataMutation.Put(id, ShellMetadata.presentation, value)))
    internal fun forget(id: WindowId) { metadata.removeWindow(id); desktop.remove(id) }
    /** True only after the current producer has presented its actual entry frame (guide or navigation). */
    fun isReady() = presenter!=null && ready.value

    fun placeDeskNote() { presenter?.modelPlacement?.placeDeskNote(null) }

    internal fun bind(value: ImmersiveWindowPresenter): AutoCloseable {
        if (presenter !== value) {
            // Retire the previous producer synchronously before admitting any replacement Surfaces.
            val previous = presenter
            presenter = null
            ready.value = false
            previous?.close()
        }
        presenter = value
        ready.value = false
        return AutoCloseable {
            if (presenter === value) { ready.value = false; presenter = null }
        }
    }

    internal fun markReady(value: ImmersiveWindowPresenter) {
        if (presenter === value) ready.value = true
    }
    internal fun markNotReady(value: ImmersiveWindowPresenter) {
        if(presenter===value)ready.value=false
    }

    suspend fun awaitPresenter(): Boolean = withTimeoutOrNull(8_000) { ready.first { it }; true } == true

    /** Restoration has no authority to discard retained application windows. Keep the launcher usable. */
    fun reportRestoreFailure(): Boolean {
        val current=mutable.value
        if(current.switching || current.mode!=WorkspaceMode.IMMERSIVE || isReady())return false
        mutable.value=current.copy(error=true)
        report(WorkspaceMode.IMMERSIVE,"failed","presentation_unavailable")
        return true
    }

    /** The caller has explicitly accepted destruction of ALL open application windows. */
    suspend fun switchConfirmed(target: WorkspaceMode, entry: WorkspaceEntry = WorkspaceEntry.NAVIGATION, prepareImmersive: suspend () -> Unit = {}, changeSpace: suspend () -> Boolean): Boolean = withContext(Dispatchers.Main.immediate) {
        val previous = mutable.value
        if (previous.switching || previous.mode == target) return@withContext false
        mutable.value = previous.copy(switching = true, target = target, error = false)
        if(target==WorkspaceMode.IMMERSIVE)ready.value=false
        report(target, "requested")
        try {
            if (target == WorkspaceMode.IMMERSIVE) prepareImmersive()
            val sink = host.surfaceSink()
            host.registry.windows.value.values.toList().forEach { record ->
                if (record.contentSource == WindowContentSource.LINUX) {
                    checkNotNull(sink).forceStopApplication(record.windowId)
                } else host.closeWindow(record.windowId)
            }
            check(withTimeoutOrNull(8_000) { host.registry.windows.first { it.isEmpty() }; true } == true)
            check(changeSpace())
            if (target == WorkspaceMode.IMMERSIVE) {
                check(withTimeoutOrNull(8_000) { ready.first { it }; true } == true)
            }
            mutable.value = WorkspaceSnapshot(mode = target)
            if (target == WorkspaceMode.IMMERSIVE) {
                when (entry) {
                    WorkspaceEntry.NAVIGATION -> Unit
                    WorkspaceEntry.DESK_NOTE -> presenter?.modelPlacement?.placeDeskNote(null)
                }
            }
            report(target, "completed")
            true
        } catch (cancelled: CancellationException) {
            mutable.value = previous.copy(error = true)
            throw cancelled
        } catch (error: Exception) {
            report(target, "failed", error.javaClass.simpleName)
            mutable.value = previous.copy(error = true)
            false
        }
    }
    private fun report(target: WorkspaceMode, result: String, reason: String = "") {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_switch", result = result,
            fields = mapOf("target" to target.name, "reason" to reason),
        )
    }

}

/** Presentation endpoints are replaceable; these methods never create or launch a Guest process. */
internal interface ImmersiveWindowPresenter : AutoCloseable {
    val acceptsInput: Boolean
    val modelPlacement: ImmersiveModelPlacement
    val passthroughRegionUpdates: StateFlow<PassthroughRegionControlState>
    fun togglePassthroughDrawing()
    fun identifyPassthroughRegion(id: Long)
    fun deletePassthroughRegion(id: Long)
    fun showSystemNotification(title: String, message: String?, durationMillis: Long?): AutoCloseable
    fun open(id: WindowId, sizing: LinuxWindowSizing)
    fun openHost(id: WindowId, sizing: LinuxWindowSizing, initialStageOffset: Vector3? = null,
        bindPlacement: ((ModelWindow) -> AutoCloseable)? = null,
        content: @androidx.compose.runtime.Composable () -> Unit)
    fun resize(id: WindowId, sizing: LinuxWindowSizing): Boolean
    fun constraintsChanged(id: WindowId, sizing: LinuxWindowSizing)
    fun presentationPose(id: WindowId): ShellPose?
    fun screenshotPlacement(source: WindowId, widthPx: Int, gapPx: Float): ShellPresentationMemory?
    fun remove(id: WindowId)
    fun closePresentation(id: WindowId, complete: () -> Unit) { remove(id); complete() }
    fun minimize(id: WindowId): Boolean
    fun restore(id: WindowId): Boolean
    fun frameReady(id: WindowId, contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int): ShellContentSize?
    fun key(event: android.view.KeyEvent): Boolean
}
