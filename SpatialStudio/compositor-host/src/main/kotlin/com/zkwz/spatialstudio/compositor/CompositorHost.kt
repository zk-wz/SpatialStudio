package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.windowhost.GuestDragAction
import com.zkwz.spatialstudio.windowhost.GuestDragRequest
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.LinuxImeTarget
import com.zkwz.spatialstudio.windowhost.LinuxSurfaceSink
import com.zkwz.spatialstudio.windowhost.LinuxWindowSizing
import com.zkwz.spatialstudio.windowhost.PARENT_ID_MAIN
import com.zkwz.spatialstudio.windowhost.PointerAxisSource
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface CompositorState {
    data object Stopped : CompositorState
    data object Starting : CompositorState
    data object Running : CompositorState
    data class Failed(val errorCode: Int, val detail: String) : CompositorState
}

internal data class SurfaceEndpoint(val handle: Long, val generation: Int, val revision: Int) {
    fun matches(surfaceHandle: Long, presentationRevision: Int): Boolean =
        handle == surfaceHandle && revision == presentationRevision
}

/**
 * Host-side compositor lifecycle + the LinuxSurfaceSink implementation.
 *
 * - `start()` is single-flight; native startup and teardown run on IO.
 * - Upcalls arrive on the compositor thread and are marshaled to the main
 *   thread (PICO container calls happen on main).
 * - Surface handles are allocated by the native side and tracked per window.
 */
