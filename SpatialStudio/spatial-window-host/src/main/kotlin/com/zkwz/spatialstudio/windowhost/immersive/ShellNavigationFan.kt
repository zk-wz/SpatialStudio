package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.stringResource
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val FanRadius = 109f
private const val DenseStep = 15f
private const val MaxCenterSweep = 240f
private val EarlyExpansion = listOf(8f, 4f, 2f, 1f)
private const val SingleCardTilt = 4f
private const val FirstCardTilt = 20f
private const val LastCardTilt = 10f
private const val PreviewDepth = .12f
private const val PreviewRise = 17f
private const val NeighborLift = .4f
private val DegreesToRadians = (Math.PI / 180).toFloat()
private val PreviewSpring = spring<Float>(stiffness = Spring.StiffnessMedium)
private val PreviewReturn = tween<Float>(115, easing = LinearOutSlowInEasing)
private val CardInsertion = tween<Float>(220)
private val ReducedCardInsertion = tween<Float>(90)
private val InsertionOffset = Offset(-12f, 18f)
private val OverflowInsertion = tween<Float>(300, easing = LinearEasing)
private val ReducedOverflowInsertion = tween<Float>(120, easing = LinearEasing)
private val OverflowInsertionOffset = Offset(26f, 18f)

internal class NavigationFanLayout(count: Int) {
    private val intervals = (count - 1).coerceAtLeast(0)
    private val tiltStep = (FirstCardTilt - LastCardTilt) / intervals.coerceAtLeast(1)
    val sweep = intervals * DenseStep + EarlyExpansion.take(intervals).sum()
    private val step = sweep / intervals.coerceAtLeast(1)
    private val pivot = ShellNavigationBar.OrbCenterPoint
    val radius = FanRadius
    val crown = pivot.y - radius
    val leftEdge = pivot.x - radius * sin(minOf(sweep / 2f, 90f) * DegreesToRadians) -
        hypot(NavigationCardGeometry.CardWidth, NavigationCardGeometry.CardHeight) / 2f

    fun angle(index: Int): Float = index * step - sweep / 2f
    fun tilt(index: Int): Float = if (intervals == 0) SingleCardTilt else FirstCardTilt - index * tiltStep

    fun pose(index: Int): NavigationCardPose = pose(angle(index), tilt(index))

    fun pose(angle: Float, counterclockwiseTilt: Float): NavigationCardPose {
        val radians = angle * DegreesToRadians
        val center = pivot + Offset(radius * sin(radians), -radius * cos(radians))
        return NavigationCardPose(center, yaw = -.22f * angle, roll = angle - counterclockwiseTilt)
    }

    companion object {
        // The last allowed card is past the sparse increments: 15 intervals span 240°.
        val VisibleCards = ((MaxCenterSweep - EarlyExpansion.sum()) / DenseStep).toInt() + 1
    }
}

internal fun visibleNavigationCards(order: List<NavigationCardKey>): List<NavigationCardKey> =
    order.take(NavigationFanLayout.VisibleCards)

internal fun hasNewNavigationOverflow(previous: List<NavigationCardKey>, current: List<NavigationCardKey>): Boolean =
    current.drop(NavigationFanLayout.VisibleCards).any { it !in previous }

internal data class NavigationCard(val id: NavigationCardKey, val index: Int, val rest: NavigationCardPose) {
    fun pose(lift: Float, departure: Float = 0f, correction: Offset = Offset.Zero): NavigationCardPose =
        rest.copy(center = rest.center + correction * lift - Offset(0f, PreviewRise * lift + 84f * departure),
            depth = PreviewDepth * lift)
}

private fun NavigationCardPose.outline(eye: Vector3) = NavigationCardGeometry.outline.map {project(it, eye)}

internal fun Rect.navigationOutline() = listOf(topLeft, bottomLeft, bottomRight, topRight)

internal fun navigationTitle(record: WindowRecord?, fallback: String): String =
    record?.title?.takeIf {it.isNotBlank()} ?: record?.applicationName?.takeIf {it.isNotBlank()} ?: fallback

@Composable
internal fun navigationCardTitle(key: NavigationCardKey, record: WindowRecord?): String = when (key) {
    is NavigationCardKey.Window -> navigationTitle(record, stringResource(R.string.model_application_window))
    is NavigationCardKey.Background -> stringResource(R.string.full_navigation_background_title, key.app.name)
}

