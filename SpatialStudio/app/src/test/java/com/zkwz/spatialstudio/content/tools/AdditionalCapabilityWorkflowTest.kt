package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class AdditionalCapabilityWorkflowTest {
    private val wine = listOf(CapabilityRequirement("wine", "261111"))

    @Test fun installsOnlyAfterConsentAndRequiresAnotherAppAction() = runBlocking {
        var available = false
        var installs = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val workflow = AdditionalCapabilityWorkflow(this, ready = { available }, install = { _, _ ->
            installs++; entered.complete(Unit); release.await(); available = true
        })
        assertFalse(workflow.checkAndRequest(wine))
        assertEquals(CapabilityInstallPhase.CONFIRMATION, workflow.snapshot.value.phase)
        assertEquals(0, installs)
        val request = workflow.snapshot.value.request
        workflow.confirm(request + 1)
        assertEquals(0, installs)
        workflow.confirm(request)
        workflow.confirm(request)
        withTimeout(2000) { entered.await() }
        assertEquals(1, installs)
        assertFalse(workflow.checkAndRequest(wine))
        workflow.dismiss(request)
        assertEquals(CapabilityInstallPhase.INSTALLING, workflow.snapshot.value.phase)
        release.complete(Unit)
        withTimeout(2000) { while (workflow.snapshot.value.phase != CapabilityInstallPhase.IDLE) delay(1) }
        assertEquals(1, installs)
        assertTrue(workflow.checkAndRequest(wine))
        assertEquals(1, installs)
    }

    @Test fun cancelDoesNotInstallAndFailureDoesNotReportReady() = runBlocking {
        var attempts = 0
        val workflow = AdditionalCapabilityWorkflow(this, ready = { false }, install = { _, _ -> attempts++; error("fixture") })
        assertFalse(workflow.checkAndRequest(wine))
        val cancelled = workflow.snapshot.value.request
        workflow.dismiss(cancelled)
        workflow.confirm(cancelled)
        assertEquals(0, attempts)
        assertFalse(workflow.checkAndRequest(wine))
        workflow.confirm(workflow.snapshot.value.request)
        withTimeout(2000) { while (workflow.snapshot.value.phase == CapabilityInstallPhase.INSTALLING) delay(1) }
        assertEquals(CapabilityInstallPhase.FAILED, workflow.snapshot.value.phase)
        assertFalse(workflow.checkAndRequest(wine))
        assertEquals(1, attempts)
    }
}
