package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

@Composable
internal fun HandGestureDebugPanel() {
    val raster = LocalModelHoverRaster.current ?: return
    val session = raster.scene.gestures
    val state by session.state.collectAsStateWithLifecycle()
    val trace = session.traces?.state?.collectAsStateWithLifecycle()?.value
    val personalRecording by session.profiles.recording.collectAsStateWithLifecycle()
    val active = trace?.guidedRound()
    val colors = workspaceComponentColors()
    val personalActive = personalRecording?.active == true
    ModelPresentationFrame(state, trace, personalActive)
    // design-style: opaque-root Existing Stage Host content surface, without WindowContainer glass.
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).workspacePanelBackground(RoundedCornerShape(16.dp))) {
        // Removing the normal subtree also disposes hover/button layers above the raster.
        if (active != null) HandGestureTraceOverlay(session, active, Modifier.matchParentSize())
        else Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.hand_gesture_debug_title), style = PicoTheme.typography.titleMedium, color = colors.labelPrimary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(state.status.textRes()), Modifier.weight(1f), style = PicoTheme.typography.bodyMedium,
                    color = colors.labelSecondary)
                if (state.status == HandGestureStatus.PERMISSION) WorkspaceButton(onClick = raster.scene::requestGesturePermission,
                    size = ButtonDefaults.Small, colors = shellControlPrimaryButtonColors()) {
                    Text(stringResource(R.string.hand_gesture_permission_request))
                }
            }
            Text(stringResource(when {
                !state.modelAvailable -> R.string.hand_gesture_model_unavailable
                !state.recognitionActive -> R.string.hand_gesture_model_ready
                state.navigationEnabled -> R.string.hand_gesture_model_running
                else -> R.string.hand_gesture_model_debug_only
            }), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            HandGestureTraceControls(raster.scene, trace, personalActive)
            HandGestureIndicators(state.litDirections)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (trace != null) items(trace.rounds.asReversed(), key = { "trace-${it.number}" }) { round ->
                    val intended = if (round.mode == HandTraceMode.NO_INTENT) stringResource(R.string.hand_trace_no_intent)
                        else round.target?.direction?.let { stringResource(it.cueRes()) }.orEmpty()
                    val detected = if (round.detected.isEmpty() && round.endReason == "timed_complete")
                        stringResource(R.string.hand_trace_no_detection)
                    else round.detected.joinToString(" / ") { it.displayName() }
                    Text(stringResource(R.string.hand_trace_capture_history, "${trace.batch}-${round.number}", intended, round.statusText(),
                        detected),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
                }
            }
        }
    }
}

@Composable
private fun HandGestureIndicators(litDirections: Set<GestureDirection>) {
    val colors = workspaceComponentColors()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (direction in GestureDirection.entries) {
            val lit = direction in litDirections
            val fill = if (lit) colors.interaction else colors.fillSecondary
            val label = if (lit) colors.labelPrimaryLight else colors.labelPrimary
            Box(
                Modifier.weight(1f).heightIn(min = 36.dp)
                    .background(fill, RoundedCornerShape(ShellControlAppearance.ControlCorner))
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(direction.startRes()), style = PicoTheme.typography.labelMedium, color = label)
            }
        }
    }
}

@Composable
private fun HandGestureTraceControls(scene: ImmersiveScene, trace: HandTraceState?, personalActive: Boolean) {
    val session = scene.gestures
    val active = trace?.rounds?.firstOrNull { it.number == trace.active }
    val canStart = trace != null && active == null && !personalActive
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (directions in GestureDirection.entries.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (direction in directions) WorkspaceButton(onClick = {
                if (scene.handPermissionRequired) scene.requestGesturePermission() else session.startTrace(direction)
            },
                enabled = canStart, modifier = Modifier.weight(1f),
                size = ButtonDefaults.Small, colors = shellControlPrimaryButtonColors()) {
                Text(stringResource(direction.startRes()), style = PicoTheme.typography.labelMedium)
            }
        }
        val negative = active?.mode == HandTraceMode.NO_INTENT
        WorkspaceButton(onClick = {
            if (!negative && scene.handPermissionRequired) scene.requestGesturePermission() else session.toggleNoIntentTrace()
        },
            enabled = negative || canStart, modifier = Modifier.fillMaxWidth(),
            size = ButtonDefaults.Small, colors = shellControlSelectedColors(negative)) {
            Text(stringResource(if (negative) R.string.hand_trace_no_intent_stop else R.string.hand_trace_no_intent_start),
                style = PicoTheme.typography.labelMedium)
        }
        val prompt = if (negative) stringResource(R.string.hand_trace_no_intent_recording)
            else trace?.rounds?.lastOrNull()?.let { round ->
                stringResource(R.string.hand_trace_result_id, "${trace.batch}-${round.number}", round.statusText())
            } ?: stringResource(R.string.hand_trace_ready)
        Text(prompt, style = PicoTheme.typography.titleMedium, color = workspaceComponentColors().labelPrimary)
    }
}
private fun GestureDirection.startRes() = when (this) {
    GestureDirection.LEFT -> R.string.hand_trace_start_left
    GestureDirection.RIGHT -> R.string.hand_trace_start_right
    GestureDirection.UP -> R.string.hand_trace_start_up
    GestureDirection.DOWN -> R.string.hand_trace_start_down
}
@Composable
private fun HandTraceRound.statusText(): String {
    val status = stringResource(when (phase) {
        HandTracePhase.PREPARING -> R.string.hand_trace_prepare
        HandTracePhase.PERFORMING, HandTracePhase.RECORDING -> R.string.hand_trace_phase_recording
        HandTracePhase.SAVING -> R.string.hand_trace_phase_saving
        HandTracePhase.SAVED -> R.string.hand_trace_phase_saved
        HandTracePhase.FAILED -> R.string.hand_trace_phase_failed
    })
    return if (endReason != null && endReason != "timed_complete" && endReason != "no_intent_complete")
        stringResource(R.string.hand_trace_incomplete_state, status) else status
}
private fun HandGestureStatus.textRes() = when (this) {
    HandGestureStatus.WAITING -> R.string.hand_gesture_waiting
    HandGestureStatus.TRACKING -> R.string.hand_gesture_tracking
    HandGestureStatus.PAUSED -> R.string.hand_gesture_paused
    HandGestureStatus.PERMISSION -> R.string.hand_gesture_permission
    HandGestureStatus.UNSUPPORTED -> R.string.hand_gesture_unsupported
}

private fun GestureDirection.displayName() = when(this) {
    GestureDirection.LEFT -> "←"
    GestureDirection.RIGHT -> "→"
    GestureDirection.UP -> "↑"
    GestureDirection.DOWN -> "↓"
}
