package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal fun NavigationQuickAction.labelRes(): Int = when (this) {
    NavigationQuickAction.SPACE_MANAGEMENT -> R.string.full_navigation_space_management
    NavigationQuickAction.INPUT_SETTINGS -> R.string.full_navigation_input_settings
    NavigationQuickAction.KEEP_OPEN -> R.string.full_navigation_keep_open
    NavigationQuickAction.GAZE_CURSOR -> R.string.full_navigation_gaze_cursor
    NavigationQuickAction.DRAG_SCROLL -> R.string.full_navigation_drag_scroll
    NavigationQuickAction.EXIT_WORKSPACE -> R.string.full_navigation_return_shared
}

internal fun NavigationQuickAction.iconRes(): Int = when (this) {
    NavigationQuickAction.SPACE_MANAGEMENT -> R.drawable.ic_workspace_arrange
    NavigationQuickAction.INPUT_SETTINGS -> R.drawable.ic_navigation_keyboard
    NavigationQuickAction.KEEP_OPEN -> R.drawable.ic_workspace_pin
    NavigationQuickAction.GAZE_CURSOR -> R.drawable.ic_quick_gaze
    NavigationQuickAction.DRAG_SCROLL -> R.drawable.ic_window_drag_scroll
    NavigationQuickAction.EXIT_WORKSPACE -> R.drawable.ic_navigation_return_shared
}

internal enum class NavigationPanelAction(val labelRes: Int, val iconRes: Int) {
    APPS(R.string.full_navigation_apps, R.drawable.ic_navigation_apps),
    ENVIRONMENTS(R.string.full_navigation_library, R.drawable.ic_navigation_environment),
    SETTINGS(R.string.full_navigation_settings, R.drawable.ic_navigation_settings),
    GUIDE(R.string.full_navigation_guide,R.drawable.ic_navigation_guide),
}

internal sealed interface NavigationUtilityItem {
    val labelRes: Int
    val iconRes: Int
    data class Panel(val action: NavigationPanelAction) : NavigationUtilityItem {
        override val labelRes get() = action.labelRes
        override val iconRes get() = action.iconRes
    }
    data class Quick(val action: NavigationQuickAction) : NavigationUtilityItem {
        override val labelRes get() = action.labelRes()
        override val iconRes get() = action.iconRes()
    }
    data object Add : NavigationUtilityItem {
        override val labelRes = R.string.full_navigation_quick_add
        override val iconRes = R.drawable.ic_environment_plus
    }
}

/** One rail, one geometry owner. Its bottom stays aligned with the app-shortcut plate. */
internal object NavigationUtilityLayout {
    const val Width = 64f
    const val Left = 4f
    const val Bottom = 364f
    private const val SlotSize = 36f
    private const val Margin = 7f
    private const val Gap = 3f
    private const val GroupGap = 10f
    fun items(pinned: List<NavigationQuickAction>): List<NavigationUtilityItem> =
        NavigationPanelAction.entries.map { NavigationUtilityItem.Panel(it) } +
            NavigationQuickAction.ordered(pinned).map { NavigationUtilityItem.Quick(it) } +
            NavigationUtilityItem.Add
    private fun groups(pinnedCount: Int) = listOf(NavigationPanelAction.entries.size, pinnedCount + 1)
    private fun groupEnds(pinnedCount: Int) = groups(pinnedCount).runningFold(0, Int::plus).drop(1).dropLast(1).toSet()
    fun bodyHeight(pinnedCount: Int): Float {
        val groups = groups(pinnedCount)
        val count = groups.sum()
        return 2*Margin + count*SlotSize + (count-groups.size)*Gap + (groups.size-1)*GroupGap
    }
    val Height = bodyHeight(NavigationQuickAction.entries.size)
    val attachmentCenter = Offset(Left+Width/2f, Bottom-Height/2f)
    fun bounds(pinnedCount: Int) = Rect(Left, Bottom-bodyHeight(pinnedCount), Left+Width, Bottom)

    fun slots(pinnedCount: Int): List<Rect> = buildList {
        val ends = groupEnds(pinnedCount)
        var top = Height-bodyHeight(pinnedCount)+Margin
        repeat(groups(pinnedCount).sum()) { index ->
            val left = (Width-SlotSize)/2f
            add(Rect(left, top, left+SlotSize, top+SlotSize))
            top += SlotSize + if (index+1 in ends) GroupGap else Gap
        }
    }
    fun dividers(pinnedCount: Int): List<Float> {
        val slots = slots(pinnedCount)
        return groupEnds(pinnedCount).map { (slots[it-1].bottom+slots[it].top)/2f }
    }
    fun slotAt(point: Offset, slots: List<Rect>) = slots.indexOfFirst { it.contains(point) }.takeIf { it >= 0 }
    fun globalY(localY: Float) = Bottom-Height+localY

}

