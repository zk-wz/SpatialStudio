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
        selected: Boolean = false, arranging: Boolean = false, modal: Boolean = false, captured: Boolean = false,
        handleReady: Boolean = ready, frameReady: Boolean = ready) =
        ShellComponentContext(role, ready, visible, selected, arranging, modal, captured,
            handleReady = handleReady, frameReady = frameReady)

    @Test fun registrationAppliesAnInitialNoneBindingInsteadOfLeavingResourcesAlive() {
        val components = ShellComponents()
        val bound = Bound()
        val lease = components.register(ShellComponentSpec("free-edge", owner, ShellComponentKind.FREE_FRAME,
            { context(ShellComponentRole.MANAGED_MEMBER) }, bound::bind))
        assertEquals(1, bound.binds)
        assertEquals(ShellComponentExposure.NONE, bound.last)
        assertEquals(ShellComponentExposure.NONE, components.exposure("free-edge"))
        lease.close()
        assertEquals(ShellComponentExposure.NONE, bound.last)
        components.close()
    }

    @Test fun managedMemberRetiresFreeFrameButKeepsItsTitleHandle() {
        val state = context(ShellComponentRole.MANAGED_MEMBER)
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.FREE_FRAME, state))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.FREE_TOOLBAR, state))
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, state))
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.REGION_NAVIGATION, state))
    }

    @Test fun windowActionsExistForFreeAndManagedWindowsButNotRegionsOrCards() {
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.FREE_WINDOW)))
        // A managed member keeps its own menu, arrange and close actions on the shared bottom bar.
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.MANAGED_MEMBER)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.MANAGED_REGION)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, context(ShellComponentRole.RACK_PREVIEW)))
    }

    @Test fun onlyTheFocusedManagedMemberExposesItsEdgeAndCorners() {
        // A managed corner/edge is an arranging affordance, not a permanent free-window frame.
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, context(ShellComponentRole.MANAGED_MEMBER)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME, context(ShellComponentRole.MANAGED_MEMBER)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, context(ShellComponentRole.MANAGED_REGION)))
        val arranging = context(ShellComponentRole.MANAGED_MEMBER, selected = true, arranging = true)
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, arranging))
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME, arranging))
        // Unfocused members stay quiet even while the region is arranging.
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE, arranging.copy(selected = false)))
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME, arranging.copy(selected = false)))
        // The frame certifies its own committed outer bounds, not the title raster or the body.
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,
                arranging.copy(frameReady = false, handleReady = false)))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME,
                arranging.copy(frameReady = false, handleReady = false)))
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,
                arranging.copy(frameReady = true, handleReady = false)))
        // A held corner keeps its lease while the body prepares a replacement frame.
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.MEMBER_RESIZE,
                context(ShellComponentRole.MANAGED_MEMBER, arranging = true, ready = false,
                    frameReady = false, captured = true)))
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME,
                context(ShellComponentRole.MANAGED_MEMBER, arranging = true, ready = false,
                    frameReady = false, captured = true)))
    }

    @Test fun regionHandleCertifiesItsOwnFrameNotTheNavigationRaster() {
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE,
                context(ShellComponentRole.MANAGED_REGION, ready = false, handleReady = true)))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE,
                context(ShellComponentRole.MANAGED_REGION, ready = true, handleReady = false)))
    }

    @Test fun notReadyAndModalBlockWindowControlsButKeepRequiredBusinessPanelsUsable() {
        val notReady = context(ShellComponentRole.FREE_WINDOW, ready = false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, notReady))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.FREE_FRAME, notReady))
        val modal = context(ShellComponentRole.MANAGED_MEMBER, modal = true, selected = true)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS, modal))
        assertEquals(ShellComponentExposure.INTERACTIVE, ShellComponents.resolve(ShellComponentKind.REQUIRED_PANEL, modal))
    }

    @Test fun hiddenMemberRetiresEveryLeaseAndVisibilityTogglesOnlyExposure() {
        val components = ShellComponents()
        val bound = Bound()
        var visible = true
        val lease = components.register(ShellComponentSpec("member-edge", owner, ShellComponentKind.FREE_FRAME,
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

    @Test fun capturedResizeKeepsTheRealFreeEdgeAndHandleLeaseWhileTheBufferIsNotReady() {
        val resizing = context(ShellComponentRole.FREE_WINDOW, ready = false, captured = true)
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, resizing))
        assertEquals(ShellComponentExposure.DISCOVERY,
            ShellComponents.resolve(ShellComponentKind.FREE_FRAME, resizing))
        // Capture never widens readiness for the body or unrelated chrome.
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.BODY, resizing))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.FREE_TOOLBAR, resizing))
    }

    @Test fun uncapturedNotReadyWindowGetsNoInputLease() {
        val loading = context(ShellComponentRole.FREE_WINDOW, ready = false)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, loading))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.FREE_FRAME, loading))
    }

    @Test fun modalOutranksACapturedNotReadyException() {
        val modal = context(ShellComponentRole.FREE_WINDOW, ready = false, captured = true, modal = true)
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, modal))
        assertEquals(ShellComponentExposure.VISUAL_ONLY, ShellComponents.resolve(ShellComponentKind.FREE_FRAME, modal))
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
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE, held.copy(modal = true)))
    }

    @Test fun failedBodyReplacementDoesNotDisableTheCommittedFreeFrameOrCertifyBodyInput() {
        val failed=context(ShellComponentRole.FREE_WINDOW,ready=false,handleReady=true).copy(frameReady=true)
        assertEquals(ShellComponentExposure.DISCOVERY,ShellComponents.resolve(ShellComponentKind.FREE_FRAME,failed))
        assertEquals(ShellComponentExposure.INTERACTIVE,ShellComponents.resolve(ShellComponentKind.WINDOW_HANDLE,failed))
        assertEquals(ShellComponentExposure.INTERACTIVE,ShellComponents.resolve(ShellComponentKind.WINDOW_ACTIONS,failed))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,ShellComponents.resolve(ShellComponentKind.BODY,failed))
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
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
