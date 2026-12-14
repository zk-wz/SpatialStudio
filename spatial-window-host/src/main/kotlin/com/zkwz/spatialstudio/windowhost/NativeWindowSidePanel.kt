package com.zkwz.spatialstudio.windowhost

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween as layoutTween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay

private const val sidePanelTransitionMs = 220

/**
 * One adaptive Augment: expand its real window once before revealing, shrink once after hiding.
 * A fixed left/vertical-center anchor makes the collapsed rectangle a subset of the open rectangle.
 * Pointer hover or a deliberate click drives real layout; native gaze remains visual feedback.
 */
@Composable
internal fun NativeWindowSidePanel(
    windowKey: String, protection: Boolean, locked: Boolean,
    keyboard: Boolean, keyboardExpanded: Boolean,
    onLock: () -> Unit, onKeyboard: () -> Unit,
    onKeyboardAttach: (View) -> Unit, onKeyboardDetach: (View) -> Unit,
    placementKey: TranslationSidePlacement? = null, trackingResize: Boolean = false,
    translationOpen: Boolean = false, onTranslation: (() -> Unit)? = null,
    zoomPercent: Int? = null, onZoom: (Int) -> Unit = {},
) {
    var zoomMenu by remember(windowKey) { mutableStateOf(false) }
    var requestedOpen by remember(windowKey) { mutableStateOf(false) }
    var largeWindow by remember(windowKey) { mutableStateOf(false) }
    val reveal = remember(windowKey) { Animatable(0f) }
    val arrow = remember(windowKey) { Animatable(1f) }
    var toolsReady by remember(windowKey) { mutableStateOf(false) }
    var committedFrames by remember(windowKey) { mutableIntStateOf(0) }
    val hoverGate = remember(windowKey) { SidePanelHoverGate() }
    var collapseDeadline by remember(windowKey) { mutableStateOf<Long?>(null) }
    val geometry = sidePanelGeometry((if (protection) 1 else 0) + (if (keyboard) 1 else 0) + (if (onTranslation != null) 1 else 0) + (if (zoomPercent != null) 1 else 0))
    val density = LocalDensity.current
    val view = LocalView.current
    val openSize = with(density) { IntSize(geometry.width.dp.roundToPx(), geometry.height.dp.roundToPx()) }
    val handleSize = with(density) { IntSize(geometry.handleWidth.dp.roundToPx(), geometry.handleHeight.dp.roundToPx()) }
    var measuredSize by remember(windowKey) { mutableStateOf(IntSize.Zero) }
    var lastPlacement by remember(windowKey) { mutableStateOf(placementKey) }
    var relocationPending by remember(windowKey) { mutableStateOf(false) }
    // A pointer arriving during entry must not start a press that becomes a click at animation end.
    val ready = !trackingResize && !relocationPending && lastPlacement == placementKey && toolsReady && requestedOpen && reveal.value == 1f && !reveal.isRunning && measuredSize == openSize
    val handleReady = !trackingResize && !relocationPending && lastPlacement == placementKey &&
        !largeWindow && !requestedOpen && arrow.value == 1f && !arrow.isRunning && measuredSize == handleSize
    val marker = remember(windowKey) { mutableStateOf<SidePanelHandle?>(null) }
    val attach by rememberUpdatedState(onKeyboardAttach)
    val detach by rememberUpdatedState(onKeyboardDetach)
    val hoverEnabled by rememberUpdatedState(!trackingResize)
    // Native placement follows the panel continuously. Its movement must not restart
    // hide/reveal animations at every pixel or unmount the toolbar during a resize.
    val animatedPlacement = if (trackingResize) null else placementKey
    SideEffect { if (trackingResize) lastPlacement = placementKey }
    LaunchedEffect(requestedOpen, openSize, handleSize, view, animatedPlacement, trackingResize) {
        if (trackingResize) {
            hoverGate.relocated(android.os.SystemClock.uptimeMillis())
            collapseDeadline = null
            relocationPending = false
            toolsReady = false
            requestedOpen = largeWindow
            reveal.snapTo(if (largeWindow) 1f else 0f)
            arrow.snapTo(if (largeWindow) 0f else 1f)
            return@LaunchedEffect
        }
        val relocated = lastPlacement != placementKey
        if (relocated) {
            lastPlacement = placementKey
            relocationPending = true
            hoverGate.relocated(android.os.SystemClock.uptimeMillis())
            collapseDeadline = null
            requestedOpen = false
        }
        toolsReady = false
        suspend fun committed(size: IntSize) {
            awaitSidePanelFrame(marker.value?.rootView ?: view.rootView, size)
            committedFrames++
        }
        if (requestedOpen) {
            // Neither the old buffer nor the first resized buffer may contain a visible arrow.
            arrow.animateTo(0f, layoutTween(80))
            committed(if (largeWindow) openSize else handleSize)
            largeWindow = true
            snapshotFlow { measuredSize }.first { it == openSize }
            committed(openSize)
            reveal.animateTo(1f, layoutTween(sidePanelTransitionMs))
            toolsReady = true
        } else {
            if (relocationPending && !largeWindow) {
                arrow.snapTo(0f)
                snapshotFlow { measuredSize }.first { it == handleSize }
                committed(handleSize)
            }
            if (largeWindow) {
                arrow.snapTo(0f)
                reveal.animateTo(0f, layoutTween(sidePanelTransitionMs))
                committed(openSize)
                largeWindow = false
                snapshotFlow { measuredSize }.first { it == handleSize }
                committed(handleSize)
            }
            if (measuredSize == handleSize) {
                hoverGate.collapsed(android.os.SystemClock.uptimeMillis())
                relocationPending = false
            }
            // Fade in only after a transparent small-window frame has actually reached the swap chain.
            arrow.animateTo(1f, layoutTween(120))
        }
    }
    LaunchedEffect(windowKey, collapseDeadline, zoomMenu) {
        if (zoomMenu) return@LaunchedEffect
        val deadline = collapseDeadline ?: return@LaunchedEffect
        while (true) {
            val remaining = deadline - android.os.SystemClock.uptimeMillis()
            if (remaining <= 0) break
            delay(remaining)
        }
        if (hoverGate.collapseIfDue(android.os.SystemClock.uptimeMillis())) {
            collapseDeadline = null
            requestedOpen = zoomMenu || hoverGate.targetOpen
        }
    }
    val controlActivated: () -> Unit = {
        hoverGate.controlClicked(android.os.SystemClock.uptimeMillis())
        collapseDeadline = hoverGate.autoCollapseAt
    }
    val closeZoomMenu: () -> Unit = {
        zoomMenu = false
        controlActivated()
        requestedOpen = hoverGate.targetOpen
    }
    val controls = windowSideButtons(protection, locked, keyboard, keyboardExpanded,
        onLock, onKeyboard, translationOpen, onTranslation, controlActivated) + listOfNotNull(
        zoomPercent?.let { windowZoomControl(it, zoomMenu) {
            if (zoomMenu) closeZoomMenu() else zoomMenu = true
        } })
    SideEffect {
        marker.value?.let {
            it.nativeControls = controls
            it.panelOpen = requestedOpen
            it.controlsReady = ready
            it.revealProgress = reveal.value
            it.hoverGate = hoverGate
            it.contentWidth = measuredSize.width
            it.contentHeight = measuredSize.height
            it.arrowAlpha = arrow.value
            it.committedFrames = committedFrames
            it.arrowClickable = handleReady
            it.clickExpanded = hoverGate.clickExpanded
            it.autoCollapseAt = hoverGate.autoCollapseAt
        }
    }
    val progress = reveal.value
    val width = if (largeWindow) geometry.width else geometry.handleWidth
    val height = if (largeWindow) geometry.height else geometry.handleHeight
    Box(Modifier.requiredSize(width.dp, height.dp).onSizeChanged {
        measuredSize = it
    }.clipToBounds()
        .pointerInput(windowKey, handleSize) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (!hoverEnabled) continue
                    // Hand/eye press streams must reach clickable before any layout change.
                    // Their synthetic Enter/Exit cannot open or close the mouse-hover state machine.
                    if (event.motionEvent?.let(HandInputPolicy::isHand) == true) continue
                    val change = event.changes.firstOrNull() ?: continue
                    val position = change.position
                    val currentSize = measuredSize
                    val insidePanel = position.x >= 0 && position.y >= 0 && position.x < currentSize.width && position.y < currentSize.height
                    val handleTop = (currentSize.height - handleSize.height) / 2f
                    val overHandle = position.x >= 0 && position.x < handleSize.width &&
                        position.y >= handleTop && position.y < handleTop + handleSize.height
                    val moved = hoverGate.observePosition(position.x, position.y, currentSize.height)
                    marker.value?.let {
                        it.lastHoverType = event.type.toString()
                        it.lastHoverMoved = moved
                        it.lastHoverOverHandle = overHandle
                        it.lastHoverTime = change.uptimeMillis
                    }
                    when (event.type) {
                        PointerEventType.Enter -> hoverGate.enter(change.uptimeMillis, overHandle)
                        PointerEventType.Move -> hoverGate.move(change.uptimeMillis,
                            moved, insidePanel, overHandle)
                        PointerEventType.Exit -> hoverGate.exit(change.uptimeMillis)
                    }
                    requestedOpen = zoomMenu || hoverGate.targetOpen
                }
            }
        }) {
        // This is a reveal inside the window, not an invisible full-size hover trigger.
        // Both states share x=0 and the same vertical center; no arrow is left outside the toolbar.
        Box(Modifier.align(Alignment.CenterStart)
            .requiredSize((geometry.handleWidth + (geometry.width - geometry.handleWidth) * progress).dp,
                (geometry.handleHeight + (geometry.height - geometry.handleHeight) * progress).dp)
            .clip(RoundedCornerShape(50))) {
            Image(painterResource(R.drawable.ic_window_side_arrow), stringResource(R.string.side_controls_title),
                colorFilter = ColorFilter.tint(Color(windowControlInactive)),
                modifier = Modifier.align(Alignment.CenterStart).size(geometry.handleWidth.dp, geometry.handleHeight.dp)
                    .clip(RoundedCornerShape(50))
                    .then(if (handleReady) Modifier.spatialHoverEffect(style = SpatialHoverStyle.Highlight)
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                            if (hoverGate.openByClick(android.os.SystemClock.uptimeMillis())) {
                                collapseDeadline = hoverGate.autoCollapseAt
                                requestedOpen = true
                            }
                        } else Modifier)
                    .graphicsLayer { alpha = arrow.value; translationX = -14.dp.toPx() * (1f - arrow.value) }.padding(5.dp))
            Column(Modifier.align(Alignment.CenterStart).wrapContentSize(Alignment.CenterStart, unbounded = true)
                .requiredSize(geometry.width.dp, geometry.height.dp)
                .graphicsLayer { alpha = progress; translationX = -20.dp.toPx() * (1f - progress) }
                .padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                controls.forEach { control ->
                    key(control.tag, ready) {
                        control.bounds = remember { android.graphics.Rect() }
                        Box {
                            NativeSideButton(control, ready, Modifier.onGloballyPositioned { coordinates ->
                            val position = coordinates.positionInWindow()
                            control.bounds.set(position.x.roundToInt(), position.y.roundToInt(),
                                (position.x + coordinates.size.width).roundToInt(), (position.y + coordinates.size.height).roundToInt())
                        })
                            if (control.tag == WINDOW_ZOOM_TAG && zoomMenu && ready && zoomPercent != null) {
                                WindowZoomMenu(zoomPercent, onDismiss = closeZoomMenu,
                                    onSelect = { closeZoomMenu(); onZoom(it) })
                            }
                        }
                    }
                }

            }
        }
        AndroidView(factory = { context -> SidePanelHandle(context, windowKey).also {
            it.alpha = 0f; it.isClickable = false
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            marker.value = it
        } }, modifier = Modifier.size(0.dp), update = {
            it.nativeControls = controls; it.panelOpen = requestedOpen; it.controlsReady = ready; it.revealProgress = progress
            it.hoverGate = hoverGate; it.contentWidth = measuredSize.width; it.contentHeight = measuredSize.height
            it.arrowAlpha = arrow.value; it.committedFrames = committedFrames
            it.arrowClickable = handleReady; it.clickExpanded = hoverGate.clickExpanded; it.autoCollapseAt = hoverGate.autoCollapseAt
        }, onRelease = { if (marker.value === it) marker.value = null })
        if (keyboard) {
            AndroidView(factory = { context -> FullKeyboardShortcut(context).also { attach(it) } },
                modifier = Modifier.size(0.dp), update = {
                    it.setExpanded(keyboardExpanded); it.touchBounds=controls.first {control ->control.tag=="full-keyboard-shortcut"}.bounds
                    it.isEnabled=ready;it.alpha = 0f; it.isClickable = false
                    it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, onRelease = { detach(it) })
        }
    }
}

