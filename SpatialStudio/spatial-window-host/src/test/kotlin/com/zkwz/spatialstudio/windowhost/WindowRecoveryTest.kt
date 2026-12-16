package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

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
        r.parkFullWindows(setOf(id))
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
        r.parkFullWindows(checked)
        assertEquals(setOf(id, files, settings), r.windows.value.filterValues { it.parkedInFull }.keys)
        r.resumeFullWindows()
        r.parkFullWindows(families.values.flatten().toSet())
        assertEquals(setOf(settings), r.windows.value.filterValues { it.parkedInFull }.keys)
    }

    @Test fun parkedWindowsReceiveGuestEventsButDoNotCaptureNewSharedApps() {
        val r = registry()
        r.parkFullWindows(emptySet())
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
