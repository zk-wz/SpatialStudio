package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.PicoTheme

@Composable
internal fun HandGestureDebugPanel() {
    val raster = LocalModelHoverRaster.current ?: return
    val state by raster.scene.gestures.state.collectAsStateWithLifecycle()
    val store = raster.scene.gestures.traces
    val trace = store?.state?.collectAsStateWithLifecycle()?.value
    val personal by raster.scene.gestures.profiles.recording.collectAsStateWithLifecycle()
    val colors = workspaceComponentColors()
    ModelPresentationFrame(state, trace, personal)
    // design-style: opaque-root Existing Stage Host content surface, without WindowContainer glass.
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).workspacePanelBackground(RoundedCornerShape(16.dp))) {
        Column(Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.hand_gesture_debug_title), style = PicoTheme.typography.titleMedium,
                color = colors.labelPrimary)
            Text(stringResource(state.status.textRes()), style = PicoTheme.typography.bodyMedium,
                color = colors.labelSecondary)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { HandGestureTraceControls(raster.scene.gestures, trace) }
                item { Text(stringResource(R.string.hand_gesture_enabled_hint), style = PicoTheme.typography.bodySmall,
                    color = colors.labelSecondary) }
                item { HandGestureIndicators(state.lit) }
                if (trace != null) {
                    items(trace.rounds.asReversed(), key = { "trace-${it.number}" }) { round ->
                        val intended = if (round.mode == HandTraceMode.NO_INTENT) stringResource(R.string.hand_trace_no_intent)
                            else round.target?.let { stringResource(R.string.hand_trace_target,
                                stringResource(it.hand.textRes()), stringResource(it.direction.textRes())) }
                            ?: stringResource(if (round.endReason != null) R.string.hand_trace_incomplete else R.string.hand_trace_unlabeled)
                        val detected = if (round.detected.isEmpty()) stringResource(R.string.hand_trace_no_detection)
                            else round.detected.map { stringResource(it.textRes()) }.joinToString(" / ")
                        val description = if (round.mode == HandTraceMode.NO_INTENT)
                            stringResource(R.string.hand_trace_negative_history, "${trace.batch}-${round.number}", round.detected.size,
                                detected, round.statusText())
                            else stringResource(if (round.target?.direction?.vertical == true) R.string.hand_trace_vertical_history
                                else R.string.hand_trace_history, "${trace.batch}-${round.number}", intended, detected, round.statusText())
                        Text(description, style = PicoTheme.typography.bodySmall,
                            color = colors.labelSecondary)
                    }
                }
            }
        }

    }
}

