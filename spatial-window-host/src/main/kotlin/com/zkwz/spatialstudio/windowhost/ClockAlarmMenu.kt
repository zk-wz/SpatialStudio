package com.zkwz.spatialstudio.windowhost

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.SwitchDefaults
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun DeskAlarmMenu(clocks: ClockWidgets, alarms: List<DeskAlarm>) {
    var editing by rememberSaveable { mutableStateOf(false) }; var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var hour by rememberSaveable { mutableIntStateOf(0) }; var minute by rememberSaveable { mutableIntStateOf(0) }
    val time = clockTimeFormatter()
    fun edit(alarm: DeskAlarm?) {
        val time = alarm?.local ?: LocalTime.now(); hour = time.hour; minute = time.minute; editId = alarm?.id; editing = true
    }
    ModelPresentationFrame(editing, editId, hour, minute)
    if (editing) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().workspaceScrollMotion(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ClockCaption(stringResource(R.string.clock_daily))
            ClockReadout(time.format(LocalTime.of(hour, minute)))
            ClockActions {
                AlarmNumberColumn(R.string.clock_hour, 24, hour) { hour = it }
                AlarmNumberColumn(R.string.clock_minute, 60, minute) { minute = it }
            }
            ClockActions {
                ClockButton(stringResource(R.string.clock_cancel)) { editing = false }
                ClockButton(stringResource(R.string.clock_save)) { clocks.saveAlarm(editId, LocalTime.of(hour, minute)); editing = false }
            }
        }
    } else {
        val list = rememberLazyListState()
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().workspaceScrollMotion(list), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ClockActions {
                    ClockButton(stringResource(R.string.clock_add_alarm)) { edit(null) }
                    if (alarms.isNotEmpty()) ClockButton(stringResource(R.string.clock_stop_ringing)) { alarms.forEach { clocks.reminders.stop(it.id) } }
                }
            }
            if (alarms.isEmpty()) item { ClockCaption(stringResource(R.string.clock_no_alarms)) }
            items(alarms, key = { it.id }) { alarm ->
                AlarmRow(alarm, time, toggle = { clocks.toggleAlarm(alarm.id) }, edit = { edit(alarm) }, delete = { clocks.deleteAlarm(alarm.id) })
            }
            item { ClockReminderOptions(clocks) }
        }
    }
}

@Composable
private fun AlarmRow(alarm: DeskAlarm, time: DateTimeFormatter, toggle: () -> Unit, edit: () -> Unit, delete: () -> Unit) {
    val armed = alarm.due != null
    val reading = time.format(alarm.local)
    val status = stringResource(if (armed) R.string.clock_on else R.string.clock_off)
    val toggleLabel = stringResource(R.string.clock_alarm_at, reading)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                ClockReadout(reading)
                ClockDetail(status, stringResource(R.string.clock_daily))
            }
            WorkspaceSwitch(armed, { toggle() }, Modifier.semantics { contentDescription = toggleLabel; stateDescription = status },
                colors = SwitchDefaults.switchColors(checkedThumbColor = workspaceComponentColors().fillPrimary,
                    checkedTrackColor = WidgetGlass.accent, uncheckedThumbColor = WidgetGlass.ink, uncheckedTrackColor = WidgetGlass.track))
        }
        alarm.due?.let { due ->
            val locale = LocalConfiguration.current.locales[0]
            val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
            val next = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
            ClockCaption(stringResource(R.string.clock_next_alarm, date.format(next), time.format(next)))
        }
        ClockActions {
            val editLabel = stringResource(R.string.clock_edit_alarm_at, reading)
            val deleteLabel = stringResource(R.string.clock_delete_alarm_at, reading)
            ClockButton(stringResource(R.string.clock_edit), modifier = Modifier.semantics { contentDescription = editLabel }, action = edit)
            ClockButton(stringResource(R.string.clock_delete), modifier = Modifier.semantics { contentDescription = deleteLabel }, action = delete)
        }
    }
}

@Composable
private fun AlarmNumberColumn(label: Int, count: Int, selected: Int, choose: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val locale = LocalConfiguration.current.locales[0]
        ClockCaption(stringResource(label))
        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = selected)
        LazyColumn(Modifier.width(88.dp).height(144.dp).workspaceScrollMotion(scroll), state = scroll, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(count) { i -> ClockButton(String.format(locale, "%02d", i), selected = i == selected, modifier = Modifier.fillMaxWidth()) { choose(i) } }
        }
    }
}

private tailrec fun Context.clockActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.clockActivity()
    else -> null
}

@Composable
internal fun ClockReminderOptions(clocks: ClockWidgets) {
    val context = LocalContext.current; val view = LocalView.current
    val activity = context.clockActivity() ?: view.context.clockActivity()
    val reminders = clocks.reminders
    var exact by remember { mutableStateOf(reminders.exact) }; var notify by remember { mutableStateOf(reminders.canNotify) }
    var expanded by rememberSaveable { mutableStateOf(false) }; var unavailable by remember { mutableStateOf(false) }
    fun refresh() { exact = reminders.exact; notify = reminders.canNotify }
    DisposableEffect(view, reminders) {
        reminders.createChannel(); refresh()
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { if (it) refresh() }
        observer.addOnWindowFocusChangeListener(listener)
        onDispose { if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener) }
    }
    fun settings(intent: Intent) {
        unavailable = false
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { unavailable = true }
    }
    fun notificationSettings() = settings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!notify) ClockCaption(stringResource(R.string.clock_notifications_off))
        if (!exact) ClockCaption(stringResource(R.string.clock_inexact))
        ClockButton(stringResource(R.string.clock_reminder_options), selected = expanded) { expanded = !expanded; refresh() }
        if (expanded) {
            ClockCaption(stringResource(R.string.clock_policy))
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && activity != null) {
                ClockButton(stringResource(R.string.clock_grant_notification)) { activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 6201) }
            }
            ClockButton(stringResource(R.string.clock_notification_settings)) { notificationSettings() }
            if (!exact) ClockButton(stringResource(R.string.clock_grant_exact)) {
                settings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)))
            }
            if (unavailable) ClockCaption(stringResource(R.string.clock_settings_unavailable))
        }
    }
    ModelPresentationFrame(expanded, exact, notify, unavailable)
}
