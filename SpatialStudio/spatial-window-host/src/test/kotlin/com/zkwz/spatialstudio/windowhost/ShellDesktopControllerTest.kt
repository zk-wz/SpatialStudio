package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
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
        var published: ShellDesktopPlan? = null
        val requested = ArrayList<Pair<WindowId, ShellContentSize>>()
        override fun facts(id: WindowId) = factsById[id]
        override fun ensurePresentation(id: WindowId) = true
        override fun requestSize(id: WindowId, size: ShellContentSize): Boolean { requested += id to size; return true }
        override fun contentPrepared(id: WindowId, size: ShellContentSize) = prepared
        override fun committedPresentationSize(id: WindowId): ShellContentSize? = null
        override fun contentPreparationPending(id: WindowId, size: ShellContentSize) = false
        override fun presentationFailed(id: WindowId) = false
        override fun publish(plan: ShellDesktopPlan) { published = plan }
        override fun moving() = false
        override fun prepareHandoff(plan: ShellDesktopPlan) = true
        override fun repair(source: ShellDesktopPlan, resized: Set<WindowId>, reason: ShellPlanRejection) = Unit
    }

    private class Rig(vararg facts: ShellWindowFacts,reference: ()->ShellPose? = {ShellPose(Vector3.ZERO)}) {
        val factsById = facts.associateBy { it.id }
        var factReads = 0
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also { ShellMetadata.register(it) }
        val port = ControllerPort(factsById)
        val transitions = ShellTransitionCoordinator(desktop, metadata, port)
        val controller = ShellDesktopController(desktop, metadata, { factReads++; factsById }, reference,
            { DesktopPreferences() }, transitions)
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
        assertEquals(30, column.widthCells)
        assertEquals(12, column.members.first { it.id == a }.heightCells)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals("each changed member gets exactly one real request", 1, rig.port.requested.count { it.first == a })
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
        assertEquals(30, column.widthCells)
        assertEquals(12, column.members.single().heightCells)
    }

    @Test fun movingAMemberIntoAnExistingColumnUsesTheSharedWidthAndKeepsItsHeight() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1,
                desktopColumn(1, desktopSlot(a, height = 8), width = 30),
                desktopColumn(2, desktopSlot(b, height = 10), width = 24)),
            active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), ShellColumnId(2), 0))) as ShellCommandResult.Preview).plan
        val column = plan.topology.rows.single().columns.single()
        assertEquals(24, column.widthCells)
        assertEquals(listOf(8, 10), column.members.map { it.heightCells })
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

    @Test fun minimizingAFreeWindowOnlyHidesThatWindow() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Minimize(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertNull(rig.transitions.applied!!.windows.getValue(a).pose)
    }

    @Test fun centerWritesAFiniteExplicitFocus() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.CENTER)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val focus = rig.transitions.applied!!.topology.rows.single().focusU
        assertTrue(focus.isFinite())
        assertEquals(0.0, focus, 1e-6)
    }

    @Test fun centeringOneWorkspaceDoesNotMoveAnother() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            desktopRow(2, desktopColumn(1, desktopSlot(c), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Center(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val plan = rig.transitions.applied!!
        val first = plan.topology.rows.first { it.id.raw == 1L }
        val second = plan.topology.rows.first { it.id.raw == 2L }
        assertTrue("the active row focus moved", first.focusU > 0.0)
        assertEquals("the other workspace keeps its focus", 0.0, second.focusU, 0.0)
        val cWindow = plan.windows.getValue(c)
        assertNotNull("the row below stays visible", cWindow.pose)
        assertEquals(1f, cWindow.visibility, 0f)
        assertEquals(ModelVerticalEdge.BOTTOM, cWindow.edgeFade?.vertical)
        assertTrue("the row below stays below the active row",
            plan.reference.relative(cWindow.pose!!).position.y <
                plan.reference.relative(plan.windows.getValue(a).pose!!).position.y)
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
        assertEquals(1f, outPlan.windows.getValue(a).visibility, 0f)
        assertEquals(ModelVerticalEdge.BOTTOM, outPlan.windows.getValue(a).edgeFade?.vertical)
        assertNotNull(outPlan.windows.getValue(a).pose)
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
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED))
            as ShellCommandResult.Preview
        assertEquals(listOf(ShellWorkspaceId(20), ShellWorkspaceId(10)),
            preview.plan.topology.rows.map { it.id })
        assertEquals(ShellWorkspaceId(10), preview.plan.topology.activeRow)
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

    @Test fun arrangeSelectionOfAVisibleUpperRowKeepsTheActiveRow() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val upper = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28))
        val active = desktopRow(2, desktopColumn(3, desktopSlot(c), width = 28))
        assertTrue(rig.desktop.commit(0, tiled(upper, active, active = 2, selected = c)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Arrange(true)) is ShellCommandResult.Accepted)
        assertTrue(rig.controller.request(ShellDesktopCommand.Select(b, keepActiveRow = true))
            is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val plan = rig.transitions.applied!!
        assertEquals(active.id, plan.topology.activeRow)
        assertEquals(active.id, rig.desktop.state.value.activeRow)
        assertEquals(b, rig.desktop.state.value.selected)
        assertTrue(plan.topology.rows.first { it.id == upper.id }.focusU > 0.0)
        assertEquals(0.0, plan.topology.rows.first { it.id == active.id }.focusU, 0.0)
    }

    @Test fun selectingAnotherTiledMemberRotatesTheRowAndKeepsColumnWidths() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        val widths = rig.desktop.state.value.rows.single().columns.map { it.widthCells }
        assertTrue(rig.controller.request(ShellDesktopCommand.Select(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        assertEquals(b, rig.desktop.state.value.selected)
        val plan = rig.transitions.applied!!
        assertTrue("the selected column moves to the reading position", plan.topology.rows.single().focusU > 0.0)
        assertEquals("focus selection never re-solves the integer layout", widths,
            plan.topology.rows.single().columns.map { it.widthCells })
    }


    @Test fun centeringKeepsTheReferenceAndRelocateReplacesIt() {
        val initial = ShellPose(Vector3(.6f, .2f, -1.8f))
        var viewer = initial
        val rig = Rig(desktopFact(a), desktopFact(b), reference = { viewer })
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Center(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        assertEquals(initial, rig.transitions.applied!!.reference)
        viewer = ShellPose(Vector3(-.5f, 0f, -2.2f))
        assertTrue(rig.controller.request(ShellDesktopCommand.Relocate(viewer)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        assertEquals(viewer, rig.transitions.applied!!.reference)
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

    @Test fun arrangingAndOverviewPublishStateWithoutRebuildingTheTopology() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)), active = 1, selected = a)))
        val topology = rig.desktop.state.value.topology
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Arrange(true)))
        assertTrue(rig.desktop.state.value.arranging)
        assertEquals(a, rig.desktop.state.value.selected)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(ShellDesktopCommand.Arrange(true)))
        assertEquals(ShellCommandResult.Accepted(2), rig.controller.request(ShellDesktopCommand.Overview(true)))
        assertTrue(rig.desktop.state.value.overview)
        assertEquals(0, rig.factReads)
        assertSame(topology, rig.desktop.state.value.topology)
        assertNull(rig.transitions.applied)
    }

    @Test fun arrangingSelectsTheFirstActiveMemberWhenNothingWasSelected() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiledTopology(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = ShellWorkspaceId(1), selected = null)))
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Arrange(true)))
        assertEquals(a, rig.desktop.state.value.selected)
        assertEquals(0, rig.factReads)
    }

    @Test fun arrangingKeepsAnExistingActiveSelection() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiledTopology(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = ShellWorkspaceId(1), selected = b)))
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Arrange(true)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertEquals(0, rig.factReads)
    }

    @Test fun arrangingUsesTheInputFocusedMemberOverAStaleDesktopSelection() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiledTopology(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = ShellWorkspaceId(1), selected = a)))
        assertEquals(ShellCommandResult.Accepted(1),
            rig.controller.request(ShellDesktopCommand.Arrange(true, selected = b)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertEquals(0, rig.factReads)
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
        assertEquals(ShellPlanRejection.BUSY, (rig.controller.request(ShellDesktopCommand.Arrange(true)) as ShellCommandResult.Rejected).reason)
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
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS)) as ShellCommandResult.Preview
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

    @Test fun resizingTheActiveFocusMemberWaitsForTheRealContentFrameBeforeCommitting() {
        val rig = focusRig()
        rig.port.prepared = false
        val preview = rig.controller.request(ShellDesktopCommand.ResizeFocusMember(a, 320, 200))
            as ShellCommandResult.Preview
        assertEquals(ShellContentSize(320, 200), preview.plan.windows.getValue(a).size)
        assertEquals(ShellContentSize(240, 160), preview.plan.windows.getValue(b).size)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, rig.transitions.phase)
        assertEquals(a to ShellContentSize(320, 200), rig.port.requested.last())
        assertNull(rig.transitions.applied)
        assertNull(rig.metadata.get(a, ShellMetadata.focusLayout))
        rig.port.prepared = true
        rig.transitions.tick(1)
        rig.transitions.tick(2)
        val applied = rig.transitions.applied!!
        assertEquals(ShellContentSize(320, 200), applied.windows.getValue(a).size)
        assertEquals(320, rig.metadata.get(a, ShellMetadata.focusLayout)?.widthPx)
        assertEquals(ShellTransitionPhase.IDLE, rig.transitions.phase)
    }

    @Test fun resizingPastTheFocusAreaIsRejectedWithoutStartingAResize() {
        val rig = focusRig()
        val revision = rig.desktop.state.value.revision
        val rejected = rig.controller.request(ShellDesktopCommand.ResizeFocusMember(a, 1000, 160))
            as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rejected.reason)
        assertEquals(revision, rig.desktop.state.value.revision)
        assertTrue(rig.port.requested.isEmpty())
        assertNull(rig.transitions.applied)
    }

    @Test fun focusEditsRejectFixedAxesBackgroundMembersAndUnusableTargets() {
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
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.ResizeFocusMember(a, 300, 160)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.ResizeFocusMember(a, 240, 900)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(a, Double.NaN, 0.0)))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, reason(ShellDesktopCommand.MoveFocusMember(a, 4.0, 0.0)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(b, 0.0, 0.0)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.ResizeFocusMember(b, 320, 160)))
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
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS,
            (rig.controller.request(ShellDesktopCommand.ResizeFocusMember(a, 320, 160)) as ShellCommandResult.Rejected).reason)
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
        assertEquals(28, column.widthCells)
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
                desktopSlot(a, height = 8, locked = true), desktopSlot(b, height = 12, locked = true),
                width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.ReorderTiledMember(a, 1))
            as ShellCommandResult.Preview
        val column = preview.plan.topology.rows.single().columns.single()
        assertEquals(ShellColumnId(1), column.id)
        assertEquals(28, column.widthCells)
        assertEquals(listOf(b, a), column.members.map { it.id })
        assertEquals(listOf(12, 8), column.members.map { it.heightCells })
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
        assertEquals(28, row.columns[1].widthCells)
        assertTrue("a split is a preview, never a real resize", rig.port.requested.isEmpty())
    }

    @Test fun aSplitHonoursTheRealMaximumHeight() {
        val rig = Rig(desktopFact(a, maxHeight = 256), desktopFact(b))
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
}
