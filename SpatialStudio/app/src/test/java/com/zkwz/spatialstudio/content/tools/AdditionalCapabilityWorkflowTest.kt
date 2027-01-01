package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class AdditionalCapabilityWorkflowTest {
    private val wine = listOf(CapabilityRequirement("wine", "261112-3"))
    private suspend fun finished(workflow: AdditionalCapabilityWorkflow) = withTimeout(2000) {
        while (workflow.snapshot.value.running) delay(1)
    }

    @Test fun installsAfterConsentAndResumesTheSameAppOnce() = runBlocking {
        var available = false
        var installs = 0
        var resumed = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val workflow = AdditionalCapabilityWorkflow(this,
            inspect = { CapabilityAvailability(if (available) "261112-3" else null, "261112-3") },
            install = { _, _ -> installs++; entered.complete(Unit); release.await(); available = true })
        assertFalse(workflow.checkAndRequest(wine, "Game") { resumed++ })
        assertEquals(CapabilityInstallPhase.CONFIRMATION, workflow.snapshot.value.phase)
        assertEquals("Game", workflow.snapshot.value.appName)
        assertEquals(0, installs)
        val request = workflow.snapshot.value.request
        workflow.confirm(request + 1)
        workflow.confirm(request)
        workflow.confirm(request)
        withTimeout(2000) { entered.await() }
        assertFalse(workflow.checkAndRequest(emptyList()))
        workflow.dismiss(request)
        assertEquals(CapabilityInstallPhase.INSTALLING, workflow.snapshot.value.phase)
        assertEquals(0, resumed)
        release.complete(Unit)
        finished(workflow)
        assertEquals(CapabilityInstallPhase.IDLE, workflow.snapshot.value.phase)
        workflow.confirm(request)
        assertEquals(1, resumed)
        assertEquals(1, installs)
    }

    @Test fun emptyRequirementsDoNotReadVersionsAndHigherVersionsNeedNoPatch() = runBlocking {
        var reads = 0
        val workflow = AdditionalCapabilityWorkflow(this, inspect = { reads++; CapabilityAvailability("270101") },
            install = { _, _ -> fail("already sufficient") })
        assertTrue(workflow.checkAndRequest(emptyList()))
        assertEquals(0, reads)
        assertTrue(workflow.checkAndRequest(wine))
        assertEquals(1, reads)
        assertEquals(CapabilityInstallPhase.IDLE, workflow.snapshot.value.phase)
    }

    @Test fun cancelAndFailedUpgradeNeverResumeTheApp() = runBlocking {
        var attempts = 0
        var resumed = 0
        val workflow = AdditionalCapabilityWorkflow(this, inspect = { CapabilityAvailability(null, "261112-3") },
            install = { _, _ -> attempts++; error("fixture") })
        workflow.checkAndRequest(wine) { resumed++ }
        val cancelled = workflow.snapshot.value.request
        workflow.dismiss(cancelled)
        workflow.confirm(cancelled)
        assertEquals(0, attempts)
        workflow.checkAndRequest(wine) { resumed++ }
        workflow.confirm(workflow.snapshot.value.request)
        finished(workflow)
        assertEquals(CapabilityInstallPhase.FAILED, workflow.snapshot.value.phase)
        assertEquals(1, attempts)
        assertEquals(0, resumed)
    }

    @Test fun unavailableUpgradeRequestsStoreUpdateWithoutExecutingPatches() = runBlocking {
        var installs = 0
        val workflow = AdditionalCapabilityWorkflow(this, inspect = { CapabilityAvailability("261111") },
            install = { _, _ -> installs++ })
        workflow.checkAndRequest(wine) { fail("no route") }
        assertEquals(CapabilityInstallPhase.WINE_OUTDATED, workflow.snapshot.value.phase)
        workflow.checkWine(workflow.snapshot.value)
        finished(workflow)
        assertEquals(CapabilityInstallPhase.STORE_UPDATE_REQUIRED, workflow.snapshot.value.phase)
        workflow.confirm(workflow.snapshot.value.request)
        assertEquals(0, installs)
    }

    @Test fun systemAndWineInstallSeriallyThenRecheckAllRequirements() = runBlocking {
        val versions = mutableMapOf("system" to "261103", "wine" to "261111")
        val events = mutableListOf<String>()
        val workflow = AdditionalCapabilityWorkflow(this,
            refreshWine = { events += "check" },
            inspect = { CapabilityAvailability(versions[it.capability], it.minVersion) },
            install = { requirement, _ ->
                events += requirement.capability
                versions[requirement.capability] = requirement.minVersion
            })
        workflow.checkAndRequest(listOf(CapabilityRequirement("system", "261115")) + wine) { events += "app" }
        val notice = workflow.snapshot.value
        assertEquals(CapabilityInstallPhase.WINE_OUTDATED, notice.phase)
        assertTrue(events.isEmpty())
        workflow.checkWine(notice)
        workflow.checkWine(notice)
        finished(workflow)
        assertEquals(listOf("check"), events)
        workflow.confirm(workflow.snapshot.value.request)
        finished(workflow)
        assertEquals(listOf("check", "system", "wine", "app"), events)
    }

    @Test fun changedVersionDuringConfirmationIsRecheckedBeforeInstalling() = runBlocking {
        var version: String? = null
        var resumed = 0
        val workflow = AdditionalCapabilityWorkflow(this,
            inspect = { CapabilityAvailability(version, "261112-3") },
            install = { _, _ -> fail("another action already installed it") })
        workflow.checkAndRequest(wine) { resumed++ }
        version = "261112-3"
        workflow.confirm(workflow.snapshot.value.request)
        finished(workflow)
        assertEquals(1, resumed)
    }

    @Test fun standaloneCheckRequiresConsentAndReportsCurrentWithoutReinstalling() = runBlocking {
        var version = "261215"
        var installs = 0
        val target = listOf(CapabilityRequirement("wine", "261228"))
        val workflow = AdditionalCapabilityWorkflow(this,
            inspect = { CapabilityAvailability(version, it.minVersion) },
            install = { requirement, _ -> installs++; version = requirement.minVersion })
        assertFalse(workflow.checkAndRequest(target, standalone = true))
        assertEquals(CapabilityInstallPhase.CONFIRMATION, workflow.snapshot.value.phase)
        assertEquals(0, installs)
        workflow.confirm(workflow.snapshot.value.request)
        finished(workflow)
        assertEquals(CapabilityInstallPhase.CURRENT, workflow.snapshot.value.phase)
        workflow.dismiss(workflow.snapshot.value.request)
        assertTrue(workflow.checkAndRequest(target, standalone = true))
        assertEquals(CapabilityInstallPhase.CURRENT, workflow.snapshot.value.phase)
        assertEquals(1, installs)
    }
}
