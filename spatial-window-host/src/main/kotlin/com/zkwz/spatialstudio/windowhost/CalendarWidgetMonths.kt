package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One placed calendar's browsing cursor. An explicit date stays put; Today resumes following the clock. */
internal class CalendarWidgetPage(initialDay: LocalDate) {
    private var followsClock = true
    private val day = MutableStateFlow(initialDay)
    private val displayed = MutableStateFlow(YearMonth.from(initialDay))
    val selectedDay = day.asStateFlow()
    val month = displayed.asStateFlow()

    private fun show(date: LocalDate) {
        day.value = date
        displayed.value = YearMonth.from(date)
    }

    fun select(date: LocalDate) { followsClock = false; show(date) }
    fun turn(months: Long) = select(day.value.plusMonths(months))
    fun goToToday() { followsClock = true; show(CalendarWidgetDates.today()) }
    internal fun clockChanged(date: LocalDate) { if (followsClock) show(date) }
}

/** Owned by SpatialWindowHost for its process lifetime. Pages survive menu/Stage unbinds, but not item removal. */
internal class CalendarWidgetMonths(private val context: Context) {
    private val pages = mutableMapOf<String, CalendarWidgetPage>()
    private val day = MutableStateFlow(CalendarWidgetDates.today())
    val currentDay = day.asStateFlow()

    // Only the system clock drives automatic updates. No timer per face and no receiver without a calendar.
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refresh() }
    }

    @Synchronized private fun refresh() {
        val date = CalendarWidgetDates.today()
        if (day.value != date) {
            day.value = date
            pages.values.forEach { it.clockChanged(date) }
        }
    }

    @Synchronized fun page(widgetId: String): CalendarWidgetPage {
        if (pages.isEmpty()) {
            context.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }, Context.RECEIVER_NOT_EXPORTED)
        }
        refresh()
        return pages.getOrPut(widgetId) { CalendarWidgetPage(day.value) }
    }

    fun month(widgetId: String): StateFlow<YearMonth> = page(widgetId).month

    @Synchronized fun remove(widgetId: String) {
        if (pages.remove(widgetId) != null && pages.isEmpty()) context.unregisterReceiver(receiver)
    }

    @Synchronized fun retainOnly(activeCalendarIds: Set<String>) {
        if (pages.keys.retainAll(activeCalendarIds) && pages.isEmpty()) context.unregisterReceiver(receiver)
    }
}
