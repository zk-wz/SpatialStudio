package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Durations use elapsed realtime (including sleep). Only a reboot crosses clock domains. */
internal data class ClockMark(val boot: Int, val elapsed: Long, val wall: Long) {
    fun since(start: ClockMark): Long = (if (boot == start.boot) elapsed - start.elapsed else wall - start.wall).coerceAtLeast(0)
    fun json() = JSONArray(listOf(boot, elapsed, wall))
}

private fun JSONObject.mark(key: String): ClockMark? = optJSONArray(key)?.let { ClockMark(it.getInt(0), it.getLong(1), it.getLong(2)) }
private inline fun <T> JSONArray?.mapElements(read: JSONArray.(Int) -> T): List<T> = if (this == null) emptyList() else List(length()) { read(it) }

internal data class DeskStopwatch(val accumulated: Long = 0, val started: ClockMark? = null, val laps: List<Long> = emptyList()) {
    fun value(now: ClockMark) = accumulated + (started?.let(now::since) ?: 0)
}

internal enum class FocusPhase(val duration: Long) {
    WORK(25 * 60_000L), REST(5 * 60_000L);
    fun next() = if (this == WORK) REST else WORK
}

internal data class DeskFocus(val phase: FocusPhase = FocusPhase.WORK, val remaining: Long = phase.duration, val started: ClockMark? = null,
    val lastCompleted: FocusPhase? = null) {
    fun left(now: ClockMark) = (remaining - (started?.let(now::since) ?: 0)).coerceAtLeast(0)
}

internal data class DeskAlarm(val id: String, val local: LocalTime, val due: Long?) {
    fun armed(now: Long): DeskAlarm {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // One civil occurrence per day. A gap shifts forward by its length; an overlap uses the earlier offset.
        val first = today.atTime(local).atZone(zone).toInstant().toEpochMilli()
        return copy(due = if (first > now) first else today.plusDays(1).atTime(local).atZone(zone).toInstant().toEpochMilli())
    }
}

internal data class DeskClockState(val watch: DeskStopwatch = DeskStopwatch(), val focus: DeskFocus = DeskFocus(),
    val alarms: List<DeskAlarm> = emptyList(), val zones: List<String> = emptyList()) {
    fun encode(): String = JSONObject().apply {
        put("accumulated", watch.accumulated); put("watchStart", watch.started?.json()); put("laps", JSONArray(watch.laps))
        put("phase", focus.phase.name); put("remaining", focus.remaining); put("focusStart", focus.started?.json()); put("completed", focus.lastCompleted?.name)
        put("alarms", JSONArray().also { array -> alarms.forEach { alarm -> array.put(JSONObject().apply {
            put("id", alarm.id); put("local", alarm.local.toString()); put("due", alarm.due)
        }) } }); put("zones", JSONArray(zones))
    }.toString()

    companion object {
        fun decode(text: String?): DeskClockState {
            if (text == null) return DeskClockState()
            val data = JSONObject(text)
            return DeskClockState(
                DeskStopwatch(data.getLong("accumulated"), data.mark("watchStart"), data.getJSONArray("laps").mapElements { getLong(it) }),
                DeskFocus(FocusPhase.valueOf(data.getString("phase")), data.getLong("remaining"), data.mark("focusStart"),
                    if (data.has("completed")) FocusPhase.valueOf(data.getString("completed")) else null),
                data.getJSONArray("alarms").mapElements { i -> getJSONObject(i).let {
                    DeskAlarm(it.getString("id"), LocalTime.parse(it.getString("local")), if (it.has("due")) it.getLong("due") else null)
                } }, data.getJSONArray("zones").mapElements { getString(it) },
            )
        }
    }
}

/** Widget menus and manifest receiver share the same main-thread transaction path; no resident timer service. */
internal class ClockWidgets(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("desk-clocks", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT)
    val reminders = ClockReminders(app)
    fun now() = ClockMark(boot, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    fun read() = DeskClockState.decode(prefs.getString("state", null))
    private fun write(state: DeskClockState) { prefs.edit().putString("state", state.encode()).apply() }
    fun observe(update: (DeskClockState) -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> update(read()) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        update(read())
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun watch(change: DeskStopwatch.(ClockMark) -> DeskStopwatch) {
        val state = read(); write(state.copy(watch = state.watch.change(now())))
    }
    fun focus(change: DeskFocus.(ClockMark) -> DeskFocus) {
        val now = now(); val state = read(); val next = state.focus.change(now)
        write(state.copy(focus = next)); reminders.scheduleFocus(next, now); reminders.stop(ClockReminders.FOCUS)
    }
    fun zone(zone: String) {
        val state = read(); val zones = state.zones
        write(state.copy(zones = if (zone in zones) zones - zone else zones + zone))
    }
    fun saveAlarm(existing: String?, local: LocalTime) {
        val state = read(); val old = state.alarms.find { it.id == existing }
        val alarm = DeskAlarm(old?.id ?: UUID.randomUUID().toString(), local, null).let {
            if (old == null || old.due != null) it.armed(now().wall) else it
        }
        setAlarm(state, old?.id, alarm)
    }
    fun toggleAlarm(alarmId: String) {
        val state = read(); val alarm = state.alarms.firstOrNull { it.id == alarmId } ?: return
        setAlarm(state, alarmId, if (alarm.due == null) alarm.armed(now().wall) else alarm.copy(due = null))
    }
    fun deleteAlarm(alarmId: String) = setAlarm(read(), alarmId, null)
    private fun setAlarm(state: DeskClockState, old: String?, alarm: DeskAlarm?) {
        val alarms = if (old == null) state.alarms + listOfNotNull(alarm) else state.alarms.mapNotNull { if (it.id == old) alarm else it }
        write(state.copy(alarms = alarms)); old?.let(reminders::stop)
        reminders.scheduleAlarm(alarm?.id ?: old!!, alarm?.due)
    }
    fun deliver(event: String) {
        val state = read(); val now = now()
        if (event == ClockReminders.FOCUS) {
            val timer = state.focus
            if (timer.started == null || timer.left(now) > 0L) return
            val next = DeskFocus(phase = timer.phase.next(), lastCompleted = timer.phase)
            write(state.copy(focus = next)); reminders.scheduleFocus(next, now)
            reminders.notify(event, app.getString(if (timer.phase == FocusPhase.WORK) R.string.clock_work_done else R.string.clock_rest_done))
        } else {
            val alarm = state.alarms.find { it.id == event } ?: return
            val due = alarm.due ?: return
            if (due > now.wall) return
            val next = alarm.armed(now.wall)
            write(state.copy(alarms = state.alarms.map { if (it.id == event) next else it }))
            reminders.scheduleAlarm(event, next.due)
            reminders.notify(event, app.getString(R.string.clock_daily_at, alarm.local.toString()))
        }
    }
    /** Boot disarms platform alarms; wall/time-zone changes move civil alarms but not duration timers. */
    fun restore(civilTimeChanged: Boolean = false) {
        val state = read(); val now = now()
        val alarms = if (civilTimeChanged) state.alarms.map { if (it.due != null) it.armed(now.wall) else it } else state.alarms
        val watch = state.watch.let { if (it.started != null) it.copy(accumulated = it.value(now), started = now) else it }
        val focus = state.focus.let { if (it.started != null) it.copy(remaining = it.left(now), started = now) else it }
        val next = state.copy(watch = watch, focus = focus, alarms = alarms)
        if (next != state) write(next)
        alarms.forEach { if (it.due != null) reminders.scheduleAlarm(it.id, it.due) }
        reminders.scheduleFocus(focus, now)
    }
}
