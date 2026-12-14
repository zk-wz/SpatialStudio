package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

private val gestureRecordingCover = Color(0xff808080) // design-style: fixed-figma-color User-requested opaque gray recording cover.

@Composable
fun WorkspaceHandGestureSettings(modifier: Modifier = Modifier, button: WorkspaceManagementButton,
    subheading: @Composable (String, Modifier) -> Unit, body: @Composable (String) -> Unit) {
    val scene = LocalModelHoverRaster.current?.scene ?: return
    LifecycleStartEffect(scene) {
        val observer = Any()
        scene.gestures.profiles.observeMatches(observer, true)
        onStopOrDispose { scene.gestures.profiles.observeMatches(observer, false) }
    }
    val session = scene.gestures
    val profile by session.profiles.state.collectAsStateWithLifecycle()
    val recording by session.profiles.recording.collectAsStateWithLifecycle()
    val diagnostic = session.traces?.state?.collectAsStateWithLifecycle()?.value
    var clearing by remember { mutableStateOf(false) }
    var debugFailed by remember { mutableStateOf(false) }
    val permissionNeeded = scene.handPermissionRequired
    ModelPresentationFrame(profile, recording, diagnostic, clearing, debugFailed, permissionNeeded)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            subheading(stringResource(R.string.hand_control_right), Modifier.weight(1f))
            if (session.traces != null) button(stringResource(R.string.desktop_debug), Modifier, true, WorkspaceManagementButtonTone.SECONDARY) {
                debugFailed = false
                try { scene.host.openHandGestureDebug() } catch (_: Exception) { debugFailed = true }
            }
            button(stringResource(if (clearing) R.string.hand_control_clear_done else R.string.hand_control_clear), Modifier, true,
                if (clearing) WorkspaceManagementButtonTone.PRIMARY else WorkspaceManagementButtonTone.SECONDARY) { clearing = !clearing }
        }
        if (debugFailed) body(stringResource(R.string.desktop_reject_presentation_unavailable))
        if (permissionNeeded) {
            body(stringResource(R.string.hand_gesture_permission_help))
            button(stringResource(R.string.hand_gesture_permission_request), Modifier, true,
                WorkspaceManagementButtonTone.PRIMARY, scene::requestGesturePermission)
        }
        for (directions in GestureDirection.entries.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (direction in directions) button(stringResource(if (clearing) direction.clearRes() else direction.recordRes()),
                Modifier.weight(1f), profile.phase != GestureProfilePhase.LOADING && (clearing || session.recordingAvailable()),
                if (clearing) WorkspaceManagementButtonTone.DANGER else WorkspaceManagementButtonTone.SECONDARY) {
                when {
                    clearing -> session.clearPersonal(direction)
                    scene.handPermissionRequired -> scene.requestGesturePermission()
                    else -> session.startPersonal(direction)
                }
            }
        }
        body(sampleSummary(profile))
        if (profile.phase == GestureProfilePhase.FAILED) body(stringResource(R.string.hand_control_storage_error))
    }
}

@Composable
private fun sampleSummary(profile: GestureProfileState): String {
    if (profile.phase == GestureProfilePhase.LOADING) return stringResource(R.string.hand_control_loading)
    val total = profile.sampleCounts.values.sum()
    val directions = GestureDirection.entries.map { direction ->
        val count = profile.sampleCounts.getValue(direction)
        when {
            direction in profile.unreadable -> stringResource(R.string.hand_control_unreadable)
            count == 0 -> "0/0"
            else -> "${profile.matchedCounts[direction] ?: "—"}/$count"
        }
    }
    val overall = when {
        profile.unreadable.isNotEmpty() || profile.matchUnavailable.isNotEmpty() ->
            stringResource(R.string.hand_control_matches_unavailable, total)
        profile.matchedCounts.keys.containsAll(profile.sampleCounts.filterValues { it > 0 }.keys) ->
            "${profile.matchedCounts.values.sum()}/$total"
        else -> stringResource(R.string.hand_control_matching, total)
    }
    return stringResource(R.string.hand_control_matches, overall, *directions.toTypedArray())
}

