package com.zkwz.spatialstudio.windowhost

import android.app.Application
import android.content.SharedPreferences
import com.zkwz.spatialstudio.runtime.api.SessionId
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WindowRecoveryTest {
    private val id = WindowId("window")
    private fun registry(source: WindowContentSource = WindowContentSource.LINUX) = WindowContainerRegistry().apply {
        onOpenRequested(id, source, "linux", "tag", "main")
        updateAppId(id, "editor")
        updatePeerPid(id, 42)
        updateTitle(id, "Document")
        onContainerOpened(id)
    }

    @Test fun spaceRoundTripChangesOnlyPresentationAndIgnoresRetiredSurface() {
        val r = registry()
        r.onGuestMapped(id, 0)
        r.setContentReady(id, 0, 0, true)
        val original = r.windows.value.getValue(id)
        var closes = 0
        r.onClosed = { closes++ }
        repeat(2) { old ->
            r.advancePresentation(id)
            r.setContentReady(id, old, 0, true)
            assertFalse(r.ownsEndpoint(id, old, 0))
            val current = r.windows.value.getValue(id)
            assertEquals(original.copy(tag = "tag/generation-" + (old + 1), generation = old + 1,
                contentReady = false), current)
            r.setContentReady(id, old + 1, 0, true)
        }
        assertEquals(0, closes)
        r.onContainerClosed(id)
        assertEquals(1, closes)
    }

    @Test fun sharedHidesStageToolsAndDoesNotResurrectClosedDocuments() {
        val r = registry()
        val settings = WindowId("settings")
        r.onOpenRequested(settings, WindowContentSource.HOST_SETTINGS, "settings", "settings", "main")
        r.onContainerOpened(settings)
        val original = r.windows.value.getValue(settings)
        val closed = mutableListOf<WindowId>()
        r.onClosed = { closed.add(it) }
        r.prepareSharedPresentations(setOf(id))
        assertFalse(r.windows.value.getValue(id).parkedInFull)
        assertTrue(r.windows.value.getValue(settings).parkedInFull)
        r.onContainerClosed(id)
        r.resumeFullWindows()
        assertEquals(mapOf(settings to original.copy(visibility = 0)), r.windows.value)
        assertEquals(listOf(id), closed)
    }

    @Test fun exitSeparatesIdenticallyNamedWindowsAndKeepsOwnedDialogsTogether() {
        val r = registry()
        fun add(name: String, source: WindowContentSource, parent: String = "main"): WindowId {
            val key = WindowId(name)
            r.onOpenRequested(key, source, name, name, parent)
            r.onContainerOpened(key)
            return key
        }
        val other = add("second", WindowContentSource.LINUX)
        r.updateAppId(other, "editor")
        val dialog = add("dialog", WindowContentSource.LINUX, other.raw)
        val nested = add("nested", WindowContentSource.LINUX, dialog.raw)
        val files = add("files", WindowContentSource.HOST_FILES)
        val settings = add("settings", WindowContentSource.HOST_SETTINGS)
        r.updateTitle(id, "Document")
        r.updateTitle(other, "Document")
        val families = sharedWindowFamilies(r.windows.value)
        assertEquals(setOf(id, other, files), families.keys)
        assertEquals(listOf(id), families.getValue(id))
        val checked = families.getValue(other).toSet()
        assertEquals(setOf(other, dialog, nested), checked)
        r.prepareSharedPresentations(checked)
        assertEquals(setOf(id, files, settings), r.windows.value.filterValues { it.parkedInFull }.keys)
        r.resumeFullWindows()
        r.prepareSharedPresentations(families.values.flatten().toSet())
        assertEquals(setOf(settings), r.windows.value.filterValues { it.parkedInFull }.keys)
    }

    @Test fun sharedReturnRetiresOnlyTheSelectedOpenFamilyAndRejectsLateFrames() {
        val registry = registry()
        val child = WindowId("dialog")
        val parked = WindowId("elsewhere")
        val opening = WindowId("opening")
        for (key in listOf(child, parked, opening)) {
            registry.onOpenRequested(key, WindowContentSource.LINUX, "linux", key.raw,
                if (key == child) id.raw else "main")
            if (key != opening) registry.onContainerOpened(key)
        }
        val family = setOf(id, child)
        for (key in family) {
            registry.onGuestMapped(key, 0)
            registry.setContentReady(key, 0, 0, true)
        }
        registry.prepareSharedPresentations(family + opening)
        for (key in family) {
            registry.setContentReady(key, 0, 0, true)
            val restored = registry.windows.value.getValue(key)
            assertEquals(1, restored.generation)
            assertFalse(restored.contentReady)
            assertTrue(restored.guestMapped)
        }
        val windows = registry.windows.value
        assertEquals(id.raw, windows.getValue(child).parentId)
        assertEquals(0, windows.getValue(opening).generation)
        assertEquals(0, windows.getValue(parked).generation)
        assertTrue(windows.getValue(parked).parkedInFull)
    }

    @Test fun parkedWindowsReceiveGuestEventsButDoNotCaptureNewSharedApps() {
        val r = registry()
        r.prepareSharedPresentations(emptySet())
        val child = WindowId("dialog")
        val other = WindowId("new")
        r.onOpenRequested(child, WindowContentSource.LINUX, "linux", "child", id.raw)
        r.onOpenRequested(other, WindowContentSource.HOST_FILES, "files", "other", "main")
        r.updateTitle(id, "Changed")
        assertTrue(r.windows.value.getValue(child).parkedInFull)
        assertFalse(r.windows.value.getValue(other).parkedInFull)
        r.onContainerClosed(child)
        r.resumeFullWindows()
        assertFalse(child in r.windows.value)
        assertFalse(r.windows.value.getValue(id).parkedInFull)
        assertEquals("Changed", r.windows.value.getValue(id).title)
    }

    @get:Rule val files = TemporaryFolder()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun withHost(registry: WindowContainerRegistry, test: suspend (SpatialWindowHost) -> Unit) = runTest {
        val application = object : Application() {
            override fun getApplicationContext() = this
            override fun getFilesDir() = files.root
            override fun getNoBackupFilesDir() = files.root
            override fun getSharedPreferences(name: String, mode: Int) = Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences::class.java),
            ) { _, _, args -> if (args[0] == "mode") "CANOPY" else args[1] } as SharedPreferences
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            test(SpatialWindowHost(application, registry, SessionId("session")))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun deferredGuestCloseAcknowledgesMissingEndpointButRetirementDoesNotCloseRemount() =
        withHost(registry()) { host ->
            val acknowledgements = mutableListOf<WindowId>()
            val windows = host.registry
            windows.onClosed = { acknowledgements.add(it) }
            val deferred = WindowId("deferred")
            host.finishGuestWindow(deferred) { acknowledgements.add(it) }
            assertEquals(listOf(deferred), acknowledgements)

            windows.prepareSharedPresentations(emptySet())
            assertTrue(host.retireLinuxWindow(id, 1))
            windows.onOpenRequested(id, WindowContentSource.LINUX, "linux", "remounted", PARENT_ID_MAIN,
                presentationRevision = 2)
            windows.onContainerOpened(id)
            assertFalse(host.retireLinuxWindow(id, 1))
            host.onLinuxContainerDestroyed(id, 0, 0)
            assertEquals(listOf(deferred), acknowledgements)
            assertTrue(windows.ownsEndpoint(id, 0, 2))
            windows.prepareSharedPresentations(emptySet())
            host.finishGuestWindow(id) { fail("registered endpoints acknowledge through the registry") }
            assertEquals(listOf(deferred, id), acknowledgements)
        }

    @Test fun attachFailureIsLocalToTheEndpointAndCannotCertifyRecovery() = withHost(registry()) { host ->
        val windows = host.registry
        windows.onGuestMapped(id, 0)
        val next = windows.beginRecovery(id, 0)!!
        host.onLinuxSurfaceReady(id, next.generation, 0, 800, 600)
        assertTrue(windows.windows.value.getValue(id).recovering)
        host.onLinuxSurfaceAttachFailed(id, 0, 0)
        host.onLinuxSurfaceAttachFailed(id, next.generation, 1)
        assertFalse(windows.windows.value.getValue(id).surfaceAttachFailed)
        host.onLinuxSurfaceAttachFailed(id, next.generation, 0)
        val failed = windows.windows.value.getValue(id)
        assertTrue(failed.surfaceAttachFailed && failed.recovering && failed.guestMapped)
        assertFalse(failed.contentReady)
        assertFalse(host.onLinuxFrameSubmitted(id, next.generation, 0, 0, 0, 800, 600, 0, 0, 800, 600))
        host.onLinuxSurfacePreparing(id, next.generation, 0)
        assertFalse(windows.windows.value.getValue(id).surfaceAttachFailed)
        // No presenter or Activity has actually accepted this swap.
        assertFalse(host.onLinuxFrameSubmitted(id, next.generation, 0, 0, 0, 800, 600, 0, 0, 800, 600))
        assertTrue(windows.windows.value.getValue(id).recovering)
        windows.advancePresentation(id)
        windows.setContentReady(id, next.generation + 1, 0, true)
        host.onLinuxSurfaceAttachFailed(id, next.generation, 0)
        assertTrue(windows.windows.value.getValue(id).contentReady)
    }

    @Test fun canReturnToSharedAfterStageRestoreFailsWithoutPresenter() = withHost(WindowContainerRegistry()) { host ->
        val workspace = host.workspace
        var exitPromptRequested = false
        val stage = Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(ImmersiveWindowPresenter::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args[0]
                "requestExit" -> { exitPromptRequested = true; null }
                else -> error("Unexpected stage call: ${method.name}")
            }
        } as ImmersiveWindowPresenter
        workspace.bind(stage).use {
            assertTrue(workspace.switchSpace(WorkspaceMode.IMMERSIVE, {}, {
                workspace.markReady(stage)
                true
            }, emptySet()))
            host.registry.onOpenRequested(id, WindowContentSource.LINUX, "linux", "tag", PARENT_ID_MAIN)
            host.registry.onContainerOpened(id)
            workspace.requestExit()
            assertTrue(exitPromptRequested)
            assertEquals(WorkspaceMode.IMMERSIVE, workspace.state.value.mode)
        }
        assertTrue(workspace.reportRestoreFailure())
        assertFalse(host.registry.windows.value.getValue(id).parkedInFull)
        workspace.requestExit()
        assertEquals(WorkspaceMode.SHARED, workspace.state.value.mode)
        assertFalse(workspace.state.value.error)
        assertTrue(host.registry.windows.value.getValue(id).parkedInFull)
    }

    @Test fun unmappedParkedWindowDoesNotBlockAnotherCanopyOnReentry() = withHost(registry()) { host ->
        val r = host.registry
        val other = WindowId("other")
        r.onOpenRequested(other, WindowContentSource.LINUX, "linux", "other", PARENT_ID_MAIN)
        r.onContainerOpened(other)
        val desktop = host.workspace.desktop
        val initial = desktop.state.value
        val members = listOf(
            ShellCanopyLayout.member(id, desktopFact(id)),
            ShellCanopyLayout.member(other, desktopFact(other), ShellCanopyWorkspace.SECOND),
        )
        assertTrue(desktop.commit(initial.revision, initial.withTopology(canopy = members)))
        r.prepareSharedPresentations(emptySet())
        assertTrue(host.retireLinuxWindow(other, 1))
        host.commitSharedRetirement()

        val state = desktop.state.value
        val prefs = DesktopPreferences().forMode(state.mode)
        val result = ShellCanopyLayout().plan(ShellLayoutInput(state, state, host.workspace.metadata.revision,
            r.windows.value.keys.associateWith { desktopFact(it) }, prefs.centralReference(1.6f), prefs,
            allowResize = false, reuseGeometry = false))
        if (result !is ShellPlanResult.Success) error("Canopy restoration failed: $result")
        assertTrue(result.plan.windows.getValue(id).interactive)
    }

    @Test fun retiredLayoutSurvivesRemapButNotTerminalGuestClose() = withHost(registry()) { host ->
        val windows = host.registry
        val metadata = host.workspace.metadata
        val key = ShellMetadata.windowOptions
        val options = ShellWindowOptions(pinned = true)
        assertTrue(metadata.commit(metadata.revision, listOf(WindowMetadataMutation.Put(id, key, options))))

        windows.prepareSharedPresentations(emptySet())
        assertTrue(host.retireLinuxWindow(id, 1))
        windows.onOpenRequested(id, WindowContentSource.LINUX, "linux", "remapped", PARENT_ID_MAIN,
            presentationRevision = 2)
        windows.onContainerOpened(id)
        host.onLinuxContainerDestroyed(id, 0, 0)
        assertEquals(options, metadata.get(id, key))

        windows.prepareSharedPresentations(emptySet())
        assertTrue(host.retireLinuxWindow(id, 3))
        assertEquals(options, metadata.get(id, key))
        host.closeWindow(id)
        assertNull(metadata.get(id, key))
        val revision = metadata.revision
        host.closeWindow(id)
        assertEquals(revision, metadata.revision)
    }

    @Test fun lostEndpointPreservesIdentityAndIgnoresOldCallbacks() {
        val r = registry()
        val next = r.beginRecovery(id, 0)!!
        assertEquals(1, next.generation)
        assertEquals(42, next.peerPid)
        assertEquals("Document", next.title)
        assertEquals("editor", next.appId)
        assertNotEquals("tag", next.tag)
        assertNull(r.beginRecovery(id, 0))
        assertNull(r.beginRecovery(id, 1)) // no retry while this attempt is pending
        r.onContainerOpened(id, 0)
        assertEquals(WindowState.OPENING, r.windows.value.getValue(id).state)
        assertFalse(r.onRecoveredSurface(id, 0))
        assertTrue(r.onRecoveredSurface(id, 1))
        assertFalse(r.onRecoveredSurface(id, 1))
        // A later deliberate user close is a new intent, not an automatic retry.
        assertEquals(2, r.beginRecovery(id, 1)!!.generation)
    }

    @Test fun guestOrForceCloseWinsAgainstPendingRecoveryAndLateSurface() {
        val r = registry()
        r.beginRecovery(id, 0)
        r.onCloseRequested(id)
        assertFalse(r.onRecoveredSurface(id, 1))
        assertNull(r.beginRecovery(id, 1))
        var closes = 0
        r.onClosed = { closes++ }
        r.onContainerClosed(id)
        r.onContainerClosed(id)
        assertEquals(1, closes)
        assertNull(r.beginRecovery(id, 1))
        r.onContainerOpened(id, 1)
        assertTrue(r.windows.value.isEmpty())
    }

    @Test fun hostMediaNeverUsesLinuxRecovery() {
        assertNull(registry(WindowContentSource.HOST_MEDIA).beginRecovery(id, 0))
    }

    @Test fun explicitRetryAdvancesGenerationWithoutDestroyingWaitingDocument() {
        val r = registry()
        r.beginRecovery(id, 0)
        assertNull(r.beginRecovery(id, 1))
        val retry = r.beginRecovery(id, 1, explicitRetry = true)!!
        assertEquals(2, retry.generation)
        assertEquals(42, retry.peerPid)
        assertFalse(r.onRecoveredSurface(id, 1))
        assertTrue(r.onRecoveredSurface(id, 2))
        r.onCloseRequested(id)
        assertNull(r.beginRecovery(id, 2, explicitRetry = true))
    }
}
