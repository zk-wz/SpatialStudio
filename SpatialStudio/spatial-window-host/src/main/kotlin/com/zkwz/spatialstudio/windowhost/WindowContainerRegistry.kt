package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class WindowContentSource(internal val hasSideControls: Boolean = false,
    internal val dpLayout: Boolean = false,
    val independentlyManaged: Boolean = true) {
    LINUX(true),
    HOST_MEDIA(true, dpLayout = true),
    HOST_IMAGE,
    HOST_FILES(true, dpLayout = true),
    HOST_TRANSLATION, HOST_GESTURE_DEBUG(dpLayout = true),
    HOST_ONBOARDING_DEMO(true, dpLayout = true, independentlyManaged = false),
    HOST_SETTINGS(true, dpLayout = true),
    HOST_MODEL_PLACEMENT(true, dpLayout = true),
    HOST_APP_CENTER(true, dpLayout = true),
    // Independent paper remains layout-manageable without a window-side tool attachment.
    HOST_NOTE_PAPER(dpLayout = true, independentlyManaged = true),
    HOST_WIDGET_MENU(dpLayout = true, independentlyManaged = false);

    /** Diagnostic and pixel-authored endpoints retain their explicit scale. */
    internal val ordinaryHostUi get() = dpLayout && this != HOST_GESTURE_DEBUG
}

enum class WindowState { OPENING, OPEN, CLOSING, CLOSED }

/** Transient tutorial identity, shared by the real window and its navigation/focus card. */
enum class OnboardingDemoKind(internal val titleRes: Int,internal val isPractice: Boolean) {
    TEST_APP(R.string.full_onboarding_demo,false),
    PRACTICE_ONE(R.string.full_onboarding_practice_one,true),
    PRACTICE_TWO(R.string.full_onboarding_practice_two,true),
    PRACTICE_THREE(R.string.full_onboarding_practice_three,true),
    CANOPY_DESKTOP_TWO(R.string.full_onboarding_canopy_desktop_two,true),
    CANOPY_DESKTOP_THREE(R.string.full_onboarding_canopy_desktop_three,true),
    TRACK_DEMO(R.string.full_onboarding_tracks_demo,true)
}

/** A transient tool surface belongs to one placed object, not to a saved paper or a desktop slot. */
data class WidgetMenuTarget(val widgetId: String, val kind: DeskWidgetKind, val libraryFor: WindowId? = null)

data class WindowRecord(
    val windowId: WindowId,
    val contentSource: WindowContentSource,
    val containerName: String,
    val tag: String,
    val parentId: String,
    val state: WindowState,
    val expectedPx: IntSize?,
    val appId: String? = null,
    val title: String? = null,
    val visibility: Int = 1,
    val peerPid: Int = 0,
    val applicationName: String? = null,
    val nameSource: String = "fallback",
    val generation: Int = 0,
    val recovering: Boolean = false,
    val presentationRevision: Int = 0,
    /** Committed Wayland content, independent of the current Android Surface. */
    val guestMapped: Boolean = false,
    val contentReady: Boolean = false,
    val recallInFullSpace: Boolean = true,
    /** Durable business identity of an independent paper, never its body or placement. */
    val noteEntryId: String? = null,
    val onboardingDemoKind: OnboardingDemoKind? = null,
    val onboardingOwned: Boolean = false,
    val widgetMenu: WidgetMenuTarget? = null,
    val parkedInFull: Boolean = false,
    /** Only the current Android endpoint failed. The guest document is still live. */
    val surfaceAttachFailed: Boolean = false,
)

val WindowRecord.sharedCapable get() = !onboardingOwned && when (contentSource) {
    WindowContentSource.LINUX, WindowContentSource.HOST_MEDIA, WindowContentSource.HOST_IMAGE,
    WindowContentSource.HOST_FILES, WindowContentSource.HOST_TRANSLATION -> true
    else -> false
}

/** Each top-level window is independent. Attached dialogs follow their owner. */
internal fun sharedWindowFamilies(records: Map<WindowId, WindowRecord>): Map<WindowId, List<WindowId>> {
    val candidates = records.filterValues { it.sharedCapable && it.state == WindowState.OPEN }
    val children = candidates.values.groupBy { WindowId(it.parentId) }
    val roots = candidates.values.filter { WindowId(it.parentId) !in candidates }
    return roots.associate { root ->
        val ids = mutableListOf(root.windowId)
        var index = 0
        while (index < ids.size) children[ids[index++]]?.mapTo(ids) { it.windowId }
        root.windowId to ids
    }
}

/**
 * Window container lifecycle registry. Compose-free; exposed as StateFlow for
 * collectAsState on the UI side. CLOSED is transient: records are removed from
 * the map right after being marked CLOSED (history lives in JSONL logs).
 */
class WindowContainerRegistry {

    private val _windows = MutableStateFlow<Map<WindowId, WindowRecord>>(emptyMap())

