package com.zkwz.spatialstudio.windowhost

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarWidgetPageTest {
    @Test fun newYearUpdatesOnlyTheCalendarFollowingToday() {
        val decemberEnd = LocalDate.of(2024, 12, 31)
        val wall = CalendarWidgetPage(decemberEnd)
        val desk = CalendarWidgetPage(decemberEnd)
        desk.turn(-1)
        val january = decemberEnd.plusDays(1)
        wall.clockChanged(january)
        desk.clockChanged(january)
        assertEquals(YearMonth.of(2025, 1), wall.month.value)
        assertEquals(january, wall.selectedDay.value)
        assertEquals(YearMonth.of(2024, 11), desk.month.value)
        assertEquals(LocalDate.of(2024, 11, 30), desk.selectedDay.value)
    }

    @Test fun choosingAdjacentLeapDayKeepsPageAndDetailsTogether() {
        val calendar = CalendarWidgetPage(LocalDate.of(2024, 3, 1))
        val leapDay = LocalDate.of(2024, 2, 29)
        calendar.select(leapDay)
        assertEquals(YearMonth.of(2024, 2), calendar.month.value)
        assertEquals(leapDay, calendar.selectedDay.value)
        calendar.turn(-1)
        assertEquals(LocalDate.of(2024, 1, 29), calendar.selectedDay.value)
    }

    @Test fun eitherAdjacentTurnCanLiftTheAlreadyPrintedStackAcrossNewYear() {
        val today = LocalDate.of(2025, 1, 1)
        for (month in listOf(YearMonth.of(2024, 12), YearMonth.from(today))) {
            val desk = calendarPlates(month, month, today, Locale.CHINA)
            for (direction in listOf(-1L, 1L)) {
                val target = month.plusMonths(direction)
                val flight = calendarPlates(month, target, today, Locale.CHINA)
                assertEquals(desk, flight)
                val exposed = if (direction > 0L) CalendarInk.UNDER else CalendarInk.BACK_FRONT
                assertEquals(calendarPlates(target, target, today, Locale.CHINA).getValue(CalendarInk.FRONT),
                    flight.getValue(exposed))
            }
        }
    }

    @Test fun queuedJumpExposesItsActualDestinationRatherThanAnAdjacentMonth() {
        val landed = YearMonth.of(2025, 1)
        val today = LocalDate.of(2024, 2, 29)
        for (target in listOf(YearMonth.from(today), landed.plusMonths(3))) {
            val flight = calendarPlates(landed, target, today, Locale.US)
            val exposed = if (target > landed) CalendarInk.UNDER else CalendarInk.BACK_FRONT
            assertEquals(PrintPlate(target, PrintSide.FRONT, if (target == YearMonth.from(today)) 29 else 0, Locale.US),
                flight.getValue(exposed))
        }
    }
}
