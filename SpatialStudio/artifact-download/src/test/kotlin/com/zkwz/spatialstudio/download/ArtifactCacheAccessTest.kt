package com.zkwz.spatialstudio.download

import org.junit.Assert.*
import org.junit.Test

class ArtifactCacheAccessTest {
    @Test fun consumerCanWaitForAutomaticMigrationInsteadOfFailing() {
        val access = ArtifactCacheAccess()
        val entered = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val readerStarted = java.util.concurrent.CountDownLatch(1)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val migration = executor.submit {
                access.maintain { entered.countDown(); check(finish.await(5, java.util.concurrent.TimeUnit.SECONDS)) }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val consumer = executor.submit {
                readerStarted.countDown()
                access.beginUse(waitForMaintenance = true)
                access.endUse()
            }
            assertTrue(readerStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertFalse(consumer.isDone)
            finish.countDown()
            migration.get(5, java.util.concurrent.TimeUnit.SECONDS)
            consumer.get(5, java.util.concurrent.TimeUnit.SECONDS)
        } finally { finish.countDown(); executor.shutdownNow() }
    }
    @Test fun everyActiveReaderMustFinishBeforeMaintenance() {
        val access = ArtifactCacheAccess()
        access.beginUse()
        access.beginUse()
        repeat(2) {
            try { access.maintain { fail("active resource must not be removed") }; fail("busy expected")
            } catch (_: ArtifactCacheBusy) { }
            access.endUse()
        }
        assertEquals(7, access.maintain { 7 })
    }

    @Test fun failedMaintenanceReleasesAdmissionAndRejectsNewReadersWhileRunning() {
        val access = ArtifactCacheAccess()
        try {
            access.maintain {
                try { access.beginUse(); fail("reader must not enter during maintenance")
                } catch (_: ArtifactCacheBusy) { }
                throw IllegalStateException("delete failed")
            }
        } catch (_: IllegalStateException) { }
        access.beginUse()
        access.endUse()
        access.maintain { }
    }

    @Test fun installedEnvironmentActivityAlsoBlocksMaintenance() {
        val access = ArtifactCacheAccess()
        try { access.maintain(otherUse = { true }) { fail("installation in progress") }; fail("busy expected")
        } catch (_: ArtifactCacheBusy) { }
        access.maintain { }
    }
}
