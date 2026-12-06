package com.zkwz.spatialstudio.content.store

import android.content.SharedPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.*
import com.zkwz.spatialstudio.content.StoreCatalogRefresh
import com.zkwz.spatialstudio.content.DeskShortcut
import com.zkwz.spatialstudio.content.propShortcuts
import com.zkwz.spatialstudio.content.widgetShortcuts
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.SpatialComponentList
import com.zkwz.spatialstudio.windowhost.rememberWorkspaceCardMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.roundToInt

/** The installed view of the same application-center library, including built-in and local entries. */
internal fun navigationShortcutItems(snapshot: StoreCatalogSnapshot): List<StoreItemSnapshot> =
    StoreLibrary.items(snapshot).filter { it.installed }

// Preserve existing desktop keys; unrelated local cards have their own stable launcher identity.
internal fun navigationShortcutKey(item: StoreItemSnapshot): String =
    if (item.source == StoreSource.LOCAL) item.id else item.desktopId

internal fun moveShortcutToSlot(order: List<String>, heldId: String, slot: Int): List<String> {
    val source = order.indexOf(heldId)
    return if (source in order.indices && slot in order.indices && source != slot)
        order.toMutableList().apply { add(slot, removeAt(source)) }
    else order
}

internal fun reconcileShortcutOrder(order: List<String>, installed: List<String>): List<String> {
    val present = installed.toSet()
    return order.filter { it in present }.distinct() + installed.filterNot { it in order }.distinct()
}

/** Application-owned ordering, independent of the Stage or application-center page lifetime. */
internal class NavigationShortcutOrder(private val preferences: SharedPreferences, graph: AppGraph) {
    private val state = MutableStateFlow(read())
    val order = state.asStateFlow()
    private var installed = emptyList<String>()

    init {
        graph.appScope.launch(Dispatchers.Main.immediate) {
            graph.catalog.store.collect { snapshot ->
                // The initial compiled catalog is not an installed-app scan.
                if (snapshot.generation != CatalogGeneration.EMPTY && snapshot.catalogError == null) {
                    installed = navigationShortcutItems(snapshot).map(::navigationShortcutKey)
                    save(reconcileShortcutOrder(state.value, installed))
                }
            }
        }
    }

    fun reorder(order: List<String>) = save(reconcileShortcutOrder(order, installed))

    private fun save(value: List<String>) {
        if (state.value == value) return
        state.value = value
        preferences.edit().putString("order", JSONArray(value).toString()).apply()
    }

    private fun read(): List<String> = runCatching {
        val array = JSONArray(preferences.getString("order", "[]") ?: "[]")
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())
}

private data class ShortcutPress(val id: String, val grabOffset: Offset, val widthPx: Int)
private data class ShortcutDrag(val id: String, val grabOffset: Offset, val widthPx: Int, val position: Offset)