private fun GestureDirection.clearRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_control_clear_left
    GestureDirection.RIGHT -> R.string.hand_control_clear_right
    GestureDirection.UP -> R.string.hand_control_clear_up
    GestureDirection.DOWN -> R.string.hand_control_clear_down
}
private fun GestureDirection.recordRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_control_record_left
    GestureDirection.RIGHT -> R.string.hand_control_record_right
    GestureDirection.UP -> R.string.hand_control_record_up
    GestureDirection.DOWN -> R.string.hand_control_record_down
}

/** Settings owns the existing full-body personal-recording prompt and its lifecycle. */
@Composable
fun WorkspaceHandGestureRecordingSurface(content: @Composable () -> Unit) {
    val raster = LocalModelHoverRaster.current
    if (raster == null) { content(); return }
    val scene = raster.scene
    val minimized = scene.windows[raster.owner]?.minimized == true
    val recording by scene.gestures.profiles.recording.collectAsStateWithLifecycle()
    DisposableEffect(scene) { onDispose { scene.gestures.cancelPersonal() } }
    LaunchedEffect(minimized) { if (minimized) scene.gestures.cancelPersonal() }
    val prompt = recording?.takeIf { it.active && !minimized }
    ModelPresentationFrame(prompt)
    if (prompt == null) content()
    else HandGestureRecordingOverlay(scene.gestures, prompt,
        Modifier.fillMaxSize().clip(RoundedCornerShape(ShellControlAppearance.RootCorner)))
}

/** Settings displays the prompt for its personal recording. */
@Composable
private fun HandGestureRecordingOverlay(session: HandGestureSession, recording: GesturePersonalRecording,
    modifier: Modifier = Modifier) {
    LaunchedEffect(recording.id, recording.phase) {
        if (recording.phase == GestureRecordingPhase.PERFORMING) session.personalCueComposed(recording.id)
    }
    HandGestureRecordingCover(recording.id, recording.direction, recording.phase == GestureRecordingPhase.PREPARING, modifier)
}

@Composable
internal fun HandGestureTraceOverlay(session: HandGestureSession, round: HandTraceRound, modifier: Modifier = Modifier) {
    LaunchedEffect(round.number, round.phase) {
        if (round.phase == HandTracePhase.PERFORMING) session.cueComposed(round.number)
    }
    HandGestureRecordingCover(round.number, round.target!!.direction, round.phase == HandTracePhase.PREPARING, modifier)
}

/** In-window modal content; opaque and pointer-consuming, without interactive descendants. */
@Composable
private fun HandGestureRecordingCover(id: Any, direction: GestureDirection, preparing: Boolean, modifier: Modifier) {
    // spatial-ui: intentional-in-page-overlay Full recording prompt replaces this existing window's body.
    Box(modifier.background(gestureRecordingCover).pointerInput(id) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }, contentAlignment = Alignment.Center) {
        Text(stringResource(if (preparing) R.string.hand_trace_prepare else direction.cueRes()),
            Modifier.fillMaxWidth().padding(24.dp), style = PicoTheme.typography.titleLarge,
            fontSize = 48.sp, lineHeight = 60.sp, color = workspaceComponentColors().labelPrimaryLight, textAlign = TextAlign.Center)
    }
}
internal fun GestureDirection.cueRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_trace_cue_left
    GestureDirection.RIGHT -> R.string.hand_trace_cue_right
    GestureDirection.UP -> R.string.hand_trace_cue_up
    GestureDirection.DOWN -> R.string.hand_trace_cue_down
}
internal fun HandTraceState.guidedRound(): HandTraceRound? = rounds.firstOrNull { it.number == active && it.mode == HandTraceMode.GUIDED &&
    (it.phase == HandTracePhase.PREPARING || it.phase == HandTracePhase.PERFORMING) }
