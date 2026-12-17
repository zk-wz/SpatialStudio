package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellComponentsTest {
    private val owner = ShellTargetId.Window(WindowId("component-window"))
    private class Bound(val owner: ShellTargetId = ShellTargetId.Window(WindowId("component-window"))) {
        var exposure = ShellComponentExposure.INTERACTIVE
        var binds = 0
        var last: ShellComponentExposure? = null
        fun bind(value: ShellComponentExposure) { binds++; last = value; exposure = value }
    }
    private fun context(role: ShellComponentRole, visible: Boolean = true, ready: Boolean = true,
        selected: Boolean = false, modal: Boolean = false, captured: Boolean = false,
        handleReady: Boolean = ready, frameReady: Boolean = ready) =
        ShellComponentContext(role, ready, visible, selected, modal, captured,
            handleReady = handleReady, frameReady = frameReady)

    @Test fun registrationAppliesAnInitialNoneBindingInsteadOfLeavingResourcesAlive() {
        val components = ShellComponents()
        val bound = Bound()
        val lease = components.register(ShellComponentSpec("free-corner", owner, ShellComponentKind.MEMBER_RESIZE,
            { context(ShellComponentRole.MANAGED_REGION) }, bound::bind))
        assertEquals(1, bound.binds)
        assertEquals(ShellComponentExposure.NONE, bound.last)
        assertEquals(ShellComponentExposure.NONE, components.exposure("free-corner"))
        lease.close()
        assertEquals(ShellComponentExposure.NONE, bound.last)
        components.close()
    }

    @Test fun managedMemberAlwaysExposesItsFrameAndTitleHandle() {
        val state = context(ShellComponentRole.MANAGED_MEMBER)
        assertEquals(ShellComponentExposure.DISCOVERY, ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, state))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.FREE_TOOLBAR, state))
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, state))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.REGION_NAVIGATION, state))
    }

    @Test fun windowActionsExistForFreeAndManagedWindowsButNotRegionsOrCards() {
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.FREE_WINDOW)))
        // A managed member keeps its own back, minimize, detach and close actions on the shared bottom bar.
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.MANAGED_MEMBER)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.MANAGED_REGION)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.RACK_PREVIEW)))
    }

    @Test fun managedMembersAlwaysExposeControlsWithoutSelectionAndKeepReadinessAndCaptureGates() {
        for(selected in listOf(false,true)) {
            val member=context(ShellComponentRole.MANAGED_MEMBER,selected=selected)
            for(kind in listOf(ShellComponentKind.MEMBER_RESIZE)) {
                assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(kind,member))
                assertEquals(ShellComponentExposure.VISUAL_ONLY,ShellComponents.resolve(kind,member.copy(frameReady=false)))
                assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(kind,member.copy(modal=true)))
                assertEquals(ShellComponentExposure.VISUAL_ONLY,ShellComponents.resolve(kind,member.copy(managementBlocked=true)))
                assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(kind,member.copy(frameReady=false,captured=true)))
            }
        }
        assertEquals(ShellComponentExposure.NONE,ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,
            context(ShellComponentRole.MANAGED_REGION)))
    }

    @Test fun emptyRegionNeverAcceptsInput() {
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_EMPTY,
                context(ShellComponentRole.MANAGED_REGION, ready = false, handleReady = true)))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_EMPTY,
                context(ShellComponentRole.MANAGED_REGION, ready = true, handleReady = false)))
    }

    @Test fun modalAllowsTheOwnersFrameAndKeepsBusinessInputScopedToTheRequiredPanel() {
        val notReady = context(ShellComponentRole.FREE_WINDOW, ready = false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, notReady))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, notReady))
        val modal = context(ShellComponentRole.MANAGED_MEMBER, modal = true, selected = true)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, modal))
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.REQUIRED_PANEL, modal))
        // A modal keeps only the ready visible body's family selection, never business input.
        for(role in listOf(ShellComponentRole.FREE_WINDOW,ShellComponentRole.MANAGED_MEMBER)) {
            val body=modal.copy(role=role,selected=false)
            assertEquals(ShellComponentExposure.INTERACTIVE,ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,body))
            assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,body))
            assertEquals(ShellComponentExposure.FOCUS_ONLY,ShellComponents.resolve(ShellComponentKind.BODY,body))
            assertEquals(ShellComponentExposure.VISUAL_ONLY,ShellComponents.resolve(ShellComponentKind.BODY,body.copy(ready=false)))
            assertEquals(ShellComponentExposure.NONE,ShellComponents.resolve(ShellComponentKind.BODY,body.copy(visible=false)))
        }
        assertEquals(ShellComponentExposure.NONE,ShellComponents.resolve(ShellComponentKind.BODY,
            modal.copy(role=ShellComponentRole.RACK_PREVIEW)))
    }

    @Test fun hiddenMemberRetiresEveryLeaseAndVisibilityTogglesOnlyExposure() {
        val components = ShellComponents()
        val bound = Bound()
        var visible = true
        val lease = components.register(ShellComponentSpec("member-corner", owner, ShellComponentKind.MEMBER_RESIZE,
            { context(ShellComponentRole.FREE_WINDOW, visible = visible) }, bound::bind))
        assertEquals(ShellComponentExposure.DISCOVERY, bound.exposure)
        visible = false
        components.tick()
        assertEquals(ShellComponentExposure.NONE, bound.exposure)
        visible = true
        components.tick()
        assertEquals(ShellComponentExposure.DISCOVERY, bound.exposure)
        lease.close()
        assertEquals(ShellComponentExposure.NONE, bound.exposure)
        components.close()
    }

    @Test fun retiringAControlRevokesCaptureBeforeTheNextSiblingAndBetweenFrames() {
        val components = ShellComponents()
        val sample = components.WindowSample()
        var visible = true
        var captured = true
        fun current() = sample.read { context(ShellComponentRole.FREE_WINDOW,ready=false,captured=captured) }
        components.register(ShellComponentSpec("handle", owner, ShellComponentKind.WINDOW_HANDLE,
            { current().copy(visible=visible) }) { if (it == ShellComponentExposure.NONE) captured = false })
        components.register(ShellComponentSpec("corner", owner, ShellComponentKind.MEMBER_RESIZE, ::current) {})
        assertEquals(ShellComponentExposure.DISCOVERY, components.exposure("corner"))
        visible = false
        components.tick()
        assertEquals(ShellComponentExposure.VISUAL_ONLY, components.exposure("corner"))
        captured = true
        assertTrue(current().captured)
        components.tick()
        assertEquals(ShellComponentExposure.DISCOVERY, components.exposure("corner"))
        components.close()
    }

    @Test fun capturedResizeKeepsTheRealCornerAndHandleLeaseWhileTheBufferIsNotReady() {
        val resizing = context(ShellComponentRole.FREE_WINDOW, ready = false, captured = true)
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, resizing))
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, resizing))
        // Capture never widens readiness for the body or unrelated chrome.
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.BODY, resizing))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.FREE_TOOLBAR, resizing))
    }

    @Test fun uncapturedNotReadyWindowGetsNoInputLease() {
        val loading = context(ShellComponentRole.FREE_WINDOW, ready = false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, loading))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, loading))
    }

    @Test fun modalStillBlocksAnAttachedToolsFrameEvenWithCapture() {
        val modal = context(ShellComponentRole.FREE_WINDOW, ready = false, captured = true, modal = true).copy(ownerFrame=false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, modal))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, modal))
    }

    @Test fun managedMemberBodyAcceptsInputWhileItsTitleHandleHasNoRealFrame() {
        val bodyOnly = context(ShellComponentRole.MANAGED_MEMBER, ready = true, handleReady = false)
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.BODY, bodyOnly))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, bodyOnly))
        val framed = bodyOnly.copy(handleReady = true)
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, framed))
    }

    @Test fun managedHandleStaysInteractiveWhileItsBodyResizeIsStillPreparing() {
        val pendingBody = context(ShellComponentRole.MANAGED_MEMBER, ready = false,
            frameReady = true, handleReady = true)
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, pendingBody))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.BODY, pendingBody))
        val noTitleFrame = pendingBody.copy(handleReady = false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, noTitleFrame))
    }

    @Test fun heldManagedHandleKeepsItsLeaseWhileItsTitleFrameIsReplaced() {
        val held = context(ShellComponentRole.MANAGED_MEMBER, ready = true, handleReady = false, captured = true)
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, held))
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, held.copy(modal = true)))
    }

    @Test fun failedBodyReplacementDoesNotDisableTheCommittedFreeFrameOrCertifyBodyInput() {
        val failed=context(ShellComponentRole.FREE_WINDOW,ready=false,handleReady=true).copy(frameReady=true)
        assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,failed))
        assertEquals(ShellComponentExposure.INTERACTIVE,ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,failed))
        assertEquals(ShellComponentExposure.INTERACTIVE,ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS,failed))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,ShellComponents.resolve(ShellComponentKind.BODY,failed))
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,failed.copy(modal=true)))
        // A managed member's handle is certified by its own title frame, not by the failed body.
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,failed.copy(role=ShellComponentRole.MANAGED_MEMBER)))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,
                failed.copy(role=ShellComponentRole.MANAGED_MEMBER,handleReady=false)))
    }

    @Test fun previewRoleExposesOnlyAPreviewBinding() {
        val preview = context(ShellComponentRole.RACK_PREVIEW)
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.PREVIEW, preview))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.BODY, preview))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, preview))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.PREVIEW, context(ShellComponentRole.RACK_PREVIEW, ready = false)))
    }
}
