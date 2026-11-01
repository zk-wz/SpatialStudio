package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InitialRuntimePackagesTest {
    private fun completed(code: Int? = 0, signal: Int? = null) =
        LaunchOutcome.Completed(SessionCtlMessage.Exit(7, "fixture", 1, code, signal))

    @Test fun installedDependenciesAreNotExplicitDowngradeTargets() = runBlocking {
        val checked = mutableListOf<String>()
        val missing = missingInitialRuntimePackages(listOf("systemd-libs", "vulkan-tools")) { name ->
            checked += name
            completed(if (name == "vulkan-tools") 127 else 0)
        }
        assertEquals(listOf("systemd-libs", "vulkan-tools"), checked)
        assertEquals(listOf("vulkan-tools"), missing)
    }

    @Test fun allInstalledDependenciesRequireNoExplicitTargets() = runBlocking {
        assertEquals(emptyList<String>(), missingInitialRuntimePackages(listOf("systemd-libs")) { completed() })
    }

    @Test fun failedOrUnknownQueryCannotPublishAnInstallSelection() = runBlocking {
        for (failure in listOf(completed(1), completed(null), completed(0, 9),
                LaunchOutcome.NotRunning, LaunchOutcome.TimedOut(LaunchId("timeout")),
                LaunchOutcome.SessionClosed(LaunchId("closed")))) {
            var queries = 0
            val missing = missingInitialRuntimePackages(listOf("one", "two")) {
                queries++
                failure
            }
            assertNull(missing)
            assertEquals(1, queries)
        }
    }
}
