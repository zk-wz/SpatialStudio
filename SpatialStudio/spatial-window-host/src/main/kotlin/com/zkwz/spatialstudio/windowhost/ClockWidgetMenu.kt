package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import java.text.DecimalFormatSymbols
import java.util.Locale

private const val CLOCK_FACE_ITEM = "instrument"

/** A placed Host body may keep its composition while its raster is hidden. Do not tick it. */
@Composable
internal fun clockBodyVisible(): Boolean {
    val raster = LocalModelHoverRaster.current ?: return false
    return raster.owner?.let { raster.scene.windows[it]?.hostBodyVisible } == true
}

private enum class ClockTool(val title: Int) {
    WATCH(R.string.clock_watch), FOCUS(R.string.clock_focus), ALARM(R.string.clock_alarm), WORLD(R.string.clock_world)
}

/** Render inside the owner's glass surface. Every physical clock opens the same Host tools. */
@Composable
internal fun ClockWidgetMenu() {
    val app = LocalContext.current.applicationContext
    val clocks = remember(app) { ClockWidgets(app) }
    var state by remember(clocks) { mutableStateOf(clocks.read()) }
    DisposableEffect(clocks) {
        clocks.restore()
        val lease = clocks.observe { state = it }
        onDispose { lease.close() }
    }
    var tool by rememberSaveable { mutableStateOf(ClockTool.WATCH) }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CenteredClockActions {
            ClockTool.entries.forEach { page -> ClockButton(stringResource(page.title), selected = page == tool) { tool = page } }
        }
        when (tool) {
            ClockTool.WATCH -> StopwatchMenu(clocks, state.watch)
            ClockTool.FOCUS -> PomodoroMenu(clocks, state.focus)
            ClockTool.ALARM -> DeskAlarmMenu(clocks, state.alarms)
            ClockTool.WORLD -> DeskWorldMenu(state.zones, clocks::zone)
        }
        ModelPresentationFrame(tool, state)
    }
}

/** Compact tools wrap as whole controls instead of squeezing the last action out of the panel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClockActions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
internal fun ClockButton(label: String, selected: Boolean? = null, enabled: Boolean = true, modifier: Modifier = Modifier, action: () -> Unit) {
    WorkspaceButton(action, if (selected != null) modifier.semantics { this.selected = selected } else modifier,
        enabled = enabled, size = ButtonDefaults.Small, colors = widgetGlassButtonColors(selected == true),
        contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label) }
}

@Composable
internal fun ClockCaption(text: String) = Text(text, style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption)

@Composable
internal fun ClockDetail(primary: String, supporting: String) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = WidgetGlass.ink, fontWeight = FontWeight.Medium)) { append(primary) }
        append(" · ")
        append(supporting)
    }, style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption)
}

/** Keep the full localized time in one text/semantics node, including day periods and tenths. */
internal fun clockReadoutText(time: String, tenths: Boolean, separator: SpanStyle, fraction: SpanStyle) =
    buildAnnotatedString {
        append(time)
        val wholeEnd = if (tenths) time.length - 2 else time.length
        for (i in 0 until wholeEnd) {
            if (!time[i].isDigit()) addStyle(separator, i, i + 1)
        }
        if (tenths) addStyle(fraction, wholeEnd, time.length)
    }

@Composable
internal fun ClockReadout(time: String, tenths: Boolean = false, compact: Boolean = false) {
    val type = PicoTheme.typography
    val style = if (compact) type.titleMedium else type.headlineLarge
    val fine = if (compact) type.bodySmall else type.titleMedium
    Text(
        clockReadoutText(time, tenths, SpanStyle(color = WidgetGlass.caption),
            SpanStyle(color = WidgetGlass.caption, fontSize = fine.fontSize, fontWeight = fine.fontWeight)),
        style = style.onWidgetGlass().copy(fontFeatureSettings = "'tnum'"),
        color = WidgetGlass.ink,
    )
}

internal class StopwatchNotation(private val locale: Locale) {
    private val pattern = "%02d:%02d:%02d${DecimalFormatSymbols.getInstance(locale).decimalSeparator}%d"
    fun format(ms: Long): String =
        String.format(locale, pattern, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms / 100 % 10)
}