    /** Business WindowId keys; iteration retains first-registration order across metadata/state updates. */
    val windows: StateFlow<Map<WindowId, WindowRecord>> = _windows
    private val relationships=AtomicLong()
    internal val relationshipRevision get()=relationships.get()

    // Only the presentation changes. Keep Wayland identity, ownership and the logical desktop.
    private fun WindowRecord.nextPresentation(): WindowRecord {
        val next = generation + 1
        return copy(generation = next, state = if (recovering) WindowState.OPEN else state,
            parkedInFull = false, recovering = false, contentReady = false, surfaceAttachFailed = false,
            tag = tag.substringBefore("/generation-") + "/generation-$next")
    }

    internal fun advancePresentation(id: WindowId) {
        _windows.update { windows ->
            val record = windows[id] ?: return@update windows
            windows + (id to record.nextPresentation())
        }
    }

    // The Stage is detached. Retire all its endpoints in one publication before opening
    // any Shared Activity. Parked documents still receive Guest events and real closes.
    internal fun prepareSharedPresentations(sharedWindows: Set<WindowId>) {
        _windows.update { windows -> windows.mapValues { (id, record) ->
            when {
                id !in sharedWindows || !record.sharedCapable ->
                    record.copy(parkedInFull = true, contentReady = false, surfaceAttachFailed = false, visibility = 0)
                record.state == WindowState.OPEN && !record.parkedInFull -> record.nextPresentation()
                else -> record
            }
        } }
    }

    /** A later Show request transfers only the parked members of the current owner/dialog tree. */
    internal fun prepareParkedFamily(windowId: WindowId): List<WindowRecord> {
        while (true) {
            val current = _windows.value
            val family = sharedWindowFamilies(current).values.firstOrNull { windowId in it } ?: return emptyList()
            val moved = family.mapNotNull { id ->
                current.getValue(id).takeIf { it.parkedInFull }?.nextPresentation()
            }
            if (_windows.compareAndSet(current, current + moved.associateBy { it.windowId })) return moved
        }
    }

    internal fun resumeFullWindows() {
        _windows.update { windows -> windows.mapValues { (_, record) ->
            if (record.parkedInFull) record.copy(parkedInFull = false) else record
        } }
    }

    fun onOpenRequested(
        windowId: WindowId,
        contentSource: WindowContentSource,
        containerName: String,
        tag: String,
        parentId: String,
        expectedPx: IntSize? = null,
        title: String? = null,
        presentationRevision: Int = 0,
        recallInFullSpace: Boolean = true,
        noteEntryId: String? = null,
        onboardingDemoKind: OnboardingDemoKind? = null,
        onboardingOwned: Boolean = false,
        widgetMenu: WidgetMenuTarget? = null,
        guestMapped: Boolean = false,
    ) {
        _windows.update { m ->
            m + (windowId to WindowRecord(
                windowId,
                contentSource,
                containerName,
                tag,
                parentId,
                WindowState.OPENING,
                expectedPx,
                title = title,
                presentationRevision = presentationRevision,
                recallInFullSpace = recallInFullSpace,
                noteEntryId = noteEntryId,
                onboardingDemoKind = onboardingDemoKind,
                onboardingOwned = onboardingOwned,
                widgetMenu = widgetMenu,
                guestMapped = guestMapped,
                parkedInFull = m[WindowId(parentId)]?.parkedInFull == true,
            ))
        }
        relationships.incrementAndGet()
    }

