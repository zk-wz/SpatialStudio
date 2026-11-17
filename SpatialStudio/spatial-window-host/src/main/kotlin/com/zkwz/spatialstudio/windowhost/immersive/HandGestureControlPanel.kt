package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

private val gestureRecordingCover = Color(0xff808080) // design-style: fixed-figma-color User-requested gray recording cover.

@Composable
internal fun HandGestureControlPanel(scene: ImmersiveScene, modifier: Modifier = Modifier) {
    val session = scene.gestures
    val profiles by session.profiles.state.collectAsStateWithLifecycle()
    val recording by session.profiles.recording.collectAsStateWithLifecycle()
    val diagnostic = session.traces?.state?.collectAsStateWithLifecycle()?.value
    var clearing by remember { mutableStateOf(false) }
    var debugFailed by remember { mutableStateOf(false) }
    ModelPresentationFrame(profiles, recording, diagnostic, clearing, debugFailed)
    val colors = workspaceComponentColors()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.hand_control_title), Modifier.weight(1f),
                style = PicoTheme.typography.titleSmall, color = colors.labelPrimary)
            if (session.traces != null) WorkspaceButton(onClick = {
                debugFailed = false
                try { scene.host.openHandGestureDebug() } catch (_: Exception) { debugFailed = true }
            }, size = ButtonDefaults.Small, colors = shellDockQuietButtonColors()) {
                Text(stringResource(R.string.desktop_debug), style = PicoTheme.typography.labelMedium)
            }
            WorkspaceButton(onClick = { clearing = !clearing }, size = ButtonDefaults.Small,
                colors = shellDockSelectedColors(clearing)) {
                Text(stringResource(if (clearing) R.string.hand_control_clear_done else R.string.hand_control_clear),
                    style = PicoTheme.typography.labelMedium)
            }
        }
        if (debugFailed) Text(stringResource(R.string.desktop_reject_presentation_unavailable),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(GestureHand.entries, key = { it.name }) { hand ->
                val profile = profiles.getValue(hand)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (hand == GestureHand.RIGHT) R.string.hand_control_right else R.string.hand_control_left),
                            Modifier.weight(1f), style = PicoTheme.typography.labelLarge, color = colors.labelPrimary)
                    }
                    for (directions in GestureDirection.entries.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (direction in directions) {
                                WorkspaceButton(onClick = {
                                    if (clearing) session.clearPersonal(hand, direction) else session.startPersonal(hand, direction)
                                }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                                    enabled = profile.phase != GestureProfilePhase.LOADING && (clearing || session.recordingAvailable()),
                                    colors = if (clearing) shellDockSelectedColors(true) else shellDockPrimaryButtonColors()) {
                                    val resource = if (clearing) when (direction) {
                                        GestureDirection.LEFT -> R.string.hand_control_clear_left
                                        GestureDirection.RIGHT -> R.string.hand_control_clear_right
                                        GestureDirection.UP -> R.string.hand_control_clear_up
                                        GestureDirection.DOWN -> R.string.hand_control_clear_down
                                    } else when (direction) {
                                        GestureDirection.LEFT -> R.string.hand_control_record_left
                                        GestureDirection.RIGHT -> R.string.hand_control_record_right
                                        GestureDirection.UP -> R.string.hand_control_record_up
                                        GestureDirection.DOWN -> R.string.hand_control_record_down
                                    }
                                    Text(stringResource(resource), style = PicoTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                    val counts = profile.sampleCounts
                    val matches = profile.matchedCounts
                    val total = counts.values.sum()
                    val summary = when {
                        profile.phase == GestureProfilePhase.LOADING -> stringResource(R.string.hand_control_loading)
                        profile.unreadable.isNotEmpty() -> stringResource(R.string.hand_control_partial_counts,
                            *GestureDirection.entries.map { direction -> if (direction in profile.unreadable)
                                stringResource(R.string.hand_control_unreadable) else counts.getValue(direction).toString() }.toTypedArray())
                        profile.phase == GestureProfilePhase.FAILED && matches == null -> stringResource(R.string.hand_control_match_failed, total)
                        matches == null -> stringResource(R.string.hand_control_matching,
                            *GestureDirection.entries.map { counts.getValue(it) }.toTypedArray())
                        total == 0 -> stringResource(R.string.hand_control_empty)
                        else -> stringResource(R.string.hand_control_matches, matches.values.sum(), total,
                            *GestureDirection.entries.flatMap { listOf(matches.getValue(it), counts.getValue(it)) }.toTypedArray())
                    }
                    Text(summary, style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
                    if (profile.phase == GestureProfilePhase.FAILED) Text(stringResource(R.string.hand_control_storage_error),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
                }
            }
        }
    }
}

/** Cover only the existing control window's content; tracking and the timed recording continue. */
@Composable
internal fun HandGestureRecordingOverlay(session: HandGestureSession, recording: GesturePersonalRecording,
    modifier: Modifier = Modifier) {
    LaunchedEffect(recording.id, recording.phase) {
        if (recording.phase == GestureRecordingPhase.PERFORMING) session.personalCueComposed(recording.id)
    }
    HandGestureRecordingCover(recording.id, modifier) {
        Text(stringResource(if (recording.phase == GestureRecordingPhase.PREPARING) R.string.hand_trace_prepare
            else when (recording.direction) {
                GestureDirection.LEFT -> R.string.hand_trace_cue_left
                GestureDirection.RIGHT -> R.string.hand_trace_cue_right
                GestureDirection.UP -> R.string.hand_trace_cue_up
                GestureDirection.DOWN -> R.string.hand_trace_cue_down
            }),
            Modifier.fillMaxWidth().padding(24.dp), style = PicoTheme.typography.titleLarge,
            fontSize = 48.sp, lineHeight = 60.sp, color = workspaceComponentColors().labelPrimaryLight, textAlign = TextAlign.Center)
    }
}

/** Shared appearance/input cover; the caller retains recording and cue timing ownership. */
@Composable
internal fun HandGestureRecordingCover(id: Any, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.background(gestureRecordingCover).pointerInput(id) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }, contentAlignment = Alignment.Center, content = content)
}