class CompositorHost(
    private val windowHost: SpatialWindowHost,
    private val config: CompositorStartConfig,
    private val xkbManager: XkbManager,
    private val guestRecording: () -> Boolean,
    /** Supervisor launch lookup by guest pid (null pid = unknown). */
    private val launchLookup: (Int) -> String? = { null },
    /** Escalation terminus: stop a launch by id (idempotent in the supervisor). */
    private val stopLaunch: (String) -> Unit = {},
    /** In-memory catalog snapshot only: queried synchronously on the compositor thread. */
    private val fixedWindowResizeLookup: (String) -> Boolean = { false },
) : LinuxSurfaceSink {

    var chineseInput: com.zkwz.spatialstudio.windowhost.ChineseInputController? = null

    private data class ClientResizeRequest(
        val width: Int,
        val height: Int,
        val transientOverflow: Boolean,
        val clientGeometryChanged: Boolean = false,
    )

    private data class WindowRequest(
        val id: String,
        val appId: String,
        val pid: Int,
        val parentId: String?,
        val sizing: LinuxWindowSizing,
        val fixedRender: Size?,
        val revision: Int,
        val preparing: Boolean,
        val title: String? = null,
    )

    // Main-thread only. Native grants a toplevel one initial presentation request per revision.
    private val deferredWindows = linkedMapOf<String, WindowRequest>()
    private var deferredWindowDrain: Job? = null

    private val _state = MutableStateFlow<CompositorState>(CompositorState.Stopped)
    val state: StateFlow<CompositorState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val started = AtomicBoolean(false)
    private val lifecycleAdmission = Any()
    private var startup: CompletableDeferred<Unit>? = null
    private var sessionStopActive = false
    private var sessionStopToken = 0L
    private var finishingSessionStop = false
    private class ContentGeometry(val width: Int, val height: Int) {
        var pointerX = width / 2f
        var pointerY = height / 2f
    }
    private val contentGeometry = mutableMapOf<WindowId, ContentGeometry>()
    private val surfaceHandles = ConcurrentHashMap<String, SurfaceEndpoint>()
    private val pendingClientResizes = ConcurrentHashMap<String, ClientResizeRequest>()
    private val imeTargets = ConcurrentHashMap<String, LinuxImeTarget>()
    // Main-thread snapshot survives Activity recreation and a late target attach.
    private data class ImeState(val windowId: String, val purpose: Int, val hint: Int, val qt: Boolean, val cursor: IntArray? = null)
    private var currentIme: ImeState? = null
    private val focusedWindows = ConcurrentHashMap.newKeySet<String>()
    private val pointerButtons = PointerButtonOwnership()
    private val guestDrag = GuestDragState()
    private var audioSink: AudioSink? = null
    private val outputSpectrum = OutputSpectrum()
    val guestSpectrum: com.zkwz.spatialstudio.runtime.api.GuestSpectrum get() = outputSpectrum
    private val listener = object : CompositorNative.CompositorListener {
        override fun onWindowRequest(
            windowId: String,
            appId: String,
            pid: Int,
            parentId: String?,
            width: Int,
            height: Int,
            naturalWidth: Int,
            naturalHeight: Int,
            minWidth: Int,
            minHeight: Int,
            maxWidth: Int,
            maxHeight: Int,
            presentationRevision: Int,
            preparing: Boolean,
        ): Int {
            // Native and the queued presentation must agree even if the catalog changes in between.
            val fixedRender = if (!preparing && fixedWindowResizeLookup(appId))
                Size(naturalWidth, naturalHeight) else null
            val sizing = LinuxWindowSizing(width, height, minWidth, minHeight, maxWidth, maxHeight)
            val queued = mainHandler.post {
                val request = WindowRequest(windowId, appId, pid, parentId, sizing, fixedRender,
                    presentationRevision, preparing)
                if (windowHost.workspace.state.value.switching || deferredWindows.isNotEmpty()) {
                    deferredWindows[windowId] = request.copy(title = deferredWindows[windowId]?.title)
                    scheduleDeferredWindowDrain()
                } else {
                    presentWindowRequest(request)
                }
            }
            return when {
                !queued -> CompositorNative.REQUEST_NOT_QUEUED
                fixedRender != null -> CompositorNative.REQUEST_FIXED
                else -> CompositorNative.REQUEST_DYNAMIC
            }
        }

        override fun onWindowSurfaceAttachFailed(windowId: String, surfaceHandle: Long, presentationRevision: Int): Boolean =
            mainHandler.post {
                val endpoint = surfaceHandles[windowId] ?: return@post
                if (!endpoint.matches(surfaceHandle, presentationRevision)) return@post
                surfaceHandles.remove(windowId)
                val id = WindowId(windowId)
                contentGeometry.remove(id)
                windowHost.onLinuxSurfaceAttachFailed(id, endpoint.generation, presentationRevision)
            }

        override fun onWindowFrameSubmitted(windowId: String, surfaceHandle: Long, presentationRevision: Int, serial: Long,
            contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int,
            renderLeft: Int, renderTop: Int, renderWidth: Int, renderHeight: Int): Boolean =
            mainHandler.post {
                val endpoint = surfaceHandles[windowId] ?: return@post
                if (!endpoint.matches(surfaceHandle, presentationRevision)) return@post
                val accepted = windowHost.onLinuxFrameSubmitted(WindowId(windowId), endpoint.generation, presentationRevision,
                    contentLeft, contentTop, contentWidth, contentHeight,
                    renderLeft, renderTop, renderWidth, renderHeight)
                CompositorNative.nativeFramePresented(windowId, surfaceHandle, serial, accepted)
            }

        override fun onWindowResizeRequest(
            windowId: String,
            width: Int,
            height: Int,
            transientOverflow: Boolean,
        ) {
            if (width <= 0 || height <= 0) return
            // Serialize with the initial natural-size request: a later client
            // geometry commit must win even before the loading Surface exists.
            mainHandler.post {
                pendingClientResizes[windowId] =
                    ClientResizeRequest(width, height, transientOverflow, clientGeometryChanged = !transientOverflow)
                dispatchPendingClientResize(windowId)
            }
        }

        override fun onWindowMinimizeRequest(windowId: String, presentationRevision: Int) {
            mainHandler.post {
                windowHost.minimizeLinuxWindow(WindowId(windowId), presentationRevision)
            }
        }

        override fun onWindowClose(windowId: String): Boolean =
            mainHandler.post {
                deferredWindows.remove(windowId)
                pendingClientResizes.remove(windowId)
                try {
                    windowHost.finishGuestWindow(WindowId(windowId), this@CompositorHost::onWindowContainerClosed)
                } catch (e: Exception) {
                    StructuredLog.event(
                        LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.CONTAINER_CLOSE_REQUEST,
                        windowId = windowId, result = "error",
                        errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
                        fields = mapOf("detail" to (e.message ?: "")),
                    )
                }
            }

        override fun onCloseEscalated(windowId: String, launchId: String?, stage: String) {
            mainHandler.post {
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.CLOSE_ESCALATED,
                    windowId = windowId, result = "ok",
                    fields = mapOf(
                        "stage" to stage,
                        "launchId" to (launchId ?: ""),
                    ),
                )
                // only the TERM stage reaches the supervisor; liveness is
                // checked inside stopLaunch (idempotent, no pid guessing)
                if (stage == "term_sent" && launchId != null) {
                    stopLaunch(launchId)
                }
            }
        }

        override fun onWindowParentChanged(windowId: String, parentId: String?) {
            mainHandler.post {
                deferredWindows[windowId]?.let { deferredWindows[windowId] = it.copy(parentId = parentId) }
                windowHost.registry.updateParent(WindowId(windowId), parentId)
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.WINDOW_PARENT,
                    windowId = windowId, result = "ok",
                    fields = mapOf("parentId" to (parentId ?: "")),
                )
            }
        }

        private fun retirePresentation(windowId: String, revision: Int) {
            if (deferredWindows[windowId]?.let { it.revision < revision } == true) {
                deferredWindows.remove(windowId)
                pendingClientResizes.remove(windowId)
            }
            val id = WindowId(windowId)
            val record = windowHost.registry.windows.value[id]
            if (record != null && record.presentationRevision < revision) {
                releasePointerButtons(windowId, android.os.SystemClock.uptimeMillis())
                focusedWindows.remove(windowId)
                imeTargets[windowId]?.onImeDisable()
                pendingClientResizes.remove(windowId)
                onSurfaceGone(id)
                try {
                    windowHost.retireLinuxWindow(id, revision)
                } catch (_: Exception) {
                    // The host retains the exact failed retirement tag and logs the SDK error.
                    return
                }
            }
        }

        override fun onWindowUnmapped(windowId: String, revision: Int) {
            mainHandler.post {
                retirePresentation(windowId, revision)
            }
        }

        override fun onWindowPresentationChanged(windowId: String, embedded: Boolean, revision: Int) {
            mainHandler.post {
                if (embedded) retirePresentation(windowId, revision)
                StructuredLog.event(LogLevel.INFO, Component.NATIVE_BRIDGE, "window_presentation_changed",
                    windowId = windowId, fields = mapOf("embedded" to embedded.toString(), "revision" to revision.toString()))
            }
        }

        override fun onWindowMetadataChanged(windowId: String, appId: String, title: String) {
            mainHandler.post {
                deferredWindows[windowId]?.let { deferredWindows[windowId] = it.copy(appId = appId, title = title) }
                windowHost.registry.updateMetadata(WindowId(windowId), appId, title)
                StructuredLog.event(
                    LogLevel.DEBUG, Component.NATIVE_BRIDGE, Events.WINDOW_TITLE,
                    windowId = windowId,
                    fields = mapOf("titleLength" to title.length.toString(), "appId" to appId),
                )
            }
        }

        override fun onWindowRejected(windowId: String, reason: String) {
            mainHandler.post {
                deferredWindows.remove(windowId)
                pendingClientResizes.remove(windowId)
                StructuredLog.event(
                    LogLevel.WARN, Component.NATIVE_BRIDGE, Events.WINDOW_REJECTED,
                    windowId = windowId, result = "error",
                    fields = mapOf("reason" to reason),
                )
            }
        }


        override fun onFatal(errorCode: Int, detail: String) {
            mainHandler.post {
                clearDeferredWindows()
                surfaceHandles.clear()
                contentGeometry.clear()
                pendingClientResizes.clear()
                guestDrag.clear()?.let { windowHost.endGuestDrag(it) }
                pointerButtons.clear()
                clearImeState()
                _state.value = CompositorState.Failed(errorCode, detail)
                StructuredLog.event(
                    LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.COMPOSITOR_FATAL,
                    result = "error", errorCode = ErrorCode(errorCode),
                    fields = mapOf("detail" to detail),
                )
            }
        }

        override fun onImeEnable(windowId: String, purpose: Int, hint: Int) {
            mainHandler.post { enableEditor(windowId, purpose, hint) }
        }

        override fun onImeDisable(windowId: String) {
            mainHandler.post { disableEditor(windowId) }
        }

        override fun onImeCursor(windowId: String, x: Int, y: Int, width: Int, height: Int, bufferWidth: Int, bufferHeight: Int) {
            mainHandler.post { moveEditor(windowId, x, y, width, height, bufferWidth, bufferHeight) }
        }

        override fun onGuestCopy(bytes: ByteArray, mime: String, copiedAt: Long, system: Boolean, history: Boolean) {
            if (focusedWindows.isEmpty()) return
            // Called only by a bounded native pipe worker. Keep its lease until the private copy finishes;
            // never accumulate an unbounded main-handler queue of 16 MiB arrays.
            kotlinx.coroutines.runBlocking(Dispatchers.Main.immediate) {
                if (focusedWindows.isEmpty()) return@runBlocking
                windowHost.noteClipboard.guestCopy(bytes, mime, copiedAt, system, history)
            }
        }

        override fun onDragStarted(dragId: String, windowId: String, button: Int) {
            val request = GuestDragRequest(dragId, windowId, button)
            // Claim the lease on receipt, before the posted UI task: queued
            // focus/CANCEL events must not erase the original press owner.
            if (!guestDrag.begin(request)) {
                sendGuestDragEvent(dragId, null, GuestDragAction.CANCEL, 0f, 0f, android.os.SystemClock.uptimeMillis())
                return
            }
            mainHandler.post {
                if (guestDrag.current() != request) return@post
                val sourceButtonOwned = pointerButtons.owns(windowId, button)
                val accepted = sourceButtonOwned && windowHost.startGuestDrag(request)
                StructuredLog.event(LogLevel.INFO, Component.NATIVE_BRIDGE, "guest_drag_host_start", windowId = windowId,
                    fields = mapOf("dragId" to dragId, "accepted" to accepted.toString(),
                        "sourceButtonOwned" to sourceButtonOwned.toString(), "version" to "1"))
                onGuestDragEvent(dragId, null,
                    if (accepted) GuestDragAction.STARTED else GuestDragAction.CANCEL,
                    0f, 0f, android.os.SystemClock.uptimeMillis())
            }
        }

        override fun onDragEnded(dragId: String, accepted: Boolean) {
            mainHandler.post {
                val request = guestDrag.finish(dragId) ?: return@post
                // Native already ended the grab and released the held buttons.
                pointerButtons.clear()
                windowHost.endGuestDrag(request)
                StructuredLog.event(LogLevel.INFO, Component.NATIVE_BRIDGE, "guest_drag_finished", windowId = request.sourceWindowId,
                    fields = mapOf("dragId" to dragId, "accepted" to accepted.toString(), "version" to "1"))
            }
        }

        override fun onDragIcon(dragId: String, width: Int, height: Int, rgba: ByteArray) {
            if (width !in 1..512 || height !in 1..512 || rgba.size != width * height * 4) return
            mainHandler.post {
                val request = guestDrag.current()?.takeIf { it.dragId == dragId } ?: return@post
                windowHost.updateGuestDragIcon(request, width, height, rgba)
            }
        }
    }

    private fun scheduleDeferredWindowDrain() {
        if (deferredWindowDrain != null) return
        deferredWindowDrain = CoroutineScope(Dispatchers.Main).launch {
            windowHost.workspace.state.first { !it.switching }
            onWindowCallbackQueue {
                deferredWindowDrain = null
                if (windowHost.workspace.state.value.switching) {
                    if (deferredWindows.isNotEmpty()) scheduleDeferredWindowDrain()
                } else {
                    val requests = deferredWindows.values.toList()
                    deferredWindows.clear()
                    requests.forEach { presentWindowRequest(it, deferred = true) }
                }
            }
        }
    }

    private fun clearDeferredWindows() {
        deferredWindowDrain?.cancel()
        deferredWindowDrain = null
        deferredWindows.clear()
    }

    private fun presentWindowRequest(request: WindowRequest, deferred: Boolean = false) {
        val id = WindowId(request.id)
        val sizing = request.sizing
        val parent = request.parentId ?: PARENT_ID_MAIN
        try {
            val current = windowHost.registry.windows.value[id]
            if (current != null && current.presentationRevision == request.revision) {
                windowHost.registry.updateMetadata(id, request.appId, request.title)
                if (!request.preparing) {
                    windowHost.updateLinuxWindowSizing(id, sizing, request.revision, request.fixedRender)
                    windowHost.onLinuxMapped(id, request.revision)
                    val resize = ClientResizeRequest(sizing.width, sizing.height, false)
                    if (deferred) pendingClientResizes.putIfAbsent(request.id, resize)
                    else pendingClientResizes[request.id] = resize
                    dispatchPendingClientResize(request.id)
                }
            } else {
                windowHost.openLinuxWindow(id, parent, sizing, request.appId,
                    peerPid = request.pid, presentationRevision = request.revision, fixedRender = request.fixedRender,
                    guestMapped = !request.preparing)
                request.title?.let { windowHost.registry.updateTitle(id, it) }
            }
            launchLookup(request.pid)?.let { CompositorNative.nativeSetLaunchId(request.id, it) }
            StructuredLog.event(
                LogLevel.INFO, Component.NATIVE_BRIDGE, Events.CONTAINER_OPEN_REQUEST,
                windowId = request.id, result = "ok",
                fields = mapOf(
                    "appId" to request.appId,
                    "pid" to request.pid.toString(),
                    "parentId" to parent,
                    "initialSize" to "${sizing.width}x${sizing.height}",
                    "minSize" to "${sizing.minWidth}x${sizing.minHeight}",
                    "maxSize" to "${sizing.maxWidth}x${sizing.maxHeight}",
                    "deferredForWorkspace" to deferred.toString(),
                ),
            )
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.CONTAINER_OPEN_REQUEST,
                windowId = request.id, result = "error",
                errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
                fields = mapOf("detail" to (e.message ?: "")),
            )
        }
    }

    /** Single-flight start; idempotent when already started/starting. */
    fun start(scope: CoroutineScope = CoroutineScope(Dispatchers.IO)) {
        val ready = synchronized(lifecycleAdmission) {
            if (sessionStopActive || !started.compareAndSet(false, true)) return
            _state.value = CompositorState.Starting
            CompletableDeferred<Unit>().also { startup = it }
        }
        scope.launch(Dispatchers.IO) {
            try {
                if (!xkbManager.ensureExtracted()) {
                    _state.value = CompositorState.Failed(
                        ErrorCode.COMPOSITOR_START_FAILED.code,
                        "xkb data unavailable",
                    )
                    started.set(false)
                    return@launch
                }
                val initialBudget = windowHost.initialLinuxWindowBudget()
                val result = CompositorNative.nativeStart(
                    config.toJson(
                        initialBudget.contentWidthPx,
                        initialBudget.contentHeightPx,
                        initialBudget.transparentEdgePx,
                    ), listener,
                )
                val ok = result?.contains("\"ok\":true") == true
                if (ok) {
                    _state.value = CompositorState.Running
                    val fifo = java.io.File(config.socketDir, "audio.pcm")
                    audioSink = AudioSink(fifo, outputSpectrum, guestRecording).also { it.start() }
                    StructuredLog.event(
                        LogLevel.INFO, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                        result = "ok", fields = mapOf("call" to "compositorStart"),
                    )
                } else {
                    _state.value = CompositorState.Failed(
                        ErrorCode.COMPOSITOR_START_FAILED.code,
                        result ?: "null result",
                    )
                    StructuredLog.event(
                        LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                        result = "error", errorCode = ErrorCode.COMPOSITOR_START_FAILED,
                        fields = mapOf("detail" to (result ?: "null result")),
                    )
                    started.set(false)
                }
            } catch (e: UnsatisfiedLinkError) {
                _state.value = CompositorState.Failed(
                    ErrorCode.NATIVE_LOAD_FAILED.code,
                    e.message ?: "",
                )
                StructuredLog.event(
                    LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                    result = "error", errorCode = ErrorCode.NATIVE_LOAD_FAILED,
                    fields = mapOf("detail" to (e.message ?: "")),
                )
                started.set(false)
            }
        }.invokeOnCompletion { ready.complete(Unit) }
    }

    /** This is an observation, not a reservation against future guest-created windows. */
    fun observeWindowsForStop(): NativeWindowObservation {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Window query must run on IO" }
        return nativeWindowObservation(CompositorNative.nativeCountToplevels())
    }

    /** Queue behind this listener's own Handler posts (not a different async Main dispatcher). */
    suspend fun confirmHostWindowsClosed(check: () -> Boolean): Boolean = onWindowCallbackQueue(check)

    private suspend fun <T> onWindowCallbackQueue(action: () -> T): T = suspendCancellableCoroutine { continuation ->
        val queued = mainHandler.post {
            if (continuation.isActive) {
                try { continuation.resume(action()) }
                catch (error: Throwable) { continuation.resumeWithException(error) }
            }
        }
        if (!queued) continuation.resumeWithException(IllegalStateException("Window callback queue unavailable"))
    }

    /** Acquired on IO before the caller can suspend; a positive token must be finished. */
    fun beginSessionStop(discardWindows: Boolean = false): Long {
        check(Looper.myLooper() != Looper.getMainLooper())
        synchronized(lifecycleAdmission) {
            if (sessionStopActive || _state.value == CompositorState.Starting) return 0
            sessionStopActive = true
        }
        var token = 0L
        try {
            token = CompositorNative.nativeBeginSessionStop(discardWindows)
            if (token > 0) synchronized(lifecycleAdmission) { sessionStopToken = token }
            return token
        } finally {
            if (token <= 0) synchronized(lifecycleAdmission) { sessionStopActive = false }
        }
    }

    suspend fun finishSessionStop(token: Long, stopped: Boolean) {
        if (token <= 0) return
        synchronized(lifecycleAdmission) {
            check(sessionStopActive && sessionStopToken == token && !finishingSessionStop) { "Stale compositor stop permit" }
            finishingSessionStop = true
        }
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                check(CompositorNative.nativeFinishSessionStop(token, stopped)) { "Compositor stop cleanup unconfirmed" }
                if (stopped) {
                    audioSink?.stop()
                    audioSink = null
                    onWindowCallbackQueue {
                        surfaceHandles.clear()
                        contentGeometry.clear()
                        pendingClientResizes.clear()
                        clearDeferredWindows()
                        clearImeState()
                        pointerButtons.clear()
                        guestDrag.clear()?.let { windowHost.endGuestDrag(it) }
                        _state.value = CompositorState.Stopped
                        started.set(false)
                    }
                }
            } finally {
                synchronized(lifecycleAdmission) {
                    sessionStopActive = false
                    sessionStopToken = 0
                    finishingSessionStop = false
                }
            }
        }
    }

    fun stop() {
        val ready = synchronized(lifecycleAdmission) {
            if (sessionStopActive) return
            sessionStopActive = true
            startup
        }
        // nativeStop joins the compositor thread: never block the main
        // thread on it (ANR risk); marshal the blocking call to IO and only
        // touch UI state back on main.
        CoroutineScope(Dispatchers.IO).launch {
            ready?.await()
            CompositorNative.nativeStop()
            audioSink?.stop()
            audioSink = null
            mainHandler.post {
                surfaceHandles.clear()
                contentGeometry.clear()
                pendingClientResizes.clear()
                clearDeferredWindows()
                clearImeState()
                pointerButtons.clear()
                guestDrag.clear()?.let { windowHost.endGuestDrag(it) }
                _state.value = CompositorState.Stopped
                started.set(false)
                synchronized(lifecycleAdmission) { sessionStopActive = false }
            }
        }
    }

    // ------------------------------------------------------------------
    // LinuxSurfaceSink implementation (main thread)
    // ------------------------------------------------------------------

    override fun onSurfaceReady(
        windowId: WindowId,
        surface: Surface,
        width: Int,
        height: Int,
        contentCornerRadiusPx: Int,
        renderWidth: Int,
        renderHeight: Int,
    ) {
        val record = windowHost.registry.windows.value[windowId] ?: return
        if (surfaceHandles.containsKey(windowId.raw)) onSurfaceGone(windowId)
        val handle = CompositorNative.nativeSurfaceReady(
            windowId.raw,
            surface,
            width,
            height,
            contentCornerRadiusPx,
            record.presentationRevision,
            renderWidth,
            renderHeight,
        )
        if (handle > 0) {
            surfaceHandles[windowId.raw] = SurfaceEndpoint(handle, record.generation, record.presentationRevision)
            setContentSize(windowId, width, height)
            dispatchPendingClientResize(windowId.raw)
        } else {
            contentGeometry.remove(windowId)
            windowHost.onLinuxSurfaceAttachFailed(windowId, record.generation, record.presentationRevision)
        }
    }

    override suspend fun freezeFrame(windowId: WindowId, revision: Int, width: Int, height: Int,
        full: Surface, thumbnail: Surface, thumbnailWidth: Int, thumbnailHeight: Int): Boolean {
        val endpoint = surfaceHandles[windowId.raw] ?: return false
        if (endpoint.revision != revision || !windowHost.registry.ownsEndpoint(windowId, endpoint.generation, revision)) return false
        val complete = kotlinx.coroutines.withContext(Dispatchers.IO) {
            CompositorNative.nativeFreezeFrame(windowId.raw, endpoint.handle, revision, width, height,
                full, thumbnail, thumbnailWidth, thumbnailHeight)
        }
        return complete && surfaceHandles[windowId.raw] == endpoint &&
            windowHost.registry.ownsEndpoint(windowId, endpoint.generation, revision)
    }

    private fun dispatchPendingClientResize(windowId: String) {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "PICO client resize must run on the main thread"
        }
        if (windowId in deferredWindows) return
        val request = pendingClientResizes[windowId] ?: return
        if (
            !windowHost.resizeLinuxClientWindow(
                WindowId(windowId),
                request.width,
                request.height,
                request.transientOverflow,
                request.clientGeometryChanged,
            )
        ) return
        if (!pendingClientResizes.remove(windowId, request)) {
            mainHandler.post { dispatchPendingClientResize(windowId) }
        }
        StructuredLog.event(
            LogLevel.INFO,
            Component.NATIVE_BRIDGE,
            Events.SURFACE_CHANGED,
            windowId = windowId,
            result = "ok",
            fields = mapOf(
                "state" to "client_geometry_resize_dispatched",
                "requestedContentSize" to "${request.width}x${request.height}",
                "transientOverflow" to request.transientOverflow.toString(),
            ),
        )
    }

    override fun onFeatherTransition(windowId: WindowId,width: Int,height: Int,mask: android.hardware.HardwareBuffer?,previous: android.hardware.HardwareBuffer?,blend: Float) {
        val handle = surfaceHandles[windowId.raw]?.handle ?: return
        if(!blend.isFinite() || listOfNotNull(mask,previous).any {it.isClosed || it.width!=256 || it.height!=224})return
        CompositorNative.nativeFeatherMask(4,windowId.raw,handle,width,height,mask,previous,blend.coerceIn(0f,1f))
    }

    override fun onFeatherContours(windowId: WindowId,width: Int,height: Int,current: List<com.zkwz.spatialstudio.windowhost.LinuxFeatherSample>,previous: List<com.zkwz.spatialstudio.windowhost.LinuxFeatherSample>,blend: Float) {
        val handle = surfaceHandles[windowId.raw]?.handle ?: return
        if (!blend.isFinite() || current.size > 3 || previous.size > 3) return
        fun invalid(it: com.zkwz.spatialstudio.windowhost.LinuxFeatherSample) =
            it.generation <= 0 || it.buffer.isClosed || it.buffer.width != 256 || it.buffer.height != 224 ||
                it.matrix.size != 9 || it.matrix.any { v -> !v.isFinite() }
        if (current.any(::invalid) || previous.any(::invalid)) return
        val count = current.size + previous.size
        val generations = LongArray(count)
        val matrices = FloatArray(count * 9)
        val buffers = Array(count) { index ->
            val sample = if (index < current.size) current[index] else previous[index - current.size]
            generations[index] = sample.generation
            for (row in 0 until 9) matrices[index * 9 + row] = sample.matrix[row]
            sample.buffer
        }
        CompositorNative.nativeFeatherContours(5, windowId.raw, handle, width, height, current.size,
            buffers, generations, matrices, blend.coerceIn(0f, 1f))
    }

    override fun onFeatherBlend(windowId: WindowId,width: Int,height: Int,blend: Float) {
        val handle = surfaceHandles[windowId.raw]?.handle ?: return
        if(blend.isFinite())CompositorNative.nativeFeatherBlend(4,windowId.raw,handle,width,height,blend.coerceIn(0f,1f))
    }

    override fun onEdgeFade(windowId: WindowId, left: Boolean, right: Boolean, top: Boolean, bottom: Boolean,
        fraction: Float) {
        if (fraction.isFinite()) CompositorNative.nativeEdgeFade(windowId.raw, left, right, top, bottom,
            fraction.coerceIn(0f, 1f))
    }

    override fun onSurfaceSizeChanged(windowId: WindowId, width: Int, height: Int,
        renderWidth: Int, renderHeight: Int) {
        if (width <= 0 || height <= 0) return
        if (!surfaceHandles.containsKey(windowId.raw)) return
        setContentSize(windowId, width, height)
        CompositorNative.nativeResizeWindow(windowId.raw, width, height, renderWidth, renderHeight)
    }

    override fun onSurfaceGone(windowId: WindowId) {
        if (guestDrag.usesWindow(windowId.raw)) cancelGuestDrag()
        contentGeometry.remove(windowId)
        val handle = surfaceHandles.remove(windowId.raw)?.handle ?: return
        CompositorNative.nativeSurfaceGone(windowId.raw, handle)
    }

    /** Normal close intent, not a container teardown or permission to escalate. */
    override fun requestApplicationClose(windowId: WindowId) {
        CompositorNative.nativeRequestApplicationClose(windowId.raw)
    }

    override fun forceStopApplication(windowId: WindowId) {
        CompositorNative.nativeForceStopApplication(windowId.raw)
    }

    override fun onWindowContainerClosed(windowId: WindowId) {
        if (guestDrag.usesWindow(windowId.raw)) cancelGuestDrag()
        releasePointerButtons(windowId.raw, android.os.SystemClock.uptimeMillis())
        CompositorNative.nativeCloseWindow(windowId.raw)
    }

    override fun onPointerAt(
        windowId: WindowId, x: Float, y: Float, timeMs: Long,
        vertical: Float, horizontal: Float, source: PointerAxisSource?,
    ) {
        val factor = source?.let { windowHost.mouseWheelMode.factorFor(it) } ?: 1f
        val motion = guestDrag.current() == null
        if (motion) rememberPointer(windowId, x, y)
        CompositorNative.nativePointerAt(
            windowId.raw, timeMs.toInt(), motion, x.toDouble(), y.toDouble(),
            (vertical * factor).toDouble(), (horizontal * factor).toDouble(), source?.wireValue ?: -1,
        )
    }

    private fun rememberPointer(windowId: WindowId, x: Float, y: Float) {
        val geometry = contentGeometry[windowId] ?: return
        geometry.pointerX = x
        geometry.pointerY = y
    }

    override fun pointerInView(windowId: WindowId, width: Int, height: Int): android.graphics.RectF? {
        val geometry = contentGeometry[windowId] ?: return null
        val x = geometry.pointerX * width / geometry.width
        val y = geometry.pointerY * height / geometry.height
        return android.graphics.RectF(x, y, x, y)
    }

    override fun scrollByKey(windowId: WindowId, vertical: Float, timeMs: Long) {
        val geometry = contentGeometry[windowId] ?: return
        // The single seat may still point at another window. Position and wheel use separate frames.
        CompositorNative.nativePointerAt(windowId.raw, timeMs.toInt(), guestDrag.current() == null,
            geometry.pointerX.toDouble(), geometry.pointerY.toDouble(),
            vertical.toDouble(), 0.0, PointerAxisSource.WHEEL.wireValue)
    }

    override fun onPointerMotion(windowId: WindowId, x: Float, y: Float, timeMs: Long) {
        if (guestDrag.current() != null) return
        rememberPointer(windowId, x, y)
        CompositorNative.nativePointerMotion(windowId.raw, x.toDouble(), y.toDouble(), timeMs.toInt())
    }

    override fun onPointerButton(windowId: WindowId, button: Int, pressed: Boolean, timeMs: Long) {
        if (guestDrag.current() != null) return
        val transitions = pointerButtons.route(windowId.raw, button, pressed)
        StructuredLog.event(
            LogLevel.DEBUG,
            Component.NATIVE_BRIDGE,
            Events.POINTER_BUTTON_ROUTE,
            windowId = windowId.raw,
            fields = mapOf(
                "button" to button.toString(),
                "pressed" to pressed.toString(),
                "timeMs" to timeMs.toString(),
                "transitions" to transitions.joinToString(separator = ",") {
                    "${it.windowId}:${it.button}:${it.pressed}"
                },
            ),
        )
        transitions.forEachIndexed { index, transition ->
            CompositorNative.nativePointerButton(
                transition.windowId,
                transition.button,
                transition.pressed,
                timeMs.toInt(),
            )
            // A press in another Activity repairs a missing release first.
            // Finish that old client's batch before starting the new grab.
            if (index < transitions.lastIndex) {
                CompositorNative.nativePointerFrame(transition.windowId, timeMs.toInt())
            }
        }
    }

    override fun onPointerAxis(
        windowId: WindowId,
        vertical: Float,
        horizontal: Float,
        source: PointerAxisSource,
        timeMs: Long,
    ) {
        val factor = windowHost.mouseWheelMode.factorFor(source)
        CompositorNative.nativePointerAxis(
            windowId.raw,
            (vertical * factor).toDouble(),
            (horizontal * factor).toDouble(),
            source.wireValue,
            timeMs.toInt(),
        )
    }

    override fun onPointerFrame(windowId: WindowId, timeMs: Long) {
        CompositorNative.nativePointerFrame(windowId.raw, timeMs.toInt())
    }

    override fun onKey(windowId: WindowId, scanCode: Int, pressed: Boolean, timeMs: Long) {
        if (chineseInput?.filterKey(windowId, scanCode, pressed, timeMs) == true) return
        CompositorNative.nativeKey(windowId.raw, scanCode, pressed, timeMs.toInt())
    }

    override fun onKeyRepeat(windowId: WindowId, scanCode: Int, timeMs: Long) {
        chineseInput?.repeatGuestKey(windowId, scanCode, timeMs)
    }

    private fun enableEditor(windowId: String, purpose: Int, hint: Int, qt: Boolean = false) {
        val bounds = currentIme?.takeIf { it.windowId == windowId }?.cursor
        currentIme = ImeState(windowId, purpose, hint, qt, bounds)
        chineseInput?.onEditor(windowId, true, purpose)
        imeTargets[windowId]?.let { target ->
            target.onImeEnable(purpose, hint, qt)
            // Configuration-only enables need not repeat an unchanged native rectangle.
            bounds?.let { target.onImeCursor(it[0], it[1], it[2], it[3], it[4], it[5]) }
        }
    }

    private fun disableEditor(windowId: String) {
        if (currentIme?.windowId == windowId) currentIme = null
        chineseInput?.onEditor(windowId, false)
        imeTargets[windowId]?.onImeDisable()
    }

    private fun moveEditor(windowId: String, x: Int, y: Int, width: Int, height: Int, bufferWidth: Int, bufferHeight: Int) {
        val state = currentIme?.takeIf { it.windowId == windowId } ?: return
        currentIme = state.copy(cursor = intArrayOf(x, y, width, height, bufferWidth, bufferHeight))
        imeTargets[windowId]?.onImeCursor(x, y, width, height, bufferWidth, bufferHeight)
    }

    var qtOutput: ((Long, String, Int?) -> Unit)? = null
    var qtDelete: ((Long, Int, Int) -> Unit)? = null
    private var qtState: org.json.JSONObject? = null
    private var qtFocus: WindowId? = null
    private var qtTarget: Pair<String, Long>? = null
    private var displayJob: Job? = null
    private var qtDisplay: String? = null

    // The satellite inherits the display owner's locked file. Only pair a Qt
    // editor with a focused surface on that same X display.
    private fun matchDisplay(id: WindowId) {
        val pid = windowHost.registry.windows.value[id]?.peerPid ?: return
        displayJob?.cancel()
        displayJob = CoroutineScope(Dispatchers.Main).launch {
            val display = kotlinx.coroutines.withContext(Dispatchers.IO) {
                java.io.File("/proc/$pid/fd").listFiles()?.firstNotNullOfOrNull { fd ->
                    runCatching {
                        val path = android.system.Os.readlink(fd.path)
                        if (path.endsWith("-x11/display")) fd.readText().trim() else null
                    }.getOrNull()
                }
            }
            qtDisplay = display
            if (display != null) updateQtEditor()
        }
    }

    fun qtEditorStatus(id: WindowId) = mapOf(
        "qtFocus" to (id == qtFocus), "qtContext" to (qtState != null),
        "qtDisplay" to (qtDisplay != null), "qtClientDisplay" to !qtState?.optString("display").isNullOrBlank(),
        "qtMatched" to (qtTarget?.first == id.raw), "qtEditor" to (currentIme?.windowId == id.raw),
        "qtCursor" to (qtState?.optJSONArray("rect")?.length() == 4),
    )

    fun qtEditor(state: org.json.JSONObject?) {
        qtState = state?.takeIf { it.optBoolean("active") }
        if (qtState != null && qtDisplay == null && displayJob?.isActive != true) qtFocus?.let(::matchDisplay)
        updateQtEditor()
    }

    private fun setContentSize(id: WindowId, width: Int, height: Int) {
        contentGeometry[id] = ContentGeometry(width, height)
        if (qtTarget?.first == id.raw) updateQtEditor()
    }

    private fun updateQtEditor() {
        val id = qtFocus
        val event = qtState
        val next = if (id != null && event != null && qtDisplay == event.optString("display"))
            id.raw to event.getLong("epoch") else null
        if (next != qtTarget) {
            qtTarget?.let { disableEditor(it.first) }
            qtTarget = next
        }
        if (next == null || event == null || id == null) return
        val purpose = if (event.optBoolean("password")) 8 else 0
        if (currentIme?.windowId != id.raw || currentIme?.purpose != purpose || currentIme?.qt != true) {
            enableEditor(id.raw, purpose, 0, qt = true)
        }
        val rect = event.optJSONArray("rect") ?: return
        val size = contentGeometry[id] ?: return
        if (rect.length() == 4) moveEditor(id.raw, rect.getInt(0), rect.getInt(1),
            rect.getInt(2), rect.getInt(3), size.width, size.height)
    }

    override fun onFocus(windowId: WindowId, focused: Boolean) {
        if (focused != (qtFocus == windowId)) {
            displayJob?.cancel()
            qtDisplay = null
            qtFocus = windowId.takeIf { focused }
            updateQtEditor()
            if (focused && qtState != null) matchDisplay(windowId)
        }
        chineseInput?.onFocus(windowId.raw, focused)
        if(focused)currentIme?.takeIf {it.windowId==windowId.raw}?.let {
            chineseInput?.onEditor(windowId.raw,true,it.purpose)
        }
        if (focused) {
            focusedWindows.add(windowId.raw)
        } else {
            focusedWindows.remove(windowId.raw)
            releasePointerButtons(windowId.raw, android.os.SystemClock.uptimeMillis())
        }
        CompositorNative.nativeFocus(windowId.raw, focused)
    }

    private fun releasePointerButtons(windowId: String, timeMs: Long) {
        if (guestDrag.protectsButtons(windowId)) return
        val releases = pointerButtons.releaseWindow(windowId)
        releases.forEach {
            CompositorNative.nativePointerButton(it.windowId, it.button, false, timeMs.toInt())
        }
        if (releases.isNotEmpty()) {
            CompositorNative.nativePointerFrame(windowId, timeMs.toInt())
        }
    }

    override fun onVisibility(windowId: WindowId, level: Int) {
        windowHost.registry.updateVisibility(windowId, level)
        CompositorNative.nativeSetWindowVisibility(windowId.raw, level)
    }

    override fun acceptsGuestDrag(dragId: String): Boolean = guestDrag.matches(dragId)
    override fun hasActiveGuestDrag(id: WindowId): Boolean = guestDrag.usesWindow(id.raw)

    override fun onGuestDragEvent(dragId: String, target: WindowId?, action: GuestDragAction, x: Float, y: Float, timeMs: Long) {
        if (!x.isFinite() || !y.isFinite()) return
        if (action == GuestDragAction.MOTION || action == GuestDragAction.DROP) {
            guestDrag.setTarget(dragId, target?.raw)
        }
        if (action == GuestDragAction.DROP || action == GuestDragAction.CANCEL) {
            if (!guestDrag.claimTerminal(dragId)) return
        } else if (!guestDrag.matches(dragId)) return
        sendGuestDragEvent(dragId, target, action, x, y, timeMs)
    }

    private fun sendGuestDragEvent(dragId: String, target: WindowId?, action: GuestDragAction, x: Float, y: Float, timeMs: Long) {
        CompositorNative.nativeDragEvent(1, dragId, target?.raw, action.wireValue, x.toDouble(), y.toDouble(), timeMs.toInt())
    }

    private fun cancelGuestDrag() {
        guestDrag.current()?.let { request ->
            onGuestDragEvent(request.dragId, null, GuestDragAction.CANCEL, 0f, 0f, android.os.SystemClock.uptimeMillis())
        }
    }

    override fun attachIme(windowId: WindowId, target: LinuxImeTarget) {
        imeTargets[windowId.raw] = target
        currentIme?.takeIf { it.windowId == windowId.raw }?.let { state ->
            chineseInput?.onEditor(windowId.raw,true,state.purpose)
            target.onImeEnable(state.purpose, state.hint, state.qt)
            state.cursor?.let { target.onImeCursor(it[0], it[1], it[2], it[3], it[4], it[5]) }
        }
    }

    private fun clearImeState() {
        displayJob?.cancel()
        qtTarget = null
        qtFocus = null
        qtDisplay = null
        qtState = null
        contentGeometry.clear()
        currentIme?.let { chineseInput?.onEditor(it.windowId, false) }
        currentIme = null
        imeTargets.values.forEach { it.onImeDisable() }
    }

    override fun detachIme(windowId: WindowId, target: LinuxImeTarget) {
        if (imeTargets.remove(windowId.raw, target)) target.onImeDisable()
    }

    override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {
        qtTarget?.let { qtOutput?.invoke(it.second, text, cursorBegin); return }
        CompositorNative.nativeImePreedit(text, cursorBegin, cursorEnd)
    }

    override fun imeCommit(text: String) {
        currentIme?.let { if (chineseInput?.filterCommit(it.windowId, text) == true) return }
        imeCommitDirect(text)
    }

    override fun imeCommitDirect(text: String) {
        qtTarget?.let { qtOutput?.invoke(it.second, text, null); return }
        CompositorNative.nativeImeCommit(text)
    }

    override fun imeDelete(before: Int, after: Int) {
        qtTarget?.let { qtDelete?.invoke(it.second, before, after); return }
        CompositorNative.nativeImeDelete(before, after)
    }

    override fun clipboardSet(text: String, copiedAt: Long) {
        CompositorNative.nativeClipboardSet(text, copiedAt)
    }

    override suspend fun selectedText(windowId: WindowId): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        CompositorNative.nativeReadPrimarySelection(windowId.raw)
    }

    override fun clipboardSetImage(png: ByteArray) {
        CompositorNative.nativeClipboardSetImage(png)
    }

    /** Debug/diagnostics: dump the compositor's window topology. */
    fun dumpTopology() {
        CompositorNative.nativeDumpTopology()
    }

    /** Debug-only framebuffer readback into the native JSONL. */
    fun readback(windowId: WindowId) {
        CompositorNative.nativeReadback(windowId.raw)
    }
}