@Composable
internal fun ShellNavigationFan(
    visibleOrder: List<NavigationCardKey>, records: Map<NavigationCardKey, WindowRecord?>, bar: ShellNavigationBar,
    reveal: Float, reducedMotion: Boolean, enabled: Boolean, extracting: NavigationCardKey.Window?, extraction: Float,
    overflowInsertions: ReceiveChannel<Unit>?,
) {
    val eye = bar.fanEye
    val hovered = bar.hoveredCard?.takeIf {enabled && bar.cardInputEnabled(it)}
    val previewAim = bar.previewAim
    val focusIndex = visibleOrder.indexOf(extracting ?: hovered)
    val layout = remember(visibleOrder.size) {NavigationFanLayout(visibleOrder.size)}
    val resting = remember(visibleOrder, layout) {
        visibleOrder.mapIndexed {index, id -> NavigationCard(id, index, layout.pose(index))}
    }
    val footprints = remember(resting, eye, reducedMotion) {
        resting.map {card ->
            val outline = card.rest.outline(eye)
            if (reducedMotion) outline else outline + card.pose(1f).outline(eye)
        }
    }
    LaunchedEffect(footprints, layout.leftEdge, enabled, bar.operationOpen, bar.quickActions) {
        if (bar.expanded) bar.setFootprints(footprints, deckLeft = layout.leftEdge)
    }
    val opacity = ((reveal - .17f) / .83f).coerceIn(0f, 1f)
    val overflowInsertion = remember(overflowInsertions, reducedMotion) { Animatable(1f) }
    LaunchedEffect(overflowInsertion) {
        val insertions = overflowInsertions ?: return@LaunchedEffect
        for (insertion in insertions) {
            snapshotFlow { bar.overflowCardReady }.first { it }
            overflowInsertion.snapTo(0f)
            overflowInsertion.animateTo(1f, if (reducedMotion) ReducedOverflowInsertion else OverflowInsertion)
        }
    }
    val overflowProgress = overflowInsertion.value
    val overflowCard = if (overflowProgress > 0f && overflowProgress < 1f) {
        val tail = resting.last().rest
        val distance = if (reducedMotion) 0f else 1f - FastOutSlowInEasing.transform(overflowProgress)
        val alpha = minOf(overflowProgress / .24f, (1f - overflowProgress) / .62f, 1f)
        NavigationOverflowCard(bar.backgroundPose(tail.copy(center = tail.center + OverflowInsertionOffset * distance, depth = .016f)), opacity * alpha * bar.backgroundAlpha)
    } else null
    val outgoing = 1f - ((extraction - .56f) / .39f).coerceIn(0f, 1f)
    val animation = when {
        reducedMotion -> snap()
        focusIndex < 0 -> PreviewReturn
        else -> PreviewSpring
    }
    val layoutMotion = if (reducedMotion) snap() else CardInsertion
    var fanPresented by remember { mutableStateOf(false) }
    val cards = resting.map {card ->
        key(card.id) {
            // Cards already present at opening share the orb's reveal. Each later card waits for its own frame.
            val entry = remember { Animatable(if (fanPresented) 0f else 1f) }
            val prepared = card.id in bar.readyCards
            LaunchedEffect(prepared, reducedMotion) {
                if (prepared && entry.value < 1f) {
                    entry.animateTo(1f, if (reducedMotion) ReducedCardInsertion else CardInsertion)
                }
            }
            val angle by animateFloatAsState(layout.angle(card.index), layoutMotion, label = "navigation-card-angle")
            val tilt by animateFloatAsState(layout.tilt(card.index), layoutMotion, label = "navigation-card-tilt")
            val current = remember(card, layout, angle, tilt) { card.copy(rest = layout.pose(angle, tilt)) }
            val target = when {
                focusIndex < 0 -> 0f
                card.index == focusIndex -> 1f
                abs(card.index - focusIndex) == 1 -> NeighborLift
                else -> 0f
            }
            val lift by animateFloatAsState(target, animation, label = "navigation-card-depth")
            val departing = card.id == extracting
            val departure = if (departing && !reducedMotion) (extraction / .78f).coerceIn(0f, 1f) else 0f
            val base = if (reducedMotion) current.rest else current.pose(lift, departure)
            val activeAim = previewAim?.takeIf {card.id == hovered && !reducedMotion}
            var lastOffset by remember {mutableStateOf(Offset.Zero)}
            var lastLift by remember {mutableFloatStateOf(0f)}
            val pinned = when {
                lift == 0f || reducedMotion -> base
                activeAim != null -> base.keepingMouseAim(activeAim)
                lastLift > 0f && lastOffset != Offset.Zero ->
                    base.copy(center = base.center + lastOffset * (lift / lastLift).coerceAtMost(1f))
                else -> base
            }
            SideEffect {
                if (activeAim != null || lift == 0f) {
                    lastOffset = pinned.center - base.center
                    lastLift = lift
                }
            }
            val arrival = entry.value
            val pose = if (reducedMotion || arrival == 1f) pinned
                else pinned.copy(center = pinned.center + InsertionOffset * (1f - arrival))
            NavigationCardFace(card.id, bar.backgroundPose(pose),
                opacity * arrival * bar.backgroundAlpha * if (departing) outgoing else 1f,
                entering = arrival < 1f, previewSettled = reducedMotion || target == 1f && lift == target)
        }
    }.sortedBy {it.pose.depth}
    val label = hovered?.takeIf { it in records }?.let { navigationCardTitle(it, records[it]) }
    SideEffect {
        fanPresented = true
        bar.cardRecords = records
        bar.cardFaces = cards
        bar.overflowCard = overflowCard
        bar.setPreviewTitle(label, layout.crown, opacity)
    }
    DisposableEffect(bar) {
        onDispose {
            bar.cardFaces = emptyList()
            bar.cardRecords = emptyMap()
            bar.overflowCard = null
            bar.clearPreviewTitle()
        }
    }
}