@Composable
internal fun NavigationAppShortcuts(graph: AppGraph, orderStore: NavigationShortcutOrder,
    enabled: Boolean, openAppCenter: () -> Unit) {
    StoreCatalogRefresh(graph)
    val snapshot by graph.catalog.store.collectAsStateWithLifecycle()
    val persisted by orderStore.order.collectAsStateWithLifecycle()
    val starting by graph.storeController.startingApps.collectAsStateWithLifecycle()
    val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
    val reducedMotion = settings.values.desktop.reducedMotion
    val entries = remember(snapshot) { navigationShortcutItems(snapshot).associateBy(::navigationShortcutKey) }
    val normalOrder = remember(entries, persisted) { reconcileShortcutOrder(persisted, entries.keys.toList()) }
    var draft by remember { mutableStateOf<List<String>?>(null) }
    var drag by remember { mutableStateOf<ShortcutDrag?>(null) }
    var pressedTile by remember { mutableStateOf<ShortcutPress?>(null) }
    val order = reconcileShortcutOrder(draft ?: normalOrder, entries.keys.toList())
    val grid = rememberLazyGridState()
    val density = LocalDensity.current
    val latestOrder by rememberUpdatedState(order)
    val latestEntries by rememberUpdatedState(entries)
    val edge = with(density) { 30.dp.toPx() }

    fun moveToPointer() {
        val current = drag ?: return
        val point = current.position
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            point.x >= item.offset.x && point.x < item.offset.x + item.size.width &&
                point.y >= item.offset.y && point.y < item.offset.y + item.size.height
        } ?: return
        // The slot index is stable even while the previous item-placement animation is visible.
        val currentOrder = draft ?: latestOrder
        draft = moveShortcutToSlot(currentOrder, current.id, target.index)
    }

    fun finish(commit: Boolean) {
        if (commit && drag != null) orderStore.reorder(draft ?: latestOrder)
        drag = null
        draft = null
    }

    LaunchedEffect(drag?.id) {
        if (drag == null) return@LaunchedEffect
        while (drag != null) {
            withFrameNanos { }
            val point = drag?.position ?: break
            val bottom = grid.layoutInfo.viewportEndOffset.toFloat()
            val speed = when {
                point.y < edge -> -((edge - point.y) / edge).coerceIn(0f, 1f)
                point.y > bottom - edge -> ((point.y - bottom + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (speed != 0f) {
                grid.scrollBy(speed * edge / 3f)
                moveToPointer()
            }
        }
    }
    LaunchedEffect(enabled) { if (!enabled) finish(false) }
    ModelPresentationFrame(order, entries, drag, starting, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)

    Box(Modifier.fillMaxSize().padding(10.dp).clip(RoundedCornerShape(8.dp))
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { point ->
                    // The actual tile received Down, including its animated placement.
                    // Never re-pick a different identity from the grid's target layout at long press.
                    pressedTile?.let { press ->
                        draft = latestOrder
                        drag = ShortcutDrag(press.id, press.grabOffset, press.widthPx, point)
                    }
                },
                onDrag = { change, _ ->
                    drag = drag?.copy(position = change.position)
                    moveToPointer()
                },
                onDragEnd = { finish(true) },
                onDragCancel = { finish(false) },
            )
        }) {
        ShortcutGrid(grid, enabled && drag == null) {
            items(order, key = { it }) { id ->
                val item = entries.getValue(id)
                val launchable = item.action == StoreAction.OPEN && item.disabledReason == null && item.desktopId !in starting
                ShortcutAction(item.name, enabled, reducedMotion,
                    modifier = Modifier.animateItem().graphicsLayer { alpha = if (drag?.id == id) 0f else 1f }
                        .pointerInput(id, enabled) {
                            if (!enabled) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                val press = ShortcutPress(id, down.position, size.width)
                                pressedTile = press
                                try {
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                    } while (event.changes.any { it.id == down.id && it.pressed })
                                } finally {
                                    if (pressedTile === press) pressedTile = null
                                }
                            }
                        },
                    available = launchable, dragging = drag != null,
                    onClick = { launchNavigationShortcut(graph, item, openAppCenter) }) {
                    StoreAppIcon(item, graph.storeController, sizeDp = 32)
                }
            }
        }
        val held = drag
        val item = held?.let { latestEntries[it.id] }
        if (held != null && item != null) {
            ShortcutTile(item.name,
                Modifier.offset { IntOffset((held.position.x - held.grabOffset.x).roundToInt(),
                    (held.position.y - held.grabOffset.y).roundToInt()) }
                    .width(with(density) { held.widthPx.toDp() }).graphicsLayer { scaleX = 1.08f; scaleY = 1.08f }) {
                StoreAppIcon(item, graph.storeController, sizeDp = 32)
            }
        }
    }
}

