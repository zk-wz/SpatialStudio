package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRegionReferenceTest {
    private fun assertVector(expected: Vector3,actual: Vector3) {
        assertEquals(expected.x,actual.x,1e-5f)
        assertEquals(expected.y,actual.y,1e-5f)
        assertEquals(expected.z,actual.z,1e-5f)
    }

    @Test fun translationCarriesTheWorkReferenceWithoutRecenteringOnTheHandle() {
        val reference=ShellPose(Vector3(0f,0f,-1.75f))
        val start=reference.compose(ShellPose(Vector3(0f,-.85f,.02f)))
        val translation=Vector3(.4f,.1f,-.2f)
        val end=start.copy(position=start.position+translation)
        val moved=shellRegionCarriedPose(reference,start,end)
        assertVector(reference.position+translation,moved.position)
        assertVector(end.position,moved.compose(ShellPose(Vector3(0f,-.85f,.02f))).position)
    }

    @Test fun changingTheRegionFacingKeepsMemberOffsetsOrientationsAndScalesTogether() {
        val start=ShellPose(Vector3(.2f,.1f,-2f),EulerAngles(0f,25f,0f).toQuat())
        val local=ShellPose(Vector3(.6f,-.1f,.2f),EulerAngles(3f,18f,-4f).toQuat(),.87f)
        val end=ShellPose(Vector3(-.4f,.2f,-1.6f),EulerAngles(8f,-30f,4f).toQuat())
        val member=shellRegionCarriedPose(start.compose(local),start,end)
        val carriedLocal=end.relative(member)
        assertVector(local.position,carriedLocal.position)
        assertVector(local.rotation.rotateVector(Vector3(0f,0f,1f)),carriedLocal.rotation.rotateVector(Vector3(0f,0f,1f)))
        assertVector(local.rotation.rotateVector(Vector3(0f,1f,0f)),carriedLocal.rotation.rotateVector(Vector3(0f,1f,0f)))
        assertEquals(local.scale,carriedLocal.scale,1e-5f)
    }

    @Test fun distanceBoundUsesTheCurrentViewerAndOneSharedGroupTransform() {
        val viewer=Vector3(20f,1f,3f)
        val inside=viewer+Vector3(.5f,-.2f,-1.2f)
        assertVector(inside,clampShellRegionDistance(inside,viewer))
        val clamped=clampShellRegionDistance(viewer+Vector3(0f,0f,-40f),viewer)
        assertEquals(ModelWindowLimits.MAX_DISTANCE_M,viewer.z-clamped.z,1e-4f)
        val start=ShellPose(viewer+Vector3(0f,0f,-1.75f))
        val end=start.copy(position=clamped)
        val local=ShellPose(Vector3(.4f,.2f,-.15f))
        val member=shellRegionCarriedPose(start.compose(local),start,end)
        assertVector(local.position,end.relative(member).position)
    }

    @Test fun grabRefusesOnlyOperationsThatWouldBreak() {
        // A live text input connection is deliberately absent from this gate: moving the group keeps
        // the same focus, endpoint and composition, so it must not disable the shared handle.
        assertFalse(shellRegionDragBlocked(modal=false,guestDrag=false,resizing=false))
        assertTrue(shellRegionDragBlocked(modal=true,guestDrag=false,resizing=false))
        assertTrue(shellRegionDragBlocked(modal=false,guestDrag=true,resizing=false))
        assertTrue(shellRegionDragBlocked(modal=false,guestDrag=false,resizing=true))
    }

    @Test fun theContainerRootDoesNotFollowViewportOrSelection() {
        val reference=ShellPose(Vector3(.2f,.1f,-1.75f),EulerAngles(4f,12f,0f).toQuat())
        val ids=listOf("left","middle","right").map(::WindowId)
        val rects=listOf(ShellRect(-.9,0.0,.8,.6),ShellRect(0.0,0.0,.8,.6),ShellRect(.9,0.0,.8,.6))
        fun members(poses: List<ShellPose>) = ids.mapIndexed { index, id ->
            ShellPlannedWindow(id,rects[index],ShellContentSize(800,600),poses[index],true)
        }
        val before=members(listOf(
            reference.compose(ShellPose(Vector3(-.9f,0f,0f))),
            reference.compose(ShellPose(Vector3(0f,0f,0f))),
            reference.compose(ShellPose(Vector3(.9f,0f,0f)))))
        // Centering another window changes only the projected poses, never the slot envelopes.
        val after=members(listOf(
            reference.compose(ShellPose(Vector3(-.35f,-.02f,.05f),EulerAngles(0f,8f,0f).toQuat())),
            reference.compose(ShellPose(Vector3(.55f,.01f,.04f),EulerAngles(0f,-9f,0f).toQuat())),
            reference.compose(ShellPose(Vector3(1.45f,0f,.06f),EulerAngles(0f,-14f,0f).toQuat()))))
        val first=shellRegionPlacement(reference,before,.075f,.58f)
        val second=shellRegionPlacement(reference,after,.075f,.58f)
        assertEquals(first,second)
        assertEquals(reference.rotation,first.pose.rotation)
    }

    @Test fun theBarInputChoosesTheVisibleRowBelowTheActiveRow() {
        val active = desktopRow(1, desktopColumn(1, desktopSlot(WindowId("active"))))
        val below = desktopRow(2, desktopColumn(2, desktopSlot(WindowId("below"))))
        val topology = tiledTopology(active, below, active = active.id, selected = WindowId("active"))
        val plan = desktopPlan(0, topology = topology, windows = mapOf(
            WindowId("active") to plannedWindow(WindowId("active"), ShellPose(Vector3.ZERO)),
            WindowId("below") to plannedWindow(WindowId("below"), ShellPose(Vector3(0f, -1f, 0f)))))
        val input = shellRegionPlacementInput(plan)
        assertTrue(input.fold!!.pitch < 0.0)
        assertEquals(listOf(WindowId("below")), input.members.map { it.id })
    }

    @Test fun aVisibleRowBelowMovesTheRootDownOnePitch() {
        val reference = ShellPose(Vector3.ZERO)
        val member = ShellPlannedWindow(WindowId("below"), ShellRect(.56, 0.0, 1.12, .96),
            ShellContentSize(448, 384), null, true)
        val fold = ShellFoldLayout.layout(2, 0, DesktopPreferences().distanceM.toDouble())[1]
        val placement = shellRegionPlacement(reference, listOf(member), .075f, .58f, fold)
        val expected = fold.lowerY + (member.rect.bottom + fold.height / 2) * kotlin.math.cos(fold.pitch)
        assertEquals(expected.toFloat(), placement.pose.position.y, 1e-5f)
        assertEquals(-.16f, placement.handle.y, 1e-5f)
        assertTrue(placement.bar.y < placement.handle.y)
    }

    @Test fun theContainerRootSitsUnderTheFacingWindowEvenWhenTheRowStartsOffCentre() {
        val reference=ShellPose(Vector3.ZERO)
        // A fresh row starts at x=0 and grows right, so a single centred window keeps rect.x=.56.
        val member=ShellPlannedWindow(WindowId("only"),ShellRect(.56,0.0,1.12,.96),
            ShellContentSize(448,384),null,true)
        val placement=shellRegionPlacement(reference,listOf(member),.075f,.58f)
        assertEquals("the root must stay under the window the user faces",0f,placement.handle.x,1e-5f)
        assertEquals("the root is the row bottom",-.48f,placement.pose.position.y,1e-5f)
        assertEquals("the handle keeps a fixed local offset",-.16f,placement.handle.y,1e-5f)
        assertTrue(placement.bar.y<placement.handle.y)
        assertTrue(placement.menu.y<placement.bar.y)
    }
}