data class CompositorStartConfig(
    val socketDir: String,
    val xkbConfigRoot: String?,
    val readbackEnabled: Boolean,
    val windowWidth: Int = 1920,
    val windowHeight: Int = 1080,
    /** Diagnostic only; GPU completion is always observed separately. */
    val rendererDrainTimeoutMs: Long = 5000,
    /** Owning spatial session id (`s-…`), recorded on every window model. */
    val sessionId: String? = null,
    /** Concurrent toplevel cap; above it new windows get xdg close. */
    val maxWindows: Int = 8,
    /** Frame-callback pacing for Visible windows in ms (Focused = 16). */
    val visiblePaceMs: Long = 16,
) {
    fun toJson(
        initialWindowMaxWidth: Int = 0,
        initialWindowMaxHeight: Int = 0,
        initialWindowTransparentEdgePx: Int = 0,
    ): String {
        val sb = StringBuilder()
        sb.append("{\"socketDir\":").append(jsonString(socketDir))
        sb.append(",\"xkbConfigRoot\":").append(
            if (xkbConfigRoot == null) "null" else jsonString(xkbConfigRoot!!),
        )
        sb.append(",\"sessionId\":").append(if (sessionId == null) "null" else jsonString(sessionId!!))
        sb.append(",\"maxWindows\":").append(maxWindows)
        sb.append(",\"visiblePaceMs\":").append(visiblePaceMs)
        sb.append(",\"readbackEnabled\":").append(readbackEnabled)
        sb.append(",\"windowWidth\":").append(windowWidth)
        sb.append(",\"windowHeight\":").append(windowHeight)
        sb.append(",\"initialWindowMaxWidth\":").append(initialWindowMaxWidth)
        sb.append(",\"initialWindowMaxHeight\":").append(initialWindowMaxHeight)
        sb.append(",\"initialWindowTransparentEdgePx\":").append(initialWindowTransparentEdgePx)
        sb.append(",\"rendererDrainTimeoutMs\":").append(rendererDrainTimeoutMs)
        sb.append("}")
        return sb.toString()
    }

    private fun jsonString(s: String): String {
        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }
}
