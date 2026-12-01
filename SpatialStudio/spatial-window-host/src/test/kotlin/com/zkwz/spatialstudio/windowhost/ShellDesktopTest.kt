package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellDesktopTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")

    private val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
    private val topology = tiledTopology(row, active = row.id, selected = a)

    @Test fun restoredPublicModeStartsWithEmptyContainerAndValidTopology() {
        for (mode in listOf(ShellDesktopMode.FREEFORM, ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            val desktop = ShellDesktop(initialMode = ShellDesktopMode.restorePublicMode(mode.name)) { true }
            val initial = desktop.state.value
            assertEquals(mode, initial.mode)
            assertTrue(initial.membership.isEmpty())
            assertTrue(desktop.canCommit(initial.revision, initial))
            if (mode == ShellDesktopMode.TILED) {
                assertEquals(initial.rows.single().id, initial.activeRow)
                assertTrue(desktop.workspaceId() != initial.activeRow)
            } else assertTrue(initial.rows.isEmpty())
        }
        assertEquals(ShellDesktopMode.FREEFORM, ShellDesktopMode.restorePublicMode(null))
        assertEquals(ShellDesktopMode.FREEFORM, ShellDesktopMode.restorePublicMode("FOCUS"))
    }

    @Test fun onlyCommittedModeChangesPublishLayoutMemoryAndClosingMembersKeepsIt() {
        val saved = mutableListOf<ShellDesktopMode>()
        val desktop = ShellDesktop(onModeCommitted = { saved += it }) { true }
        assertTrue(desktop.commit(0, topology))
        assertEquals(listOf(ShellDesktopMode.TILED), saved)
        assertFalse(desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.CANOPY)))
        desktop.remove(a)
        assertEquals(ShellDesktopMode.TILED, desktop.state.value.mode)
        assertTrue(desktop.state.value.membership.isEmpty())
        assertEquals(listOf(ShellDesktopMode.TILED), saved)
        val revision = desktop.state.value.revision
        assertTrue(desktop.commit(revision, ShellDesktopSnapshot(mode = ShellDesktopMode.CANOPY)))
        assertEquals(listOf(ShellDesktopMode.TILED, ShellDesktopMode.CANOPY), saved)
        assertTrue(desktop.commit(desktop.state.value.revision, ShellDesktopSnapshot()))
        assertEquals(ShellDesktopMode.FREEFORM, saved.last())
    }

    @Test fun commitRejectsStaleOrInvalidTopologyWithoutPublishing() {
        val desktop = ShellDesktop { true }
        assertTrue(desktop.commit(0, topology))
        assertEquals(1, desktop.state.value.revision)
        assertFalse(desktop.commit(0, topology))
        assertFalse(desktop.commit(desktop.state.value.revision, topology.copy(activeRow = null)))
        assertFalse(desktop.commit(desktop.state.value.revision, topology.withTopology(rows = emptyList())))
        assertEquals(1, desktop.state.value.revision)
    }

    @Test fun stateOnlyPublicationSharesTheValidatedTopologyIndex() {
        val desktop = ShellDesktop { true }
        assertTrue(desktop.commit(0, topology))
        val committed = desktop.state.value
        val selected = committed.copy(selected = b)
        assertTrue(desktop.commit(committed.revision, selected))
        val after = desktop.state.value
        assertEquals(committed.revision + 1, after.revision)
        assertEquals(b, after.selected)
        assertSame(committed.topology, after.topology)
        assertSame(committed.membership, after.membership)
        assertEquals(ShellMembership.Tiled(row.id, ShellColumnId(1)), after.membership[a])
    }

    @Test fun stateOnlyCommitRejectsAClosedSelection() {
        val live = mutableSetOf(a, b)
        val desktop = ShellDesktop { it in live }
        assertTrue(desktop.commit(0, topology))
        val committed = desktop.state.value
        live.remove(b)
        assertFalse(desktop.commit(committed.revision, committed.copy(selected = b)))
        assertEquals(committed.revision, desktop.state.value.revision)
    }

    @Test fun withTopologyReusesTheSnapshotAndRebuildsOnlyRealStructure() {
        assertSame(topology, topology.withTopology())
        val split = topology.withTopology(rows = listOf(row.copy(columns = listOf(
            desktopColumn(1, desktopSlot(a), width = 30), desktopColumn(2, desktopSlot(b), width = 30)))))
        assertEquals(setOf(a, b), split.membership.keys)
        assertEquals(ShellMembership.Tiled(row.id, ShellColumnId(2)), split.membership[b])
    }

    @Test fun identicalCommitKeepsRevisionAndRealCloseDropsMembership() {
        val desktop = ShellDesktop { true }
        assertTrue(desktop.commit(0, topology))
        val committed = desktop.state.value
        assertTrue(desktop.commit(committed.revision, topology))
        assertEquals(1, desktop.state.value.revision)
        desktop.remove(a)
        val after = desktop.state.value
        assertEquals(ShellDesktopMode.TILED, after.mode)
        assertTrue(after.membership.isEmpty())
        assertEquals(null, after.selected)
    }

    @Test fun affectedSetIgnoresColdWindowsAndDetectsMoves() {
        val previous = desktopPlan(0, topology = topology, windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3(0f, 0f, 0f))),
            b to plannedWindow(b, null),
        ))
        val nextWindows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3(.4f, 0f, 0f))),
            b to plannedWindow(b, null),
            c to plannedWindow(c, ShellPose(Vector3(-.2f, 0f, 0f))),
        )
        val affected = affectedPlanWindows(previous, nextWindows)
        assertEquals(setOf(a, c), affected)
    }

    @Test fun exactlyOneEmptyWorkspaceIsAllowedOnlyWhileActive() {
        val desktop = ShellDesktop { true }
        val empty = desktopRow(2)
        val active = tiledTopology(empty, active = empty.id, selected = null)
        assertTrue(desktop.commit(0, active))
        val revision = desktop.state.value.revision
        val twoEmpty = active.withTopology(rows = listOf(empty, desktopRow(3)))
        assertFalse(desktop.commit(revision, twoEmpty.copy(activeRow = empty.id)))
        val emptyBehind = active.withTopology(rows = listOf(empty, row))
            .copy(activeRow = row.id, selected = a)
        assertFalse(desktop.commit(revision, emptyBehind))
        assertEquals(revision, desktop.state.value.revision)
    }

    @Test fun visibilityAndEdgeFadeChangesAreAffected() {
        val previous = desktopPlan(0, topology = topology, windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3.ZERO), interactive = true)))
        val faded = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO), interactive = true)
            .copy(visibility = .5f,
                edgeFade = ModelEdgeFade(horizontal = ModelHorizontalEdge.LEFT, fraction = .5f)))
        assertEquals(setOf(a), affectedPlanWindows(previous, faded))
    }

    @Test fun contentSizeChangeIsAffectedEvenWhenPoseIsStable() {
        val previous = desktopPlan(0, topology = topology, windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO))))
        val resized = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140)))
        assertEquals(setOf(a), affectedPlanWindows(previous, resized))
    }
}
