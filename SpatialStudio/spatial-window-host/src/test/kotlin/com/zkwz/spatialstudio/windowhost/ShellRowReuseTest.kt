package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Consumer behaviour of the row-reuse boundary: a row whose column list was already solved keeps
 * its slots without re-reading its facts, while real closes and invalidated rows still re-solve.
 */
class ShellRowReuseTest {
    private val a = WindowId("row-reuse-a")
    private val b = WindowId("row-reuse-b")
    private val c = WindowId("row-reuse-c")
    private val d = WindowId("row-reuse-d")
    private val layout = ShellTilingLayout()
    private val reference = ShellPose(Vector3.ZERO)
    private val preferences = DesktopPreferences()
    private val row1 = ShellWorkspaceId(1)
    private val row2 = ShellWorkspaceId(2)

    private fun tiled(rows: List<ShellDesktopRow>) =
        ShellDesktopSnapshot(mode = ShellDesktopMode.TILED, activeRow = rows.first().id).withTopology(rows = rows)

    private fun baseRows() = listOf(
        desktopRow(1, desktopColumn(1, desktopSlot(a))),
        desktopRow(2, desktopColumn(2, desktopSlot(b)), desktopColumn(3, desktopSlot(c))),
    )

    private fun baseFacts() = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))

    private fun plan(source: ShellDesktopSnapshot, target: ShellDesktopSnapshot = source,
        facts: Map<WindowId, ShellWindowFacts>, seed: ShellDesktopPlan? = null,
        invalidated: Set<WindowId> = emptySet(), allowResize: Boolean = true): ShellPlanResult =
        layout.plan(ShellLayoutInput(source, target, 0, facts, reference, preferences,
            geometrySource = seed, invalidated = invalidated, allowResize = allowResize))

    private fun success(result: ShellPlanResult): ShellDesktopPlan {
        assertTrue("unexpected rejection: $result", result is ShellPlanResult.Success)
        return (result as ShellPlanResult.Success).plan
    }

    @Test fun oneEditedRowKeepsTheOtherRowsSolvedSlotsWithoutItsFacts() {
        val seed = success(plan(tiled(baseRows()), facts = baseFacts()))
        val seedGeometry = checkNotNull(seed.tiledGeometry)
        // Only the edited row changes structurally; the untouched row is the very object it was solved as.
        val editedRow = desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(4, desktopSlot(d)))
        val edited = seed.topology.withTopology(rows = listOf(editedRow, seed.topology.rows[1]))

        // The lower row is hidden: its solved slots survive without any live endpoint facts.
        val next = success(plan(edited, facts = mapOf(a to desktopFact(a), d to desktopFact(d)), seed = seed))
        val geometry = checkNotNull(next.tiledGeometry)

        assertEquals(2, next.topology.rows[0].columns.size)
        assertEquals(seedGeometry.rows.getValue(row2).ids, geometry.rows.getValue(row2).ids)
        assertEquals(seedGeometry.rows.getValue(row2).rects, geometry.rows.getValue(row2).rects)
        assertEquals(seedGeometry.rows.getValue(row2).arcs, geometry.rows.getValue(row2).arcs)
        assertEquals(seed.windows.getValue(b).size, next.windows.getValue(b).size)
        assertEquals(seed.windows.getValue(b).rect, next.windows.getValue(b).rect)
        assertEquals(seed.windows.getValue(c).size, next.windows.getValue(c).size)
    }

    @Test fun navigationStillProjectsAReusedRowFromItsLiveFacts() {
        val seed = success(plan(tiled(baseRows()), facts = baseFacts()))
        val editedRow = desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(4, desktopSlot(d)))
        val edited = seed.topology.withTopology(rows = listOf(editedRow, seed.topology.rows[1]))
        val next = success(plan(edited, facts = baseFacts() + mapOf(d to desktopFact(d)), seed = seed))
        val geometry = checkNotNull(next.tiledGeometry)

        val target = edited.copy(activeRow = row2)
        val navigation = success(layout.reproject(ShellLayoutInput(target, target, 0,
            baseFacts() + mapOf(d to desktopFact(d)), reference, preferences,
            navigation = ShellNavigation(reveal = c)), geometry))

        val revealed = navigation.windows.getValue(c)
        assertTrue("the revealed target becomes interactive", revealed.interactive)
        assertFalse(revealed.preview)
        assertNotNull(revealed.pose)
        assertEquals(seed.windows.getValue(c).size, revealed.size)
        assertEquals(seed.windows.getValue(c).rect, revealed.rect)
        // The row above the active row is visible and keeps its solved size.
        assertNotNull(navigation.windows.getValue(a).pose)
        assertEquals(1f, navigation.windows.getValue(a).visibility, 0f)
        assertEquals(next.windows.getValue(a).size, navigation.windows.getValue(a).size)
    }

    @Test fun invalidatedRowRereadsItsFactsInsteadOfTheCachedSlots() {
        val seed = success(plan(tiled(baseRows()), facts = baseFacts()))
        val seedGeometry = checkNotNull(seed.tiledGeometry)
        val cachedWidth = seed.topology.rows[1].columns.first().slot.widthCells

        val changed = mapOf(
            a to desktopFact(a),
            b to desktopFact(b, maxWidth = 420, minimized = true),
            c to desktopFact(c))
        // The invalidated row is re-solved; the visible row above is reused but still projected.
        val next = success(plan(seed.topology, seed.topology.copy(activeRow = row2), facts = changed,
            seed = seed, invalidated = setOf(b)))
        val solved = next.topology.rows[1].columns.first()

        assertTrue("the real maxWidth now decides this member", solved.slot.widthCells < cachedWidth)
        assertNull("the minimized member presents no body", next.windows.getValue(b).pose)
        assertFalse(next.windows.getValue(b).interactive)
        assertEquals(ShellDesktopDefaults.FREE_BOTTOM_M, next.windows.getValue(b).rect.height, 1e-6)
        // The untouched row was not solved again: its facts were absent from the request.
        assertEquals(seedGeometry.rows.getValue(row1).rects, checkNotNull(next.tiledGeometry).rows.getValue(row1).rects)
        assertEquals(seedGeometry.rows.getValue(row1).arcs, checkNotNull(next.tiledGeometry).rows.getValue(row1).arcs)
        assertEquals(seed.windows.getValue(a).size, next.windows.getValue(a).size)
    }

    @Test fun frozenTransactionsNeverBorrowSeedSlots() {
        val seed = success(plan(tiled(baseRows()), facts = baseFacts()))
        val current = mapOf(
            a to desktopFact(a, width = 470, height = 150),
            b to desktopFact(b, width = 470, height = 150),
            c to desktopFact(c, width = 470, height = 150))
        val next = success(plan(seed.topology, facts = current, seed = seed, allowResize = false))
        for (id in listOf(a, b, c))
            assertEquals("frozen pixels are the real current ones, not the seed slot",
                ShellContentSize(470, 150), next.windows.getValue(id).size)
    }

    @Test fun projectionWithoutAnActiveRowIsRejectedInsteadOfThrowing() {
        val seed = success(plan(tiled(baseRows()), facts = baseFacts()))
        val result = layout.reproject(ShellLayoutInput(seed.topology, seed.topology.copy(activeRow = null), 0,
            mapOf(a to desktopFact(a)), reference, preferences, navigation = ShellNavigation(reveal = a)),
            checkNotNull(seed.tiledGeometry))
        assertTrue(result is ShellPlanResult.Rejected)
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, (result as ShellPlanResult.Rejected).reason)
    }

    @Test fun withoutKeepsUniqueOwnershipAndDropsOnlyClosedContexts() {
        val firstRow = desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(4, desktopSlot(b)), focusU = 1.2)
        val secondRow = desktopRow(2, desktopColumn(2, desktopSlot(c)))
        val thirdRow = desktopRow(3)
        val tiled = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED, activeRow = firstRow.id, selected = b)
            .withTopology(rows = listOf(firstRow, secondRow, thirdRow))

        val afterClose = tiled.without(setOf(b))
        assertEquals(ShellDesktopMode.TILED, afterClose.mode)
        assertEquals(firstRow.id, afterClose.activeRow)
        assertEquals(setOf(a, c), afterClose.membership.keys)
        assertEquals(ShellMembership.Tiled(firstRow.id, ShellColumnId(1)), afterClose.membership[a])
        assertEquals(ShellMembership.Tiled(secondRow.id, ShellColumnId(2)), afterClose.membership[c])
        assertEquals(listOf(a), afterClose.activeMembers())
        assertNull(afterClose.selected)

        // An emptied track keeps its number and remains active, with its reading position reset.
        val cleared = tiled.without(setOf(a, b))
        assertEquals(listOf(desktopRow(1), secondRow, thirdRow), cleared.rows)
        assertEquals(firstRow.id, cleared.activeRow)
        assertTrue(cleared.activeMembers().isEmpty())
        assertNull(cleared.selected)
        assertEquals(setOf(c), cleared.membership.keys)
        assertEquals(listOf(c), cleared.copy(activeRow = secondRow.id).activeMembers())

        // A selected-only id owns no structure, so every managed member stays exactly where it was.
        val stranger = WindowId("row-reuse-stranger")
        val untouched = tiled.copy(selected = stranger).without(setOf(stranger))
        assertEquals(tiled.membership, untouched.membership)
        assertEquals(ShellDesktopMode.TILED, untouched.mode)
        assertNull(untouched.selected)

        val emptied = tiled.without(setOf(a, b, c))
        assertEquals(listOf(desktopRow(1), desktopRow(2), desktopRow(3)), emptied.rows)
        assertEquals(ShellDesktopMode.TILED, emptied.mode)
        assertTrue(emptied.membership.isEmpty())
        assertEquals(tiled.activeRow, emptied.activeRow)
    }

    @Test fun withoutDropsOnlyTheEmptiedFocusTask() {
        val first = desktopTask(1, desktopTaskMember(a), desktopTaskMember(b))
        val second = desktopTask(2, desktopTaskMember(c))
        val focus = ShellDesktopSnapshot(mode = ShellDesktopMode.FOCUS, activeTask = first.id, selected = b)
            .withTopology(tasks = listOf(first, second))

        val afterClose = focus.without(setOf(a, b))
        assertEquals(ShellDesktopMode.FOCUS, afterClose.mode)
        assertEquals(second.id, afterClose.activeTask)
        assertEquals(setOf(c), afterClose.membership.keys)
        assertEquals(ShellMembership.Focus(second.id), afterClose.membership[c])
        assertEquals(listOf(c), afterClose.activeMembers())
        assertNull(afterClose.selected)
    }
}
