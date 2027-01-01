package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.content.tools.AdditionalCapabilityWorkflow
import com.zkwz.spatialstudio.content.tools.CapabilityAvailability
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class WineUpdateTest {
    private class Source : WineUpdateSource {
        override var targetVersion = "270101"
        var calls = 0
        var offline = false
        override fun refresh(): Boolean {
            calls++
            if (offline) throw IOException("offline")
            return true
        }
    }

    @Test fun manualCooldownAndOpeningIntervalSurviveRestart() = runBlocking {
        var now = 100_000L
        var next = 0L
        val source = Source().apply { offline = true }
        val workflow = AdditionalCapabilityWorkflow(this, inspect = { error("offline") },
            install = { _, _ -> error("no consent") })
        fun create() = WineUpdate(this, source, workflow, next, { next = it }, { now })
        val update = create()
        update.checkIfDue()
        withTimeout(2_000) { update.state.first { it.stage == WineUpdateStage.IDLE } }
        now += 29_999
        create().request()
        assertEquals(1, source.calls)
        now++
        val manual = create()
        manual.request()
        withTimeout(2_000) { manual.state.first { it.stage == WineUpdateStage.FAILED } }
        manual.dismissFailure()
        assertEquals(2, source.calls)
        now += 3_599_999
        create().checkIfDue()
        assertEquals(2, source.calls)
        now++
        val reopened = create()
        reopened.checkIfDue()
        withTimeout(2_000) { reopened.state.first { it.stage == WineUpdateStage.IDLE } }
        assertEquals(3, source.calls)
    }

    @Test fun firstInstallUsesActiveManifestAndRequiresConsentEvenDuringUpdateCooldown() = runBlocking {
        val source = Source().apply { offline = true }
        var current: String? = null
        var installs = 0
        val workflow = AdditionalCapabilityWorkflow(this,
            inspect = { CapabilityAvailability(current, it.minVersion) },
            install = { requirement, _ -> current = requirement.minVersion; installs++ })
        val updates = WineUpdate(this, source, workflow, 30_000, { error("install changed update cooldown") }, { 1L })
        suspend fun prompt() = withTimeout(2_000) {
            updates.requestInstall()
            workflow.snapshot.first { it.phase == CapabilityInstallPhase.CONFIRMATION }
        }
        val first = prompt()
        assertEquals(true, first.standalone)
        assertEquals(source.targetVersion, first.wineTarget)
        assertEquals(mapOf("wine" to null), first.currentVersions)
        workflow.dismiss(first.request)
        val second = prompt()
        workflow.confirm(first.request)
        assertEquals(second, workflow.snapshot.value)
        assertEquals(0, installs)
        workflow.confirm(second.request)
        workflow.confirm(second.request)
        val done = withTimeout(2_000) { workflow.snapshot.first { it.phase == CapabilityInstallPhase.CURRENT } }
        assertEquals(mapOf("wine" to null), done.currentVersions)
        assertEquals(source.targetVersion, current)
        assertEquals(1, installs)
        assertEquals(0, source.calls)
    }

    @Test fun checkingWhileWaitingForConsentDoesNotChangeTheApprovedPatch() = runBlocking {
        var now = 100_000L
        val source = Source()
        var selected = ""
        var current = "261229-1"
        var installs = 0
        val workflow = AdditionalCapabilityWorkflow(this, selectWine = { selected = source.targetVersion },
            inspect = { CapabilityAvailability(current, selected) },
            install = { _, _ -> current = selected; installs++ })
        val updates = WineUpdate(this, source, workflow, 0, {}, { now })
        updates.checkIfDue()
        val offer = withTimeout(2_000) { updates.state.first { it.stage == WineUpdateStage.OFFER } }
        assertEquals(CapabilityInstallPhase.IDLE, workflow.snapshot.value.phase)
        updates.presentOnHome(offer)
        val confirmation = withTimeout(2_000) { workflow.snapshot.first { it.phase == CapabilityInstallPhase.CONFIRMATION } }
        assertEquals("270101", confirmation.requirements.single().minVersion)
        source.targetVersion = "270102"
        now += 3_600_000
        updates.checkIfDue()
        withTimeout(2_000) { updates.state.first { it.stage == WineUpdateStage.OFFER } }
        assertEquals(0, installs)
        workflow.confirm(confirmation.request)
        withTimeout(2_000) { workflow.snapshot.first { it.phase == CapabilityInstallPhase.CURRENT } }
        assertEquals("270101", current)
        assertEquals(1, installs)
    }
}
