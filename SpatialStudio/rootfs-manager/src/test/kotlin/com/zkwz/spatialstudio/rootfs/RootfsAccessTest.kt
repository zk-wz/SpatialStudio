package com.zkwz.spatialstudio.rootfs

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class RootfsAccessTest {
    @Test fun allUsersMustReleaseBeforeMaintenance() {
        val gate = RootfsAccess()
        val first = gate.tryUse()!!
        val second = gate.tryUse()!!
        assertNull(gate.tryExclusive())
        first.close(); first.close()
        assertNull(gate.tryExclusive())
        second.close()
        gate.tryExclusive()!!.use {
            assertNull(gate.tryUse())
            assertNull(gate.tryExclusive())
        }
        gate.tryUse()!!.close()
    }

    @Test fun cancelledOperationReleasesItsLease() = runTest {
        val gate = RootfsAccess()
        val job = launch { gate.tryUse()!!.use { awaitCancellation() } }
        runCurrent()
        assertNull(gate.tryExclusive())
        job.cancelAndJoin()
        gate.tryExclusive()!!.close()
    }

    @Test fun exceptionReleasesExclusiveLease() {
        val gate = RootfsAccess()
        assertThrows(IllegalStateException::class.java) { gate.tryExclusive()!!.use { error("failed install") } }
        gate.tryUse()!!.close()
    }

    @Test fun otherThreadCannotEnterUntilOwnerReleases() {
        val gate = RootfsAccess()
        val ready = CountDownLatch(1)
        val release = CountDownLatch(1)
        val worker = Thread {
            gate.tryUse()!!.use { ready.countDown(); release.await() }
        }
        worker.start()
        try {
            assertTrue(ready.await(2, TimeUnit.SECONDS))
            assertNull(gate.tryExclusive())
        } finally { release.countDown(); worker.join(2000) }
        assertFalse(worker.isAlive)
        gate.tryExclusive()!!.close()
    }
}