@Composable
internal fun ShellNavigationUtilityRail(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.UTILITY_RAIL_KEY, null)
    val pinned = bar.quickActions
    val progress = scene.onboarding.navigationPanelRevealProgress(bar.revealProgress)
    val tutorial=scene.onboarding.active
    val guideIndex=if(tutorial && scene.onboarding.currentTargetAlpha>0f)scene.onboarding.page.navigationUtilityIndex else -1
    val enabled = bar.backgroundInputEnabled && (scene.acceptsInput || scene.onboarding.tutorialUtilityIndex>=0)
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val quickPreferences = remember(provider) { provider.navigationQuickState }
    val quickState by quickPreferences.collectAsStateWithLifecycle(initialValue = NavigationQuickState())
    val scrollEnabled = scene.dragScrollEnabled
    val reducedMotion = provider.desktopPreferences.reducedMotion
    val settingsTitle = stringResource(R.string.full_navigation_settings)
    val environmentTitle = stringResource(R.string.full_navigation_library)
    val density = LocalDensity.current
    val slots = remember(pinned.size) { NavigationUtilityLayout.slots(pinned.size) }
    val dividers = remember(pinned.size) { NavigationUtilityLayout.dividers(pinned.size) }
    val items = remember(pinned) { NavigationUtilityLayout.items(pinned) }
    val hover = remember(scene, raster, enabled, density, slots) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (!enabled) null else {
                val pointer = if (scene.host.workspace.inputSource == WorkspaceInputSource.POINTER) raster.hoverPosition else raster.gazePosition
                pointer?.let { p ->
                    val local = p - raster.inputOrigin
                    val point = with(density) { Offset(local.x.toDp().value, local.y.toDp().value) }
                    NavigationUtilityLayout.slotAt(point, slots)
                }
            }
        }
    }.value
    SideEffect { bar.observeUtilityHover(hover) }
    ModelRasterScope(raster) {
        ModelPresentationFrame(pinned, progress, enabled, guideIndex, bar.alwaysVisible, quickState.gazeCursorEnabled, quickState.gazeEditable, scrollEnabled, quickState.editable)
        // design-style: transparent-root The single glass plate is a separate visual attachment.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { bar.backgroundAlpha }.drawBehind {
            val alpha = ((progress-.17f)/.83f).coerceIn(0f, 1f)
            dividers.forEach { divider ->
                // Keep the sole group separator on the icon plane, readable against light and dark scenery.
                val y = divider.dp.toPx()
                val start = Offset(size.width*.25f, y)
                val end = Offset(size.width*.75f, y)
                drawLine(Color.Black.copy(alpha = .65f*alpha), start, end, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = .88f*alpha), start, end, strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }) {
            if (progress > 0f) {
                slots.forEachIndexed { index, slot ->
                    val item = items[index]
                    key(item) {
                        val start = if (reducedMotion) .17f else .12f + .035f * index
                        val alpha = ((progress-start)/(if (reducedMotion) .83f else .48f)).coerceIn(0f, 1f)
                        val action = (item as? NavigationUtilityItem.Quick)?.action
                        val selected = if(tutorial)index==guideIndex else when (action) {
                            NavigationQuickAction.KEEP_OPEN -> bar.alwaysVisible
                            NavigationQuickAction.GAZE_CURSOR -> quickState.gazeCursorEnabled
                            NavigationQuickAction.DRAG_SCROLL -> scrollEnabled
                            else -> null
                        }
                        NavigationRailButton(stringResource(item.labelRes), item.iconRes,
                            Modifier.absoluteOffset(slot.left.dp, slot.top.dp).size(slot.width.dp),
                            enabled && (!tutorial || index==scene.onboarding.tutorialUtilityIndex) && (action != NavigationQuickAction.GAZE_CURSOR || quickState.gazeEditable) &&
                            (action!=NavigationQuickAction.DRAG_SCROLL || quickState.editable), selected, alpha, reducedMotion) {
                            if(tutorial) {if(scene.onboarding.managedManagementInput)scene.onboarding.openManagedManagement() else when(index) {0->scene.onboarding.openAppCenterLesson();1->scene.onboarding.openEnvironmentLesson()};return@NavigationRailButton}
                            when (item) {
                                is NavigationUtilityItem.Panel -> when (item.action) {
                                    NavigationPanelAction.APPS -> scene.host.openImmersiveAppCenter()
                                    NavigationPanelAction.ENVIRONMENTS -> scene.host.openImmersiveModelPlacement(environmentTitle)
                                    NavigationPanelAction.SETTINGS -> scene.host.openImmersiveSettings(settingsTitle)
                                    NavigationPanelAction.GUIDE -> scene.openOnboarding()
                                }
                                is NavigationUtilityItem.Quick -> bar.invokeQuickAction(item.action,onToggleDragScroll={
                                    provider.setWindowDragScrollEnabled(!scrollEnabled)
                                }) {
                                    provider.setImmersiveGazeCursorEnabled(!quickState.gazeCursorEnabled)
                                }
                                NavigationUtilityItem.Add -> bar.openOperation(NavigationOperationPage.CUSTOMIZE)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShellNavigationUtilityGlass(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.UTILITY_GLASS_KEY, null, inputEnabled = false)
    val count = bar.quickActions.size
    val shown = scene.navigationPanelShown()
    val corner = (NavigationUtilityLayout.Width/2f).dp
    val bodyHeight = NavigationUtilityLayout.bodyHeight(count)
    val top = NavigationUtilityLayout.Height-bodyHeight
    ModelRasterScope(raster) {
        ModelPresentationFrame(count, shown)
        // design-style: transparent-root Unused height above the bottom-aligned plate is invisible.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster, alpha = scene::navigationBackgroundOpacity)) {
            if (shown) Box(Modifier.absoluteOffset(y = top.dp).fillMaxWidth().height(bodyHeight.dp)
                .clip(RoundedCornerShape(corner)).workspaceClearGlassBackground(corner))
        }
    }
}