/** The guide uses exactly the installed-app grid's first slot and tile, without touching its stored ordering. */
@Composable
internal fun NavigationOnboardingShortcut(enabled: Boolean,reducedMotion: Boolean,iconBounds: (androidx.compose.ui.geometry.Rect)->Unit,openDemo: ()->Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=5.dp).clip(RoundedCornerShape(8.dp))) {
        ShortcutGrid(rememberLazyGridState(),false) {
            item(key="onboarding-demo") {
                ShortcutAction(stringResource(com.zkwz.spatialstudio.windowhost.R.string.full_onboarding_demo),enabled,reducedMotion,onClick=openDemo) {
                    Image(painterResource(R.drawable.store_adwaita_text_generic),contentDescription=null,modifier=Modifier.size(32.dp).onGloballyPositioned {iconBounds(it.boundsInRoot())})
                }
            }
            listOf(
                "Firefox" to R.drawable.store_firefox,
                "VS Code" to R.drawable.store_vscode,
                "LibreOffice Writer" to R.drawable.store_libreoffice_writer,
                "GIMP" to R.drawable.store_gimp,
                "mpv" to R.drawable.store_mpv,
                "Mousepad" to R.drawable.store_mousepad,
                "Evince" to R.drawable.store_evince,
                "Thunar" to R.drawable.store_thunar
            ).forEach { (name, icon) ->
                item(key=name) {
                    ShortcutTile(name,Modifier.fillMaxWidth()) {
                        Image(painterResource(icon),contentDescription=null,modifier=Modifier.size(32.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun NavigationWidgetShortcuts(graph: AppGraph, enabled: Boolean, reducedMotion: Boolean, listEntry: @Composable (SpatialComponentList) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(2), modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 2.dp),
        userScrollEnabled = enabled, horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item(key = "widgets", span = { GridItemSpan(maxLineSpan) }) { ShortcutHeading(R.string.desk_widgets_heading) }
        items(widgetShortcuts, key = { it.kind.name }) { widget ->
            ComponentShortcut(widget, enabled, reducedMotion) { graph.windowHost.workspace.placeWidget(widget.kind) }
        }
        item(key = "notes", span = { GridItemSpan(maxLineSpan) }) { listEntry(SpatialComponentList.NOTES) }
        item(key = "props", span = { GridItemSpan(maxLineSpan) }) { ShortcutHeading(R.string.desk_props_heading) }
        for (prop in propShortcuts.values) item(key = prop.kind.name) {
            ComponentShortcut(prop, enabled, reducedMotion) { graph.windowHost.workspace.placeProp(prop.kind) }
        }
        item(key = "placed-props", span = { GridItemSpan(maxLineSpan) }) { listEntry(SpatialComponentList.PROPS) }
    }
}

@Composable
private fun ShortcutHeading(title: Int) {
    Text(stringResource(title), modifier = Modifier.semantics { heading() }, color = Color.White,
        style = PicoTheme.typography.bodySmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
}

@Composable
private fun ComponentShortcut(item: DeskShortcut<*>, enabled: Boolean, reducedMotion: Boolean, place: () -> Unit) {
    val title = stringResource(item.title)
    ShortcutAction(title, enabled, reducedMotion, compact = true, actionLabel = stringResource(R.string.widgets_place, title), onClick = place) {
        Image(painterResource(item.icon), null, Modifier.size(28.dp))
    }
}

@Composable
private fun ShortcutGrid(state: LazyGridState, scrollEnabled: Boolean, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(3), state = state, modifier = Modifier.fillMaxSize(),
        userScrollEnabled = scrollEnabled, horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun ShortcutAction(name: String, enabled: Boolean, reducedMotion: Boolean, modifier: Modifier = Modifier,
    available: Boolean = true, dragging: Boolean = false, compact: Boolean = false, actionLabel: String? = null,
    onClick: () -> Unit, icon: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val motion = rememberWorkspaceCardMotion(interactions, enabled && available && !dragging)
    ShortcutTile(name, modifier.then(motion.hitRegion).clickable(enabled = enabled && available && !dragging,
        role = Role.Button, onClickLabel = actionLabel, interactionSource = interactions, indication = null, onClick = onClick),
        available, motion.transform(hoverScale = if (reducedMotion) .04f else .18f,
            hoverLift = if (reducedMotion) 0.dp else 5.dp, pressScale = .10f),
        motion.transform(hoverScale = if (reducedMotion) .025f else .08f,
            hoverLift = if (reducedMotion) 0.dp else 2.dp, pressScale = .05f), compact, icon)
}

@Composable
private fun ShortcutTile(name: String, modifier: Modifier, launchable: Boolean = true,
    iconFeedback: Modifier = Modifier, nameFeedback: Modifier = Modifier, compact: Boolean = false, icon: @Composable () -> Unit) {
    Column(modifier.height(if (compact) 58.dp else 82.dp).padding(horizontal = 3.dp, vertical = if (compact) 1.dp else 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(iconFeedback.graphicsLayer { alpha = if (launchable) 1f else .5f }) {
            icon()
        }
        Text(name, modifier = nameFeedback, color = Color.White.copy(alpha = if (launchable) 1f else .65f),
            style = PicoTheme.typography.bodySmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center)
    }
}

/** Reuse the store launch transaction; existing capability/limits UI remains in the app center. */
private fun launchNavigationShortcut(graph: AppGraph, item: StoreItemSnapshot, openAppCenter: () -> Unit) {
    val controller = graph.storeController
    val launch = controller.open(item)
    val initial = controller.launchFeedback.value
    graph.appScope.launch(Dispatchers.Main.immediate) {
        val notice = initial?.let { graph.windowHost.showSystemNotification(item.name, it.message) }
        try {
            val result = launch.await()
            if (result.needsWineReinitialization()) {
                openAppCenter()
                return@launch
            }
            val capability = controller.additionalCapabilities?.snapshot?.value
            if (result == StoreLaunchResult.Rejected(StoreLaunchResult.Reason.CAPABILITY) &&
                capability?.appId == item.appId && capability.phase != CapabilityInstallPhase.IDLE) {
                openAppCenter()
            }
            val feedback = controller.launchFeedback.value
            if (feedback != null && feedback.request == initial?.request) {
                graph.windowHost.showSystemNotification(item.name, feedback.message, 3500)
                controller.dismissLaunchFeedback(feedback.request)
            }
            if (controller.childProcessLimitReminders.value.any { it.desktopId == item.desktopId }) openAppCenter()
        } finally { notice?.close() }
    }
}
