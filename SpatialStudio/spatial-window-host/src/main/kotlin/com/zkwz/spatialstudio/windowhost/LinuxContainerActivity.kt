package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch


private fun windowHost(activity: ComponentActivity): SpatialWindowHost =
    (activity.applicationContext as? SpatialWindowHostProvider)?.windowHost
        ?: throw IllegalStateException("SpatialWindowHostProvider not implemented by application")

private fun surfaceSink(activity: ComponentActivity): LinuxSurfaceSink? =
    (activity.applicationContext as? SpatialWindowHostProvider)?.surfaceSink

/**
 * Linux content window activity: an actual-container-size SurfaceView (G1-verified
 * pattern: plain ComponentActivity + SurfaceView, NOT SpatialStubActivity).
 *
 * Phase 3: surface lifecycle + input events are forwarded to the
 * [LinuxSurfaceSink] (compositor); the activity itself stays PICO-free logic.
 */
class LinuxContainerActivity : ComponentActivity() {

    private var windowId: WindowId? = null
    private var windowGeneration = 0
    private var windowPresentationRevision = 0
    private var containerStateObserver: Any? = null
    private var observable: com.pico.spatial.core.container.SpatialContainerStateObservable? = null
    private var spatialFocused: Boolean? = null
    private var lastReportedSpatialState: SpatialFocusState? = null
    private var imeView: LinuxImeView? = null
    private val imeSettingsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var surfaceView: SurfaceView
    private var guestDragEndpoint: LinuxGuestDrag? = null
    private val pressedKeys = linkedSetOf<Int>()
    private val pressedPointerButtons = linkedSetOf<Int>()
    private var touchLeftPressed = false
    private var picoWindowSizing: PicoWindowSizing? = null
    private var lastSurfaceWidth = 0
    private var lastSurfaceHeight = 0
    private var backPolicy = LinuxBackPolicy.PICO_SYSTEM
    private var claimedBackDownTime: Long? = null
    private lateinit var platformBackCallback: OnBackPressedCallback

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bundle = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)
        val windowIdRaw = bundle?.getString(BUNDLE_KEY_WINDOW_ID)
        if (windowIdRaw == null) {
            StructuredLog.event(
                LogLevel.ERROR, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                result = "error", errorCode = ErrorCode.SURFACE_INVALID,
                fields = mapOf("detail" to "missing window_id in container bundle"),
            )
            finish()
            return
        }
        val id = WindowId(windowIdRaw)
        windowGeneration = bundle?.getInt(BUNDLE_KEY_WINDOW_GENERATION, 0) ?: 0
        windowPresentationRevision = bundle?.getInt(BUNDLE_KEY_WINDOW_PRESENTATION_REVISION, 0) ?: 0
        if (!windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
            finish()
            return
        }
        val transparentEdgePx = bundle?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, 0)
            ?.coerceAtLeast(0) ?: 0
        val contentCornerRadiusPx = bundle?.getInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, 0)
            ?.coerceAtLeast(0) ?: 0
        backPolicy = LinuxBackPolicy.fromWireValue(bundle?.getString(BUNDLE_KEY_BACK_POLICY))
        windowId = id
        platformBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                dispatchPlatformBack()
            }
        }
        // PICO OS 6 sends the focused Activity a KEYCODE_BACK and subsequently
        // invokes Android's platform Back path for the same physical B press.
        // Consuming only dispatchKeyEvent therefore cannot keep a guest-owned
        // WindowContainer alive. Own both paths and correlate the duplicate.
        onBackPressedDispatcher.addCallback(this, platformBackCallback)
        windowHost(this).registry.onContainerOpened(id, windowGeneration)
        bindWindowLabel(windowHost(this).registry, id)
        picoWindowSizing = PicoWindowSizing(
            this,
            id,
            windowHost(this).currentLinuxWindowSizing(id, windowGeneration, windowPresentationRevision)
                ?: LinuxWindowSizingState(bundleWindowSizing(bundle)),
            transparentEdgePx,
        )
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                    windowId = id.raw, fields = mapOf("state" to event.name),
                )
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        sink()?.onFocus(id, true)
                        recomputeVisibility(id)
                        offerAndroidClipboard()
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        releasePressedInput(id)
                        sink()?.onFocus(id, false)
                        sink()?.onVisibility(id, 0)
                        imeView?.hideIme()
                    }
                    else -> Unit
                }
            },
        )

        // PICO container state (Phase 5 frame budget): focus/stage/sighted
        // drive the visible/hidden tiers (both visible tiers use 16 ms).
        // These are viewport/focus states, not eye-tracking measurements.
        // (R8-processed AAR: no Kotlin metadata, so the extension is called
        // as a Java static on the ContextExtKt facade.)
        try {
            // ContextExtKt's Kotlin metadata is stripped by R8 (unresolvable
            // from source); the static factory is invoked reflectively.
            val obsClass = Class.forName("com.pico.spatial.core.container.ContextExtKt")
            val factory = obsClass.getMethod(
                "getSpatialContainerStateObservable",
                android.app.Activity::class.java,
            )
            val obs = factory.invoke(null, this)
                as com.pico.spatial.core.container.SpatialContainerStateObservable
            val observer = object : com.pico.spatial.core.container.SpatialContainerStateObserver {
                override fun onStateChanged(
                    owner: com.pico.spatial.core.container.SpatialContainerStateOwner,
                    event: com.pico.spatial.core.container.SpatialContainerStateEvent,
                ) {
                    recomputeVisibility(id)
                }
            }
            obs.addObserver(observer)
            observable = obs
            containerStateObserver = observer
            recomputeVisibility(id)
        } catch (e: Throwable) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                windowId = id.raw,
                fields = mapOf("detail" to "container state observation unavailable: ${e.message}"),
            )
        }

        surfaceView = SurfaceView(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            // The native renderer publishes RGBA. Keep the Android layer
            // translucent so unavoidable PICO-floor padding is not flattened
            // to black before the spatial compositor receives it.
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    if (!windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
                    windowHost(this@LinuxContainerActivity).onLinuxSurfacePreparing(id, windowGeneration, windowPresentationRevision)
                    val frame = holder.surfaceFrame
                    val width = frame.width().coerceAtLeast(1)
                    val height = frame.height().coerceAtLeast(1)
                    lastSurfaceWidth = width
                    lastSurfaceHeight = height
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_CREATED,
                        windowId = id.raw,
                        fields = mapOf("width" to width.toString(), "height" to height.toString()),
                    )
                    windowHost(this@LinuxContainerActivity).onLinuxSurfaceReady(id, windowGeneration, windowPresentationRevision, width, height)
                    holder.surface?.let {
                        surfaceSink(this@LinuxContainerActivity)?.onSurfaceReady(
                            id,
                            it,
                            width,
                            height,
                            contentCornerRadiusPx,
                        )
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    if (!windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_CHANGED,
                        windowId = id.raw,
                        fields = mapOf("width" to width.toString(), "height" to height.toString()),
                    )
                    picoWindowSizing?.onSurfaceSize(width, height)
                    windowHost(this@LinuxContainerActivity).onLinuxSurfaceReady(id, windowGeneration, windowPresentationRevision, width, height)
                    if (width != lastSurfaceWidth || height != lastSurfaceHeight) {
                        lastSurfaceWidth = width
                        lastSurfaceHeight = height
                        surfaceSink(this@LinuxContainerActivity)?.onSurfaceSizeChanged(id, width, height)
                    }
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_DESTROYED,
                        windowId = id.raw,
                    )
                    if (windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
                        windowHost(this@LinuxContainerActivity).onLinuxSurfacePreparing(id, windowGeneration, windowPresentationRevision)
                        surfaceSink(this@LinuxContainerActivity)?.onSurfaceGone(id)
                    }
                }
            })
        }
        windowHost(this).registerLinuxSurface(id, surfaceView)
        val ime = LinuxImeView(this, object : LinuxImeSink {
            override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {
                surfaceSink(this@LinuxContainerActivity)?.imePreedit(text, cursorBegin, cursorEnd)
            }
            override fun imeCommit(text: String) {
                surfaceSink(this@LinuxContainerActivity)?.imeCommit(text)
            }
            override fun imeDelete(before: Int, after: Int) {
                surfaceSink(this@LinuxContainerActivity)?.imeDelete(before, after)
            }
        }, id.raw)
        imeView = ime
        // Do not offer the keyboard before the durable preference has loaded.
        ime.setSoftKeyboardOnClick(false)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        sink()?.attachIme(id, ime)
        val provider = applicationContext as SpatialWindowHostProvider
        imeSettingsScope.launch {
            provider.linuxSoftKeyboardOnClick.collect { enabled ->
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                    if (enabled) android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
                    else android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                ime.setSoftKeyboardOnClick(enabled)
            }
        }
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        val match = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            setMargins(transparentEdgePx, transparentEdgePx, transparentEdgePx, transparentEdgePx)
        }
        root.addView(surfaceView, match)
        root.addView(ime, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            setMargins(transparentEdgePx, transparentEdgePx, transparentEdgePx, transparentEdgePx)
        })
        val loading = LinuxLoadingView(this, contentCornerRadiusPx)
        root.addView(loading, android.widget.FrameLayout.LayoutParams(match))
        imeSettingsScope.launch {
            windowHost(this@LinuxContainerActivity).registry.windows.collect { windows ->
                val record = windows[id] ?: return@collect
                if (record.generation != windowGeneration || record.presentationRevision != windowPresentationRevision) return@collect
                val next = if (record.contentReady) android.view.View.GONE else android.view.View.VISIBLE
                if (loading.visibility != next) {
                    loading.visibility = next
                    StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "window_loading", windowId = id.raw,
                        fields = mapOf("visible" to (next == android.view.View.VISIBLE).toString(),
                            "generation" to windowGeneration.toString(), "revision" to windowPresentationRevision.toString()))
                }
            }
        }
        setContentView(root)
        guestDragEndpoint = LinuxGuestDrag(id, root, surfaceView, {
            (lastSurfaceWidth.takeIf { it > 0 } ?: surfaceView.width) to
                (lastSurfaceHeight.takeIf { it > 0 } ?: surfaceView.height)
        }, ::sink).also { windowHost(this).registerLinuxDragEndpoint(id, it) }
    }

    /**
     * Frame-budget tier from the PICO container state:
     * 2 = focused + onstage (Focused), 1 = sighted (Visible), 0 = hidden.
     * Sighted stays Visible; the compositor also paces Visible at 16 ms.
     */
    private fun recomputeVisibility(id: WindowId) {
        if (!windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
        val state = try {
            val s = observable?.currentState
            if (s == null) null else SpatialFocusState(
                focused = s.isFocused,
                onstage = s.isOnstage,
                sighted = s.isSighted,
                visibility = when {
                    s.isFocused && s.isOnstage -> 2
                    s.isSighted -> 1
                    else -> 0
                },
            )
        } catch (e: Throwable) {
            null
        }
        if (state != lastReportedSpatialState) {
            lastReportedSpatialState = state
            StructuredLog.event(
                LogLevel.DEBUG, Component.WINDOW_HOST, Events.WINDOW_VISIBILITY,
                windowId = id.raw,
                fields = mapOf(
                    "source" to "pico_container_state",
                    "focused" to (state?.focused?.toString() ?: "unknown"),
                    "onstage" to (state?.onstage?.toString() ?: "unknown"),
                    "sighted" to (state?.sighted?.toString() ?: "unknown"),
                    "tier" to (state?.visibility ?: 1).toString(),
                    "androidFocused" to hasWindowFocus().toString(),
                    "lifecycle" to lifecycle.currentState.name,
                    "uptimeMs" to android.os.SystemClock.uptimeMillis().toString(),
                ),
            )
        }
        val focused = state?.focused
        if (focused != null && focused != spatialFocused) {
            spatialFocused = focused
            if (!focused) releasePressedInput(id)
            sink()?.onFocus(id, focused)
        }
        sink()?.onVisibility(id, state?.visibility ?: 1)
    }

    /** Android 16: only read the clipboard while focused. Origin token skips loops. */
    private fun offerAndroidClipboard() {
        if (!hasWindowFocus()) return
        runCatching {
            val clip = getSystemService(android.content.ClipboardManager::class.java) ?: return
            val text = ClipboardBridge.textForGuest(clip.primaryClip) ?: return
            sink()?.clipboardSet(text)
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                fields = mapOf(
                    "clipboard" to "set",
                    "mime" to "text/plain",
                    "bytes" to text.toByteArray(Charsets.UTF_8).size.toString(),
                ),
            )
        }.onFailure {
            StructuredLog.event(
                LogLevel.WARN,
                Component.WINDOW_HOST,
                Events.ACTIVITY_LIFECYCLE,
                result = "error",
                errorCode = ErrorCode.CLIPBOARD_DENIED,
                fields = mapOf("clipboard" to "read_denied", "type" to it.javaClass.simpleName),
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val id = windowId ?: return
        StructuredLog.event(
            LogLevel.DEBUG, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
            windowId = id.raw,
            fields = mapOf(
                "source" to "android_window_focus",
                "focused" to hasFocus.toString(),
                "uptimeMs" to android.os.SystemClock.uptimeMillis().toString(),
            ),
        )
        if (hasFocus) {
            picoWindowSizing?.onContainerInteractive()
            sink()?.onFocus(id, true)
            offerAndroidClipboard()
        } else {
            releasePressedInput(id)
            sink()?.onFocus(id, false)
        }
    }

    private fun sink(): LinuxSurfaceSink? = windowId
        ?.takeIf { windowHost(this).ownsLinuxEndpoint(it, windowGeneration, windowPresentationRevision) }
        ?.let { surfaceSink(this) }

    private fun bufferXY(ev: MotionEvent, historyIndex: Int = -1): Pair<Float, Float> {
        val loc = IntArray(2)
        val eventX = if (historyIndex >= 0) ev.getHistoricalX(historyIndex) else ev.x
        val eventY = if (historyIndex >= 0) ev.getHistoricalY(historyIndex) else ev.y
        if (::surfaceView.isInitialized) {
            surfaceView.getLocationInWindow(loc)
            val w = surfaceView.width
            val h = surfaceView.height
            return toBufferCoords(
                eventX - loc[0],
                eventY - loc[1],
                w,
                h,
                lastSurfaceWidth.takeIf { it > 0 } ?: w,
                lastSurfaceHeight.takeIf { it > 0 } ?: h,
            )
        }
        return toBufferCoords(
            eventX,
            eventY,
            1,
            1,
            lastSurfaceWidth.coerceAtLeast(1),
            lastSurfaceHeight.coerceAtLeast(1),
        )
    }

    /**
     * Debug-only pointer trace for physical drag diagnosis. StructuredLog's
     * build-type level gate drops this in release; hover-only motion is skipped
     * so an idle mouse cannot flood the rolling JSONL.
     */
    private fun tracePointerDispatch(
        id: WindowId,
        ev: MotionEvent,
        bufferX: Float,
        bufferY: Float,
        path: String,
    ) {
        if (ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE && ev.buttonState == 0) return
        val loc = IntArray(2)
        val viewWidth: Int
        val viewHeight: Int
        if (::surfaceView.isInitialized) {
            surfaceView.getLocationInWindow(loc)
            viewWidth = surfaceView.width
            viewHeight = surfaceView.height
        } else {
            viewWidth = 0
            viewHeight = 0
        }
        StructuredLog.event(
            LogLevel.DEBUG,
            Component.WINDOW_HOST,
            Events.POINTER_DISPATCH,
            windowId = id.raw,
            fields = mapOf(
                "path" to path,
                "action" to MotionEvent.actionToString(ev.actionMasked),
                "actionButton" to ev.actionButton.toString(),
                "buttonState" to ev.buttonState.toString(),
                "eventTime" to ev.eventTime.toString(),
                "downTime" to ev.downTime.toString(),
                "eventX" to ev.x.toString(),
                "eventY" to ev.y.toString(),
                "surfaceX" to (ev.x - loc[0]).toString(),
                "surfaceY" to (ev.y - loc[1]).toString(),
                "bufferX" to bufferX.toString(),
                "bufferY" to bufferY.toString(),
                "viewWidth" to viewWidth.toString(),
                "viewHeight" to viewHeight.toString(),
                "historySize" to ev.historySize.toString(),
                "deviceId" to ev.deviceId.toString(),
                "source" to "0x${ev.source.toString(16)}",
                "axisVScroll" to ev.getAxisValue(MotionEvent.AXIS_VSCROLL).toString(),
                "axisHScroll" to ev.getAxisValue(MotionEvent.AXIS_HSCROLL).toString(),
                "gestureScrollY" to ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE).toString(),
                "gestureScrollX" to ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE).toString(),
            ),
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val id = windowId ?: return super.dispatchTouchEvent(ev)
        val sink = sink() ?: return super.dispatchTouchEvent(ev)
        // Android may mirror touchpad finger contact through the touch path
        // while delivering its real motion/buttons/scroll through generic
        // motion. Treating that contact as BTN_LEFT turns every two-finger
        // scroll into a drag-selection. Physical touchpad clicks still arrive
        // as ACTION_BUTTON_* below.
        if (ev.isFromSource(android.view.InputDevice.SOURCE_TOUCHPAD)) return true
        val t = ev.eventTime
        val (x, y) = bufferXY(ev)
        tracePointerDispatch(id, ev, x, y, "touch")
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sink.onPointerMotion(id, x, y, t)
                touchLeftPressed = forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, true, t)
                sink.onPointerFrame(id, t)
                imeView?.offerImeIfActive()
            }
            MotionEvent.ACTION_UP -> {
                sink.onPointerMotion(id, x, y, t)
                // The press can belong to another spatial-window Activity.
                // compositor-host routes this release to the seat owner.
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                touchLeftPressed = false
                sink.onPointerFrame(id, t)
            }
            MotionEvent.ACTION_MOVE -> {
                sink.onPointerMotion(id, x, y, t)
                sink.onPointerFrame(id, t)
            }
            MotionEvent.ACTION_CANCEL -> {
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                touchLeftPressed = false
                sink.onPointerFrame(id, t)
            }
            // Multi-touch is not exposed as fake extra mouse clicks. Android
            // touchpad scrolling arrives through generic-motion gesture axes.
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> Unit
        }
        return true
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (
            ev.actionButton == MotionEvent.BUTTON_BACK &&
            backPolicy == LinuxBackPolicy.PICO_SYSTEM &&
            (ev.actionMasked == MotionEvent.ACTION_BUTTON_PRESS ||
                ev.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE)
        ) {
            // Wayland cannot acknowledge whether a pointer button was handled.
            // For an undeclared guest contract, execute exactly one PICO/Android
            // fallback on release instead of first misrouting button 8 as left.
            if (ev.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) {
                logBackNavigation("pointer", "pico-system")
                onBackPressedDispatcher.onBackPressed()
            }
            return true
        }
        val id = windowId ?: return super.dispatchGenericMotionEvent(ev)
        val sink = sink() ?: return super.dispatchGenericMotionEvent(ev)
        val t = ev.eventTime
        val (x, y) = bufferXY(ev)
        tracePointerDispatch(id, ev, x, y, "generic")
        val handled = when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                sink.onPointerMotion(id, x, y, t)
                sink.onPointerFrame(id, t)
                true
            }
            MotionEvent.ACTION_SCROLL, MotionEvent.ACTION_MOVE -> forwardAxis(sink, id, ev)
            MotionEvent.ACTION_BUTTON_PRESS -> {
                val button = linuxPointerButton(ev.actionButton)
                    ?: return super.dispatchGenericMotionEvent(ev)
                dispatchPointerButtonAt(
                    motion = { sink.onPointerMotion(id, x, y, t) },
                    button = {
                        forwardPointerButton(sink, id, button, true, t)
                    },
                    frame = { sink.onPointerFrame(id, t) },
                )
                if (
                    ev.actionButton == MotionEvent.BUTTON_BACK &&
                    backPolicy.isGuestHistory
                ) {
                    backInputCoordinator.claimKeyDelivery(
                        eventTimeMs = t,
                        observedAtMs = android.os.SystemClock.uptimeMillis(),
                    )
                }
                true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                val button = linuxPointerButton(ev.actionButton)
                    ?: return super.dispatchGenericMotionEvent(ev)
                // Android dispatches ACTION_BUTTON_RELEASE before ACTION_UP.
                // PICO may coalesce nearly every MOVE during a spatial drag,
                // so the release event can be the first event carrying the
                // final coordinate. Wayland buttons have no coordinates:
                // update pointer focus/location before ending the grab.
                dispatchPointerButtonAt(
                    motion = { sink.onPointerMotion(id, x, y, t) },
                    button = {
                        forwardPointerButton(sink, id, button, false, t)
                    },
                    frame = { sink.onPointerFrame(id, t) },
                )
                true
            }
            else -> false
        }
        return if (handled) true else super.dispatchGenericMotionEvent(ev)
    }

    private fun forwardAxis(sink: LinuxSurfaceSink, id: WindowId, ev: MotionEvent): Boolean {
        var forwarded = false
        for (historyIndex in 0 until ev.historySize) {
            forwarded = forwardAxisSample(sink, id, ev, historyIndex) || forwarded
        }
        return forwardAxisSample(sink, id, ev, -1) || forwarded
    }

    private fun forwardAxisSample(
        sink: LinuxSurfaceSink,
        id: WindowId,
        ev: MotionEvent,
        historyIndex: Int,
    ): Boolean {
        fun axis(axis: Int): Float = if (historyIndex >= 0) {
            ev.getHistoricalAxisValue(axis, historyIndex)
        } else {
            ev.getAxisValue(axis)
        }
        val delta = decodePointerAxis(
            wheelVertical = axis(MotionEvent.AXIS_VSCROLL),
            wheelHorizontal = axis(MotionEvent.AXIS_HSCROLL),
            gestureVertical = axis(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE),
            gestureHorizontal = axis(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE),
            // Swan's station_touchpad advertises only the proportional
            // offset axes (48/49), not the pixel-distance axes (50/51).
            gestureOffsetVertical = axis(MotionEvent.AXIS_GESTURE_Y_OFFSET),
            gestureOffsetHorizontal = axis(MotionEvent.AXIS_GESTURE_X_OFFSET),
            bufferWidth = lastSurfaceWidth.coerceAtLeast(1).toFloat(),
            bufferHeight = lastSurfaceHeight.coerceAtLeast(1).toFloat(),
        ) ?: return false
        val t = if (historyIndex >= 0) ev.getHistoricalEventTime(historyIndex) else ev.eventTime
        val (x, y) = bufferXY(ev, historyIndex)
        // Some Android touchpad stacks omit SOURCE_TOUCHPAD on the mirrored
        // contact event. A gesture axis is conclusive evidence of scrolling,
        // so release only our synthetic touch BTN_LEFT before forwarding it.
        if (touchLeftPressed) {
            forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
            touchLeftPressed = false
        }
        // ACTION_SCROLL carries the authoritative cursor location. Swan often
        // emits HOVER_EXIT -> HOVER_ENTER -> SCROLL without HOVER_MOVE; if the
        // location is not synchronized here, Wayland keeps the previous
        // wl_surface focus. Keep motion and axis in separate Wayland frames:
        // GTK 3 flushes only the motion when both event types share a frame,
        // while Chromium happens to accept the combined form.
        dispatchPointerAxisAt(
            motion = { sink.onPointerMotion(id, x, y, t) },
            axis = {
                sink.onPointerAxis(id, delta.vertical, delta.horizontal, delta.source, t)
            },
            frame = { sink.onPointerFrame(id, t) },
        )
        return true
    }

    private fun forwardPointerButton(
        sink: LinuxSurfaceSink,
        id: WindowId,
        button: Int,
        pressed: Boolean,
        t: Long,
    ): Boolean {
        if (pressed) {
            pressedPointerButtons.add(button)
        } else {
            pressedPointerButtons.remove(button)
        }
        // All PICO WindowContainers feed one Wayland seat. Do not discard a
        // release merely because this Activity did not receive its press.
        sink.onPointerButton(id, button, pressed, t)
        return true
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (ev.keyCode == LinuxKeycodes.KEYCODE_BACK) {
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                val now = android.os.SystemClock.uptimeMillis()
                if (!backInputCoordinator.claimKeyDelivery(ev.eventTime, now)) {
                    logBackNavigation("key-duplicate", backPolicy.wireValue)
                    return true
                }
                claimedBackDownTime = ev.downTime
                if (backPolicy.isGuestHistory) {
                    val id = windowId ?: return true
                    val sink = sink() ?: return true
                    injectGuestHistoryBack(sink, id, ev.eventTime)
                    logBackNavigation("key", backPolicy.wireValue)
                }
            } else if (ev.action == KeyEvent.ACTION_UP && claimedBackDownTime == ev.downTime) {
                claimedBackDownTime = null
                if (backPolicy == LinuxBackPolicy.PICO_SYSTEM) {
                    logBackNavigation("key", "pico-system")
                    windowId?.let { sink()?.requestApplicationClose(it) }
                }
            }
            // Consume down, repeat and up: one physical Back must never also
            // fall through to Android and close the WindowContainer.
            return true
        }
        if (LinuxKeycodes.isSystemKey(ev.keyCode)) {
            return super.dispatchKeyEvent(ev)
        }
        val id = windowId ?: return super.dispatchKeyEvent(ev)
        val sink = sink() ?: return super.dispatchKeyEvent(ev)
        if (ev.action != KeyEvent.ACTION_DOWN && ev.action != KeyEvent.ACTION_UP) {
            return true
        }
        val pressed = ev.action == KeyEvent.ACTION_DOWN
        val t = ev.eventTime
        if (pressed && ev.isCtrlPressed && ev.keyCode == LinuxKeycodes.KEYCODE_V) {
            // Make the current Android clipboard the Wayland selection before
            // foot handles its Ctrl+V binding.
            offerAndroidClipboard()
        }
        when (ev.keyCode) {
            LinuxKeycodes.KEYCODE_COPY -> {
                if (pressed) injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_C)
                return true
            }
            LinuxKeycodes.KEYCODE_PASTE -> {
                if (pressed) {
                    offerAndroidClipboard()
                    injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_V)
                }
                return true
            }
            LinuxKeycodes.KEYCODE_CUT -> {
                if (pressed) injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_X)
                return true
            }
        }
        val scan = LinuxKeycodes.resolve(ev.scanCode, ev.keyCode)
        if (!LinuxKeycodes.isModifier(scan)) {
            syncModifiers(sink, id, ev, t)
        }
        if (scan in 1..255) {
            forwardKey(sink, id, scan, pressed, t)
        }
        // Consume so the IME view does not also insert the same hardware key.
        return true
    }

    private fun dispatchPlatformBack() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!backInputCoordinator.claimPlatformDelivery(now)) {
            logBackNavigation("platform-duplicate", backPolicy.wireValue)
            return
        }
        if (backPolicy.isGuestHistory) {
            val id = windowId ?: return
            val sink = sink() ?: return
            injectGuestHistoryBack(sink, id, now)
            logBackNavigation("platform", backPolicy.wireValue)
            return
        }

        logBackNavigation("platform", "pico-system")
        windowId?.let { sink()?.requestApplicationClose(it) }
    }

    private fun logBackNavigation(source: String, route: String) {
        StructuredLog.event(
            LogLevel.INFO,
            Component.WINDOW_HOST,
            Events.BACK_NAVIGATION,
            windowId = windowId?.raw,
            result = "ok",
            fields = mapOf(
                "source" to source,
                "route" to route,
                "policy" to backPolicy.wireValue,
            ),
        )
    }

    private fun syncModifiers(sink: LinuxSurfaceSink, id: WindowId, ev: KeyEvent, t: Long) {
        syncModifierGroup(
            sink, id, t, ev.isCtrlPressed,
            intArrayOf(LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_RIGHTCTRL),
        )
        syncModifierGroup(
            sink, id, t, ev.isAltPressed,
            intArrayOf(LinuxEvdev.KEY_LEFTALT, LinuxEvdev.KEY_RIGHTALT),
        )
        syncModifierGroup(
            sink, id, t, ev.isShiftPressed,
            intArrayOf(LinuxEvdev.KEY_LEFTSHIFT, LinuxEvdev.KEY_RIGHTSHIFT),
        )
        syncModifierGroup(
            sink, id, t, ev.isMetaPressed,
            intArrayOf(LinuxEvdev.KEY_LEFTMETA, LinuxEvdev.KEY_RIGHTMETA),
        )
    }

    private fun syncModifierGroup(
        sink: LinuxSurfaceSink,
        id: WindowId,
        t: Long,
        want: Boolean,
        scans: IntArray,
    ) {
        val active = scans.filter { it in pressedKeys }
        if (want && active.isEmpty()) {
            forwardKey(sink, id, scans.first(), true, t)
        } else if (!want) {
            active.forEach { forwardKey(sink, id, it, false, t) }
        }
    }

    private fun forwardKey(
        sink: LinuxSurfaceSink,
        id: WindowId,
        scan: Int,
        pressed: Boolean,
        t: Long,
    ) {
        val changed = if (pressed) pressedKeys.add(scan) else pressedKeys.remove(scan)
        if (changed) sink.onKey(id, scan, pressed, t)
    }

    private fun injectChord(
        sink: LinuxSurfaceSink,
        id: WindowId,
        t: Long,
        modifier: Int,
        key: Int,
    ) {
        val modifierWasPressed = modifier in pressedKeys
        if (!modifierWasPressed) forwardKey(sink, id, modifier, true, t)
        forwardKey(sink, id, key, true, t)
        forwardKey(sink, id, key, false, t)
        if (!modifierWasPressed) forwardKey(sink, id, modifier, false, t)
    }

    private fun injectGuestHistoryBack(
        sink: LinuxSurfaceSink,
        id: WindowId,
        t: Long,
    ) {
        when (backPolicy) {
            LinuxBackPolicy.HISTORY_ALT_LEFT -> injectChord(
                sink,
                id,
                t,
                LinuxEvdev.KEY_LEFTALT,
                LinuxEvdev.KEY_LEFT,
            )
            LinuxBackPolicy.HISTORY_BROWSER_BACK -> {
                forwardKey(sink, id, LinuxEvdev.KEY_BROWSER_BACK, true, t)
                forwardKey(sink, id, LinuxEvdev.KEY_BROWSER_BACK, false, t)
            }
            LinuxBackPolicy.PICO_SYSTEM -> Unit
        }
    }

    private fun releasePressedInput(id: WindowId) {
        val sink = sink() ?: return
        val t = android.os.SystemClock.uptimeMillis()
        pressedKeys.toList().asReversed().forEach { sink.onKey(id, it, false, t) }
        pressedKeys.clear()
        if (pressedPointerButtons.isNotEmpty()) {
            pressedPointerButtons.toList().asReversed().forEach {
                sink.onPointerButton(id, it, false, t)
            }
            sink.onPointerFrame(id, t)
            pressedPointerButtons.clear()
        }
        touchLeftPressed = false
    }

    override fun onDestroy() {
        imeSettingsScope.cancel()
        guestDragEndpoint?.let { endpoint ->
            endpoint.detach()
            windowId?.let { windowHost(this).unregisterLinuxDragEndpoint(it, endpoint) }
        }
        guestDragEndpoint = null
        // Detach the old Surface before advancing generation; old callbacks must
        // never detach or close the endpoint that replaces this Activity.
        windowId?.let { id -> imeView?.let { sink()?.detachIme(id, it) } }
        windowId?.let { id ->
            if (::surfaceView.isInitialized) windowHost(this).unregisterLinuxSurface(id, surfaceView)
        }
        if (!isChangingConfigurations) windowId?.let { id ->
            if (windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
                sink()?.onSurfaceGone(id)
                windowHost(this).onLinuxContainerDestroyed(id, windowGeneration, windowPresentationRevision)
            }
        }
        val obs = observable
        val observer =
            containerStateObserver as? com.pico.spatial.core.container.SpatialContainerStateObserver
        if (obs != null && observer != null) {
            try {
                obs.removeObserver(observer)
            } catch (_: Throwable) {
            }
        }
        observable = null
        containerStateObserver = null
        picoWindowSizing?.release()
        picoWindowSizing = null
        claimedBackDownTime = null
        windowId = null
        super.onDestroy()
    }

    companion object {
        /** Process-wide because one Swan Back can outlive the focused Activity. */
        private val backInputCoordinator = BackInputCoordinator()
    }
}

private data class SpatialFocusState(
    val focused: Boolean,
    val onstage: Boolean,
    val sighted: Boolean,
    val visibility: Int,
)

/**
 * Wayland button events do not carry coordinates. Keep this ordering explicit
 * because Android mouse release precedes the matching touch-path ACTION_UP.
 */
internal fun dispatchPointerButtonAt(
    motion: () -> Unit,
    button: () -> Boolean,
    frame: () -> Unit,
) {
    motion()
    if (button()) frame()
}

/** Resolve the pointer target first, then deliver scroll in its own frame. */
internal fun dispatchPointerAxisAt(
    motion: () -> Unit,
    axis: () -> Unit,
    frame: () -> Unit,
) {
    motion()
    frame()
    axis()
    frame()
}
