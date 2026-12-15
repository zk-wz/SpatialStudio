package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnvironmentLedgerTest {
    @org.junit.Test fun independentTransactionsPreserveOtherCapabilityAndContinuity() {
        val root = temporary.newFolder()
        val general = EnvironmentLedger(File(root, "general.json"), File(root, "guest"))
        val wine = EnvironmentLedger(File(root, "wine.json"), File(root, "guest"), EnvironmentCapability.WINE)
        general.initialize("260815")
        wine.initialize("260815")
        general.begin("260815", "261105")
        wine.begin("260815", "261111")
        general.commit("260815", "261105")
        wine.commit("260815", "261111")
        assertEquals("261105", general.requireVersion(setOf("261105")))
        assertEquals("261111", wine.requireVersion(setOf("261111")))
        wine.begin("261111", "261112")
        assertEquals("261105", general.requireVersion(setOf("261105")))
        val interrupted = EnvironmentLedger(File(root, "wine.json"), File(root, "guest"), EnvironmentCapability.WINE)
        assertEquals(EnvironmentVersionRejection.INTERRUPTED, interrupted.inspect(setOf("261111")).rejection)
    }
    @get:Rule val temporary = TemporaryFolder()
    private val known = setOf("260815", "261102-1")

    private fun ledger(base: File = temporary.newFolder()): Triple<EnvironmentLedger, File, File> {
        val root = File(base, "linux/rootfs").apply { mkdirs() }
        val host = File(base, "environment-version.json")
        return Triple(EnvironmentLedger(host, root), root, host)
    }

    @Test fun failedPayloadActivationCannotExposeNewVersionWithStaleFiles() {
        val (ledger, root, host) = ledger()
        ledger.initialize("260815")
        ledger.begin("260815", "261102-1")
        assertThrows(java.io.IOException::class.java) {
            ledger.commit("260815", "261102-1") { throw java.io.IOException("cannot persist active index") }
        }
        assertEquals(EnvironmentVersionRejection.INTERRUPTED, ledger.inspect(known).rejection)
        assertEquals(EnvironmentVersionRejection.INTERRUPTED, EnvironmentLedger(host, root).inspect(known).rejection)
    }

    @Test fun applicationVersionReadsDoNotImposeTheUpdaterKnownVersionList() {
        val (ledger, _, _) = ledger()
        ledger.initialize("270101")
        assertEquals("270101", ledger.requireVersion())
        assertEquals(EnvironmentVersionRejection.VERSION_UNKNOWN, ledger.inspect(setOf("261115")).rejection)
    }

    private fun rejected(reason: EnvironmentVersionRejection, block: () -> Unit) {
        try { block(); fail("Version rejection required") }
        catch (failure: EnvironmentVersionRejected) { assertEquals(reason, failure.reason) }
    }

    @Test fun baselineIsReadableButCannotSatisfyTargetUntilAdmittedCommit() {
        val (ledger, _, _) = ledger()
        ledger.initialize("260815")
        assertEquals("260815", ledger.requireVersion(known))
        rejected(EnvironmentVersionRejection.TARGET_NOT_REACHED) { ledger.requireTarget(known, "261102-1") }
        ledger.begin("260815", "261102-1")
        ledger.commit("260815", "261102-1")
        assertEquals("261102-1", ledger.requireTarget(known, "261102-1"))
    }

    @Test fun platformAncestorAliasDoesNotDisableAValidGuestVersion() {
        val base = temporary.newFolder()
        val alias = File(temporary.root, "application-alias")
        Files.createSymbolicLink(alias.toPath(), base.toPath())
        val (original, _, _) = ledger(base)
        original.initialize("260815")
        val aliased = EnvironmentLedger(File(alias, "environment-version.json"), File(alias, "linux/rootfs"))
        assertEquals("260815", aliased.requireVersion(known))
    }

    @Test fun guestParentRedirectionIsRejectedEvenInsideTheRoot() {
        val (ledger, root, _) = ledger()
        ledger.initialize("260815")
        val original = File(root, "etc/spatialdesktop")
        val relocated = File(root, "redirected")
        assertTrue(original.renameTo(relocated))
        Files.createSymbolicLink(original.toPath(), relocated.toPath())
        rejected(EnvironmentVersionRejection.UNSAFE_PATH) { ledger.requireVersion(known) }
    }

    @Test fun missingOrModifiedVersionDoesNotRewriteOrAdvanceRecords() {
        val (ledger, root, host) = ledger()
        ledger.initialize("260815")
        val before = host.readBytes()
        val guest = File(root, "etc/spatialdesktop/.environment-version")
        assertTrue(guest.delete())
        rejected(EnvironmentVersionRejection.GUEST_VERSION_MISSING) { ledger.requireVersion(known) }
        guest.writeText("user modification\n")
        rejected(EnvironmentVersionRejection.GUEST_VERSION_INVALID) { ledger.requireVersion(known) }
        assertArrayEquals(before, host.readBytes())
        assertEquals("user modification\n", guest.readText())
    }

    @Test fun interruptedPatchCannotBecomeReadyOrReplayThroughANewLedger() {
        val (ledger, root, host) = ledger()
        ledger.initialize("260815")
        ledger.begin("260815", "261102-1")
        val restarted = EnvironmentLedger(host, root)
        rejected(EnvironmentVersionRejection.INTERRUPTED) { restarted.requireTarget(known, "261102-1") }
        assertEquals("260815", EnvironmentVersion.parseVersionFile(File(root, "etc/spatialdesktop/.environment-version").readBytes())?.value)
    }

    @Test fun mismatchedHostRecordCannotAdmitAnUpdate() {
        val (ledger, _, host) = ledger()
        ledger.initialize("260815")
        host.writeText("{\"version\":\"261102-1\"}")
        rejected(EnvironmentVersionRejection.RECORD_MISMATCH) { ledger.requireVersion(known) }
    }
}