internal fun windowSideButtons(
    protection: Boolean, locked: Boolean, keyboard: Boolean, keyboardExpanded: Boolean,
    onLock: () -> Unit, onKeyboard: () -> Unit,
    translationOpen: Boolean, onTranslation: (() -> Unit)?, onActivated: () -> Unit,
): List<NativeSideControl> = buildList {
    if (protection) add(NativeSideControl("window-hand-lock", locked,
        if (locked) R.drawable.ic_window_locked else R.drawable.ic_window_unlocked, R.string.side_control_lock_hint) { onLock(); onActivated() })
    if (keyboard) add(NativeSideControl("full-keyboard-shortcut", keyboardExpanded,
        R.drawable.ic_full_keyboard,
        if (keyboardExpanded) R.string.side_control_keyboard_close_hint else R.string.side_control_keyboard_hint) { onKeyboard(); onActivated() })
    if (onTranslation != null) add(NativeSideControl("window-translation", translationOpen,
        R.drawable.ic_window_translate, if (translationOpen) R.string.side_control_translation_close_hint else R.string.side_control_translation_hint) { onTranslation(); onActivated() })
}

internal class NativeSideControl(val tag: String, val active: Boolean, val icon: Int, val description: Int, val click: () -> Unit) {
    var bounds = android.graphics.Rect()
}

