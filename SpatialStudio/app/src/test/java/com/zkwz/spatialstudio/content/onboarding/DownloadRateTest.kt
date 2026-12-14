package com.zkwz.spatialstudio.content.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadRateTest {
    @Test fun burstsAreAveragedAndOnlyFiveIdleSecondsClearTheRate() {
        val rate = DownloadRate(0, 0)
        assertEquals(8000L, rate.sample(8000, 1000))
        assertEquals(4000L, rate.sample(8000, 2000))
        assertEquals(6666L, rate.sample(20000, 3000))
        assertEquals(5000L, rate.sample(20000, 4000))
        assertEquals(4000L, rate.sample(20000, 5000))
        assertEquals(2400L, rate.sample(20000, 6000))
        assertEquals(2400L, rate.sample(20000, 7000))
        assertEquals(0L, rate.sample(20000, 8000))
        assertEquals(1000L, rate.sample(25000, 9000))
    }

    @Test fun resumedBytesDoNotCountAndInitialSilenceIsNotImmediatelyZero() {
        val rate = DownloadRate(900000, 0)
        for (second in 1..4) assertEquals(DownloadRate.PENDING, rate.sample(900000, second * 1000L))
        assertEquals(0L, rate.sample(900000, 5000))
        assertEquals(2000L, rate.sample(910000, 6000))
    }

    @Test fun delayedTickUsesElapsedTimeAndRestartDropsTheOldBaseline() {
        val rate = DownloadRate(30000, 1000)
        assertEquals(2000L, rate.sample(33000, 2500))
        assertEquals(DownloadRate.PENDING, rate.sample(0, 3500))
        assertEquals(9000L, rate.sample(9000, 4500))
    }
}
