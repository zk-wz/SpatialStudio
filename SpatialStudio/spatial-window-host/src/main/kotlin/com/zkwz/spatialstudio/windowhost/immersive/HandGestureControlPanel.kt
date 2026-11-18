package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

private val gestureRecordingCover = Color(0xff808080) // design-style: fixed-figma-color User-requested opaque gray recording cover.

@Composable
internal fun HandGestureControlPanel(scene: ImmersiveScene, modifier: Modifier = Modifier) {
    val session = scene.gestures
    val profile by session.profiles.state.collectAsStateWithLifecycle()
    val recording by session.profiles.recording.collectAsStateWithLifecycle()
    val diagnostic = session.traces?.state?.collectAsStateWithLifecycle()?.value
    var clearing by remember { mutableStateOf(false) }
    var debugFailed by remember { mutableStateOf(false) }
    ModelPresentationFrame(profile, recording, diagnostic, clearing, debugFailed)
    val colors = workspaceComponentColors()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.hand_control_title), Modifier.weight(1f), style = PicoTheme.typography.titleSmall, color = colors.labelPrimary)
            if (session.traces != null) WorkspaceButton(onClick = {
                debugFailed = false
                try { scene.host.openHandGestureDebug() } catch (_: Exception) { debugFailed = true }
            }, size = ButtonDefaults.Small, colors = shellDockQuietButtonColors()) {
                Text(stringResource(R.string.desktop_debug), style = PicoTheme.typography.labelMedium)
            }
            WorkspaceButton(onClick = { clearing = !clearing }, size = ButtonDefaults.Small, colors = shellDockSelectedColors(clearing)) {
                Text(stringResource(if (clearing) R.string.hand_control_clear_done else R.string.hand_control_clear), style = PicoTheme.typography.labelMedium)
            }
        }
        if (debugFailed) Text(stringResource(R.string.desktop_reject_presentation_unavailable),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        Text(stringResource(R.string.hand_control_right), style = PicoTheme.typography.labelLarge, color = colors.labelPrimary)
        for (directions in GestureDirection.entries.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (direction in directions) WorkspaceButton(onClick = {
                if (clearing) session.clearPersonal(direction) else session.startPersonal(direction)
            }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                enabled = profile.phase != GestureProfilePhase.LOADING && (clearing || session.recordingAvailable()),
                colors = if (clearing) shellDockSelectedColors(true) else shellDockPrimaryButtonColors()) {
                Text(stringResource(if (clearing) direction.clearRes() else direction.recordRes()), style = PicoTheme.typography.labelMedium)
            }
        }
        Text(sampleSummary(profile), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        if (profile.phase == GestureProfilePhase.FAILED) Text(stringResource(R.string.hand_control_storage_error),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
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

/** The control window displays the prompt for its personal recording. */
@Composable
internal fun HandGestureRecordingOverlay(session: HandGestureSession, recording: GesturePersonalRecording,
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