@Composable
private fun HandGestureIndicators(lit: Set<HandGesture>) {
    val colors = workspaceComponentColors()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in HandGesture.entries.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (gesture in row) {
                    val active = gesture in lit
                    WorkspaceButton(onClick = {}, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (active) colors.interaction else colors.fillSecondary,
                            contentColor = if (active) colors.labelPrimaryLight else colors.labelPrimary)) {
                        Text(stringResource(gesture.textRes()), style = PicoTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun HandGestureTraceControls(session: HandGestureSession, trace: HandTraceState?) {
    val active = trace?.rounds?.firstOrNull { it.number == trace.active }
    LaunchedEffect(active?.number, active?.phase) {
        if (active?.phase == HandTracePhase.PERFORMING)
            session.cueComposed(active.number)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (direction in listOf(GestureDirection.LEFT, GestureDirection.RIGHT)) {
                WorkspaceButton(onClick = { session.startTrace(direction) }, enabled = trace != null && active == null && session.recordingAvailable(),
                    modifier = Modifier.weight(1f), size = ButtonDefaults.Small, colors = shellDockPrimaryButtonColors()) {
                    Text(stringResource(if (direction == GestureDirection.LEFT) R.string.hand_trace_start_left
                        else R.string.hand_trace_start_right), style = PicoTheme.typography.labelMedium)
                }
            }
            val negative = active?.mode == HandTraceMode.NO_INTENT
            WorkspaceButton(onClick = session::toggleNoIntentTrace,
                enabled = trace != null && (negative || active == null && session.recordingAvailable()),
                modifier = Modifier.weight(1f), size = ButtonDefaults.Small, colors = shellDockSelectedColors(negative)) {
                Text(stringResource(if (negative) R.string.hand_trace_no_intent_stop else R.string.hand_trace_no_intent_start),
                    style = PicoTheme.typography.labelMedium)
            }
        }
        val prompt = when (active?.phase) {
            HandTracePhase.PREPARING -> stringResource(R.string.hand_trace_prepare)
            HandTracePhase.PERFORMING -> active.target?.direction?.let { stringResource(it.cueRes()) }.orEmpty()
            HandTracePhase.RECORDING -> stringResource(R.string.hand_trace_no_intent_recording, active.detected.size)
            else -> trace?.rounds?.lastOrNull()?.let { round ->
                stringResource(R.string.hand_trace_result_id, "${trace.batch}-${round.number}", round.statusText())
            } ?: stringResource(R.string.hand_trace_ready)
        }
        Text(prompt, style = PicoTheme.typography.titleMedium, color = workspaceComponentColors().labelPrimary)
        if (trace != null) Text(stringResource(R.string.hand_trace_batch, trace.batch),
            style = PicoTheme.typography.bodySmall, color = workspaceComponentColors().labelSecondary)
    }
}

@Composable
private fun HandTraceRound.statusText(): String {
    val status = stringResource(phase.textRes())
    return if (endReason != null && endReason != "timed_complete" && endReason != "no_intent_complete")
        stringResource(R.string.hand_trace_incomplete_state, status) else status
}

private fun GestureHand.textRes() = when (this) {
    GestureHand.RIGHT -> R.string.hand_trace_right_hand
    GestureHand.LEFT -> R.string.hand_trace_left_hand
}
private fun GestureDirection.textRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_trace_left
    GestureDirection.RIGHT -> R.string.hand_trace_right
    GestureDirection.UP -> R.string.hand_trace_up
    GestureDirection.DOWN -> R.string.hand_trace_down
}
private fun GestureDirection.cueRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_trace_cue_left
    GestureDirection.RIGHT -> R.string.hand_trace_cue_right
    GestureDirection.UP -> R.string.hand_trace_cue_up
    GestureDirection.DOWN -> R.string.hand_trace_cue_down
}
private fun HandTracePhase.textRes() = when (this) {
    HandTracePhase.PREPARING -> R.string.hand_trace_prepare
    HandTracePhase.PERFORMING -> R.string.hand_trace_phase_recording
    HandTracePhase.RECORDING -> R.string.hand_trace_phase_recording
    HandTracePhase.SAVING -> R.string.hand_trace_phase_saving
    HandTracePhase.SAVED -> R.string.hand_trace_phase_saved
    HandTracePhase.FAILED -> R.string.hand_trace_phase_failed
}

private fun HandGesture.textRes() = when (this) {
    HandGesture.RIGHT_LEFT -> R.string.hand_gesture_right_left
    HandGesture.RIGHT_RIGHT -> R.string.hand_gesture_right_right
    HandGesture.RIGHT_UP -> R.string.hand_gesture_right_up
    HandGesture.RIGHT_DOWN -> R.string.hand_gesture_right_down
    HandGesture.LEFT_LEFT -> R.string.hand_gesture_left_left
    HandGesture.LEFT_RIGHT -> R.string.hand_gesture_left_right
    HandGesture.LEFT_UP -> R.string.hand_gesture_left_up
    HandGesture.LEFT_DOWN -> R.string.hand_gesture_left_down
}
private fun HandGestureStatus.textRes() = when (this) {
    HandGestureStatus.WAITING -> R.string.hand_gesture_waiting
    HandGestureStatus.TRACKING -> R.string.hand_gesture_tracking
    HandGestureStatus.PAUSED -> R.string.hand_gesture_paused
    HandGestureStatus.PERMISSION -> R.string.hand_gesture_permission
    HandGestureStatus.UNSUPPORTED -> R.string.hand_gesture_unsupported
}
