package com.zkwz.spatialstudio.content.store

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StoreDirectoryUpdateTest {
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
        assertEquals(StoreDirectoryUpdateStage.TOO_SOON, update.state.value.stage)

        val restarted = create()
        now += 299_999
        restarted.request()
        assertEquals(1L, restarted.remainingMillis())
        assertEquals(StoreDirectoryUpdateStage.TOO_SOON, restarted.state.value.stage)
        restarted.dismiss(restarted.state.value)
        now++
        restarted.request()
        assertEquals(StoreDirectoryUpdateStage.CHECKING, restarted.state.value.stage)
    }

    @Test fun debugChecksIgnorePersistedDeadlineAndCanRepeat() = runTest {
        val source = Source()
        val update = StoreDirectoryUpdate(Long.MAX_VALUE, {}, this, source, { _, _ -> }, checkIntervalMillis = 0L)
        repeat(2) {
            update.request()
            advanceUntilIdle()
            assertEquals(StoreDirectoryUpdateStage.CURRENT, update.state.value.stage)
            update.dismiss(update.state.value)
        }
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
    ) : StoreDirectorySource {
        var checkedHash: String? = null
        override fun restore() = stored
        override fun check(currentHash: String?): StoreDirectorySnapshot? {
            checkedHash = currentHash
            return result
        }

        override fun save(snapshot: StoreDirectorySnapshot) {
            stored = snapshot
        }
    }
}
