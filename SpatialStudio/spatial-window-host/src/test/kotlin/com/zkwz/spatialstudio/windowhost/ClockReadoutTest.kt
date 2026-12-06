package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockReadoutTest {
    private val separator = SpanStyle(fontWeight = FontWeight.Normal)
    private val fraction = SpanStyle(fontSize = 12.sp)

    @Test fun elapsedTenthsDoNotRoundUpOrWrapAtOneHundredHours() {
        val notation = StopwatchNotation(Locale.GERMANY)
        val boundary = 100L * 3_600_000
        for ((ms, expected) in listOf(boundary - 1 to "99:59:59,9", boundary to "100:00:00,0")) {
            val reading = clockReadoutText(notation.format(ms), true, separator, fraction)
            assertEquals(expected, reading.text)
            val fine = reading.spanStyles.single { it.item == fraction }
            assertEquals(expected.takeLast(2), reading.text.substring(fine.start, fine.end))
        }
    }

    @Test fun sweepHandCarriesFractionalSecondsAcrossLongRunningMinuteRollovers() {
        val minuteBoundaryMs = 360_000_000_000L
        assertEquals(359.994f, sweepDegrees(minuteBoundaryMs - 1), .001f)
        assertEquals(0f, sweepDegrees(minuteBoundaryMs), .001f)
        assertEquals(91.5f, sweepDegrees(minuteBoundaryMs + 15_250L), .001f)
    }

    @Test fun cityHourHandAdvancesBetweenHourMarksOnBothSidesOfNoon() {
        assertEquals(352.5f, hourDegrees(LocalTime.of(11, 45)), .001f)
        assertEquals(7.5f, hourDegrees(LocalTime.of(12, 15)), .001f)
        assertEquals(352.5f, hourDegrees(LocalTime.of(23, 45)), .001f)
    }

    @Test fun worldTimeKeepsDayPeriodAndDoesNotMistakeMinutesForTenths() {
        for (clock in listOf("08.45", "下午8:45", "8:45 PM")) {
            val reading = clockReadoutText(clock, false, separator, fraction)
            assertEquals(clock, reading.text)
            assertTrue(reading.spanStyles.none { it.item == fraction })
            assertTrue(reading.spanStyles.none { reading.text.substring(it.start, it.end).any(Char::isDigit) })
        }
    }
}