@Composable
internal fun NativeSideButton(control: NativeSideControl, ready: Boolean, modifier: Modifier, glass: Boolean = false,
    label: String? = null) {
    val tint = if (glass) {
        if (control.active) ShellWindowControlAppearance.selectedColor else ShellWindowControlAppearance.contentColor
    } else Color(if (control.active) windowControlActive else windowControlInactive)
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        if (label == null) {
            if (glass) Image(painterResource(control.icon), null, Modifier.size(24.dp).offset(y = 1.dp),
                colorFilter = ColorFilter.tint(Color.Black.copy(alpha = .55f)))
            Image(painterResource(control.icon), stringResource(control.description), Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(tint))
        } else {
            Text(label, color = tint, fontSize = 14.sp, maxLines = 1,
                style = if (glass) PicoTheme.typography.bodyMedium.copy(
                    shadow = Shadow(Color.Black.copy(alpha = .65f), Offset(0f, 1f), 2f))
                else PicoTheme.typography.bodyMedium,
                modifier = Modifier.semantics { selected = control.active })
        }
        // No clickable, native hover trigger or ring exists while hidden or transitioning.
        // Inserting this subtree only at rest also rejects DOWN-before-ready / UP-after-ready.
        if (ready) {
            val buttonHover = remember { SpatialHoverEffectGroup.obtain() }
            Box(Modifier.fillMaxSize().clip(CircleShape)
                .spatialHoverEffectGroup(buttonHover.behavior(SpatialHoverEffectGroup.Behavior.Trigger))
                .spatialHoverEffect { alpha(1f) }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = control.click))
            if (LocalModelHoverRaster.current == null) NativeSideRing(control, buttonHover, Modifier.fillMaxSize())
            else ModelSideRing(tint)
        }
    }
}

@Composable
private fun NativeSideRing(control: NativeSideControl, buttonHover: SpatialHoverEffectGroup, modifier: Modifier) {
    val tint = Color(if (control.active) windowControlActive else windowControlInactive)
    Box(modifier
        .spatialHoverEffectGroup(buttonHover.behavior(SpatialHoverEffectGroup.Behavior.Responder))
        .spatialHoverEffect { context ->
            animation(tween(durationMillis = 180)) {
                alpha(if (context.isActive) 1f else 0f)
                scale(if (context.isActive) 1f else .94f)
            }
        }.drawBehind {
            val stroke = 1.5.dp.toPx()
            drawCircle(tint.copy(alpha = .85f), radius = size.minDimension / 2f - stroke / 2f - 1.dp.toPx(),
                style = Stroke(stroke))
        })
}
