package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.TimeZoneNames
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

private data class WorldCity(val id: String, val name: String)
private fun TimeZoneNames.city(id: String) = getExemplarLocationName(id) ?: id.substringAfterLast('/').replace('_', ' ')

@Composable
internal fun clockTimeFormatter(): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    val use24h = DateFormat.is24HourFormat(LocalContext.current)
    return remember(locale, use24h) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (use24h) "Hm" else "hm"), locale)
            .withDecimalStyle(DecimalStyle.of(locale))
    }
}

@Composable
internal fun DeskWorldMenu(zones: List<String>, toggle: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(locale) { TimeZoneNames.getInstance(locale) }
    var picking by rememberSaveable { mutableStateOf(false) }
    ModelPresentationFrame(picking)
    if (picking) {
        val cities by produceState<List<WorldCity>?>(null, names) {
            value = withContext(Dispatchers.Default) { ZoneId.getAvailableZoneIds().map { WorldCity(it, names.city(it)) }.sortedBy { it.id } }
        }
        val input = rememberTextFieldState(); val query = input.text.toString().trim().replace('_', ' ')
        val matches = remember(cities, query) { cities?.filter { it.name.contains(query, true) || it.id.replace('_', ' ').contains(query, true) } }
        ClockButton(stringResource(R.string.clock_done)) { picking = false }
        WorldSearchField(input)
        if (matches?.isEmpty() == true) ClockCaption(stringResource(R.string.clock_no_matches))
        val list = rememberLazyListState(); LaunchedEffect(query) { list.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxWidth().workspaceScrollMotion(list), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(matches.orEmpty(), key = { it.id }) { city -> ClockButton("${city.name} · ${city.id}", selected = city.id in zones) { toggle(city.id) } }
        }
        ModelPresentationFrame(matches, zones)
    } else {
        val app = LocalContext.current.applicationContext
        var now by remember { mutableStateOf(Instant.now()) }
        val owner = LocalLifecycleOwner.current
        if (clockBodyVisible()) LaunchedEffect(owner, app) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { now = Instant.now() } }
                val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                    addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_SCREEN_ON)
                }
                app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                try { now = Instant.now(); awaitCancellation() } finally { app.unregisterReceiver(receiver) }
            }
        }
        val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
        val time = clockTimeFormatter()
        val local = ZoneId.systemDefault(); val today = now.atZone(local).toLocalDate()
        ClockButton(stringResource(R.string.clock_choose_zones)) { picking = true }
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxWidth().workspaceScrollMotion(list), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                val here = now.atZone(local)
                WorldReading(stringResource(R.string.clock_local_city, names.city(local.id)), here, date, time)
            }
            items(zones, key = { it }) { id ->
                val zone = remember(id) { ZoneId.of(id) }; val there = now.atZone(zone)
                val days = ChronoUnit.DAYS.between(today, there.toLocalDate())
                val relative = when (days) {
                    0L -> stringResource(R.string.clock_same_day)
                    -1L -> stringResource(R.string.clock_yesterday)
                    1L -> stringResource(R.string.clock_tomorrow)
                    else -> stringResource(R.string.clock_day_offset, days)
                }
                WorldReading(names.city(id), there, date, time, relative)
            }
        }
        ModelPresentationFrame(now)
    }
}

@Composable
private fun WorldReading(city: String, moment: ZonedDateTime, date: DateTimeFormatter, time: DateTimeFormatter,
    relativeDay: String? = null) {
    val offset = if (moment.offset.totalSeconds == 0) "+00:00" else moment.offset.id
    val daylight = moment.zone.rules.isDaylightSavings(moment.toInstant())
    val standard = stringResource(if (daylight) R.string.clock_dst else R.string.clock_standard_time)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WorldDial(moment.toLocalTime(), Modifier.width(if (relativeDay == null) 68.dp else 52.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(city, style = PicoTheme.typography.titleMedium, color = WidgetGlass.ink)
            ClockReadout(time.format(moment))
            val zoneInfo = "UTC$offset · $standard"
            if (relativeDay == null) ClockDetail(date.format(moment), zoneInfo)
            else {
                ClockDetail(relativeDay, date.format(moment))
                ClockCaption(zoneInfo)
            }
            if (city != moment.zone.id) ClockCaption(moment.zone.id)
        }
    }
}

/** Publish the real insertion point so the Host keyboard/candidates work on the offscreen Full surface. */
@Composable
private fun WorldSearchField(field: androidx.compose.foundation.text.input.TextFieldState) {
    HostPcComposeInput {
        val editor = LocalHostEditor.current; val hint = stringResource(R.string.clock_search)
        var focused by remember { mutableStateOf(false) }
        var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        val scroll = rememberScrollState()
        DisposableEffect(editor) { onDispose { if (editor != null && focused) editor.input.fieldFocus(editor, false) } }
        if (focused && editor != null) {
            val coords = coordinates; val rect = layout?.let { it.getCursorRect(field.selection.end.coerceIn(0, it.layoutInput.text.length)).translate(Offset(-scroll.value.toFloat(), 0f)) }
            SideEffect { editor.cursor(coords, rect) }
        }
        BasicTextField(state = field, lineLimits = TextFieldLineLimits.SingleLine, scrollState = scroll,
            textStyle = PicoTheme.typography.bodyMedium.copy(color = WidgetGlass.ink), cursorBrush = SolidColor(WidgetGlass.ink),
            keyboardOptions = KeyboardOptions(showKeyboardOnFocus = editor?.let { !it.systemKeyboard || it.autoShowKeyboard } ?: true),
            onTextLayout = { layout = it() }, modifier = Modifier.fillMaxWidth().height(40.dp).workspaceControlFeedback()
                .semantics { contentDescription = hint }.onFocusChanged { focused = it.isFocused; editor?.input?.fieldFocus(editor, it.isFocused) }
                .onInterceptKeyBeforeSoftKeyboard { key -> editor?.let { it.input.physicalKey(it, key.nativeKeyEvent) }; false }
                .onPreviewKeyEvent { editor?.input?.previewKey(it.nativeKeyEvent) == true },
            decorator = { inner -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) ClockCaption(hint)
                Box(Modifier.fillMaxWidth().onGloballyPositioned { coordinates = it }) { inner() }
            } })
        ModelPresentationFrame(field.text, field.selection, scroll.value, focused)
    }
}
