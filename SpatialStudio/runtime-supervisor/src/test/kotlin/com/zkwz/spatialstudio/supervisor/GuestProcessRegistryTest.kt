package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.supervisor.GuestProcessRegistry.Update.*
import org.junit.Assert.*
import org.junit.Test

class GuestProcessRegistryTest {
    private val a = LaunchId("launch-a")
    private val b = LaunchId("launch-b")

    @Test fun unknownAndDuplicateStartedCannotInventOrDuplicateProcesses() {
        val registry = GuestProcessRegistry()
        assertEquals(UNKNOWN_LAUNCH, registry.started(a, 12))
        assertTrue(registry.snapshot().isEmpty())
        registry.register(a, listOf("foot"))
        assertEquals(APPLIED, registry.started(a, 12))
        repeat(10) { assertEquals(DUPLICATE, registry.started(a, 12)) }
        assertEquals(listOf(GuestProcess(a, 12, listOf("foot"))), registry.snapshot())
    }

    @Test fun activeIdentitiesCannotBeReassignedOrShared() {
        val registry = GuestProcessRegistry()
        registry.register(a, listOf("a")); registry.register(b, listOf("b"))
        assertEquals(INVALID_PID, registry.started(a, 0))
        assertEquals(INVALID_PID, registry.started(a, -1))
        assertEquals(APPLIED, registry.started(a, 12))
        assertEquals(PID_CHANGED, registry.started(a, 13))
        assertEquals(PID_IN_USE, registry.started(b, 12))
        assertEquals(APPLIED, registry.started(b, 13))
        assertEquals(listOf(a, b), registry.snapshot().map { it.launchId })
        assertEquals(listOf(12, 13), registry.snapshot().map { it.guestPid })
    }

    @Test fun wrongExitCannotRemoveLiveProcessOrConsumePendingRequest() {
        val registry = GuestProcessRegistry()
        registry.register(a, listOf("a")); registry.register(b, listOf("b"))
        registry.started(a, 12)
        assertEquals(PID_CHANGED, registry.exited(a, 0))
        assertEquals(PID_CHANGED, registry.exited(a, 13))
        assertEquals(PID_IN_USE, registry.exited(b, 12))
        assertEquals(INVALID_PID, registry.exited(b, -1))
        assertEquals(listOf(a), registry.snapshot().map { it.launchId })
        assertEquals(APPLIED, registry.started(b, 13))
        assertEquals(APPLIED, registry.exited(a, 12))
        assertEquals(listOf(b), registry.snapshot().map { it.launchId })
    }

    @Test fun terminalIsIdempotentAndLateStartedCannotResurrectLaunch() {
        for (earlyPid in listOf(0, 12)) {
            val registry = GuestProcessRegistry()
            registry.register(a, listOf("a"))
            assertEquals(APPLIED, registry.exited(a, earlyPid))
            assertEquals(UNKNOWN_LAUNCH, registry.exited(a, earlyPid))
            assertEquals(UNKNOWN_LAUNCH, registry.started(a, 12))
            assertTrue(registry.snapshot().isEmpty())
        }
    }

    @Test fun pidReuseAfterTerminalBelongsOnlyToNewRequest() {
        val registry = GuestProcessRegistry()
        registry.register(a, listOf("a")); registry.started(a, 12)
        assertEquals(APPLIED, registry.exited(a, 12))
        registry.register(b, listOf("b")); assertEquals(APPLIED, registry.started(b, 12))
        assertEquals(UNKNOWN_LAUNCH, registry.exited(a, 12))
        assertEquals(UNKNOWN_LAUNCH, registry.started(a, 12))
        assertEquals(listOf(GuestProcess(b, 12, listOf("b"))), registry.snapshot())
    }

    @Test fun writeFailureAndSessionCloseDiscardOnlyTheirOwnership() {
        val registry = GuestProcessRegistry()
        registry.register(a, listOf("a")); registry.writeFailed(a)
        assertEquals(UNKNOWN_LAUNCH, registry.started(a, 12))
        registry.register(b, listOf("b")); registry.started(b, 12)
        registry.clear()
        assertTrue(registry.snapshot().isEmpty())
        assertEquals(UNKNOWN_LAUNCH, registry.started(b, 12))
        registry.register(a, listOf("a")); assertEquals(APPLIED, registry.started(a, 12))
    }

    @Test fun commandIdentityIsCopiedAndDuplicateRegistrationCannotOverwriteIt() {
        val registry = GuestProcessRegistry()
        val argv = mutableListOf("foot")
        registry.register(a, argv); argv[0] = "another-command"
        try { registry.register(a, argv); fail("must reject duplicate registration") }
        catch (_: IllegalStateException) { }
        registry.started(a, 12)
        assertEquals(listOf("foot"), registry.snapshot().single().argv)
        val previous = registry.snapshot()
        registry.exited(a, 12)
        assertEquals(listOf(GuestProcess(a, 12, listOf("foot"))), previous)
    }
    @Test fun protectedWriteFailureStillAcceptsLateExitWithoutAllowingAnotherWriter() {
        val registry = GuestProcessRegistry()
        val maintenance = SessionMaintenanceAccess()
        registry.register(a, listOf("writer"), retainOnWriteFailure = true)
        maintenance.tryPackageProvision()!!.use { maintenance.protectCommand(a) }
        registry.writeFailed(a)
        assertNull(maintenance.tryPackageProvision())
        assertNull(maintenance.tryStop())
        assertEquals(APPLIED, registry.started(a, 12))
        assertEquals(PID_CHANGED, registry.exited(a, 13))
        assertEquals(UNKNOWN_LAUNCH, registry.exited(b, 12))
        assertEquals(1, maintenance.snapshot.value.pendingProvisionCommands)
        assertEquals(APPLIED, registry.exited(a, 12))
        maintenance.commandExited(a, treeExited = true)
        maintenance.tryPackageProvision()!!.close()
        maintenance.tryStop()!!.close()
        assertEquals(UNKNOWN_LAUNCH, registry.started(a, 12))
        assertEquals(UNKNOWN_LAUNCH, registry.exited(a, 12))
    }

    @Test fun protectedWriteCanFailBeforeStartedAndDoesNotSurviveSessionClose() {
        val registry = GuestProcessRegistry()
        registry.register(a, listOf("writer"), retainOnWriteFailure = true)
        registry.writeFailed(a)
        assertEquals(APPLIED, registry.exited(a, 0))
        registry.register(b, listOf("writer"), retainOnWriteFailure = true)
        registry.writeFailed(b)
        registry.clear()
        assertEquals(UNKNOWN_LAUNCH, registry.started(b, 12))
        assertEquals(UNKNOWN_LAUNCH, registry.exited(b, 12))
    }

}
