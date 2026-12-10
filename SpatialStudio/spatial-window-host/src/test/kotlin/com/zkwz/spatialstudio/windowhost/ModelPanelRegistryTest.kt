package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ModelPanelRegistryTest {
    private val owner=WindowId("test-owner")
    private fun entry(key: String,modal: Boolean=false,parent: Any?=null,dismiss: (() -> Unit)?=null,outside: Boolean=false)=
        ModelPanelEntry(key,owner,ModelPanelAnchor.CENTER,modal,.4f,dismiss,{},parentKey=parent,dismissOnOutside=outside)

    @Test fun exitingModalStopsBlockingButRemainsUntilTheExitFinishes() {
        val registry=ModelPanelRegistry();val panel=entry("dialog",modal=true)
        registry.publish(panel);registry.tick(0);registry.tick(180_000_000)
        assertTrue(registry.modal(owner));assertEquals(1f,panel.alpha,0f)
        registry.retire(panel);assertFalse(registry.modal(owner));assertTrue(registry.entries.containsKey("dialog"))
        registry.tick(180_000_000);registry.tick(300_000_000)
        assertFalse(registry.entries.containsKey("dialog"))
    }
    @Test fun reopeningTheSameKeyCannotBeRemovedByAnOldExit() {
        val registry=ModelPanelRegistry();val old=entry("menu")
        registry.publish(old);registry.tick(0);registry.tick(180_000_000);registry.retire(old)
        val current=entry("menu");registry.publish(current);registry.retire(old)
        registry.tick(300_000_000);registry.tick(600_000_000)
        assertSame(current,registry.entries["menu"]);assertFalse(current.retiring)
    }

    @Test fun immediateScreenshotReopenReusesTheAttachmentAndLeavesTheOldPopupRetired() {
        val registry = ModelPanelRegistry()
        val screenshot = entry("screenshot", modal = true)
        val save = entry("save", modal = true, parent = screenshot.key)
        registry.publish(screenshot)
        registry.publish(save)

        registry.retire(screenshot)
        assertFalse(registry.modal(owner))
        registry.publish(screenshot)
        registry.tick(0)
        registry.tick(200_000_000)

        assertTrue(registry.modal(owner))
        assertSame(screenshot, registry.entries[screenshot.key])
        assertNull(registry.entries[save.key])
        assertFalse(registry.blocked(screenshot))
    }
    @Test fun clickingNestedPopupDoesNotDismissItsAncestor() {
        val registry=ModelPanelRegistry();var dismissals=0
        registry.publish(entry("parent",dismiss={dismissals++},outside=true))
        registry.publish(entry("child",parent="parent"))
        assertFalse(registry.dismissOutside(owner,"child"));assertEquals(0,dismissals)
        assertTrue(registry.dismissOutside(owner,null));assertEquals(1,dismissals)
    }
    @Test fun retiringAParentAlsoRetiresItsPopupChildren() {
        val registry=ModelPanelRegistry();val parent=entry("parent");val child=entry("child",parent="parent")
        registry.publish(parent);registry.publish(child);registry.retire(parent)
        assertTrue(child.retiring)
        registry.tick(0);registry.tick(120_000_000)
        assertTrue(registry.entries.isEmpty())
    }
    @Test fun modalGatesSiblingToolsButAllowsItsOwnNestedPopup() {
        val registry=ModelPanelRegistry();val toolbar=entry("toolbar");val dialog=entry("dialog",modal=true)
        val child=entry("child",parent="dialog")
        registry.publish(toolbar);registry.publish(dialog);registry.publish(child)
        assertTrue(registry.blocked(toolbar));assertFalse(registry.blocked(dialog));assertFalse(registry.blocked(child))
        registry.retire(dialog);assertFalse(registry.blocked(toolbar))
    }

    @Test fun changingPanelPresentationPreservesItsAnimationAndNestedPopup() {
        val registry=ModelPanelRegistry();val parent=entry("parent");val child=entry("child",parent="parent")
        registry.publish(parent);registry.publish(child);registry.tick(0);registry.tick(90_000_000)
        val alpha=parent.alpha;val since=parent.since;val order=parent.order
        registry.configure(parent,parent.presentation.copy(anchor=ModelPanelAnchor.LEFT,widthM=.6f))
        assertSame(parent,registry.entries["parent"]);assertSame(child,registry.entries["child"])
        assertFalse(parent.retiring);assertFalse(child.retiring)
        assertEquals(alpha,parent.alpha,0f);assertEquals(since,parent.since);assertEquals(order,parent.order)
        assertEquals(ModelPanelAnchor.LEFT,parent.anchor)
    }
    @Test fun newlyModalPolicyClearsOwnerFocusOnceWithoutRepublishing() {
        var clears=0
        val registry=ModelPanelRegistry(clearOwnerFocus={clears++});val panel=entry("panel")
        registry.publish(panel)
        val modal=panel.presentation.copy(modal=true)
        registry.configure(panel,modal);registry.configure(panel,modal)
        assertEquals(1,clears);assertTrue(registry.modal(owner));assertSame(panel,registry.entries["panel"])
    }

    @Test fun screenshotBodyRemainsTheInputOwnerWhenToolbarAndSaveAppearAndRetiresPrecisely() {
        val registry=ModelPanelRegistry()
        val screenshot=ModelPanelEntry("screenshot",owner,ModelPanelAnchor.CENTER,true,.4f,null,{},replacesBodyInput=true)
        registry.publish(screenshot)
        registry.publish(entry("toolbar",parent="screenshot"))
        assertSame(screenshot,registry.bodyInput(owner))
        assertFalse(registry.blocked(screenshot))
        val save=entry("save",modal=true,parent="screenshot")
        registry.publish(save)
        assertSame(screenshot,registry.bodyInput(owner))
        assertTrue(registry.blocked(screenshot))
        assertNull(registry.bodyInput(WindowId("another-window")))
        registry.retire(save)
        assertFalse(registry.blocked(screenshot))
        registry.retire(screenshot)
        assertNull(registry.bodyInput(owner))
    }


    @Test fun retainedCandidateHidesWithoutRetirementAndOnlyReappearsAfterItsOwnFrame() {
        val registry=ModelPanelRegistry()
        val panel=entry("candidate")
        registry.publish(panel)
        registry.configure(panel,panel.presentation.copy(retainedVisibility=true))
        val first=panel.visibilityRevision
        assertFalse(panel.presented)
        panel.commitVisibilityFrame(first)
        assertTrue(panel.presented)
        registry.configure(panel,panel.presentation.copy(retainedVisibility=false))
        assertFalse(panel.presented)
        assertSame(panel,registry.entries[panel.key])
        registry.configure(panel,panel.presentation.copy(retainedVisibility=true))
        assertFalse(panel.presented)
        panel.commitVisibilityFrame(first)
        assertFalse(panel.presented)
        panel.commitVisibilityFrame(panel.visibilityRevision)
        assertTrue(panel.presented)
        registry.retire(panel)
        assertFalse(panel.presented)
    }

}
