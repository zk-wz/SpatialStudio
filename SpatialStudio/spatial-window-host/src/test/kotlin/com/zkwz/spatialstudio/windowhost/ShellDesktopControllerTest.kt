package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellDesktopControllerTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")

    private class ControllerPort(var factsById: Map<WindowId, ShellWindowFacts>) : ShellTransitionPort {
        var prepared = true
        var committedSizes: Map<WindowId,ShellContentSize> = emptyMap()
        var published: ShellDesktopPlan? = null
        var onPublish: ((ShellDesktopPlan) -> Unit)? = null
        val requested = ArrayList<Pair<WindowId, ShellContentSize>>()
        override fun facts(id: WindowId) = factsById[id]
        override fun ensurePresentation(id: WindowId) = true
        override fun requestSize(id: WindowId, size: ShellContentSize): Boolean { requested += id to size; return true }
        override fun contentPrepared(id: WindowId, size: ShellContentSize) = prepared
        override fun committedPresentationSize(id: WindowId): ShellContentSize? = committedSizes[id]
        override fun contentPreparationPending(id: WindowId, size: ShellContentSize) = false
        override fun presentationFailed(id: WindowId) = false
        override fun publish(plan: ShellDesktopPlan) { published = plan; onPublish?.invoke(plan) }
        override fun moving() = false
        override fun prepareHandoff(plan: ShellDesktopPlan) = true
        override fun repair(source: ShellDesktopPlan, resized: Set<WindowId>, reason: ShellPlanRejection) = Unit
    }

    private class Rig(
        vararg facts: ShellWindowFacts,
        reference: () -> ShellPose? = { ShellPose(Vector3.ZERO) },
        preferences: DesktopPreferences = DesktopPreferences(),
        recallPose: (ShellWindowFacts) -> ShellPose? = { null },
    ) {
        var factsById = facts.associateBy { it.id }
        var factReads = 0
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also { ShellMetadata.register(it) }
        val port = ControllerPort(factsById)
        val transitions = ShellTransitionCoordinator(desktop, metadata, port)
        val controller = ShellDesktopController(desktop, metadata, { factReads++; factsById }, reference,
            { preferences }, transitions, recallPose = recallPose)
    }

    private fun tiled(vararg rows: ShellDesktopRow, active: Long, selected: WindowId): ShellDesktopSnapshot =
        tiledTopology(*rows, active = ShellWorkspaceId(active), selected = selected)

    /** The committed plan the drag feedback compares sizes against. */
    private fun committed(rig: Rig): ShellDesktopPlan {
        val state = rig.desktop.state.value
        val result = ShellTilingLayout().plan(ShellLayoutInput(state, state, 0, rig.factsById,
            ShellPose(Vector3.ZERO), DesktopPreferences()))
        return (result as ShellPlanResult.Success).plan
    }

    @Test fun canopyAndTracksUseTheirOwnSavedDistanceWhileSwitchingModes() {
        val preferences = DesktopPreferences(distanceM = 15f, canopyDistanceM = 5f)
        var reference = preferences.centralReference(1.6f)
        val rig = Rig(reference = { reference }, preferences = preferences)
        val canopy = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY))
            as ShellCommandResult.Preview
        assertEquals(-5f, canopy.plan.reference.position.z, 0f)
        assertEquals(5f, canopy.plan.preferences.distanceM, 0f)
        rig.controller.request(ShellDesktopCommand.Apply(canopy.id))
        repeat(4) { rig.transitions.tick(it.toLong()) }
        reference = canopy.plan.reference
        val tracks = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED))
            as ShellCommandResult.Preview
        assertEquals(-15f, tracks.plan.reference.position.z, 0f)
        assertEquals(15f, tracks.plan.preferences.distanceM, 0f)
    }

    @Test fun canopyUsesTheSharedEmptySelectionAddMoveAndLeaveTransactions() {
        val rig=Rig(desktopFact(a),desktopFact(b))
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val result=rig.controller.request(command) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(result.id)) is ShellCommandResult.Accepted)
            repeat(result.plan.windows.size+2) {rig.transitions.tick(it.toLong())}
            return rig.transitions.applied!!
        }
        val empty=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY))
        assertEquals(ShellDesktopMode.CANOPY,empty.topology.mode)
        assertTrue(empty.windows.isEmpty())
        val added=commit(ShellDesktopCommand.Join(listOf(a,b),ShellDestination.Canopy))
        assertEquals(setOf(a,b),added.topology.membership.keys)
        assertTrue(added.topology.membership.values.all {it==ShellMembership.Canopy})
        val neighbour=added.windows.getValue(b)
        val moved=commit(ShellDesktopCommand.EditCanopyMember(a,-12.0,8.0))
        assertEquals(neighbour,moved.windows.getValue(b))
        assertEquals(-12.0,moved.topology.canopy.first {it.id==a}.x,0.0)
        val remaining=commit(ShellDesktopCommand.Remove(listOf(a,b)))
        assertEquals(ShellDesktopMode.CANOPY,remaining.topology.mode)
        assertTrue(remaining.topology.membership.isEmpty())
        val free=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
        assertTrue(free.topology.canopy.isEmpty())
        assertEquals(ShellDesktopMode.FREEFORM,free.topology.mode)
    }

    @Test fun aCanopyWindowKeepsItsPixelDimensionsWhenMovedOrItsSurfaceCurvatureChanges() {
        val rig=Rig(desktopFact(a))
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+2) {rig.transitions.tick(it.toLong())}
            return rig.transitions.applied!!
        }
        val source=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a)))
        // Real clients can report a natural pixel size that is not an exact multiple of a grid
        // step. A subsequent move must not snap those pixels back to the old integer footprint.
        val initial=source.windows.getValue(a)
        val expected=initial.size.copy(width=initial.size.width-3,height=initial.size.height-5)
        rig.port.committedSizes=mapOf(a to expected)
        rig.factsById=rig.factsById.mapValues {(_,fact) ->fact.copy(sizing=fact.sizing.copy(width=expected.width,height=expected.height))}
        rig.port.factsById=rig.factsById
        rig.port.requested.clear()
        val surface=ShellCanopySurface(source.preferences)
        for((x,y) in listOf(-7 to surface.topRow-10,-7 to surface.bottomRow,
            surface.halfColumns-14 to 3,-surface.halfColumns to 3)) {
            val moved=commit(ShellDesktopCommand.EditCanopyMember(a,x.toDouble(),y.toDouble()))
            assertEquals(expected,moved.windows.getValue(a).size)
            assertEquals(initial.pose!!.scale,moved.windows.getValue(a).pose!!.scale)
            assertTrue(initial.pose!!.position!=moved.windows.getValue(a).pose!!.position)
            assertTrue(rig.port.requested.isEmpty())
        }
        for(degrees in listOf(1f,10f,100f,200f)) {
            val tuned=commit(ShellDesktopCommand.Configure(preferences=DesktopPreferences(canopyVerticalBendDegrees=degrees)))
            assertEquals(expected,tuned.windows.getValue(a).size)
            assertEquals(initial.pose!!.scale,tuned.windows.getValue(a).pose!!.scale)
            assertTrue(rig.port.requested.isEmpty())
        }
    }

    @Test fun canopyJoinPreservesNaturalPixelsAndExplicitResizeIsNotQuantizedToGridCells() {
        val fact=desktopFact(a,width=445,height=317)
        val rig=Rig(fact)
        val joined=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(445,317),joined.plan.windows.getValue(a).size)
        val slot=joined.plan.topology.canopy.single()
        assertEquals(14.0,slot.width,0.0)
        assertTrue(rig.port.requested.isEmpty())
        rig.controller.request(ShellDesktopCommand.Apply(joined.id))
        repeat(3) {rig.transitions.tick(it.toLong())}
        val edit=rig.controller.request(ShellDesktopCommand.EditCanopyMember(a,slot.x,slot.y,ShellContentSize(479,333))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(479,333),edit.plan.windows.getValue(a).size)
        val resized=edit.plan.topology.canopy.single()
        assertEquals(15.0,resized.width,0.0);assertEquals(11.0,resized.height,0.0)
    }

    @Test fun canopyReleaseKeepsThePreviewedLandingCentreRotationAndNaturalPixelSize() {
        val fact=desktopFact(a,width=445,height=317)
        val rig=Rig(fact)
        val entered=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a))) as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(entered.id))
        repeat(3) {rig.transitions.tick(it.toLong())}
        val preview=rig.controller.request(ShellDesktopCommand.EditCanopyMember(a,20.375,9.0)) as ShellCommandResult.Preview
        val landing=preview.plan.windows.getValue(a)
        assertEquals(ShellContentSize(445,317),landing.size)
        assertTrue(landing.pose!!.rotation.rotateVector(Vector3(0f,1f,0f)).z>.05f)
        val accepted=rig.controller.request(ShellDesktopCommand.Apply(preview.id)) as ShellCommandResult.Accepted
        assertEquals(landing,accepted.plan!!.windows.getValue(a))
        repeat(3) {rig.transitions.tick(it.toLong())}
        assertEquals(landing,rig.transitions.applied!!.windows.getValue(a))
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun canopyChainPreviewAndCommitMoveAllNeighboursWithoutAnyPixelResize() {
        val c=WindowId("canopy-chain-c")
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160),desktopFact(c,width=320,height=160))
        val members=listOf(ShellCanopyMember(a,-22.0,0.0,10.0,5.0),ShellCanopyMember(b,-11.0,0.0,10.0,5.0),
            ShellCanopyMember(c,0.0,0.0,10.0,5.0))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        val preview=rig.controller.request(ShellDesktopCommand.EditCanopyMember(c,-8.0,0.0)) as ShellCommandResult.Preview
        assertEquals(listOf(-28.0,-18.0,-8.0),preview.plan.topology.canopy.map {it.x})
        assertEquals(setOf(a,b,c),preview.plan.affected)
        assertTrue(preview.plan.windows.values.all {it.size==ShellContentSize(320,160)})
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        repeat(5) {rig.transitions.tick(it.toLong())}
        assertEquals(preview.plan.topology.canopy,rig.desktop.state.value.canopy)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun blockedCanopyGoalCommitsTheRetainedLegalPreviewOnRelease() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val members=listOf(ShellCanopyMember(a,-38.0,0.0,10.0,5.0),ShellCanopyMember(b,-26.0,0.0,10.0,5.0))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        val legal=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-27.0,0.0)) as ShellCommandResult.Preview
        val blocked=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-29.0,0.0)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT,blocked.reason)
        assertEquals(legal.id,rig.controller.pendingPreview!!.first)
        assertEquals(legal.plan,rig.controller.pendingPreview!!.second)
        assertEquals(members,rig.desktop.state.value.canopy)
        // Normal release commits the preview already shown, even when the latest goal was blocked.
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(legal.id)) is ShellCommandResult.Accepted)
        repeat(4) {rig.transitions.tick(it.toLong())}
        assertNull(rig.controller.pendingPreview)
        assertEquals(legal.plan.topology.canopy,rig.desktop.state.value.canopy)
        assertEquals(-27.0,rig.desktop.state.value.canopy.first {it.id==b}.x,0.0)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun blockedCanopyDragCanResumeALegalPreviewBeforeReleaseWithoutCommittingTheOldOne() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val members=listOf(ShellCanopyMember(a,-38.0,0.0,10.0,5.0),ShellCanopyMember(b,-26.0,0.0,10.0,5.0))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        val first=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-27.0,0.0)) as ShellCommandResult.Preview
        val blocked=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-29.0,0.0)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT,blocked.reason)
        assertEquals(first.id,rig.controller.pendingPreview!!.first)
        assertEquals(members,rig.desktop.state.value.canopy)
        val recovered=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-25.0,0.0)) as ShellCommandResult.Preview
        assertNotEquals(first.id,recovered.id)
        assertEquals(recovered.id,rig.controller.pendingPreview!!.first)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(recovered.id)) is ShellCommandResult.Accepted)
        repeat(4) {rig.transitions.tick(it.toLong())}
        assertEquals(-25.0,rig.desktop.state.value.canopy.first {it.id==b}.x,0.0)
        assertEquals(members.first(),rig.desktop.state.value.canopy.first {it.id==a})
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun canopyPreviewUsesTheReferenceRelationshipInsteadOfTheDragOrigin() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val first=ShellCanopyMember(a,0.0,0.0,10.0,5.0)
        val upper=ShellCanopyMember(b,20.0,10.0,10.0,5.0)
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,
            topology=ShellDesktopTopology(canopy=listOf(first,upper))))
        val sample=ShellCanopyDragSample(mapOf(a to first,b to upper.copy(x=0.0)),mapOf(a to first))
        val preview=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,0.0,3.0,drag=sample)) as ShellCommandResult.Preview
        val moved=preview.plan.topology.canopy.first {it.id==a}
        assertEquals(0.0,moved.x,0.0);assertEquals(-2.0,moved.y,0.0)
        assertTrue(preview.plan.windows.values.all {it.size==ShellContentSize(320,160)})
    }

    @Test fun enteringTiledCentersTheFirstBodyAndConfirmationKeepsThePreviewReference() {
        val initial=ShellPose(Vector3(.6f,.2f,-1.8f),com.pico.spatial.core.math.EulerAngles(0f,35f,0f).toQuat())
        var viewerReference=initial
        val rig=Rig(desktopFact(a),reference={viewerReference})
        val preview=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED,listOf(a)))
            as ShellCommandResult.Preview
        assertEquals(initial,preview.plan.reference)
        val body=preview.plan.windows.getValue(a).pose!!
        assertEquals(0f,initial.relative(body).position.x,1e-5f)
        viewerReference=ShellPose(Vector3(-.5f,0f,-2.2f))
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0)
        assertEquals(initial,rig.transitions.applied!!.reference)
    }

    @Test fun jointSpanResizeCommitsWidthAndHeightInOneTransaction() {
        val rig = Rig(desktopFact(a, width = 480, height = 160), desktopFact(b, width = 480, height = 160))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 8), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.ResizeMemberSpan(a, widthCells = 30, heightCells = 12))
            as ShellCommandResult.Preview
        val column = preview.plan.topology.rows.single().columns.single()
        assertEquals(30, column.members.first().widthCells)
        assertEquals(12, column.members.first { it.id == a }.heightCells)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals("each changed member gets exactly one real request", 1, rig.port.requested.count { it.first == a })
    }

    @Test fun liveBendTuningIsAPurePreviewAndDoesNotRevealTheSelectedSideWindow() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28)), active = 1, selected = b)))
        val source = rig.desktop.state.value
        rig.transitions.adopt(committed(rig))
        val value = DesktopPreferences(verticalBendDegrees = 0f)
        val preview = rig.controller.request(ShellDesktopCommand.Configure(preferences = value))
            as ShellCommandResult.Preview
        assertEquals(value, preview.plan.preferences)
        assertEquals(0.0, preview.plan.topology.rows.single().focusU, 0.0)
        assertEquals(source, rig.desktop.state.value)
        assertTrue(rig.port.requested.isEmpty())
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertEquals(source, rig.desktop.state.value)
    }

    @Test fun draggingEitherCombinedTitlePastEitherRowEdgeShowsAndAppliesTheSplitOutline() {
        for(member in listOf(a,b))for(direction in listOf(-1,1)) {
            val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=576,height=160))
            val row=desktopRow(100,desktopColumn(10,
                desktopSlot(a,height=10,locked=true).copy(widthCells=20,widthLocked=true),
                desktopSlot(b,height=10,locked=true).copy(widthCells=36,widthLocked=true)))
            assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=member)))
            val original=rig.desktop.state.value
            val source=committed(rig);rig.transitions.adopt(source)
            rig.port.committedSizes=source.windows.mapValues {it.value.size}
            val viewport=ShellCurvedViewport(source.preferences)
            val tracks=shellTiledDragTracks(source)
            val receiver=ShellTiledRowTarget.Existing(row.id)
            val start=source.reference.relative(source.windows.getValue(member).pose!!).position
            val data=source.tiledGeometry!!.rows.getValue(row.id)
            val half=data.rects[data.positions.getValue(member)].width/2
            val remaining=if(member==a)b else a
            fun assertOriginalColumnCentred(plan: ShellDesktopPlan) {
                assertEquals(ShellMembership.Tiled(row.id,ShellColumnId(10)),plan.topology.membership[remaining])
                assertEquals(0f,plan.reference.relative(plan.windows.getValue(remaining).pose!!).position.x,1e-5f)
                assertTrue("the dragged member stays on the requested side",
                    direction*plan.reference.relative(plan.windows.getValue(member).pose!!).position.x>0f)
                val geometry=plan.tiledGeometry!!.rows.getValue(row.id)
                assertEquals(geometry.arcs[geometry.positions.getValue(remaining)],
                    plan.topology.rows.single().focusU,1e-8)
            }
            var last: ShellCommandResult.Preview?=null
            for(extra in listOf(.04,.4,2.0)) {
                // Same raw accumulated body displacement used by a title drag, including a jump.
                val point=start+Vector3((direction*(half+extra)).toFloat(),0f,0f)
                val hit=viewport.closestTrack(point,tracks,receiver)!!
                assertEquals(receiver,hit.workspace)
                val drop=ShellTiledDragTarget.resolve(source,member,hit,null) {false} as ShellTiledDrop.Split
                assertEquals(if(direction<0)row.columns.single().id else null,drop.before)
                val preview=rig.controller.request(ShellDesktopCommand.SplitTiledMember(member,drop.before))
                    as ShellCommandResult.Preview
                assertOriginalColumnCentred(preview.plan)
                val columns=preview.plan.topology.rows.single().columns
                assertEquals(member,columns[if(direction<0)0 else 1].members.single().id)
                for(id in listOf(a,b)) {
                    assertEquals(source.windows.getValue(id).size.width,preview.plan.windows.getValue(id).size.width)
                    assertEquals(352,preview.plan.windows.getValue(id).size.height)
                }
                val feedback=shellDropFeedback(source,preview.plan,member,drop)
                assertEquals(setOf(a,b),feedback.ghosts)
                assertEquals(setOf(if(member==a)b else a),feedback.hidden)
                assertTrue(shellDesktopDragGhostSpec(preview.plan,member,400f)!!.outlineOnly)
                assertEquals(original,rig.desktop.state.value)
                assertTrue(rig.port.requested.isEmpty())
                last=preview
            }
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(original,rig.desktop.state.value)
            val command=ShellDesktopCommand.SplitTiledMember(member,if(direction<0)row.columns.single().id else null)
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            val shown=shellDesktopDragGhostSpec(preview.plan,member,400f)!!
            assertEquals(last!!.plan.windows.getValue(member).pose,shown.pose)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            assertOriginalColumnCentred(applied)
            assertEquals(2,applied.topology.rows.single().columns.size)
            assertEquals(shown.pose,shellDesktopDragGhostSpec(applied,member,400f)!!.pose)
            assertEquals(row.id,applied.topology.activeRow)
            for(id in listOf(a,b))assertEquals(1,rig.port.requested.count {it.first==id && it.second.height==352})
        }
    }

    @Test fun resizingOneStackedMemberNeverResizesTheOtherAndCancellationKeepsBothSpans() {
        for(edited in listOf(a,b)) {
            val neighbour=if(edited==a)b else a
            val rig=Rig(desktopFact(edited,width=448,height=160,maxWidth=448),
                desktopFact(neighbour,width=576,height=160,minWidth=576,maxWidth=576))
            val row=desktopRow(100,desktopColumn(10,
                desktopSlot(a,height=10,locked=true).copy(widthCells=if(a==edited)28 else 36,widthLocked=true),
                desktopSlot(b,height=10,locked=true).copy(widthCells=if(b==edited)28 else 36,widthLocked=true)))
            assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=edited)))
            val original=rig.desktop.state.value
            val source=committed(rig);rig.transitions.adopt(source)
            rig.port.committedSizes=source.windows.mapValues {it.value.size}
            val command=ShellDesktopCommand.ResizeMemberSpan(edited,widthCells=20)
            val first=rig.controller.request(command) as ShellCommandResult.Preview
            assertEquals(ShellContentSize(320,160),first.plan.windows.getValue(edited).size)
            assertEquals(source.windows.getValue(neighbour).size,first.plan.windows.getValue(neighbour).size)
            assertEquals(source.windows.getValue(neighbour).pose,first.plan.windows.getValue(neighbour).pose)
            assertTrue(rig.port.requested.isEmpty())
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(original,rig.desktop.state.value)
            val next=rig.controller.request(command) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
            repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertEquals(listOf(edited to ShellContentSize(320,160)),rig.port.requested)
            assertEquals(20,rig.metadata.get(edited,ShellMetadata.tiledLayout)!!.widthCells)
            assertEquals(36,rig.metadata.get(neighbour,ShellMetadata.tiledLayout)!!.widthCells)
        }
    }

    @Test fun mergingAndRestoringOneColumnPreservesDifferentMemberWidthConstraintsAndMemories() {
        val rig=Rig(desktopFact(a,width=320,height=352,maxWidth=320),
            desktopFact(b,width=576,height=352,minWidth=576,maxWidth=576))
        val row=desktopRow(100,desktopColumn(10,desktopSlot(a,height=22),width=20),
            desktopColumn(20,desktopSlot(b,height=22),width=36))
        assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=a)))
        val merge=rig.controller.request(ShellDesktopCommand.StackTiledMember(a,ShellColumnId(20),0))
            as ShellCommandResult.Preview
        assertEquals(listOf(20,36),merge.plan.topology.rows.single().columns.single().members.map {it.widthCells})
        assertEquals(listOf(10,10),merge.plan.topology.rows.single().columns.single().members.map {it.heightCells})
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertTrue(rig.metadata.commit(rig.metadata.revision,listOf(
            WindowMetadataMutation.Put(a,ShellMetadata.tiledLayout,ShellTiledLayoutMemory(200,0,30,0,0,20,10)),
            WindowMetadataMutation.Put(b,ShellMetadata.tiledLayout,ShellTiledLayoutMemory(200,0,30,0,1,36,10)))))
        val focus=focusTopology(desktopTask(1,desktopTaskMember(a),desktopTaskMember(b)),active=ShellTaskId(1),selected=a)
        assertTrue(rig.desktop.commit(rig.desktop.state.value.revision,focus))
        val restored=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED,listOf(a,b)))
            as ShellCommandResult.Preview
        assertEquals(listOf(20,36),restored.plan.topology.rows.single().columns.single().members.map {it.widthCells})
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(restored.id)) is ShellCommandResult.Accepted)
        repeat(restored.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
        val split=rig.controller.request(ShellDesktopCommand.SplitTiledMember(a,null)) as ShellCommandResult.Preview
        assertEquals(320,split.plan.windows.getValue(a).size.width)
        assertEquals(576,split.plan.windows.getValue(b).size.width)
        assertEquals(listOf(36,20),split.plan.topology.rows.single().columns.map {it.members.single().widthCells})
    }

    @Test fun jointSpanResizeRejectsASpanThatBreaksTheRowCapacity() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28)),
            active = 1, selected = a)))
        val result = rig.controller.request(ShellDesktopCommand.ResizeMemberSpan(a, widthCells = 30, heightCells = 20))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellCommandResult.Rejected).reason)
        assertEquals(10, rig.desktop.state.value.rows.single().columns.single().members.first().heightCells)
    }

    @Test fun creatingOneTaskWhileAlreadyFocusedDoesNotBecomeAModeNoOp() {
        val rig=Rig(desktopFact(a,width=320),desktopFact(b,width=320))
        val first=ShellTask(ShellTaskId(1),listOf(ShellTaskMember(a,0.0,0.0)))
        val second=ShellTask(ShellTaskId(2),listOf(ShellTaskMember(b,0.0,0.0)))
        assertTrue(rig.desktop.commit(0,focusTopology(first,second,active=first.id,selected=a)))
        assertEquals(ShellCommandResult.Unchanged,rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS,listOf(a,b))))
        val preview=rig.controller.request(ShellDesktopCommand.CreateTask(listOf(a,b))) as ShellCommandResult.Preview
        assertEquals(setOf(a,b),preview.plan.topology.tasks.single().members.map {it.id}.toSet())
        assertEquals(setOf(a,b),preview.plan.windows.filterValues {it.interactive && it.pose!=null}.keys)
        assertEquals(2,rig.desktop.state.value.tasks.size)
    }

    @Test fun mergingFreeAndManagedSelectionsKeepsTheExplicitDestinationTask() {
        val rig=Rig(desktopFact(a,width=320),desktopFact(b,width=320))
        val task=ShellTask(ShellTaskId(7),listOf(ShellTaskMember(a,0.0,0.0)))
        assertTrue(rig.desktop.commit(0,focusTopology(task,active=task.id,selected=a)))
        val preview=rig.controller.request(ShellDesktopCommand.MergeTask(listOf(a,b),task.id)) as ShellCommandResult.Preview
        assertEquals(task.id,preview.plan.topology.tasks.single().id)
        assertEquals(setOf(a,b),preview.plan.topology.membership.keys)
        assertEquals(setOf(a),rig.desktop.state.value.membership.keys)
        assertEquals(setOf(a,b),preview.plan.windows.filterValues {it.interactive}.keys)
    }

    @Test fun aLegalRealSizeProposalKeepsBothMembersAndTheOriginalFreePreferences() {
        val rig=Rig(desktopFact(a,width=1040,height=600),desktopFact(b,width=1040,height=600))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FOCUS)))
        val preview=rig.controller.request(ShellDesktopCommand.CreateTask(listOf(a,b))) as ShellCommandResult.Preview
        assertEquals(setOf(a,b),preview.plan.topology.tasks.single().members.map {it.id}.toSet())
        for(id in listOf(a,b)) {
            val size=preview.plan.windows.getValue(id).size
            assertTrue(size.width in 200 until 1040)
            assertTrue(size.height in 100..600)
            assertEquals(1f,preview.plan.windows.getValue(id).pose!!.scale)
        }
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0);rig.transitions.tick(1)
        for(id in listOf(a,b)) {
            assertEquals(1040,rig.metadata.get(id,ShellMetadata.freeLayout)?.widthPx)
            assertEquals(600,rig.metadata.get(id,ShellMetadata.freeLayout)?.heightPx)
        }
    }

    @Test fun freeExitExpandsOnlyTheCurrentSetAndKeepsBackgroundMinimized() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val source = tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val result = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM)) as ShellCommandResult.Preview
        val plan = result.plan
        assertEquals(ShellDesktopMode.FREEFORM, plan.topology.mode)
        assertNotNull(plan.windows.getValue(a).pose)
        assertNull(plan.windows.getValue(b).pose)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun enteringManagementKeepsTheOriginalFreeSizePreference() {
        val rig = Rig(desktopFact(a, width = 520, height = 300))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a)))
            as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0)
        val memory = rig.metadata.get(a, ShellMetadata.freeLayout)
        assertEquals(520, memory?.widthPx)
        assertEquals(300, memory?.heightPx)
    }

    @Test fun removingOneMemberStillAppendsItAsFreeInTheSamePlan() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30), desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Remove(listOf(a))) as ShellCommandResult.Preview).plan
        assertEquals(ShellDesktopMode.TILED, plan.topology.mode)
        assertEquals(setOf(b), plan.topology.membership.keys)
        assertNotNull(plan.windows.getValue(a).pose)
        assertNotNull(plan.windows.getValue(b))
        assertEquals(setOf(a, b), rig.desktop.state.value.membership.keys)
    }

    @Test fun movingTheOnlyMemberToANewColumnKeepsTheWorkspace() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), null, 1))) as ShellCommandResult.Preview).plan
        assertEquals(ShellDesktopMode.TILED, plan.topology.mode)
        assertEquals(ShellWorkspaceId(1), plan.topology.rows.single().id)
        assertEquals(setOf(a), plan.topology.membership.keys)
    }

    @Test fun horizontalSwapExchangesTwoSingleMemberColumns() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a), width = 30),
                desktopColumn(2, desktopSlot(b), width = 24)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwapTiledMember(a, ShellColumnId(2)))
            as ShellCommandResult.Preview
        val row = preview.plan.topology.rows.single()
        assertEquals(listOf(ShellColumnId(2), ShellColumnId(1)), row.columns.map { it.id })
        assertEquals(b, row.columns[0].members.single().id)
        assertEquals(a, row.columns[1].members.single().id)
        assertTrue(preview.plan.windows.getValue(a).rect.left > preview.plan.windows.getValue(b).rect.left)
    }

    @Test fun movingAMemberToANewColumnKeepsItsEditedWidthAndHeight() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 12), width = 30)),
            active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), null, 1))) as ShellCommandResult.Preview).plan
        val column = plan.topology.rows.single().columns.single()
        assertEquals(30, column.members.first().widthCells)
        assertEquals(12, column.members.single().heightCells)
    }

    @Test fun movingAMemberIntoAnExistingColumnKeepsItsOwnWidthAndHeight() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a, height = 8), width = 30),
                desktopColumn(2, desktopSlot(b, height = 10), width = 24)),
            active = 1, selected = a)))
        rig.transitions.adopt(committed(rig))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), ShellColumnId(2), 0))) as ShellCommandResult.Preview).plan
        val column = plan.topology.rows.single().columns.single()
        assertEquals(listOf(30,24), column.members.map {it.widthCells})
        assertEquals(listOf(8, 10), column.members.map { it.heightCells })
        assertEquals(0f,plan.reference.relative(plan.windows.getValue(b).pose!!).position.x,1e-5f)
        assertEquals("a structural move must not rotate the row", 0.0,
            plan.topology.rows.single().focusU, 0.0)
        assertNotNull("the dragged member must have a projectable landing ghost",
            shellDesktopDragGhostSpec(plan, a, 400f))
    }

    @Test fun stalePreviewIsRejectedWithoutPublishingItsTopology() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val source = tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM)) as ShellCommandResult.Preview
        rig.desktop.remove(b)
        val applied = rig.controller.request(ShellDesktopCommand.Apply(preview.id)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.STALE_REVISION, applied.reason)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun restoringAFreeWindowPresentsItsSavedPose() {
        val rig = Rig(desktopFact(a, minimized = true))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Restore(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied
        assertNotNull(applied)
        assertNotNull(applied!!.windows.getValue(a).pose)
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
    }

    @Test fun explicitRestoreRecallsBothVisibleAndMinimizedFreeWindows() {
        for (minimized in listOf(false, true)) {
            val fact = desktopFact(a, minimized = minimized)
            val recalled = fact.pose.copy(position = Vector3(0f, 0f, -2f))
            val rig = Rig(fact, recallPose = { recalled })

            val result = rig.controller.request(ShellDesktopCommand.Restore(a)) as ShellCommandResult.Accepted
            val plan = result.plan!!
            assertEquals(a, plan.recalledWindow)
            assertEquals(recalled, plan.windows.getValue(a).pose)
            assertEquals(ShellContentSize(fact.sizing.width, fact.sizing.height), plan.windows.getValue(a).size)
            assertTrue(plan.topology.membership.isEmpty())
        }
    }

    @Test fun showingWithoutRelocationPreservesTheExistingFocusPath() {
        val visible = desktopFact(a)
        val blocked = visible.copy(modal = true)
        val recall: (ShellWindowFacts) -> ShellPose? = { it.pose.copy(position = Vector3(0f, 0f, -2f)) }
        assertEquals(ShellCommandResult.Unchanged, Rig(visible).controller.request(ShellDesktopCommand.Restore(a)))
        assertEquals(ShellCommandResult.Unchanged,
            Rig(visible, recallPose = recall).controller.request(ShellDesktopCommand.Restore(a, recall = false)))
        assertEquals(ShellCommandResult.Unchanged,
            Rig(blocked, recallPose = recall).controller.request(ShellDesktopCommand.Restore(a)))
    }

    @Test fun minimizingAFreeWindowOnlyHidesThatWindow() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Minimize(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertNull(rig.transitions.applied!!.windows.getValue(a).pose)
    }

    @Test fun rotatingOneWorkspaceDoesNotMoveAnother() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            desktopRow(2, desktopColumn(1, desktopSlot(c), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val plan = rig.transitions.applied!!
        val first = plan.topology.rows.first { it.id.raw == 1L }
        val second = plan.topology.rows.first { it.id.raw == 2L }
        assertTrue("the active row focus moved", first.focusU > 0.0)
        assertEquals("the other workspace keeps its focus", 0.0, second.focusU, 0.0)
        val cWindow = plan.windows.getValue(c)
        assertNull("the row below has only a boundary hint", cWindow.pose)
        assertEquals(0f, cWindow.visibility, 0f)
        assertNull(cWindow.edgeFade)
        assertEquals(listOf(-1), shellRowHints(plan).map { it.relativeRow })
    }

    @Test fun anEdgeSwitchCreatesOneEmptyWorkspaceAndReturningRemovesIt() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val out = rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
            as ShellCommandResult.Accepted
        val outPlan = checkNotNull(out.plan)
        assertEquals(2, outPlan.topology.rows.size)
        val empty = outPlan.topology.rows.first()
        assertEquals(empty.id, outPlan.topology.activeRow)
        assertTrue(empty.columns.isEmpty())
        assertEquals(0f, outPlan.windows.getValue(a).visibility, 0f)
        assertNull(outPlan.windows.getValue(a).edgeFade)
        assertNull(outPlan.windows.getValue(a).pose)
        assertEquals(listOf(-1), shellRowHints(outPlan).map { it.relativeRow })
        rig.transitions.tick(0)
        assertEquals(empty.id, rig.desktop.state.value.activeRow)

        val back = rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
            as ShellCommandResult.Accepted
        val backPlan = checkNotNull(back.plan)
        assertEquals(1, backPlan.topology.rows.size)
        assertEquals(row.id, backPlan.topology.activeRow)
        assertEquals(a, backPlan.topology.selected)
        rig.transitions.tick(0)
        assertEquals(row.id, rig.desktop.state.value.activeRow)
    }

    @Test fun switchingBetweenTwoVisibleRowsKeepsCommittedSizes() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val first = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        val second = desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(first, second, active = 1, selected = a)))
        val before = rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
            as ShellCommandResult.Accepted
        val plan = checkNotNull(before.plan)
        assertEquals(second.id, plan.topology.activeRow)
        assertEquals(plan.windows.getValue(a).size, plan.windows.getValue(b).size)
        assertNotNull(plan.windows.getValue(a).pose)
        assertNotNull(plan.windows.getValue(b).pose)
    }

    @Test fun rememberedRowOrderSurvivesTheFocusToTiledSwitch() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.metadata.commit(0, listOf(
            WindowMetadataMutation.Put(a, ShellMetadata.tiledLayout,
                ShellTiledLayoutMemory(10, 2, 1, 0, 0, 28, 10)),
            WindowMetadataMutation.Put(b, ShellMetadata.tiledLayout,
                ShellTiledLayoutMemory(20, 0, 2, 0, 0, 28, 10)))))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a), desktopTaskMember(b)),
            active = ShellTaskId(1), selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b)))
            as ShellCommandResult.Preview
        assertEquals(listOf(ShellWorkspaceId(20), ShellWorkspaceId(10)),
            preview.plan.topology.rows.map { it.id })
        assertEquals(ShellWorkspaceId(10), preview.plan.topology.activeRow)
    }

    @Test fun joiningANewWindowExplicitlyCentersItsNewColumnBeforeAndAfterApply() {
        val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c))
        val row=desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
        assertTrue(rig.desktop.commit(0,tiled(row,active=1,selected=a)))
        rig.transitions.adopt(committed(rig))
        val source=rig.desktop.state.value
        val preview=rig.controller.request(ShellDesktopCommand.Join(listOf(c),
            ShellDestination.Workspace(row.id,index=1))) as ShellCommandResult.Preview
        val geometry=preview.plan.tiledGeometry!!.rows.getValue(row.id)
        assertEquals(geometry.arcs[geometry.positions.getValue(c)],preview.plan.topology.rows.single().focusU,1e-9)
        assertEquals(0f,preview.plan.reference.relative(preview.plan.windows.getValue(c).pose!!).position.x,1e-5f)
        assertEquals(source,rig.desktop.state.value)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
        assertEquals(preview.plan.topology.rows.single().focusU,rig.desktop.state.value.rows.single().focusU,0.0)
    }

    @Test fun joiningANewWorkspaceInsertsBelowTheActiveRow() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val first = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        val second = desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(first, second, active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Join(listOf(c),
            ShellDestination.Workspace(null))) as ShellCommandResult.Preview
        val rows = preview.plan.topology.rows
        assertEquals(listOf(first.id, rows[1].id, second.id), rows.map { it.id })
        assertEquals(rows[1].id, preview.plan.topology.activeRow)
        assertEquals(c, rows[1].columns.single().members.single().id)
    }

    @Test fun joiningAFreeWindowIntoAnEmptyWorkspaceAddsItsFirstColumn() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
        rig.transitions.tick(0)
        val empty = rig.desktop.state.value.activeRow!!
        val joined = rig.controller.request(ShellDesktopCommand.Join(listOf(b),
            ShellDestination.Workspace(empty))) as ShellCommandResult.Preview
        val plan = joined.plan
        val target = plan.topology.rows.first { it.id == empty }
        assertEquals(listOf(b), target.columns.flatMap { column -> column.members.map { it.id } })
        assertEquals(2, plan.topology.rows.size)
        assertEquals(empty, plan.topology.activeRow)
    }

    @Test fun normalSelectionOfAVisibleUpperRowKeepsAllViewportPositions() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val upper = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28))
        val active = desktopRow(2, desktopColumn(3, desktopSlot(c), width = 28))
        assertTrue(rig.desktop.commit(0, tiled(upper, active, active = 2, selected = c)))
        val before = rig.desktop.state.value
        val outcome = rig.controller.request(ShellDesktopCommand.Select(b)) as ShellCommandResult.Accepted
        assertNull("selection submits no pose or size transaction", outcome.plan)
        assertEquals(active.id, rig.desktop.state.value.activeRow)
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame(before.topology, rig.desktop.state.value.topology)
    }

    @Test fun selectingAnotherTiledMemberOnlyChangesSelection() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        val before = rig.desktop.state.value
        val outcome = rig.controller.request(ShellDesktopCommand.Select(b)) as ShellCommandResult.Accepted
        assertNull(outcome.plan)
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame("rotation, order and integer sizes stay unchanged", before.topology, rig.desktop.state.value.topology)
    }

    @Test fun rotationKeepsTheCentralReference() {
        val initial = ShellPose(Vector3(.6f, .2f, -1.8f))
        var viewer = initial
        val rig = Rig(desktopFact(a), desktopFact(b), reference = { viewer })
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        assertEquals(initial, rig.transitions.applied!!.reference)
    }

    @Test fun configureProducesAPreviewWithoutPublishing() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Configure()) as ShellCommandResult.Preview
        assertEquals(ShellDesktopMode.TILED, preview.plan.topology.mode)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun selectingAFreeWindowIsAStateOnlyCommand() {
        val rig = Rig(desktopFact(a))
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Select(a)))
        assertEquals(a, rig.desktop.state.value.selected)
        assertNull(rig.transitions.applied)
    }

    @Test fun focusWindowKeysPublishSelectionWithoutFactsOrALayout() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, focusTopology(desktopTask(1, desktopTaskMember(a), desktopTaskMember(b)),
            active = ShellTaskId(1), selected = a)))
        val revision = rig.desktop.state.value.revision
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertEquals(revision + 1, rig.desktop.state.value.revision)
        assertEquals(0, rig.factReads)
        assertNull(rig.transitions.applied)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)))
    }

    @Test fun switchingTheFocusTaskPublishesAPlanNotOnlyState() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a)),
            desktopTask(2, desktopTaskMember(b)),
            active = ShellTaskId(1), selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(ShellTaskId(2), rig.desktop.state.value.activeTask)
        assertNotNull(applied.windows.getValue(b).pose)
        assertNull(applied.windows.getValue(a).pose)
    }

    @Test fun stateCommandsAreBusyWhileRealContentPrepares() {
        val rig = Rig(desktopFact(a))
        rig.port.prepared = false
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)), active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Configure()) as ShellCommandResult.Preview
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, rig.transitions.phase)
        val revision = rig.desktop.state.value.revision
        assertEquals(ShellPlanRejection.BUSY, (rig.controller.request(ShellDesktopCommand.Select(a)) as ShellCommandResult.Rejected).reason)
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(ShellDesktopCommand.Cancel))
    }

    @Test fun freeformFocusEntryCreatesOneExplicitTask() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(a, b)))
            as ShellCommandResult.Preview
        val topology = preview.plan.topology
        assertEquals(ShellDesktopMode.FOCUS, topology.mode)
        assertEquals(1, topology.tasks.size)
        assertEquals(setOf(a, b), topology.membership.keys)
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
    }

    @Test fun freeformFocusEntryRejectsASelectionThatDoesNotFitOneTask() {
        val rig = Rig(desktopFact(a), desktopFact(b, height = 700))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        val result = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(a, b)))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellCommandResult.Rejected).reason)
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun tiledFocusRestoresTheRememberedContentSizeThroughARealResize() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.metadata.commit(0, listOf(WindowMetadataMutation.Put(a, ShellMetadata.focusLayout,
            ShellFocusLayoutMemory(1, 0, 0.0, 0.0, 640, 320)))))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)), active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(a))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(640, 320), preview.plan.windows.getValue(a).size)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals(ShellContentSize(640, 320), rig.port.requested.last().second)
        assertEquals(ShellContentSize(640, 320), rig.transitions.applied!!.windows.getValue(a).size)
    }

    @Test fun restoringAManagedBackgroundMemberBringsItBackWithoutResizing() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Restore(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(ShellWorkspaceId(2), rig.desktop.state.value.activeRow)
        assertEquals(b, rig.desktop.state.value.selected)
        assertNotNull(applied.windows.getValue(b).pose)
        assertNull(rig.metadata.get(b, ShellMetadata.windowOptions))
    }

    @Test fun minimizingATiledMemberKeepsItsSlotWithoutRevivingTheBody() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Minimize(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(setOf(a, b), applied.topology.membership.keys)
        assertNull(applied.windows.getValue(b).pose)
        assertTrue(b in applied.affected)
        assertEquals(true, rig.metadata.get(b, ShellMetadata.windowOptions)?.minimized)
    }

    private fun focusRig(): Rig {
        val rig = Rig(desktopFact(a, width = 240), desktopFact(b, width = 240))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a, -.45, 0.0), desktopTaskMember(b, .45, 0.0)),
            active = ShellTaskId(1), selected = a)))
        return rig
    }

    private fun nonOverlapping(first: ShellRect, second: ShellRect) =
        first.right <= second.left + 1e-9 || second.right <= first.left + 1e-9 ||
            first.top <= second.bottom + 1e-9 || second.top <= first.bottom + 1e-9

    @Test fun movingTheActiveFocusMemberPreviewsTheUserTargetWithoutPublishing() {
        val rig = focusRig()
        val revision = rig.desktop.state.value.revision
        val preview = rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, -.6, .2))
            as ShellCommandResult.Preview
        val members = preview.plan.topology.tasks.single().members
        assertEquals(-.6, members.first { it.id == a }.xM, 1e-9)
        assertEquals(.2, members.first { it.id == a }.yM, 1e-9)
        assertEquals(.45, members.first { it.id == b }.xM, 1e-9)
        assertEquals(-.6, preview.plan.windows.getValue(a).pose!!.position.x.toDouble(), 1e-6)
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(-.45, rig.desktop.state.value.tasks.single().members.first().xM, 1e-9)
        assertNull(rig.transitions.applied)
    }

    @Test fun movingAnActiveFocusMemberOverANeighbourMakesRoomInTheSamePlan() {
        val rig = focusRig()
        val preview = rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, .45, 0.0))
            as ShellCommandResult.Preview
        val members = preview.plan.topology.tasks.single().members
        assertEquals(.45, members.first { it.id == a }.xM, 1e-9)
        assertTrue(members.first { it.id == b }.xM != .45)
        assertTrue(nonOverlapping(preview.plan.windows.getValue(a).rect, preview.plan.windows.getValue(b).rect))
        assertEquals(setOf(a, b), preview.plan.topology.membership.keys)
    }

    @Test fun focusMovesRejectBackgroundMembersAndUnusableTargets() {
        val rig = Rig(desktopFact(a, width = 240, height = 160, minWidth = 240, maxWidth = 240),
            desktopFact(b, width = 240))
        val source = focusTopology(
            desktopTask(1, desktopTaskMember(a, -.45, 0.0)),
            desktopTask(2, desktopTaskMember(b, .0, 0.0)),
            active = ShellTaskId(1), selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val revision = rig.desktop.state.value.revision
        fun reason(command: ShellDesktopCommand) =
            (rig.controller.request(command) as ShellCommandResult.Rejected).reason
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(a, Double.NaN, 0.0)))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, reason(ShellDesktopCommand.MoveFocusMember(a, 4.0, 0.0)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(b, 0.0, 0.0)))
        assertEquals(ShellPlanRejection.UNKNOWN_WINDOW, reason(ShellDesktopCommand.MoveFocusMember(WindowId("win-x"), 0.0, 0.0)))
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(source.topology, rig.desktop.state.value.topology)
        assertNull(rig.transitions.applied)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun focusEditsAreRejectedOutsideFocusMode() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            active = 1, selected = a)))
        val mode = rig.desktop.state.value
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS,
            (rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, .0, .0)) as ShellCommandResult.Rejected).reason)
        assertEquals(mode, rig.desktop.state.value)
    }

    @Test fun selectingAnActiveFocusMemberDoesNotRearrangeIt() {
        val rig = Rig(desktopFact(a, width = 240), desktopFact(b, width = 240))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a, 0.0, 0.0), desktopTaskMember(b, 0.0, 0.0)),
            active = ShellTaskId(1), selected = a)))
        val topology = rig.desktop.state.value.topology
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Select(b)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame(topology, rig.desktop.state.value.topology)
        assertEquals(0, rig.factReads)
        assertNull(rig.transitions.applied)
    }

    @Test fun twoFullHeightMembersCombineBySharingTheColumnHeight() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a, height = 22), width = 28),
                desktopColumn(2, desktopSlot(b, height = 22), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.StackTiledMember(a, ShellColumnId(2), 1))
            as ShellCommandResult.Preview
        val row = preview.plan.topology.rows.single()
        assertEquals(1, row.columns.size)
        val column = row.columns.single()
        assertEquals(ShellColumnId(2), column.id)
        assertEquals(28, column.members.first().widthCells)
        assertEquals(listOf(b, a), column.members.map { it.id })
        assertEquals(listOf(10, 10), column.members.map { it.heightCells })
        assertTrue("the combination is a preview, never a real resize", rig.port.requested.isEmpty())
    }

    @Test fun anExplicitCombinationReSharesPreviouslyLockedSpans() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a, height = 22, locked = true), width = 28),
                desktopColumn(2, desktopSlot(b, height = 22, locked = true), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.StackTiledMember(a, ShellColumnId(2), 1))
            as ShellCommandResult.Preview
        assertEquals(listOf(10, 10),
            preview.plan.topology.rows.single().columns.single().members.map { it.heightCells })
    }

    @Test fun aCombinationWithoutRoomForBothMinimumsIsRejected() {
        // Two 20-cell fixed bodies cannot share the 20-cell column capacity.
        val tall = desktopFact(a, height = 320, minHeight = 320, maxHeight = 320)
        val other = desktopFact(b, height = 320, minHeight = 320, maxHeight = 320)
        val rig = Rig(tall, other)
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a, height = 20), width = 28),
                desktopColumn(2, desktopSlot(b, height = 20), width = 28)),
            active = 1, selected = a)))
        val result = rig.controller.request(ShellDesktopCommand.StackTiledMember(a, ShellColumnId(2), 1))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellCommandResult.Rejected).reason)
        assertEquals(setOf(a, b), result.windows.toSet())
    }

    @Test fun aCombinationFeedbackHidesOnlyTheTargetColumn() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a), width = 28),
                desktopColumn(2, desktopSlot(b, height = 22), width = 28),
                desktopColumn(3, desktopSlot(c), width = 28)),
            active = 1, selected = a)))
        val source = committed(rig)
        val stack = (rig.controller.request(ShellDesktopCommand.StackTiledMember(a, ShellColumnId(2), 1))
            as ShellCommandResult.Preview).plan
        val feedback = shellDropFeedback(source, stack, a, ShellTiledDrop.Stack(ShellColumnId(2), 1))
        assertEquals(setOf(a, b), feedback.ghosts)
        assertEquals(setOf(b), feedback.hidden)
        val swap = (rig.controller.request(ShellDesktopCommand.SwapTiledMember(a, ShellColumnId(2)))
            as ShellCommandResult.Preview).plan
        val exchange = shellDropFeedback(source, swap, a, ShellTiledDrop.Swap(ShellColumnId(2)))
        assertEquals(setOf(a), exchange.ghosts)
        assertTrue(exchange.hidden.isEmpty())
    }

    @Test fun reorderingInsideAColumnKeepsEverySlotHeightAndLock() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1,
                desktopSlot(a, height = 8, locked = true), desktopSlot(b, height = 10, locked = true),
                width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.ReorderTiledMember(a, 1))
            as ShellCommandResult.Preview
        val column = preview.plan.topology.rows.single().columns.single()
        assertEquals(ShellColumnId(1), column.id)
        assertEquals(28, column.members.first().widthCells)
        assertEquals(listOf(b, a), column.members.map { it.id })
        assertEquals(listOf(10, 8), column.members.map { it.heightCells })
        assertTrue(column.members.all { it.heightLocked })
        assertEquals("a vertical reorder must not rotate the row", 0.0,
            preview.plan.topology.rows.single().focusU, 0.0)
        assertTrue("a pure reorder never resizes", rig.port.requested.isEmpty())
    }

    @Test fun reorderingToTheSameSeamChangesNothing() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 8), desktopSlot(b, height = 12), width = 28)),
            active = 1, selected = a)))
        assertEquals(ShellCommandResult.Unchanged,
            rig.controller.request(ShellDesktopCommand.ReorderTiledMember(a, 0)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS,
            (rig.controller.request(ShellDesktopCommand.ReorderTiledMember(a, 5))
                as ShellCommandResult.Rejected).reason)
    }

    @Test fun splittingAStackedMemberRestoresBothColumnsToFullHeight() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        rig.desktop.columnId() // Initial column 1 already belongs to the source fixture.
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SplitTiledMember(a, null))
            as ShellCommandResult.Preview
        val row = preview.plan.topology.rows.single()
        assertEquals(2, row.columns.size)
        // The original column keeps its stable id and the remaining member.
        assertEquals(ShellColumnId(1), row.columns[0].id)
        assertEquals(listOf(b), row.columns[0].members.map { it.id })
        assertEquals(22, row.columns[0].members.single().heightCells)
        assertTrue(row.columns[0].members.single().heightLocked)
        assertEquals(listOf(a), row.columns[1].members.map { it.id })
        assertEquals(22, row.columns[1].members.single().heightCells)
        assertEquals(28, row.columns[1].members.first().widthCells)
        assertTrue("a split is a preview, never a real resize", rig.port.requested.isEmpty())
    }

    @Test fun aSplitHonoursTheRealMaximumHeight() {
        val rig = Rig(desktopFact(a, maxHeight = 256), desktopFact(b))
        rig.desktop.columnId() // Initial column 1 already belongs to the source fixture.
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SplitTiledMember(a, null))
            as ShellCommandResult.Preview
        val row = preview.plan.topology.rows.single()
        assertEquals(16, row.columns[1].members.single().heightCells)
        assertEquals(22, row.columns[0].members.single().heightCells)
    }

    @Test fun aSingleMemberColumnCannotBeSplit() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 22), width = 28)),
            active = 1, selected = a)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS,
            (rig.controller.request(ShellDesktopCommand.SplitTiledMember(a, null))
                as ShellCommandResult.Rejected).reason)
    }

    @Test fun aSplitIntoAnUnknownColumnIsRejected() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10), width = 28)),
            active = 1, selected = a)))
        assertEquals(ShellPlanRejection.UNKNOWN_WINDOW,
            (rig.controller.request(ShellDesktopCommand.SplitTiledMember(a, ShellColumnId(9)))
                as ShellCommandResult.Rejected).reason)
        assertEquals(1, rig.desktop.state.value.rows.single().columns.size)
    }

    @Test fun zeroSelectionCreatesBothKindsOfManagedContainerWithoutChoosingTheFocusedFreeWindow() {
        for (mode in listOf(ShellDesktopMode.TILED, ShellDesktopMode.FOCUS)) {
            val rig = Rig(desktopFact(a))
            assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(selected = a)))
            val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(mode, emptyList())) as ShellCommandResult.Preview
            assertEquals(mode, preview.plan.topology.mode)
            assertTrue(preview.plan.topology.membership.isEmpty())
            assertTrue(preview.plan.windows.isEmpty())
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            rig.transitions.tick(0)
            assertEquals(mode, rig.desktop.state.value.mode)
            assertTrue(rig.desktop.state.value.membership.isEmpty())
        }
    }

    @Test fun replacingTheSameModeChangesMembershipAndCanEmptyIt() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(b, c))) as ShellCommandResult.Preview
        assertEquals(setOf(b, c), preview.plan.topology.membership.keys)
        assertEquals(b, preview.plan.topology.selected)
        assertTrue(preview.plan.windows.getValue(a).interactive)
        assertEquals(ShellContentSize(480, 160), preview.plan.windows.getValue(a).size)
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0)
        val empty = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, emptyList())) as ShellCommandResult.Preview
        assertEquals(ShellDesktopMode.TILED, empty.plan.topology.mode)
        assertTrue(empty.plan.topology.membership.isEmpty())
    }
    @Test fun crossRowDragPreviewPreservesViewportSpansAndTheActiveEmptySource() {
        val rig = Rig(desktopFact(a),desktopFact(b))
        val first = desktopRow(1,desktopColumn(1,desktopSlot(a,height=12),width=30))
        val second = desktopRow(2,desktopColumn(2,desktopSlot(b)),focusU=.48)
        assertTrue(rig.desktop.commit(0,tiled(first,second,active=1,selected=a)))
        val source = rig.desktop.state.value
        val preview = rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(second.id,index=0),keepViewport=true)) as ShellCommandResult.Preview
        assertEquals(first.id,preview.plan.topology.activeRow)
        assertTrue(preview.plan.topology.rows.first().columns.isEmpty())
        val destination = preview.plan.topology.rows.last()
        assertEquals(.48,destination.focusU,0.0)
        assertEquals(a,destination.columns.first().members.single().id)
        assertEquals(30,destination.columns.first().members.first().widthCells)
        assertEquals(12,destination.columns.first().members.single().heightCells)
        assertEquals(ShellMembership.Tiled(second.id,destination.columns.first().id),preview.plan.topology.membership[a])
        assertTrue(rig.desktop.canCommit(source.revision,preview.plan.topology))
        assertNotNull(shellDesktopDragGhostSpec(preview.plan,a,400f))
        assertEquals(source,rig.desktop.state.value)
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertEquals(source,rig.desktop.state.value)
    }

    @Test fun mouseTitleSamplesReachHiddenAndVisibleRowsAndTheirOutlineCommitsTheSameSlot() {
        for(receivingId in listOf(1L,3L)) {
            val reference=DesktopPreferences().centralReference(1.6f)
            val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c),reference={reference})
            val upper=desktopRow(1,desktopColumn(1,desktopSlot(b),width=28))
            val middle=desktopRow(2,desktopColumn(2,desktopSlot(a),width=28))
            val lower=desktopRow(3,desktopColumn(3,desktopSlot(c),width=28))
            assertTrue(rig.desktop.commit(0,tiled(upper,middle,lower,active=2,selected=a)))
            val state=rig.desktop.state.value
            val source=(ShellTilingLayout().plan(ShellLayoutInput(state,state,0,rig.factsById,reference,
                DesktopPreferences())) as ShellPlanResult.Success).plan
            rig.transitions.adopt(source)
            val viewport=ShellCurvedViewport(source.preferences)
            val tracks=source.tiledGeometry!!.tracks
            val receiving=ShellWorkspaceId(receivingId)
            val body=source.windows.getValue(a).pose!!
            val titleOffset=body.rotation.rotateVector(Vector3(0f,-.5f*body.scale,0f))
            val startPointer=body.position+titleOffset
            val endBody=reference.compose(viewport.trackPoint(-.2,0.0,0.0,tracks.getValue(receiving))).position
            var previous=startPointer
            var raw=body.position
            var hit=viewport.closestTrack(reference.relative(ShellPose(raw)).position,tracks,middle.id)!!
            for(packet in 1..32) {
                val point=startPointer+(endBody-body.position)*(packet/32f)
                raw+=point-previous;previous=point
                hit=viewport.closestTrack(reference.relative(ShellPose(raw)).position,tracks,hit.workspace)!!
            }
            assertEquals(receiving,hit.workspace)
            val drop=ShellTiledDragTarget.resolve(source,a,hit.workspace,hit.relativeU,hit.localY,null) {false}
                as ShellTiledDrop.Transfer
            val preview=rig.controller.request(ShellDesktopCommand.Move(listOf(a),
                ShellDestination.Workspace(drop.workspace,index=drop.index),keepViewport=true)) as ShellCommandResult.Preview
            val outline=shellDesktopDragGhostSpec(preview.plan,a,400f)!!
            assertTrue(outline.active && outline.outlineOnly)
            assertEquals(middle.id,preview.plan.topology.activeRow)
            if(receivingId==3L)assertNull(preview.plan.windows.getValue(a).pose)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            assertEquals(receiving,(applied.topology.membership.getValue(a) as ShellMembership.Tiled).workspace)
            assertEquals(outline.pose,shellDesktopDragGhostSpec(applied,a,400f)!!.pose)
            assertEquals(middle.id,applied.topology.activeRow)
        }
    }

    @Test fun aSpatialCrossRowDropCommitsToTheReceivingRowWithoutNavigating() {
        for (receivingId in listOf(1L, 3L)) {
            val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
            val upper = desktopRow(1, desktopColumn(1, desktopSlot(b)), focusU = .24)
            val middle = desktopRow(2, desktopColumn(2, desktopSlot(a, height = 12), width = 30))
            val lower = desktopRow(3, desktopColumn(3, desktopSlot(c)), focusU = -.16)
            assertTrue(rig.desktop.commit(0, tiled(upper, middle, lower, active = 2, selected = a)))
            val source = committed(rig)
            val workspace = ShellWorkspaceId(receivingId)
            val row = source.topology.rows.first { it.id == workspace }
            val tracks = source.tiledGeometry!!.tracks
            val viewport = ShellCurvedViewport(source.preferences)
            val point = viewport.trackPoint(-row.focusU - .1, 0.0, 0.0, tracks.getValue(workspace)).position
            val hit = viewport.closestTrack(point, tracks, middle.id)!!
            val drop = ShellTiledDragTarget.resolve(source, a, hit.workspace, hit.relativeU, hit.localY,
                null) { false } as ShellTiledDrop.Transfer
            val preview = rig.controller.request(ShellDesktopCommand.Move(listOf(a),
                ShellDestination.Workspace(drop.workspace, index = drop.index), keepViewport = true))
                as ShellCommandResult.Preview
            assertEquals(middle.id, rig.desktop.state.value.activeRow)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size + 1) { rig.transitions.tick(it.toLong()) }
            val result = rig.desktop.state.value
            assertEquals(middle.id, result.activeRow)
            assertTrue(result.rows.first { it.id == middle.id }.columns.isEmpty())
            val destination = result.rows.first { it.id == workspace }
            val column = destination.columns.first { it.members.any { member -> member.id == a } }
            assertEquals(ShellMembership.Tiled(workspace, column.id), result.membership[a])
            assertEquals(30, column.members.first().widthCells)
            assertEquals(12, column.members.single().heightCells)
            assertEquals(row.focusU, destination.focusU, 0.0)
            assertEquals(1, result.rows.sumOf { target -> target.columns.sumOf { col -> col.members.count { it.id == a } } })
            assertNotNull(rig.port.published)
        }
    }

    @Test fun droppingFromASingleRowCreatesTheChosenNeighbourAndCommitsItsShownOutline() {
        for(above in listOf(true,false)) for(onlyMember in listOf(true,false)) {
            val rig=Rig(desktopFact(a),desktopFact(b))
            val columns=if(onlyMember) listOf(desktopColumn(1,desktopSlot(a,height=12),width=30))
                else listOf(desktopColumn(1,desktopSlot(a,height=12),width=30),desktopColumn(2,desktopSlot(b),width=28))
            val row=desktopRow(1,*columns.toTypedArray())
            assertTrue(rig.desktop.commit(0,tiled(row,active=1,selected=a)))
            val source=committed(rig)
            rig.transitions.adopt(source)
            val tracks=shellTiledDragTracks(source)
            val target=ShellTiledRowTarget.NewRow(row.id,above)
            val viewport=ShellCurvedViewport(source.preferences)
            val hit=viewport.closestTrack(viewport.trackPoint(0.0,0.0,0.0,tracks.getValue(target)).position,tracks)!!
            val drop=ShellTiledDragTarget.resolve(source,a,hit,null) {false} as ShellTiledDrop.NewRow
            val command=ShellDesktopCommand.Move(listOf(a),ShellDestination.WorkspaceEdge(drop.edge,drop.above),keepViewport=true)
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            val newRow=preview.plan.topology.rows.first {it.id!=row.id}
            assertEquals(if(above)0 else 1,preview.plan.topology.rows.indexOf(newRow))
            assertEquals(row.id,preview.plan.topology.activeRow)
            assertEquals(onlyMember,preview.plan.topology.rows.first {it.id==row.id}.columns.isEmpty())
            assertEquals(1,rig.desktop.state.value.rows.size)
            assertTrue(rig.desktop.canCommit(source.sourceRevision,preview.plan.topology))
            val outline=shellDesktopDragGhostSpec(preview.plan,a,400f)!!
            assertTrue(outline.active && outline.outlineOnly)
            if(above)assertNotNull(preview.plan.windows.getValue(a).pose) else assertNull(preview.plan.windows.getValue(a).pose)
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(1,rig.desktop.state.value.rows.size)
            val next=rig.controller.request(command) as ShellCommandResult.Preview
            val shown=shellDesktopDragGhostSpec(next.plan,a,400f)!!
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
            repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            assertEquals(2,applied.topology.rows.size)
            assertEquals(row.id,applied.topology.activeRow)
            val owner=applied.topology.membership.getValue(a) as ShellMembership.Tiled
            assertTrue(owner.workspace!=row.id)
            val column=applied.topology.rows.first {it.id==owner.workspace}.columns.single()
            assertEquals(30,column.members.first().widthCells)
            assertEquals(12,column.members.single().heightCells)
            assertEquals(shown.pose,shellDesktopDragGhostSpec(applied,a,400f)!!.pose)
        }
    }

    @Test fun leavingTheSourceRowCentersItsRemainingWindowInPreviewAndInTheAppliedPlan() {
        for(destination in listOf("existing","new-above","new-below","free")) {
            val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c))
            val row=desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
            val other=desktopRow(2,desktopColumn(3,desktopSlot(c),width=28))
            assertTrue(rig.desktop.commit(0,tiled(row,other,active=1,selected=a)))
            rig.transitions.adopt(committed(rig))
            val original=rig.desktop.state.value
            val command=when(destination) {
                "existing" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.Workspace(other.id),keepViewport=true)
                "new-above" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.WorkspaceEdge(row.id,true),keepViewport=true)
                "new-below" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.WorkspaceEdge(other.id,false),keepViewport=true)
                else -> ShellDesktopCommand.Remove(listOf(a))
            }
            fun assertCentered(plan: ShellDesktopPlan) {
                val geometry=plan.tiledGeometry!!.rows.getValue(row.id)
                val source=plan.topology.rows.first {it.id==row.id}
                assertEquals(geometry.arcs[geometry.positions.getValue(b)],source.focusU,1e-9)
                val body=plan.reference.relative(plan.windows.getValue(b).pose!!)
                assertEquals(0f,body.position.x,1e-5f)
                assertEquals(0f,body.rotation.rotateVector(Vector3(0f,0f,1f)).x,1e-5f)
                assertEquals(row.id,plan.topology.activeRow)
            }
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            assertCentered(preview.plan)
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(original,rig.desktop.state.value)
            val next=rig.controller.request(command) as ShellCommandResult.Preview
            assertCentered(next.plan)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
            repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertCentered(rig.transitions.applied!!)
        }
    }

    @Test fun draggingTheReadingWindowTowardEitherNeighbourReturnsItEvenWhenTheLayoutDoesNotChange() {
        for(side in listOf(-1,1)) {
            val rig=Rig(desktopFact(a,width=448,height=192),desktopFact(b,width=448,height=192))
            val ordered=if(side>0)listOf(a,b) else listOf(b,a)
            val row=desktopRow(100,*ordered.mapIndexed { index,id ->
                desktopColumn(10L+index,desktopSlot(id,height=12),width=28)
            }.toTypedArray())
            assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=a)))
            val initial=committed(rig)
            val data=initial.tiledGeometry!!.rows.getValue(row.id)
            val focus=data.arcs[data.positions.getValue(a)]
            assertTrue(rig.desktop.commit(rig.desktop.state.value.revision,
                rig.desktop.state.value.withViewports(listOf(row.copy(focusU=focus)))))
            val source=committed(rig);rig.transitions.adopt(source)
            rig.port.committedSizes=source.windows.mapValues {it.value.size}
            val geometry=source.tiledGeometry!!.rows.getValue(row.id)
            val bArc=geometry.arcs[geometry.positions.getValue(b)]
            val bColumn=(source.topology.membership.getValue(b) as ShellMembership.Tiled).column
            assertEquals(ShellTiledDrop.Step(bColumn),ShellTiledDragTarget.destination(
                source.topology.rows.single(),source,a,bArc-side*.25,0.0,null) {true})
            val regular=rig.controller.request(ShellDesktopCommand.StepTiledRow(a)) as ShellCommandResult.Preview
            assertTrue("an ordinary non-drag request still uses logical differences",regular.plan.affected.isEmpty())
            rig.controller.request(ShellDesktopCommand.Cancel)
            val scheduler=ShellFrameScheduler()
            val presented=source.windows.mapValues {it.value.pose!!}.toMutableMap()
            for(id in ordered)scheduler.bind(ShellTargetId.Window(id),presented.getValue(id)) {position,rotation,scale,_ ->
                presented[id]=ShellPose(position,rotation,scale)
            }
            scheduler.tick(1)
            val direct=scheduler.acquire(ShellTargetId.Window(a),ShellPoseDriver.DIRECT)!!
            val origin=source.windows.getValue(a).pose!!
            val released=origin.copy(position=origin.position+Vector3(side*.6f,.1f,.05f))
            assertTrue(scheduler.presentDirect(direct,released.position,released.rotation,released.scale))
            val preview=rig.controller.request(ShellDesktopCommand.StepTiledRow(a),frameGestureOwner=a)
                as ShellCommandResult.Preview
            assertEquals(setOf(a),preview.plan.affected)
            assertEquals(source.topology.rows,preview.plan.topology.rows)
            for(id in ordered) {
                assertEquals(source.windows.getValue(id).pose,preview.plan.windows.getValue(id).pose)
                assertEquals(source.windows.getValue(id).size,preview.plan.windows.getValue(id).size)
            }
            rig.port.onPublish={ plan ->
                scheduler.submit(ShellTransitionBatch(plan.affected.map {id ->
                    val target=plan.windows.getValue(id)
                    ShellTransitionTarget(ShellTargetId.Window(id),target.pose!!,target.visibility)
                }))
            }
            direct.close()
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertEquals(setOf(a),rig.port.published!!.affected)
            assertEquals(released,presented.getValue(a))
            assertTrue(scheduler.moving(ShellTargetId.Window(a)))
            val neighbour=source.windows.getValue(b).pose!!
            for(frame in 1..12) {
                scheduler.tick(frame*20_000_000L)
                assertEquals(neighbour,presented.getValue(b))
                assertTrue(!scheduler.moving(ShellTargetId.Window(b)))
                assertTrue(!scheduler.rowMoving)
            }
            scheduler.tick(3_000_000_000L)
            assertEquals(origin,presented.getValue(a))
            assertEquals(neighbour,presented.getValue(b))
            assertTrue(rig.port.requested.isEmpty())
            scheduler.close()
        }
    }

    @Test fun theNearSideDragCentresBAndPushesALeftWithoutChangingTheColumnOrderOrSize() {
        val rig=Rig(desktopFact(a,width=448,height=192),desktopFact(b,width=448,height=192))
        val row=desktopRow(1,desktopColumn(1,desktopSlot(a,height=12),width=28),
            desktopColumn(2,desktopSlot(b,height=12),width=28))
        assertTrue(rig.desktop.commit(0,tiled(row,active=1,selected=a)))
        val original=rig.desktop.state.value
        val source=committed(rig)
        rig.transitions.adopt(source)
        rig.port.committedSizes=source.windows.mapValues {it.value.size}
        val geometry=source.tiledGeometry!!.rows.getValue(row.id)
        val aArc=geometry.arcs[geometry.positions.getValue(a)]
        val drop=ShellTiledDragTarget.destination(source.topology.rows.single(),source,b,aArc+.25,0.0,null) {true}
        assertEquals(ShellTiledDrop.Step(row.columns.first().id),drop)
        val preview=rig.controller.request(ShellDesktopCommand.StepTiledRow(b)) as ShellCommandResult.Preview
        assertEquals(source.topology.rows.single().columns,preview.plan.topology.rows.single().columns)
        assertEquals(row.id,preview.plan.topology.activeRow)
        assertEquals(0f,preview.plan.reference.relative(preview.plan.windows.getValue(b).pose!!).position.x,1e-5f)
        assertTrue(preview.plan.reference.relative(preview.plan.windows.getValue(a).pose!!).position.x<0f)
        assertEquals(source.windows.getValue(a).size,preview.plan.windows.getValue(a).size)
        assertEquals(source.windows.getValue(b).size,preview.plan.windows.getValue(b).size)
        val ghost=shellDesktopDragGhostSpec(preview.plan,b,400f)!!
        assertEquals(preview.plan.windows.getValue(b).pose,ghost.pose)
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertEquals(original,rig.desktop.state.value)
        val next=rig.controller.request(ShellDesktopCommand.StepTiledRow(b)) as ShellCommandResult.Preview
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
        repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
        assertEquals(source.topology.rows.single().columns,rig.desktop.state.value.rows.single().columns)
        val applied=rig.transitions.applied!!
        assertEquals(0f,applied.reference.relative(applied.windows.getValue(b).pose!!).position.x,1e-5f)
        assertTrue(applied.reference.relative(applied.windows.getValue(a).pose!!).position.x<0f)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun draggingTheSecondNeighbourNearTheFirstStepsOnlyOnceInPreviewAndApply() {
        for (direction in listOf(1, -1)) {
            val rig=Rig(desktopFact(a,width=448,height=192),desktopFact(b,width=448,height=192),
                desktopFact(c,width=448,height=192))
            val ordered=if(direction>0)listOf(a,b,c) else listOf(c,b,a)
            val row=desktopRow(100,*ordered.mapIndexed { index,id ->
                desktopColumn(10L+index,desktopSlot(id,height=12),width=28)
            }.toTypedArray())
            // Selection may be on C while the actual reading centre is still A.
            assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=c)))
            val initial=committed(rig)
            val initialData=initial.tiledGeometry!!.rows.getValue(row.id)
            val aArc=initialData.arcs[initialData.positions.getValue(a)]
            assertTrue(rig.desktop.commit(rig.desktop.state.value.revision,
                rig.desktop.state.value.withViewports(listOf(row.copy(focusU=aArc)))))
            val original=rig.desktop.state.value
            val source=committed(rig)
            rig.transitions.adopt(source)
            rig.port.committedSizes=source.windows.mapValues {it.value.size}
            val geometry=source.tiledGeometry!!.rows.getValue(row.id)
            val bArc=geometry.arcs[geometry.positions.getValue(b)]
            val bColumn=(source.topology.membership.getValue(b) as ShellMembership.Tiled).column
            assertEquals(ShellTiledDrop.Step(bColumn),ShellTiledDragTarget.destination(
                source.topology.rows.single(),source,c,bArc+direction*.25,0.0,null) {true})
            fun assertOneStep(plan: ShellDesktopPlan) {
                assertEquals(bArc,plan.topology.rows.single().focusU,1e-8)
                assertEquals(0f,plan.reference.relative(plan.windows.getValue(b).pose!!).position.x,1e-5f)
                assertTrue(direction*plan.reference.relative(plan.windows.getValue(a).pose!!).position.x<0f)
                assertTrue(direction*plan.reference.relative(plan.windows.getValue(c).pose!!).position.x>0f)
                assertEquals(source.topology.rows.single().columns,plan.topology.rows.single().columns)
                assertEquals(source.topology.activeRow,plan.topology.activeRow)
                for(id in ordered)assertEquals(source.windows.getValue(id).size,plan.windows.getValue(id).size)
                assertEquals(plan.windows.getValue(c).pose,shellDesktopDragGhostSpec(plan,c,400f)!!.pose)
            }
            repeat(3) {
                val preview=rig.controller.request(ShellDesktopCommand.StepTiledRow(c)) as ShellCommandResult.Preview
                assertOneStep(preview.plan)
                assertEquals(original,rig.desktop.state.value)
            }
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(original,rig.desktop.state.value)
            val preview=rig.controller.request(ShellDesktopCommand.StepTiledRow(c)) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertOneStep(rig.transitions.applied!!)
            assertTrue(rig.port.requested.isEmpty())
        }
    }

    @Test fun combiningIntoALeftColumnCentresTheResultForBothVerticalSeams() {
        for(seam in listOf(0,1)) {
            val rig=Rig(desktopFact(a,width=448,height=352),desktopFact(b,width=448,height=352))
            val row=desktopRow(100,desktopColumn(20,desktopSlot(b,height=22),width=28),
                desktopColumn(10,desktopSlot(a,height=22),width=28))
            assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=a)))
            val first=committed(rig)
            val geometry=first.tiledGeometry!!.rows.getValue(row.id)
            val focus=geometry.arcs[geometry.positions.getValue(a)]
            assertTrue(rig.desktop.commit(rig.desktop.state.value.revision,rig.desktop.state.value.withViewports(
                listOf(row.copy(focusU=focus)))))
            val source=committed(rig);rig.transitions.adopt(source)
            assertTrue(source.topology.rows.single().focusU>0.0)
            val preview=rig.controller.request(ShellDesktopCommand.StackTiledMember(a,ShellColumnId(20),seam))
                as ShellCommandResult.Preview
            assertEquals(0.0,preview.plan.topology.rows.single().focusU,1e-9)
            assertEquals(listOf(10,10),preview.plan.topology.rows.single().columns.single().members.map {it.heightCells})
            for(id in listOf(a,b)) {
                val body=preview.plan.reference.relative(preview.plan.windows.getValue(id).pose!!)
                assertEquals(0f,body.position.x,1e-5f)
                assertEquals(0f,body.rotation.rotateVector(Vector3(0f,0f,1f)).x,1e-5f)
            }
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(4) {rig.transitions.tick(it.toLong())}
            assertEquals(0.0,rig.desktop.state.value.rows.single().focusU,1e-9)
        }
    }

    @Test fun aRealShortStackRefillsBothResultsForSameRowExistingRowAndNewRowSplits() {
        for(kind in listOf("split","existing","new-above","new-below")) {
            val rig=Rig(desktopFact(a,width=448,height=160),desktopFact(b,width=448,height=160),
                desktopFact(c,width=448,height=192))
            val row=desktopRow(100,desktopColumn(10,desktopSlot(a,height=10,locked=true),
                desktopSlot(b,height=10,locked=true),width=28))
            val other=desktopRow(200,desktopColumn(20,desktopSlot(c,height=12,locked=true),width=28))
            val rows=if(kind=="existing")listOf(other,row) else listOf(row)
            assertTrue(rig.desktop.commit(0,tiled(*rows.toTypedArray(),active=100,selected=a)))
            val source=committed(rig);rig.transitions.adopt(source)
            val command=when(kind) {
                "split" -> ShellDesktopCommand.SplitTiledMember(a,null)
                "existing" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.Workspace(other.id),keepViewport=true)
                else -> ShellDesktopCommand.Move(listOf(a),ShellDestination.WorkspaceEdge(row.id,kind=="new-above"),keepViewport=true)
            }
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            for(id in listOf(a,b)) {
                val owner=preview.plan.topology.membership.getValue(id) as ShellMembership.Tiled
                val column=preview.plan.topology.rows.first {it.id==owner.workspace}.columns.first {it.id==owner.column}
                assertEquals(1,column.members.size)
                assertEquals(22,column.members.single().heightCells)
                assertEquals(352,preview.plan.windows.getValue(id).size.height)
            }
            val drop=when(kind) {
                "split" -> ShellTiledDrop.Split(null)
                "existing" -> ShellTiledDrop.Transfer(other.id,0)
                else -> ShellTiledDrop.NewRow(row.id,kind=="new-above")
            }
            val feedback=shellDropFeedback(source,preview.plan,a,drop)
            assertTrue(b in feedback.ghosts && b in feedback.hidden)
            assertTrue(a in feedback.ghosts && a !in feedback.hidden)
            assertTrue(rig.port.requested.isEmpty())
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(6) {rig.transitions.tick(it.toLong())}
            assertEquals(352,rig.transitions.applied!!.windows.getValue(b).size.height)
            assertTrue(rig.port.requested.any {it.first==b && it.second.height==352})
            if(kind!="new-below")assertTrue(rig.port.requested.any {it.first==a && it.second.height==352})
        }
    }

    @Test fun mergeThenSplitRestoresRealHeightAfterTheMergedPixelsHaveCommitted() {
        val rig=Rig(desktopFact(a,width=448,height=352),desktopFact(b,width=448,height=352))
        val row=desktopRow(100,desktopColumn(10,desktopSlot(a,height=22),width=28),
            desktopColumn(20,desktopSlot(b,height=22),width=28))
        assertTrue(rig.desktop.commit(0,tiled(row,active=100,selected=a)))
        rig.transitions.adopt(committed(rig))
        val merge=rig.controller.request(ShellDesktopCommand.StackTiledMember(a,ShellColumnId(20),1)) as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(merge.id));repeat(4) {rig.transitions.tick(it.toLong())}
        val merged=rig.transitions.applied!!
        rig.factsById=rig.factsById.mapValues {(id,fact) ->
            val size=merged.windows[id]?.size ?: return@mapValues fact
            fact.copy(sizing=fact.sizing.copy(width=size.width,height=size.height))
        }
        rig.port.factsById=rig.factsById
        rig.port.requested.clear()
        assertEquals(160,rig.factsById.getValue(a).sizing.height)
        val split=rig.controller.request(ShellDesktopCommand.SplitTiledMember(a,null)) as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(split.id));repeat(4) {rig.transitions.tick((10+it).toLong())}
        for(id in listOf(a,b)) {
            assertEquals(352,rig.transitions.applied!!.windows.getValue(id).size.height)
            assertEquals(1,rig.port.requested.count {it.first==id && it.second.height==352})
        }
    }

}
