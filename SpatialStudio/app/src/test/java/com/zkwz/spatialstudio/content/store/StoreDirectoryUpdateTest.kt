package com.zkwz.spatialstudio.content.store

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class StoreDirectoryUpdateTest {
    @Test fun automaticCheckWaitsOneHourAcrossMidnightAndRestart() = runTest {
        val midnight = LocalDate.of(2026, 12, 14).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        var now = midnight - 10_000L
        var deadline = 0L
        val source = Source()
        fun create() = StoreDirectoryUpdate(deadline, { deadline = it }, this, source, { _, _ -> }, now = { now })
        val first = create()
        first.checkIfDue()
        first.request()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.IDLE, first.state.value.stage)
        val restarted = create()
        now = midnight
        assertEquals(20_000L, restarted.remainingMillis())
        restarted.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, source.checkCount)
        now = midnight - 10_000L + 3_600_000L - 1
        restarted.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, source.checkCount)
        now++
        restarted.checkIfDue()
        advanceUntilIdle()
        assertEquals(2, source.checkCount)
        now += 600_000L
        create().checkIfDue()
        advanceUntilIdle()
        assertEquals(2, source.checkCount)
    }

    @Test fun failedAutomaticCheckIsSilentButManualRetryReportsFailure() = runTest {
        var now = 1_000L
        val source = Source(fail = true)
        val update = StoreDirectoryUpdate(0, {}, this, source, { _, _ -> }, now = { now })
        update.checkIfDue()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.IDLE, update.state.value.stage)
        now += 30_000L
        update.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, source.checkCount)
        update.request()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.FAILED, update.state.value.stage)
    }

    @Test fun automaticCheckOffersUpdateWithoutApplyingIt() = runTest {
        val source = Source(result = StoreDirectorySnapshot("new", byteArrayOf(), emptyList(), "new"))
        val update = StoreDirectoryUpdate(0, {}, this, source, { _, _ -> error("not confirmed") })
        update.checkIfDue()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.AVAILABLE, update.state.value.stage)
        assertEquals(null, source.stored)
    }

    @Test fun verifiedDirectoryIsOnlyAppliedAfterConfirmation() = runTest {
        var applied = 0
        val snapshot = StoreDirectorySnapshot("next", byteArrayOf(), emptyList(), "1.0.59-debug")
        val source = Source(result = snapshot)
        val update = StoreDirectoryUpdate(0, {}, this, source, { _, version -> assertEquals("1.0.59-debug", version); applied++ })
        update.request()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.AVAILABLE, update.state.value.stage)
        assertEquals(0, applied)
        assertEquals(null, source.stored)
        update.confirm(update.state.value)
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.UPDATED, update.state.value.stage)
        assertEquals(snapshot, source.stored)
        assertEquals(1, applied)
    }

    @Test fun currentDirectoryHashIsExchangedAndCooldownSurvivesRestart() = runTest {
        var now = 1_000L
        var deadline = 0L
        val source = Source(stored = StoreDirectorySnapshot("existing", byteArrayOf(), emptyList(), "1.0.60"))
        fun create() = StoreDirectoryUpdate(deadline, { deadline = it }, this, source, { _, _ -> }, now = { now })

        val update = create()
        update.request()
        advanceUntilIdle()
        assertEquals("existing", source.checkedHash)
        assertEquals(StoreDirectoryUpdateStage.CURRENT, update.state.value.stage)
        update.dismiss(update.state.value)
        update.request()
        assertEquals(StoreDirectoryUpdateStage.IDLE, update.state.value.stage)
        assertEquals(1, source.checkCount)

        val restarted = create()
        now += 29_999
        restarted.request()
        assertEquals(1L, restarted.remainingMillis())
        assertEquals(StoreDirectoryUpdateStage.IDLE, restarted.state.value.stage)
        assertEquals(1, source.checkCount)
        now++
        restarted.request()
        assertEquals(StoreDirectoryUpdateStage.CHECKING, restarted.state.value.stage)
    }

    @Test fun cancellationRetainsCooldownUntilExactDeadline() = runTest {
        var now = 1_000L
        val source = Source(result = StoreDirectorySnapshot("new", byteArrayOf(), emptyList(), "1.0.60"))
        val update = StoreDirectoryUpdate(0, {}, this, source, { _, _ -> }, now = { now })
        update.request()
        advanceUntilIdle()
        assertEquals(StoreDirectoryUpdateStage.AVAILABLE, update.state.value.stage)
        update.dismiss(update.state.value)
        assertEquals(30_000L, update.remainingMillis())
        update.request()
        advanceUntilIdle()
        assertEquals(1, source.checkCount)
        now += 30_000L
        assertEquals(0L, update.remainingMillis())
        update.request()
        advanceUntilIdle()
        assertEquals(2, source.checkCount)
    }

    @Test fun displayVersionIsAppliedVerbatimRegardlessOfOrdering() = runTest {
        val source = Source(stored = StoreDirectorySnapshot("old", byteArrayOf(), emptyList(), "1.0.60"),
            result = StoreDirectorySnapshot("different", byteArrayOf(), emptyList(), "1.0.59-debug"))
        val versions = mutableListOf<String?>()
        val update = StoreDirectoryUpdate(0, {}, this, source, { _, version -> versions.add(version) })
        update.request()
        advanceUntilIdle()
        assertEquals("old", source.checkedHash)
        assertEquals(listOf("1.0.60"), versions)
        assertEquals(StoreDirectoryUpdateStage.AVAILABLE, update.state.value.stage)
        update.confirm(update.state.value)
        advanceUntilIdle()
        assertEquals(listOf("1.0.60", "1.0.59-debug"), versions)
        assertEquals("different", source.stored?.hash)
    }

    private class Source(
        var stored: StoreDirectorySnapshot? = null,
        private val result: StoreDirectorySnapshot? = null,
        private val fail: Boolean = false,
    ) : StoreDirectorySource {
        var checkedHash: String? = null
        var checkCount = 0
        override fun restore() = stored
        override fun check(currentHash: String?): StoreDirectorySnapshot? {
            checkedHash = currentHash
            checkCount++
            if (fail) throw java.io.IOException("offline")
            return result
        }

        override fun save(snapshot: StoreDirectorySnapshot) {
            stored = snapshot
        }
    }
}