@Composable
private fun StopwatchMenu(clocks: ClockWidgets, watch: DeskStopwatch) {
    val locale = LocalConfiguration.current.locales[0]
    val notation = remember(locale) { StopwatchNotation(locale) }
    val list = rememberLazyListState()
    val faceVisible by remember(list) { derivedStateOf(structuralEqualityPolicy()) { list.layoutInfo.visibleItemsInfo.any { it.key == CLOCK_FACE_ITEM } } }
    LazyColumn(Modifier.fillMaxSize().workspaceScrollMotion(list), state = list,
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = CLOCK_FACE_ITEM) { StopwatchCounter(clocks, watch, notation, locale, faceVisible) }
        item {
            CenteredClockActions {
                ClockRunButton(watch.started != null) {
                    clocks.watch { now -> if (started == null) copy(started = now) else copy(accumulated = value(now), started = null) }
                }
                ClockButton(stringResource(R.string.clock_lap), enabled = watch.started != null) { clocks.watch { now -> copy(laps = laps + value(now)) } }
                ClockButton(stringResource(R.string.clock_reset)) { clocks.watch { DeskStopwatch() } }
            }
        }
        items(watch.laps.size, key = { watch.laps.lastIndex - it }) { index ->
            val lap = watch.laps.lastIndex - index
            val total = watch.laps[lap]
            val split = total - (watch.laps.getOrNull(lap - 1) ?: 0L)
            Column(Modifier.fillMaxWidth().graphicsLayer().semantics(mergeDescendants = true) {}) {
                Text(stringResource(R.string.clock_lap_number, lap + 1), style = PicoTheme.typography.titleSmall,
                    color = WidgetGlass.ink)
                ClockLapTimes(notation.format(split), notation.format(total))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClockLapTimes(split: String, total: String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.widthIn(min = 116.dp)) {
            ClockCaption(stringResource(R.string.clock_split))
            ClockReadout(split, tenths = true, compact = true)
        }
        Column(Modifier.widthIn(min = 116.dp)) {
            ClockCaption(stringResource(R.string.clock_total))
            ClockReadout(total, tenths = true, compact = true)
        }
    }
}

@Composable
private fun StopwatchCounter(clocks: ClockWidgets, watch: DeskStopwatch, notation: StopwatchNotation, locale: Locale, visible: Boolean) {
    val owner = LocalLifecycleOwner.current
    val requestFrame = LocalModelHostFrameRequest.current
    val elapsed = remember(watch.started, watch.accumulated) { mutableLongStateOf(watch.value(clocks.now())) }
    if (visible && watch.started != null && clockBodyVisible()) {
        LaunchedEffect(owner, elapsed, requestFrame) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    elapsed.longValue = watch.value(clocks.now())
                    requestFrame() // The independent host raster cannot see child layer rotation on its own.
                    delay(33L)
                }
            }
        }
    }
    val tenths by remember(elapsed) { derivedStateOf(structuralEqualityPolicy()) { elapsed.longValue / 100L } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        StopwatchDial({ elapsed.longValue }, locale, Modifier.widthIn(max = 152.dp).fillMaxWidth())
        ClockCaption(stringResource(R.string.clock_elapsed))
        ClockReadout(notation.format(tenths * 100L), tenths = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CenteredClockActions(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
private fun ClockRunButton(running: Boolean, action: () -> Unit) {
    WorkspaceButton(onClick = action, size = ButtonDefaults.Small, colors = widgetGlassButtonColors(true)) {
        Text(stringResource(if (running) R.string.clock_pause else R.string.clock_start))
    }
}

@Composable
private fun PomodoroMenu(clocks: ClockWidgets, timer: DeskFocus) {
    val list = rememberLazyListState()
    val faceVisible by remember(list) { derivedStateOf(structuralEqualityPolicy()) { list.layoutInfo.visibleItemsInfo.any { it.key == CLOCK_FACE_ITEM } } }
    LazyColumn(Modifier.fillMaxSize().workspaceScrollMotion(list), state = list, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { CenteredClockActions {
            FocusPhase.entries.forEach { phase ->
                ClockButton(stringResource(if (phase == FocusPhase.WORK) R.string.clock_work else R.string.clock_rest), selected = timer.phase == phase) {
                    if (timer.phase != phase) clocks.focus { DeskFocus(phase) }
                }
            }
        } }
        item(key = CLOCK_FACE_ITEM) { FocusCounter(clocks, timer, faceVisible) }
        item { CenteredClockActions {
            ClockRunButton(timer.started != null) {
                clocks.focus { now -> if (started == null) copy(started = now, lastCompleted = null) else copy(remaining = left(now), started = null) }
            }
            ClockButton(stringResource(R.string.clock_reset)) { clocks.focus { DeskFocus(phase) } }
        } }
        timer.lastCompleted?.let { phase -> item { ClockCaption(stringResource(if (phase == FocusPhase.WORK) R.string.clock_work_done else R.string.clock_rest_done)) } }
        item { Box(Modifier.fillMaxWidth()) { ClockReminderOptions(clocks) } }
    }
}

@Composable
private fun FocusCounter(clocks: ClockWidgets, timer: DeskFocus, visible: Boolean) {
    val owner = LocalLifecycleOwner.current
    var seconds by remember(timer) { mutableLongStateOf((timer.left(clocks.now()) + 999L) / 1000L) }
    if (visible && timer.started != null && clockBodyVisible()) {
        LaunchedEffect(owner, timer) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val left = timer.left(clocks.now())
                    seconds = (left + 999L) / 1000L
                    if (left == 0L) { clocks.deliver(ClockReminders.FOCUS); break }
                    delay((left - 1L) % 1000L + 1L)
                }
            }
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    val fraction = seconds * 1000f / timer.phase.duration
    val diameter = 162.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.widthIn(max = diameter).fillMaxWidth().aspectRatio(1f).semantics(mergeDescendants = true) {
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    },
        contentAlignment = Alignment.Center) {
        FocusRing(fraction, Modifier.matchParentSize())
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ClockCaption(stringResource(R.string.clock_remaining))
            ClockReadout(String.format(locale, "%02d:%02d", seconds / 60, seconds % 60))
        }
    }
    ModelPresentationFrame(seconds)
}
