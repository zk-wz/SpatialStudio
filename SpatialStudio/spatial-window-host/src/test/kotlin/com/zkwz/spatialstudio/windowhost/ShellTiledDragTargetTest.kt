package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellTiledDragTargetTest {
    private val a = WindowId("drag-a")
    private val b = WindowId("drag-b")
    private val c = WindowId("drag-c")
    private val tiling = ShellTilingLayout()

    private fun planFor(vararg columns: ShellColumn): ShellDesktopPlan {
        val ids = columns.map { it.slot.id }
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

    private fun drop(plan: ShellDesktopPlan, dragged: WindowId, arc: Double, y: Double,
        previous: ShellDestination? = null) =
        plan.topology.rows.single().let { row ->
            ShellTiledDragTarget.resolve(plan, dragged, row.id, arc - row.focusU, y, previous)
        }

    @Test fun centralPreviewFollowsTheLargestBodyCoverageAcrossTheWholeReadingWindow() {
        val plan = planFor(desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b)))
        val row = plan.topology.rows.single()
        val center = arcOf(plan, a)
        val fromRight = ShellDestination.Workspace(row.id, index = 1, centerOnDrop = true)
        val fromLeft = ShellDestination.Workspace(row.id, index = 0, centerOnDrop = true)
        val rightSlot = ShellDestination.Workspace(row.id, index = 1)
        val leftSlot = ShellDestination.Workspace(row.id, index = 0)
        for (y in listOf(-.35, 0.0, .35)) {
            assertEquals(rightSlot, drop(plan, b, center + .7, y))
            assertEquals(fromRight, drop(plan, b, center + .45, y, rightSlot))
            assertEquals(fromRight, drop(plan, b, center, y, fromRight))
            assertEquals(fromLeft, drop(plan, b, center - .35, y, fromRight))
            assertEquals(fromLeft, drop(plan, b, center - .5, y, fromLeft))
            assertEquals(leftSlot, drop(plan, b, center - .7, y, fromLeft))
            assertEquals(leftSlot, drop(plan, b, center - 1.5, y, leftSlot))

            assertEquals(fromLeft, drop(plan, b, center - .45, y, leftSlot))
            assertEquals(fromRight, drop(plan, b, center + .35, y, fromLeft))
            assertEquals(rightSlot, drop(plan, b, center + .7, y, fromRight))
            assertNull(drop(plan, b, center, .9, leftSlot))
        }
    }

    @Test fun aTrackHitInTheGapInsertsBetweenTheTwoRemainingWindowsFromEitherEnd() {
        val plan = planFor(desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)))
        val row = plan.topology.rows.single()
        val track = ShellTiledRowTarget.Existing(row.id)
        val tracks = shellTiledDragTracks(plan)
        val viewport = ShellCurvedViewport(plan.preferences)
        for ((dragged, left, right) in listOf(Triple(a, b, c), Triple(c, a, b))) {
            val between = (arcOf(plan, left) + arcOf(plan, right)) / 2
            val point = viewport.trackPoint(between - row.focusU, 0.0, 0.0, tracks.getValue(track)).position
            val hit = checkNotNull(viewport.closestTrack(point, tracks, track))
            assertEquals(track, hit.workspace)
            assertEquals(ShellDestination.Workspace(row.id, 1), ShellTiledDragTarget.resolve(plan, dragged, hit, null))
        }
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
        fun at(row: ShellDesktopRow,u: Double): ShellDestination? {
            val hit=viewport.closestTrack(viewport.trackPoint(u,0.0,0.0,tracks.getValue(row.id)).position,tracks)!!
            return ShellTiledDragTarget.resolve(plan,a,hit.workspace,hit.relativeU,hit.localY,null)
        }
        assertEquals(ShellDestination.Workspace(upper.id,0),at(upper,-.64-.75))
        assertEquals(ShellDestination.Workspace(lower.id,1),at(lower,.32+.75))
    }

    @Test fun anExistingEmptyRowReceivesASeparateColumnWithoutAColumnGeometry() {
        val empty = desktopRow(1)
        val occupied = desktopRow(2,desktopColumn(2,desktopSlot(a)))
        val source = ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,activeRow=empty.id,selected=a)
            .withTopology(rows=listOf(empty,occupied))
        val plan = (tiling.plan(ShellLayoutInput(source,source,0,mapOf(a to desktopFact(a)),
            ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success).plan
        assertEquals(ShellDestination.Workspace(empty.id,0),ShellTiledDragTarget.resolve(plan,a,empty.id,0.0,0.0,null))
    }

    @Test fun theContainerResolverRetainsTheExistingOuterEdgeReceiveMargin() {
        val plan = planFor(desktopColumn(1,desktopSlot(a)),desktopColumn(2,desktopSlot(b)))
        val target = arcOf(plan,b) + .05
        val y = ShellTrackLayout.HEIGHT_M/2+.05
        assertEquals(drop(plan,a,target,y),ShellTiledDragTarget.resolve(plan,a,plan.topology.activeRow!!,target,y,null))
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
            assertEquals(ShellDestination.WorkspaceEdge(row,above),ShellTiledDragTarget.resolve(plan,a,hit,null))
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
        val hit=viewport.closestTrack(viewport.trackPoint(-.7,0.0,0.0,tracks.getValue(key)).position,tracks)!!
        assertEquals(key,hit.workspace)
        assertEquals(ShellDestination.Workspace(upper.id,0),ShellTiledDragTarget.resolve(plan,a,hit,null))

        val rightCenter = ShellDestination.Workspace(upper.id, 1, centerOnDrop = true)
        val leftCenter = ShellDestination.Workspace(upper.id, 0, centerOnDrop = true)
        assertEquals(rightCenter, ShellTiledDragTarget.resolve(plan, a, upper.id, .12, 0.0, leftCenter))
        assertEquals(rightCenter, ShellTiledDragTarget.resolve(plan, a, upper.id, -.01, 0.0, rightCenter))
        assertEquals(leftCenter, ShellTiledDragTarget.resolve(plan, a, upper.id, -.12, 0.0, rightCenter))
    }

}