    /** Idempotent: OPEN is stable even if called twice (host + activity). */
    fun onContainerOpened(windowId: WindowId, generation: Int? = null) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (generation != null && r.generation != generation) return@update m
            if (r.state == WindowState.OPENING) m + (windowId to r.copy(state = WindowState.OPEN)) else m
        }
    }

    fun onGuestMapped(id: WindowId, revision: Int) {
        _windows.update { windows ->
            val record = windows[id] ?: return@update windows
            if (record.presentationRevision != revision || record.guestMapped) windows
            else windows + (id to record.copy(guestMapped = true))
        }
    }

    /** One attempt for this lost endpoint; duplicate/stale Activity callbacks cannot reopen it. */
    fun beginRecovery(windowId: WindowId, generation: Int, explicitRetry: Boolean = false): WindowRecord? {
        while (true) {
            val m = _windows.value
            val r = m[windowId] ?: return null
            if (r.contentSource != WindowContentSource.LINUX || r.generation != generation ||
                r.state == WindowState.CLOSING || (r.recovering && !explicitRetry)) return null
            val next = r.copy(generation = generation + 1, state = WindowState.OPENING,
                tag = r.tag.substringBefore("/generation-") + "/generation-${generation + 1}", recovering = true,
                contentReady = false, surfaceAttachFailed = false)
            if (_windows.compareAndSet(m, m + (windowId to next))) return next
        }
    }

    fun onRecoveredSurface(windowId: WindowId, generation: Int): Boolean {
        while (true) {
            val m = _windows.value
            val r = m[windowId] ?: return false
            if (r.generation != generation || !r.recovering || r.state == WindowState.CLOSING) return false
            if (_windows.compareAndSet(m, m + (windowId to r.copy(state = WindowState.OPEN, recovering = false)))) return true
        }
    }

    fun onCloseRequested(windowId: WindowId) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            m + (windowId to r.copy(state = WindowState.CLOSING))
        }
        relationships.incrementAndGet()
    }

    /** A synchronous SDK close failure must leave a surviving window retryable. */
    fun onCloseFailed(windowId: WindowId, previousState: WindowState) {
        if (previousState != WindowState.OPEN && previousState != WindowState.OPENING) return
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.state == WindowState.CLOSING) m + (windowId to r.copy(state = previousState)) else m
        }
        relationships.incrementAndGet()
    }

    fun onContainerClosed(windowId: WindowId) {
        if (windowId !in _windows.value) return
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            m + (windowId to r.copy(state = WindowState.CLOSED))
        }
        _windows.update { m -> m - windowId }
        relationships.incrementAndGet()
        onClosed?.invoke(windowId)
    }

    /** Display-only retirement. Never reports a guest close; stale revisions cannot remove a new endpoint. */
    fun retirePresentation(windowId: WindowId, revision: Int): WindowRecord? {
        while (true) {
            val current = _windows.value
            val record = current[windowId] ?: return null
            if (record.contentSource != WindowContentSource.LINUX || record.presentationRevision >= revision) return null
            if (_windows.compareAndSet(current, current - windowId)) {
                relationships.incrementAndGet()
                return record
            }
        }
    }

    fun ownsEndpoint(windowId: WindowId, generation: Int, revision: Int): Boolean =
        _windows.value[windowId]?.let { it.generation == generation && it.presentationRevision == revision } == true

    fun setContentReady(windowId: WindowId, generation: Int, revision: Int, ready: Boolean) {
        updateSurface(windowId, generation, revision, ready, failed = false)
    }

    internal fun surfaceAttachFailed(windowId: WindowId, generation: Int, revision: Int) {
        updateSurface(windowId, generation, revision, ready = false, failed = true)
    }

    private fun updateSurface(windowId: WindowId, generation: Int, revision: Int, ready: Boolean, failed: Boolean) {
        _windows.update { current ->
            val record = current[windowId] ?: return@update current
            if (record.generation != generation ||
                record.presentationRevision != revision || record.state == WindowState.CLOSING ||
                (record.contentReady == ready && record.surfaceAttachFailed == failed)) return@update current
            current + (windowId to record.copy(contentReady = ready, surfaceAttachFailed = failed))
        }
    }

    /** Late app_id refresh (clients often set it after creation). */
    fun updateAppId(windowId: WindowId, appId: String) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.appId == appId) m else m + (windowId to r.copy(appId = appId))
        }
    }

    /** Client title change (native side truncates to 128 chars). */
    fun updateTitle(windowId: WindowId, title: String) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.title == title) m else m + (windowId to r.copy(title = title))
        }
    }

    fun updateMetadata(windowId: WindowId, appId: String, title: String?) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            val sameApp = r.appId == appId
            val updatedTitle = title ?: r.title
            if (sameApp && r.title == updatedTitle) m
            else m + (windowId to r.copy(
                appId = appId,
                title = updatedTitle,
                applicationName = r.applicationName.takeIf { sameApp },
                nameSource = if (sameApp) r.nameSource else "fallback",
            ))
        }
    }

    fun updatePeerPid(windowId: WindowId, pid: Int) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.peerPid == pid) m else m + (windowId to r.copy(peerPid = pid))
        }
    }

    /** Ignore stale IO results after a close or metadata change. */
    fun updateApplicationName(windowId: WindowId, appId: String?, title: String?, pid: Int, name: String?, source: String) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.appId != appId || r.title != title || r.peerPid != pid ||
                (r.applicationName == name && r.nameSource == source)) m
            else m + (windowId to r.copy(applicationName = name, nameSource = source))
        }
    }

    /** xdg parent change; `parentId` is the parent's business WindowId. */
    fun updateParent(windowId: WindowId, parentId: String?) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            val target = parentId ?: PARENT_ID_MAIN
            if (r.parentId == target) m else m + (windowId to r.copy(parentId = target))
        }
        relationships.incrementAndGet()
    }

    /** Visibility tier from the PICO container state (0 hidden, 1 visible, 2 focused). */
    fun updateVisibility(windowId: WindowId, level: Int) {
        _windows.update { m ->
            val r = m[windowId] ?: return@update m
            if (r.visibility == level) m else m + (windowId to r.copy(visibility = level))
        }
    }


    /** Invoked for every container close (user button, host API, failure). */
    var onClosed: ((WindowId) -> Unit)? = null
}
