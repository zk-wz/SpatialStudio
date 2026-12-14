package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import android.os.LocaleList
import android.util.LruCache
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

/** The year is the Gregorian year in which this Chinese lunar year began; month is one-based. */
data class ChineseLunarDate(val year: Int, val month: Int, val day: Int, val isLeapMonth: Boolean)

/** Calendar paper and month picker both convert a civil date, never the device's midnight instant. */
object CalendarWidgetDates {
    private val meridian = ZoneOffset.ofHours(8)
    private val chinese = ThreadLocal.withInitial { ChineseCalendar(TimeZone.getTimeZone("GMT+08:00"), Locale.CHINA) }
    // Six months cover both ready-to-turn stacks. LruCache computes misses outside its monitor:
    // a Compose grid cache miss never waits for the printer's astronomical calculation.
    private val lunarDates = object : LruCache<LocalDate, ChineseLunarDate>(6 * 31) {
        override fun create(key: LocalDate): ChineseLunarDate {
            val calendar = chinese.get()!!
            calendar.timeInMillis = key.atTime(LocalTime.NOON).toInstant(meridian).toEpochMilli()
            // ICU's EXTENDED_YEAR starts at 1 in 2637 BCE; YEAR alone is only the 1..60 cycle year.
            return ChineseLunarDate(calendar.get(Calendar.EXTENDED_YEAR) - 2637, calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH), calendar.get(Calendar.IS_LEAP_MONTH) != 0)
        }
    }

    fun today(): LocalDate = LocalDate.now()

    fun gridStart(month: YearMonth): LocalDate = month.atDay(1).let { first ->
        first.minusDays(first.dayOfWeek.value - 1L)
    }

    fun lunar(date: LocalDate): ChineseLunarDate = lunarDates.get(date)!!

    private class Names(context: Context) {
        val locales: LocaleList = context.resources.configuration.locales
        val months = context.resources.getStringArray(R.array.calendar_lunar_months)
        val days = context.resources.getStringArray(R.array.calendar_lunar_days)
    }

    // Keep only the active translation, not the caller's Context or a growing cache of dates.
    @Volatile private var names: Names? = null
    private fun names(context: Context): Names = names?.takeIf { it.locales == context.resources.configuration.locales }
        ?: Names(context).also { names = it }

    private fun monthName(context: Context, date: ChineseLunarDate, names: Names): String {
        val month = names.months[date.month - 1]
        return if (date.isLeapMonth) context.getString(R.string.calendar_leap_month, month) else month
    }

    /** Use month name on the first of a lunar month, day name elsewhere, as on the authored paper. */
    fun lunarCell(context: Context, date: ChineseLunarDate): String {
        val names = names(context)
        return if (date.day == 1) monthName(context, date, names) else names.days[date.day - 1]
    }

    fun shortLunar(context: Context, date: ChineseLunarDate): String {
        val names = names(context)
        return context.getString(R.string.calendar_lunar_month_day, monthName(context, date, names), names.days[date.day - 1])
    }
}
