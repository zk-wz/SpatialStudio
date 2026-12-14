package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal const val WINDOW_SIDE_CONTROLS_KEY = "window-side-controls"
internal const val SIDE_CONTROL_GAP_DP = 8f
private const val REVEAL_MS = 220

@Composable
internal fun FullWindowSideControls(scene: ImmersiveScene, window: ModelWindow, source: WindowContentSource) {
    ModelPanel(ModelPanelAnchor.RIGHT,widthM=null,semanticKey=WINDOW_SIDE_CONTROLS_KEY,
        motion=WorkspacePanelMotion(0,0,1f,0f)) {
        FullSideControlsPanel(scene, window, source==WindowContentSource.HOST_ONBOARDING_DEMO && scene.onboarding.active)
    }
}

@Composable
private fun FullSideControlsPanel(scene: ImmersiveScene, window: ModelWindow, tutorial: Boolean) {
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val protection = !tutorial && scene.handProtectionEnabled
    val translationEnabled = if(tutorial) true else {
        val enabled = remember(provider) { provider.translationSettings.map { it.enabled }.distinctUntilChanged() }
        enabled.collectAsStateWithLifecycle(initialValue = remember(provider) { provider.translationPreferences.enabled }).value
    }
    val zoomPercent = if (tutorial) null else provider.windowHost.windowZoomPercent(window.id)
    // The arrow keeps the same centre and raster as the expanded group: keyboard, two management
    // slots, and the optional tools. Only the two management slots can animate out of this extent.
    val geometry = remember(protection,translationEnabled,zoomPercent!=null) {
        sidePanelGeometry(3 + (if(protection) 1 else 0) + (if(translationEnabled) 1 else 0) + (if(zoomPercent!=null) 1 else 0))
    }
    val raster = checkNotNull(LocalModelHoverRaster.current)
    val currentEntry by remember(scene,raster) {derivedStateOf(structuralEqualityPolicy()) {scene.panels.entries[raster.key]}}
    val entry = currentEntry ?: return
    val translation by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.panels.attachedTranslation(window.id)}}
    val resizing = translation?.attachmentResizing == true
    // The real panel is prepared before the cue, but its arrow must not discover/open while invisible.
    val available by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {
        scene.onboarding.sideControlsEnabled(window.id) && !scene.panels.modal(window.id) &&
            window.resizePhase == ModelResizeMotion.Phase.IDLE
    }}
    val interactive = !resizing && available
    var zoomMenu by remember(translation, resizing, interactive) { mutableStateOf(false) }
    var open by remember(translation, resizing, interactive) { mutableStateOf(false) }
    var manualUntil by remember(translation, resizing, interactive) { mutableLongStateOf(0L) }
    val captured by remember(scene,raster) {derivedStateOf(structuralEqualityPolicy()) {scene.uiInput.captures(raster)}}
    val pressing = open && captured
    val region = rememberModelHoverRegion()
    val progress by animateFloatAsState(if (open) 1f else 0f, tween(REVEAL_MS), label = "window-side-controls")
    // A collapsed panel only displays the arrow. Subscribe to the current management and button
    // state at the start of reveal, and keep the same rows alive through the entire exit.
    val showing = open || progress > 0f
    val managed = showing && !tutorial && windowControlsManaged(scene,window)
    val snapEnabled by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.windowSnap.enabled(window.id)}}
    val focusEnabled by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.windowFocus.mainGroup(window.id)!=null}}
    val snapTarget = if(showing && (tutorial || !managed && !focusEnabled)) 1f else 0f
    val focusTarget = if(showing && (tutorial || !managed && !snapEnabled)) 1f else 0f
    val snapRow = if(showing) animateFloatAsState(snapTarget,tween(REVEAL_MS),label="side-row-window-snap").value else 0f
    val focusRow = if(showing) animateFloatAsState(focusTarget,tween(REVEAL_MS),label="side-row-window-focus").value else 0f
    val rowsSettled = snapRow==snapTarget && focusRow==focusTarget
    val allControls: List<NativeSideControl> = if(!showing) emptyList() else {
        val activated: () -> Unit = {
            if (manualUntil != 0L) manualUntil = minOf(manualUntil, android.os.SystemClock.uptimeMillis() + 1_000L)
        }
        val page = if(tutorial) scene.onboarding.page.sideIndex else null
        val locked = protection && window.sideHandLocked
        val keyboardOpen = !tutorial && scene.keyboard.visible
        val translationOpen = !tutorial && translation?.retiring == false
        remember(scene,window,page,protection,locked,keyboardOpen,translationEnabled,translationOpen,
            snapEnabled,focusEnabled,zoomPercent,zoomMenu,activated,interactive) {
            buildList {
                if(page!=null) {
                    add(NativeSideControl("full-keyboard-shortcut",page==0,R.drawable.ic_full_keyboard,R.string.side_control_keyboard_hint) {})
                    add(NativeSideControl("window-translation",page==1,R.drawable.ic_window_translate,R.string.side_control_translation_hint) {})
                    add(NativeSideControl("window-snap",snapEnabled || page==2,R.drawable.ic_window_snap,R.string.window_snap_enable) {
                        if(scene.onboarding.canToggleSnap(window.id)) {scene.windowSnap.toggle(window.id);activated()}
                    })
                    add(NativeSideControl("window-focus",focusEnabled || page==3,R.drawable.ic_window_focus,
                        if(focusEnabled)R.string.window_focus_disable else R.string.window_focus_enable) {
                        if(scene.onboarding.canToggleFocus(window.id)) {scene.onboarding.toggleFocus(window);activated()}
                    })
                } else {
                    addAll(windowSideButtons(protection, locked, true, keyboardOpen,
                        onLock = { window.sideHandLocked = !window.sideHandLocked },
                        onKeyboard = { if (scene.keyboard.visible) scene.keyboard.close() else scene.openKeyboard() },
                        translationOpen = translationOpen,
                        onTranslation = if (translationEnabled) ({ scene.toggleTranslation(window.id) }) else null,
                        onActivated = activated))
                    if(zoomPercent!=null)add(windowZoomControl(zoomPercent, zoomMenu) { zoomMenu = !zoomMenu })
                    add(NativeSideControl("window-snap", snapEnabled, R.drawable.ic_window_snap,
                        if(snapEnabled) R.string.window_snap_disable else R.string.window_snap_enable) {
                        scene.windowSnap.toggle(window.id)
                        activated()
                    })
                    add(NativeSideControl("window-focus", focusEnabled, R.drawable.ic_window_focus,
                        if(focusEnabled) R.string.window_focus_disable else R.string.window_focus_enable) {
                        scene.windowFocus.toggle(window)
                        activated()
                    })
                }
            }
        }
    }
    val groupBoundaryDp = if(showing) 56f * (allControls.size - 2) else 0f
    val managementVisibility = maxOf(snapRow,focusRow)
    val shownHeight = 8f + groupBoundaryDp + 56f * (snapRow + focusRow)
    ModelPresentationFrame(progress,snapRow,focusRow,allControls)
    val expanded = interactive && open && progress == 1f
    val ready = expanded && rowsSettled
    val compact = interactive && !open && progress == 0f
    val hover = region.hovered
    val forceOpen=scene.onboarding.demoId==window.id && scene.onboarding.sideExplaining
    val closing = !open && progress > 0f
    LaunchedEffect(hover, pressing, manualUntil, interactive, translation, closing,forceOpen,zoomMenu) {
        if(forceOpen && interactive) {open=true;return@LaunchedEffect}
        if (!interactive || closing) return@LaunchedEffect
        if (zoomMenu || hover || pressing) {
            open = true
            return@LaunchedEffect
        }
        val remaining = manualUntil - android.os.SystemClock.uptimeMillis()
        if (remaining > 0) {
            open = true
            delay(remaining)
            manualUntil = 0L
        } else if (open) {
            // Give the pointer/eyes time to travel from the arrow to the first revealed button.
            delay(REVEAL_MS.toLong())
            open = false
        }
    }
    SideEffect {
        if(ready && raster.framePrepared)scene.onboarding.sideExpanded(window.id)
        val aperture = (if(expanded) shownHeight else geometry.handleHeight.toFloat()) / geometry.height
        entry.sideHintItems=if(ready && !scene.onboarding.active)
            allControls.mapNotNull {control ->
                if(control.tag=="window-snap" && snapTarget==0f || control.tag=="window-focus" && focusTarget==0f) null
                else control.hintItem()
            } else emptyList()
        entry.sideControlsHitMask = if(!interactive) ModelHitMask.EMPTY else
            ModelHitMask(right = if(expanded) 1f else geometry.handleWidth.toFloat() / geometry.width,
                bottom = (1f - aperture) / 2f, top = (1f + aperture) / 2f)
    }
    val visibleWidth = (geometry.handleWidth + (geometry.width - geometry.handleWidth) * progress).dp
    val visibleHeight = (geometry.handleHeight + (shownHeight - geometry.handleHeight) * progress).dp
    val visibleCorner = minOf(visibleWidth, visibleHeight) / 2
    val revealClip = Modifier.drawWithCache {
        val width = visibleWidth.toPx()
        val height = visibleHeight.toPx()
        val top = (size.height - height) / 2f
        val path = Path().apply {
            addRoundRect(RoundRect(Rect(0f, top, width, top + height), CornerRadius(visibleCorner.toPx())))
        }
        onDrawWithContent { clipPath(path) { this@onDrawWithContent.drawContent() } }
    }
    Box(Modifier.requiredSize(geometry.width.dp, geometry.height.dp)
        .onGloballyPositioned(region::update).then(revealClip)) {
        // Glass, revealed icons and arrow share the visible shape; input continues to use the original mask.
        Box(Modifier.align(Alignment.CenterStart).size(visibleWidth, visibleHeight)
            .workspaceWindowControlGlass())
        Image(painterResource(R.drawable.ic_window_side_arrow), null,
            colorFilter = ColorFilter.tint(Color.Black.copy(alpha = .55f)),
            modifier = Modifier.align(Alignment.CenterStart).size(geometry.handleWidth.dp, geometry.handleHeight.dp)
                .graphicsLayer { alpha = 1f - progress; translationX = -14.dp.toPx() * progress; translationY = 1.dp.toPx() }
                .padding(5.dp))
        Image(painterResource(R.drawable.ic_window_side_arrow), stringResource(R.string.side_controls_title),
            colorFilter = ColorFilter.tint(Color(windowControlInactive)),
            modifier = Modifier.align(Alignment.CenterStart).size(geometry.handleWidth.dp, geometry.handleHeight.dp)
                .clip(RoundedCornerShape(50))
                .then(if (compact) Modifier.spatialHoverEffect(style = SpatialHoverStyle.Highlight)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                        manualUntil = android.os.SystemClock.uptimeMillis() + 5_000L
                    } else Modifier)
                .graphicsLayer { alpha = 1f - progress; translationX = -14.dp.toPx() * progress }.padding(5.dp))
        if(showing) Column(Modifier.align(Alignment.CenterStart)
            .graphicsLayer { alpha = progress; translationX = -20.dp.toPx() * (1f - progress) }
            .padding(horizontal=8.dp,vertical=4.dp)
            .drawBehind {
                val centerY = groupBoundaryDp.dp.toPx()
                val halfWidth = 16.dp.toPx()
                drawLine(ShellWindowControlAppearance.contentColor.copy(alpha = .45f * managementVisibility),
                    Offset(size.width / 2f - halfWidth, centerY),
                    Offset(size.width / 2f + halfWidth, centerY), strokeWidth = 1.dp.toPx())
            }) {
            allControls.forEach { control ->
                val fraction=when(control.tag) {
                    "window-snap" -> snapRow
                    "window-focus" -> focusRow
                    else -> 1f
                }
                if(fraction>0f) {
                    val actionReady=ready && (!scene.onboarding.active ||
                        control.tag=="window-snap" && scene.onboarding.canToggleSnap(window.id) ||
                        control.tag=="window-focus" && scene.onboarding.canToggleFocus(window.id))
                    key(control.tag) {
                        Box(Modifier.width(48.dp).height((56f*fraction).dp).clipToBounds(),
                            contentAlignment=Alignment.Center) {
                            NativeSideButton(control,actionReady,Modifier.requiredSize(48.dp)
                                .graphicsLayer { alpha=fraction },glass=true)
                            if (control.tag == WINDOW_ZOOM_TAG && zoomMenu && actionReady && zoomPercent != null) {
                                WindowZoomMenu(zoomPercent, onDismiss = { zoomMenu = false },
                                    onSelect = { zoomMenu = false; provider.windowHost.selectWindowZoom(window.id,it) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ModelSideRing(tint: Color) {
    val region = rememberModelHoverRegion()
    val progress by animateFloatAsState(if (region.hovered) 1f else 0f, tween(180), label = "window-side-control-hover")
    ModelPresentationFrame(progress)
    Box(Modifier.fillMaxSize().onGloballyPositioned(region::update).drawBehind {
        val stroke = 1.5.dp.toPx() * ShellWindowControlAppearance.plateRimScale
        drawCircle(tint.copy(alpha = .85f * progress),
            radius = (size.minDimension / 2f - stroke / 2f - 1.dp.toPx()) * (.94f + .06f * progress),
            style = Stroke(stroke))
    })
}
