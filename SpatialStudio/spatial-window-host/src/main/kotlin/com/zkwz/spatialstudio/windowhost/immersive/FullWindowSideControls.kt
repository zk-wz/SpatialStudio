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
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val protection = scene.handProtectionEnabled
    val translationSettings by provider.translationSettings.collectAsStateWithLifecycle(initialValue = provider.translationPreferences)
    val tutorial=source==WindowContentSource.HOST_ONBOARDING_DEMO && scene.onboarding.active
    val keyboardOpen = scene.keyboard.visible
    val translation = scene.panels.attachedTranslation(window.id)
    val managed by remember(scene, window.id) {
        scene.shell.desktop.state.map { window.id in it.membership }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = window.managed)
    val snapEnabled = scene.windowSnap.enabled(window.id)
    val focusEnabled = scene.windowFocus.mainGroup(window.id) != null
    val hiddenTags=if(tutorial) emptySet() else buildSet {
        if(managed || focusEnabled) add("window-snap")
        if(managed || snapEnabled) add("window-focus")
    }
    ModelPanel(ModelPanelAnchor.RIGHT,widthM=null,semanticKey=WINDOW_SIDE_CONTROLS_KEY,
        motion=WorkspacePanelMotion(0,0,1f,0f)) {
        FullSideControlsPanel(scene, window, translation, hiddenTags,
            zoomPercent = if(source == WindowContentSource.LINUX) provider.windowHost.windowZoomPercent(window.id) else null,
            onZoom = { provider.windowHost.selectWindowZoom(window.id,it) }) { activated ->
            if(tutorial) {
                listOf(
                    NativeSideControl("full-keyboard-shortcut",scene.onboarding.page.sideIndex==0,R.drawable.ic_full_keyboard,R.string.side_control_keyboard_hint) {},
                    NativeSideControl("window-translation",scene.onboarding.page.sideIndex==1,R.drawable.ic_window_translate,R.string.side_control_translation_hint) {},
                    NativeSideControl("window-snap",snapEnabled || scene.onboarding.page.sideIndex==2,R.drawable.ic_window_snap,R.string.window_snap_enable) {
                        if(scene.onboarding.canToggleSnap(window.id)) {scene.windowSnap.toggle(window.id);activated()}
                    },
                    NativeSideControl("window-focus",focusEnabled || scene.onboarding.page.sideIndex==3,R.drawable.ic_window_focus,
                        if(focusEnabled)R.string.window_focus_disable else R.string.window_focus_enable) {
                        if(scene.onboarding.canToggleFocus(window.id)) {scene.onboarding.toggleFocus(window);activated()}
                    },
                )
            } else {
                val controls = windowSideButtons(protection, window.sideHandLocked, true, keyboardOpen,
                    onLock = { window.sideHandLocked = !window.sideHandLocked },
                    onKeyboard = { if (scene.keyboard.visible) scene.keyboard.close() else scene.openKeyboard() },
                    translationOpen = translation?.retiring == false,
                    onTranslation = if (translationSettings.enabled) ({ scene.toggleTranslation(window.id) }) else null,
                    onActivated = activated)
                buildList {
                    addAll(controls)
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
}

@Composable
private fun FullSideControlsPanel(
    scene: ImmersiveScene, window: ModelWindow, translation: ModelPanelEntry?,
    hiddenTags: Set<String>,
    zoomPercent: Int?, onZoom: (Int) -> Unit,
    buttons: (() -> Unit) -> List<NativeSideControl>,
) {
    val raster = checkNotNull(LocalModelHoverRaster.current)
    val entry = scene.panels.entries[raster.key] ?: return
    val resizing = translation?.attachmentResizing == true
    val presented by remember(scene,window) {derivedStateOf {scene.onboarding.sideControlsEnabled(window.id)}}
    // The real panel is prepared before the cue, but its arrow must not discover/open while invisible.
    val interactive = presented && !resizing && !scene.panels.modal(window.id) && window.resizePhase == ModelResizeMotion.Phase.IDLE
    var zoomMenu by remember(translation, resizing, interactive) { mutableStateOf(false) }
    var open by remember(translation, resizing, interactive) { mutableStateOf(false) }
    var manualUntil by remember(translation, resizing, interactive) { mutableLongStateOf(0L) }
    val pressing by remember(scene,raster) { derivedStateOf { scene.uiInput.captures(raster) } }
    val region = rememberModelHoverRegion()
    val controls = buttons {
        if (manualUntil != 0L) manualUntil = minOf(manualUntil, android.os.SystemClock.uptimeMillis() + 1_000L)
    }
    val (managementControls, functionControls) = controls.partition {
        it.tag == "window-snap" || it.tag == "window-focus"
    }
    val functions = functionControls + listOfNotNull(
        zoomPercent?.let { windowZoomControl(it, zoomMenu) { zoomMenu = !zoomMenu } })
    val allControls = functions + managementControls
    // Keep the two mutually exclusive mode slots on one stable raster. Their occupied row
    // heights, not the Surface dimensions, animate from the current presentation.
    val geometry = sidePanelGeometry(allControls.size)
    val rows = allControls.map { control ->
        key(control.tag) {
            val fraction by animateFloatAsState(if(control.tag in hiddenTags) 0f else 1f,
                tween(REVEAL_MS), label = "side-row-${control.tag}")
            fraction
        }
    }
    val shownHeight = 8f + rows.sumOf { (56f * it).toDouble() }.toFloat()
    // The existing eight-dp gap is enough for a separator: no extra row, raster or hit target.
    val groupBoundaryDp = 56f * rows.take(functions.size).sum()
    val managementVisibility = rows.drop(functions.size).maxOrNull() ?: 0f
    val rowsSettled = allControls.indices.all { rows[it] == if(allControls[it].tag in hiddenTags) 0f else 1f }
    val progress by animateFloatAsState(if (open) 1f else 0f, tween(REVEAL_MS), label = "window-side-controls")
    ModelPresentationFrame(progress,rows,allControls.map {it.tag to it.active})
    val expanded = interactive && open && progress == 1f
    val ready = expanded && rowsSettled
    val compact = interactive && !open && progress == 0f
    val hover = region.hovered
    val forceOpen=scene.onboarding.demoId==window.id && scene.onboarding.sideExplaining
    val closing = !open && progress > 0f
    LaunchedEffect(hover, pressing, manualUntil, interactive, translation, closing,forceOpen,zoomMenu) {
        if(forceOpen && interactive) {open=true;return@LaunchedEffect}
        if (!interactive || closing) return@LaunchedEffect
        if (zoomMenu || hover || pressing && open) {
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
            allControls.filter {it.tag !in hiddenTags}.map {it.hintItem()} else emptyList()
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
        Column(Modifier.align(Alignment.CenterStart)
            .graphicsLayer { alpha = progress; translationX = -20.dp.toPx() * (1f - progress) }
            .padding(horizontal=8.dp,vertical=4.dp)
            .drawBehind {
                val centerY = groupBoundaryDp.dp.toPx()
                val halfWidth = 16.dp.toPx()
                drawLine(ShellWindowControlAppearance.contentColor.copy(alpha = .45f * managementVisibility),
                    Offset(size.width / 2f - halfWidth, centerY),
                    Offset(size.width / 2f + halfWidth, centerY), strokeWidth = 1.dp.toPx())
            }) {
            allControls.forEachIndexed { index, control ->
                val fraction=rows[index]
                if(fraction>0f) {
                    val actionReady=ready && control.tag !in hiddenTags && (!scene.onboarding.active ||
                        control.tag=="window-snap" && scene.onboarding.canToggleSnap(window.id) ||
                        control.tag=="window-focus" && scene.onboarding.canToggleFocus(window.id))
                    key(control.tag) {
                        Box(Modifier.width(48.dp).height((56f*fraction).dp).clipToBounds(),
                            contentAlignment=Alignment.Center) {
                            NativeSideButton(control,actionReady,Modifier.requiredSize(48.dp)
                                .graphicsLayer { alpha=fraction },glass=true)
                            if (control.tag == WINDOW_ZOOM_TAG && zoomMenu && actionReady && zoomPercent != null) {
                                WindowZoomMenu(zoomPercent, onDismiss = { zoomMenu = false },
                                    onSelect = { zoomMenu = false; onZoom(it) })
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
