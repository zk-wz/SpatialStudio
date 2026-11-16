package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTiledDragTargetTest {
    private val a = WindowId("drag-a")
    private val b = WindowId("drag-b")
    private val c = WindowId("drag-c")
    private val tiling = ShellTilingLayout()

    private fun planFor(vararg columns: ShellColumn): ShellDesktopPlan {
        val ids = columns.flatMap { column -> column.members.map { it.id } }
        val facts = ids.associateWith { desktopFact(it) }
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED)
            .withTopology(rows = listOf(ShellDesktopRow(ShellWorkspaceId(1), columns.toList())))
            .copy(activeRow = ShellWorkspaceId(1))
        val result = ShellTilingLayout().plan(ShellLayoutInput(snapshot, snapshot, 0, facts,
            ShellPose(Vector3.ZERO), DesktopPreferences()))
        return (result as ShellPlanResult.Success).plan
    }

    private fun rowGeometry(plan: ShellDesktopPlan): ShellTiledRowGeometry {
        val row = plan.topology.rows.single()
        return checkNotNull(plan.tiledGeometry).rows.getValue(row.id)
    }

    private fun arcOf(plan: ShellDesktopPlan, id: WindowId): Double {
        val geometry = rowGeometry(plan)
        return geometry.arcs[geometry.positions.getValue(id)]
    }

    /** Body centre in row-local coordinates: the seam reference, not the envelope centre. */
    private fun bodyCenter(plan: ShellDesktopPlan, id: WindowId): Double {
        val geometry = rowGeometry(plan)
        val position = geometry.positions.getValue(id)
        return geometry.rects[position].y - geometry.bodyOffsets[position].y
    }

    private fun halfWidth(plan: ShellDesktopPlan, id: WindowId): Double {
        val geometry = rowGeometry(plan)
        return geometry.rects[geometry.positions.getValue(id)].width / 2
    }

    private fun drop(plan: ShellDesktopPlan, dragged: WindowId, arc: Double, y: Double,
        previous: ShellTiledDrop? = null, canStack: Boolean = true) =
        ShellTiledDragTarget.destination(plan.topology.rows.single(), plan, dragged, arc, y,
            previous) { canStack }

    @Test fun aFullHeightPairStillOffersACombinationOnApproach() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 22)),
            desktopColumn(2, desktopSlot(b, height = 22)),
        )
        val facts = listOf(desktopFact(a), desktopFact(b))
        val canStack = tiling.stackHeights(facts) != null
        assertTrue("a full-height pair still fits after re-sharing", canStack)
        val target = arcOf(plan, b)
        val above = bodyCenter(plan, b) + .06
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 0),
            drop(plan, a, target - .05, above, canStack = canStack))
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 1),
            drop(plan, a, target - .05, bodyCenter(plan, b) - .06, canStack = canStack))
        assertNull(drop(plan, a, target - .05, above, canStack = false))
    }

    @Test fun aShortTravelPastTheCentreAlreadyExchangesSingleColumns() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val target = arcOf(plan, b)
        val width = halfWidth(plan, b) * 2
        // One tenth of the target width past its centre is enough; the old quarter was too deep.
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)),
            drop(plan, a, target + width * .11, bodyCenter(plan, b)))
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(1)),
            drop(plan, b, arcOf(plan, a) - width * .11, bodyCenter(plan, a)))
        // Just past the centre is still the combine zone, not a random exchange.
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 1),
            drop(plan, a, target + width * .07, bodyCenter(plan, b) - .06))
        // The hysteresis keeps an existing exchange until the hand returns well inside.
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)),
            drop(plan, a, target + width * .09, bodyCenter(plan, b),
                previous = ShellTiledDrop.Swap(ShellColumnId(2))))
    }

    @Test fun theCombineZoneNeverSilentlyBecomesAnExchange() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val target = arcOf(plan, b)
        // Inside the combine zone with a target that cannot stack: no target at all, not a swap.
        assertNull(drop(plan, a, target - .05, bodyCenter(plan, b) + .06, canStack = false))
        // The exchange zone still works for the same pair.
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)),
            drop(plan, a, target + halfWidth(plan, b) * 2 * .3, bodyCenter(plan, b), canStack = false))
    }

    @Test fun threeColumnsExchangeFirstAndLastDirectly() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)),
        )
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(3)),
            drop(plan, a, arcOf(plan, c) + halfWidth(plan, c) * 2 * .3, bodyCenter(plan, c)))
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(1)),
            drop(plan, c, arcOf(plan, a) - halfWidth(plan, a) * 2 * .3, bodyCenter(plan, a)))
        // A wide middle column does not lock the candidate while the hand passes over it.
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(3)),
            drop(plan, a, arcOf(plan, c) + halfWidth(plan, c) * 2 * .3, bodyCenter(plan, c),
                previous = ShellTiledDrop.Stack(ShellColumnId(2), 0)))
    }

    @Test fun theVerticalDeadZoneHoldsThePreviousSeam() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val target = arcOf(plan, b)
        val center = bodyCenter(plan, b)
        // First contact exactly on the centre has not chosen above or below yet.
        assertNull(drop(plan, a, target - .05, center))
        // An existing seam is held instead of flipping.
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 0),
            drop(plan, a, target - .05, center, ShellTiledDrop.Stack(ShellColumnId(2), 0)))
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 1),
            drop(plan, a, target - .05, center, ShellTiledDrop.Stack(ShellColumnId(2), 1)))
    }

    @Test fun outwardDragHasNoTargetAndNeverChangesTheFlatY() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        assertNull(drop(plan, a, arcOf(plan, a) - .8, bodyCenter(plan, a)))
        assertNull(drop(plan, b, arcOf(plan, b) + .8, bodyCenter(plan, b)))
        // Outside the row band there is no target even above a column.
        assertNull(drop(plan, a, arcOf(plan, b), bodyCenter(plan, b) + 2.0))
    }

    @Test fun aCombinationHidesOnlyTheTargetColumnAndGhostsBothSides() {
        val source = planFor(
            desktopColumn(1, desktopSlot(a, height = 22)),
            desktopColumn(2, desktopSlot(b, height = 22), width = 28),
            desktopColumn(3, desktopSlot(c, height = 22)),
        )
        // The candidate really shrinks b, so its old picture cannot represent the result.
        val candidate = planFor(
            desktopColumn(2, desktopSlot(b, height = 10), desktopSlot(a, height = 10), width = 28),
            desktopColumn(3, desktopSlot(c, height = 22)),
        )
        val stack = shellDropFeedback(source, candidate, a, ShellTiledDrop.Stack(ShellColumnId(2), 1))
        assertEquals(setOf(a, b), stack.ghosts)
        assertEquals(setOf(b), stack.hidden)
        val swap = shellDropFeedback(source, candidate, a, ShellTiledDrop.Swap(ShellColumnId(2)))
        assertEquals(setOf(a), swap.ghosts)
        assertTrue(swap.hidden.isEmpty())
    }

    @Test fun aReorderOrSplitNeverHidesAnUnchangedBody() {
        val source = planFor(
            desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28),
            desktopColumn(2, desktopSlot(c, height = 22), width = 28),
        )
        val reorder = shellDropFeedback(source, source, a, ShellTiledDrop.Reorder(1))
        assertEquals(setOf(a), reorder.ghosts)
        assertTrue(reorder.hidden.isEmpty())
        // A split keeps both bodies readable: only the dragged landing slot is a ghost.
        val split = shellDropFeedback(source, source, a, ShellTiledDrop.Split(ShellColumnId(2)))
        assertEquals(setOf(a, b), split.ghosts)
        assertTrue(split.hidden.isEmpty())
    }

    @Test fun aStackedMemberReordersInsideItsOwnColumn() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28),
            desktopColumn(2, desktopSlot(c, height = 22), width = 28),
        )
        val sourceArc = arcOf(plan, a)
        // Crossing the other member's centre swaps the two slots.
        assertEquals(ShellTiledDrop.Reorder(1), drop(plan, a, sourceArc, bodyCenter(plan, b) - .06))
        assertEquals(ShellTiledDrop.Reorder(0), drop(plan, b, sourceArc, bodyCenter(plan, a) + .06))
        // Moving the upper member further up is already its position: no target at all.
        assertNull(drop(plan, a, sourceArc, bodyCenter(plan, b) + .06))
        // The dead zone keeps an existing seam instead of flipping.
        assertEquals(ShellTiledDrop.Reorder(1),
            drop(plan, a, sourceArc, bodyCenter(plan, b), ShellTiledDrop.Reorder(1)))
    }

    @Test fun aStackedMemberSplitsOutAtTheRowEdge() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28),
        )
        val sourceArc = arcOf(plan, a)
        val half = halfWidth(plan, a)
        // The outer seam of the only column pulls the member into its own column.
        assertEquals(ShellTiledDrop.Split(null),
            drop(plan, a, sourceArc + half + .04, bodyCenter(plan, a)))
        assertEquals(ShellTiledDrop.Split(ShellColumnId(1)),
            drop(plan, a, sourceArc - half - .04, bodyCenter(plan, a)))
        // Inside the envelope it is still a reorder, never a split.
        assertEquals(ShellTiledDrop.Reorder(1),
            drop(plan, a, sourceArc, bodyCenter(plan, b) - .06))
    }

    @Test fun eitherStackedMemberCanJumpPastEitherOuterEdgeAndKeepTheSplitWhileMovingOut() {
        val plan=planFor(desktopColumn(1,desktopSlot(a,height=10),desktopSlot(b,height=10),width=28))
        val arc=arcOf(plan,a)
        val half=halfWidth(plan,a)
        for(member in listOf(a,b))for(direction in listOf(-1,1)) {
            val y=bodyCenter(plan,member)
            val expected=ShellTiledDrop.Split(if(direction<0)ShellColumnId(1) else null)
            // Every sample can arrive without ever having visited the old narrow split seam.
            for(distance in listOf(.04,.20,.6,2.0,5.0)) {
                assertEquals(expected,drop(plan,member,arc+direction*(half+distance),y))
                assertEquals(expected,drop(plan,member,arc+direction*(half+distance),y,expected))
            }
            assertEquals(expected,drop(plan,member,arc+direction*(half-.01),y,expected))
            assertNull("returning to the original member releases the outer split",
                drop(plan,member,arc+direction*(half-.04),y,expected))
        }
        assertNull(drop(plan,a,Double.NaN,bodyCenter(plan,a)))
        assertNull(drop(plan,a,arc-half-2.0,ShellTrackLayout.HEIGHT_M/2+.11))
    }

    @Test fun theSeamBetweenTwoColumnsSplitsBeforeTheRightColumn() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28),
            desktopColumn(2, desktopSlot(c, height = 22), width = 28),
        )
        assertEquals(ShellTiledDrop.Split(ShellColumnId(2)),
            drop(plan, a, arcOf(plan, c) - halfWidth(plan, c) - .06, bodyCenter(plan, a)))
    }

    @Test fun theVerticalBandFollowsTheRowNotTheShortMember() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 10)),
            desktopColumn(2, desktopSlot(b, height = 22), width = 28),
        )
        // A 10-cell member is short, but the gesture may still reach the whole workspace band.
        assertEquals(ShellTiledDrop.Stack(ShellColumnId(2), 1),
            drop(plan, a, arcOf(plan, b) - .05, -.4))
        assertNull(drop(plan, a, arcOf(plan, b) - .05, -.7))
    }
    @Test fun spatialTrackHitsResolveBothNeighbouringRowsWithTheirOwnHorizontalFocus() {
        val upper = desktopRow(1,desktopColumn(1,desktopSlot(b)),focusU=.64)
        val sourceRow = desktopRow(2,desktopColumn(2,desktopSlot(a)))
        val lower = desktopRow(3,desktopColumn(3,desktopSlot(c)),focusU=-.32)
        val source = ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,activeRow=sourceRow.id,selected=a)
            .withTopology(rows=listOf(upper,sourceRow,lower))
        val plan = (tiling.plan(ShellLayoutInput(source,source,0,
            listOf(a,b,c).associateWith { desktopFact(it) },ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success).plan
        val tracks = plan.tiledGeometry!!.tracks
        val viewport=ShellCurvedViewport(DesktopPreferences())
        fun at(row: ShellDesktopRow,u: Double): ShellTiledDrop? {
            val hit=viewport.closestTrack(viewport.trackPoint(u,0.0,0.0,tracks.getValue(row.id)).position,tracks)!!
            return ShellTiledDragTarget.resolve(plan,a,hit.workspace,hit.relativeU,hit.localY,null) {false}
        }
        assertEquals(ShellTiledDrop.Transfer(upper.id,0),at(upper,-.64-.1))
        assertEquals(ShellTiledDrop.Transfer(lower.id,1),at(lower,.32+.1))
    }

    @Test fun anExistingEmptyRowReceivesASeparateColumnWithoutAColumnGeometry() {
        val empty = desktopRow(1)
        val occupied = desktopRow(2,desktopColumn(2,desktopSlot(a)))
        val source = ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,activeRow=empty.id,selected=a)
            .withTopology(rows=listOf(empty,occupied))
        val plan = (tiling.plan(ShellLayoutInput(source,source,0,mapOf(a to desktopFact(a)),
            ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success).plan
        assertEquals(ShellTiledDrop.Transfer(empty.id,0),ShellTiledDragTarget.resolve(plan,a,empty.id,0.0,0.0,null) { false })
    }

    @Test fun theContainerResolverRetainsTheExistingOuterEdgeReceiveMargin() {
        val plan = planFor(desktopColumn(1,desktopSlot(a)),desktopColumn(2,desktopSlot(b)))
        val target = arcOf(plan,b) + halfWidth(plan,b)*.3
        val y = ShellTrackLayout.HEIGHT_M/2+.05
        assertEquals(drop(plan,a,target,y),ShellTiledDragTarget.resolve(plan,a,plan.topology.activeRow!!,target,y,null) { true })
    }

    @Test fun aSingleRowHasActualReceiveTracksAboveAndBelowWithoutCommittingThem() {
        val plan=planFor(desktopColumn(1,desktopSlot(a),width=28))
        val source=plan.topology
        val tracks=shellTiledDragTracks(plan)
        val row=source.rows.single().id
        assertEquals(3,tracks.size)
        val viewport=ShellCurvedViewport(plan.preferences)
        for(above in listOf(true,false)) {
            val target=ShellTiledRowTarget.NewRow(row,above)
            val track=tracks.getValue(target)
            val point=viewport.trackPoint(0.0,0.0,0.0,track).position
            val hit=viewport.closestTrack(point,tracks,ShellTiledRowTarget.Existing(row))!!
            assertEquals(target,hit.workspace)
            assertEquals(ShellTiledDrop.NewRow(row,above),ShellTiledDragTarget.resolve(plan,a,hit,null) {false})
            assertEquals(1,source.rows.size)
        }
        val current=viewport.closestTrack(Vector3.ZERO,tracks)!!
        assertEquals(ShellTiledRowTarget.Existing(row),current.workspace)
    }

    @Test fun expandedReceiversStillChooseAnExistingRowInsteadOfCreatingAnOverlappingRow() {
        val upper=desktopRow(1,desktopColumn(1,desktopSlot(b),width=28))
        val lower=desktopRow(2,desktopColumn(2,desktopSlot(a),width=28))
        val state=tiledTopology(upper,lower,active=lower.id,selected=a)
        val plan=(tiling.plan(ShellLayoutInput(state,state,0,listOf(a,b).associateWith {desktopFact(it)},
            ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success).plan
        val tracks=shellTiledDragTracks(plan)
        val viewport=ShellCurvedViewport(plan.preferences)
        val key=ShellTiledRowTarget.Existing(upper.id)
        val hit=viewport.closestTrack(viewport.trackPoint(-.1,0.0,0.0,tracks.getValue(key)).position,tracks)!!
        assertEquals(key,hit.workspace)
        assertEquals(ShellTiledDrop.Transfer(upper.id,0),ShellTiledDragTarget.resolve(plan,a,hit,null) {false})
    }

    @Test fun twoSingleWindowsUseNearSideForOneStepCentreForStackingAndFarSideForSwap() {
        val plan=planFor(desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
        for((source,receiver) in listOf(b to a,a to b)) {
            val center=arcOf(plan,receiver)
            val y=bodyCenter(plan,receiver)
            val sign=if(center>=arcOf(plan,source))1.0 else -1.0
            val id=(plan.topology.membership.getValue(receiver) as ShellMembership.Tiled).column
            assertEquals(ShellTiledDrop.Step(id),drop(plan,source,center-sign*.25,y))
            assertEquals(ShellTiledDrop.Stack(id,0),drop(plan,source,center,y+.06))
            assertEquals(ShellTiledDrop.Stack(id,1),drop(plan,source,center,y-.06))
            assertEquals(ShellTiledDrop.Swap(id),drop(plan,source,center+sign*.25,y))
            assertEquals(ShellTiledDrop.Step(id),drop(plan,source,center-sign*.25,y,canStack=false))
            assertNull(drop(plan,source,center,y+.06,canStack=false))
            assertEquals(ShellTiledDrop.Step(id),drop(plan,source,center-sign*.09,y,
                previous=ShellTiledDrop.Step(id)))
            assertEquals(ShellTiledDrop.Stack(id,0),drop(plan,source,center-sign*.11,y+.06,
                previous=ShellTiledDrop.Stack(id,0)))
        }
        val feedback=shellDropFeedback(plan,plan,b,ShellTiledDrop.Step(ShellColumnId(1)))
        assertEquals(setOf(b),feedback.ghosts)
        assertTrue(feedback.hidden.isEmpty())
    }

}
