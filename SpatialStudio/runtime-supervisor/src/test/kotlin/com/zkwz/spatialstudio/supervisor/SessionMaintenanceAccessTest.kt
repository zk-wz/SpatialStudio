package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SessionMaintenanceAccessTest {
    @Test fun activeHostOperationsRejectStopWithoutQueuing() {
        val access = SessionMaintenanceAccess()
        val outer = access.tryUse()!!
        val nested = access.tryUse()!!
        assertNull(access.tryStop())
        outer.close(); outer.close()
        assertNull(access.tryStop())
        nested.close()
        access.tryStop()!!.use { assertNull(access.tryUse()); assertNull(access.tryStop()) }
        access.tryUse()!!.close()
    }

    @Test fun remoteWriterOutlivesHostWaitAndOnlyMatchingExitReleasesIt() {
        val access = SessionMaintenanceAccess()
        val id = LaunchId("writer")
        access.tryUse()!!.use { access.protectCommand(id) }
        // Timeout/cancellation of the host waiter releases its use, not the remote writer.
        assertNull(access.tryStop())
        access.commandExited(LaunchId("unrelated"), treeExited = true)
        assertNull(access.tryStop())
        access.commandExited(id, treeExited = true); access.commandExited(id, treeExited = true)
        access.tryStop()!!.close()
    }

    @Test fun allWritersMustExit() {
        val access = SessionMaintenanceAccess()
        val first = LaunchId("one"); val second = LaunchId("two")
        access.tryUse()!!.use { access.protectCommand(first); access.protectCommand(second) }
        access.commandExited(first, treeExited = true)
        assertNull(access.tryStop())
        access.commandExited(second, treeExited = true)
        access.tryStop()!!.close()
    }

    @Test fun observedSessionExitReleasesWritersButNotActiveHostWork() {
        val access = SessionMaintenanceAccess()
        val host = access.tryUse()!!
        access.protectCommand(LaunchId("unknown-write"))
        access.sessionExited()
        assertNull(access.tryStop())
        host.close()
        access.tryStop()!!.close()
    }

    @Test fun failedStopReleasesAdmissionAndDoubleCloseCannotReleaseAnotherStop() {
        val access = SessionMaintenanceAccess()
        val first = access.tryStop()!!
        try { first.use { error("failed stop") } } catch (_: IllegalStateException) { }
        val second = access.tryStop()!!
        first.close()
        assertNull(access.tryUse())
        second.close()
        access.tryUse()!!.close()
    }

    @Test fun packageRetryWaitsForRemoteExitButOfflineUseRemainsAvailable() {
        val access = SessionMaintenanceAccess()
        val id = LaunchId("timed-out-pacman")
        access.tryPackageProvision()!!.use {
            access.protectCommand(id)
            assertNull(access.tryPackageProvision())
        }
        assertNull(access.tryPackageProvision())
        access.tryUse()!!.close()
        access.commandExited(LaunchId("other"), treeExited = true)
        assertNull(access.tryPackageProvision())
        access.commandExited(id, treeExited = true)
        access.tryPackageProvision()!!.close()
    }

    @Test fun sessionExitDoesNotReleaseActivePackageHostWork() {
        val access = SessionMaintenanceAccess()
        val active = access.tryPackageProvision()!!
        access.protectCommand(LaunchId("lost-write"))
        access.sessionExited()
        assertNull(access.tryPackageProvision())
        active.close()
        val retry = access.tryPackageProvision()!!
        active.close()
        assertNull(access.tryPackageProvision())
        retry.close()
        access.tryStop()!!.use { assertNull(access.tryPackageProvision()) }
    }

    @Test fun packagePreparationFailureAllowsExplicitRetry() {
        val access = SessionMaintenanceAccess()
        try { access.tryPackageProvision()!!.use { error("asset unavailable") } }
        catch (_: IllegalStateException) { }
        access.tryPackageProvision()!!.close()
        access.tryStop()!!.close()
    }

    @Test fun concurrentPackageRequestsDoNotQueueASecondWriter() {
        val access = SessionMaintenanceAccess()
        val start = CountDownLatch(1); val attempted = CountDownLatch(16)
        val winners = java.util.Collections.synchronizedList(mutableListOf<AutoCloseable>())
        val threads = List(16) { Thread {
            start.await()
            access.tryPackageProvision()?.let { winners.add(it) }
            attempted.countDown()
        } }
        threads.forEach { it.start() }; start.countDown()
        assertTrue(attempted.await(5, TimeUnit.SECONDS))
        threads.forEach { it.join() }
        assertEquals(1, winners.size)
        winners.single().close()
        access.tryPackageProvision()!!.close()
    }

    @Test fun snapshotTracksIndependentHostAndRemoteLifetimes() {
        val access = SessionMaintenanceAccess()
        assertEquals(SessionMaintenanceSnapshot(), access.snapshot.value)
        val work = access.tryPackageProvision()!!
        access.protectCommand(LaunchId("writer"))
        assertEquals(SessionMaintenanceSnapshot(1, true, 1, false), access.snapshot.value)
        work.close()
        assertEquals(SessionMaintenanceSnapshot(0, false, 1, false), access.snapshot.value)
        access.commandExited(LaunchId("unrelated"), treeExited = true)
        assertEquals(1, access.snapshot.value.pendingProvisionCommands)
        access.sessionExited()
        assertEquals(SessionMaintenanceSnapshot(), access.snapshot.value)
    }

    @Test fun snapshotRetainsHostUseAfterSessionExitAndReportsStop() {
        val access = SessionMaintenanceAccess()
        val work = access.tryUse()!!
        access.protectCommand(LaunchId("writer"))
        access.sessionExited()
        assertEquals(SessionMaintenanceSnapshot(1, false, 0, false), access.snapshot.value)
        work.close(); work.close()
        val stop = access.tryStop()!!
        assertEquals(SessionMaintenanceSnapshot(stopping = true), access.snapshot.value)
        stop.close()
        assertEquals(SessionMaintenanceSnapshot(), access.snapshot.value)
    }

    @Test fun competingOperationAndStopHaveOnlyOneWinner() {
        repeat(100) {
            val access = SessionMaintenanceAccess()
            val start = CountDownLatch(1); val attempted = CountDownLatch(2)
            var use: AutoCloseable? = null; var stop: AutoCloseable? = null
            val a = Thread { start.await(); use = access.tryUse(); attempted.countDown() }
            val b = Thread { start.await(); stop = access.tryStop(); attempted.countDown() }
            a.start(); b.start(); start.countDown()
            assertTrue(attempted.await(5, TimeUnit.SECONDS))
            a.join(); b.join()
            assertEquals(1, (if (use != null) 1 else 0) + (if (stop != null) 1 else 0))
            use?.close(); stop?.close()
            access.tryStop()!!.close()
        }
    }
    @Test fun protectedTreeNeedsPositiveCompletionAndUnknownTerminalCannotReleaseIt() {
        val access = SessionMaintenanceAccess()
        val id = LaunchId("protected-tree")
        access.protectCommand(id)
        assertTrue(access.hasProtectedCommands())
        assertFalse(access.commandExited(id, treeExited = false))
        assertNull(access.tryStop()); assertNull(access.tryPackageProvision())
        assertTrue(access.commandExited(LaunchId("ordinary"), treeExited = false))
        assertTrue(access.hasProtectedCommands())
        assertTrue(access.commandExited(id, treeExited = true))
        assertFalse(access.hasProtectedCommands())
        access.tryStop()!!.close()
    }
}
