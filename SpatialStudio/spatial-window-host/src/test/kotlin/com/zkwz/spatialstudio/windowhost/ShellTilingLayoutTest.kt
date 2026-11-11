package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTilingLayoutTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")
    private val layout = ShellTilingLayout()
    private val reference = ShellPose(Vector3.ZERO)
    private val flat = DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f)

    private fun tiled(vararg rows: ShellDesktopRow, selected: WindowId? = null) =
        ShellDesktopSnapshot(mode = ShellDesktopMode.TILED, activeRow = rows.first().id, selected = selected)
            .withTopology(rows = rows.toList())

    private fun plan(snapshot: ShellDesktopSnapshot, facts: Map<WindowId, ShellWindowFacts>,
        preferences: DesktopPreferences = DesktopPreferences()): ShellPlanResult =
        layout.plan(ShellLayoutInput(snapshot, snapshot, 0, facts, reference, preferences))

    @Test fun sharedColumnWidthAndIntegerHeightsComeFromRealConstraints() {
        val facts = mapOf(a to desktopFact(a, width = 480), b to desktopFact(b, width = 320))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val column = solved.topology.rows.single().columns.single()
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, column.widthCells)
        assertEquals(listOf(10, 10), column.members.map { it.heightCells })
        val sharedWidth = (ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M * 400).toInt()
        assertEquals(sharedWidth, solved.windows.getValue(a).size.width)
        assertEquals(sharedWidth, solved.windows.getValue(b).size.width)
    }

    @Test fun editedHeightLockStaysExactWhileOtherMemberAbsorbs() {
        val facts = mapOf(a to desktopFact(a, height = 160), b to desktopFact(b, height = 192))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b, height = 12, locked = true))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val members = solved.topology.rows.single().columns.single().members
        assertEquals(8, members.first().heightCells)
        assertEquals(12, members.last().heightCells)
    }

    @Test fun allocationHonorsPreferenceOrderAndMinimums() {
        val result = layout.allocateHeights(
            intArrayOf(2, 2, 2), intArrayOf(10, 10, 10), intArrayOf(8, 3, 3), 10)
        assertEquals(listOf(6, 2, 2), result!!.toList())
        val locked = layout.allocateHeights(
            intArrayOf(2, 2, 2), intArrayOf(10, 10, 10), intArrayOf(6, 4, 4), 10, booleanArrayOf(true, false, false))
        assertEquals(listOf(6, 2, 2), locked!!.toList())
        assertNull(layout.allocateHeights(
            intArrayOf(8, 8, 8), intArrayOf(10, 10, 10), intArrayOf(10, 10, 10), 20))
    }

    @Test fun fixedContentKeepsNaturalPixelsAndPadsTheSlot() {
        val fixed = desktopFact(a, width = 160, height = 100, minWidth = 160, minHeight = 100, maxWidth = 160, maxHeight = 100)
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), mapOf(a to fixed)) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(ShellContentSize(160, 100), window.size)
        assertTrue(window.rect.width > window.size.width / fixed.pixelsPerMeter)
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, solved.topology.rows.single().columns.single().widthCells)
    }

    @Test fun fixedWidthStillResizesItsFlexibleHeight() {
        val facts = mapOf(a to desktopFact(a, width = 160, height = 160, minWidth = 160, maxWidth = 160))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), facts) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(160, window.size.width)
        assertEquals(10, solved.topology.rows.single().columns.single().members.single().heightCells)
        assertEquals(160, window.size.height)
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, solved.topology.rows.single().columns.single().widthCells)
    }

    @Test fun fixedHeightStillResizesItsFlexibleWidth() {
        val facts = mapOf(a to desktopFact(a, width = 480, height = 100, minHeight = 100, maxHeight = 100))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a,height=0)))), facts) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(100, window.size.height)
        assertEquals(ShellDesktopDefaults.MAX_HEIGHT, solved.topology.rows.single().columns.single().members.single().heightCells)
        assertEquals((ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M * 400).toInt(), window.size.width)
    }

    @Test fun frozenTransactionNeverChangesFlexiblePixels() {
        val facts = mapOf(a to desktopFact(a, width = 470, height = 150))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a,height=0))))
        val frozen = (layout.plan(ShellLayoutInput(snapshot, snapshot, 0, facts, reference, flat,
            allowResize = false)) as ShellPlanResult.Success).plan
        val column = frozen.topology.rows.single().columns.single()
        assertEquals(ShellContentSize(470, 150), frozen.windows.getValue(a).size)
        assertEquals(10, column.members.single().heightCells)
        // The ordinary plan takes the unified defaults; the freeze is the only difference.
        val resized = (plan(snapshot, facts, flat) as ShellPlanResult.Success).plan
        val resizedColumn = resized.topology.rows.single().columns.single()
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, resizedColumn.widthCells)
        assertEquals(ShellDesktopDefaults.MAX_HEIGHT, resizedColumn.members.single().heightCells)
        assertEquals((ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M * 400).toInt(),
            resized.windows.getValue(a).size.width)
        assertEquals((ShellDesktopDefaults.MAX_HEIGHT * ShellDesktopDefaults.CELL_M * 400).toInt(),
            resized.windows.getValue(a).size.height)
    }

    @Test fun revealingTheSecondWideWindowKeepsBothRealBodiesExpanded() {
        val row=desktopRow(1,desktopColumn(1,desktopSlot(a,height=20),width=29),
            desktopColumn(2,desktopSlot(b,height=20),width=40))
        val source=tiled(row,selected=b)
        val facts=mapOf(a to desktopFact(a,width=1160,height=800,ppm=1000f,maxWidth=2400,maxHeight=1400),
            b to desktopFact(b,width=1600,height=800,ppm=1000f,maxWidth=2400,maxHeight=1400))
        val input=ShellLayoutInput(source,source,0,facts,reference,DesktopPreferences(),
            navigation=ShellNavigation(reveal=b))
        val result=(layout.plan(input) as ShellPlanResult.Success).plan
        for(id in listOf(a,b)) {
            val member=result.windows.getValue(id)
            assertTrue(member.interactive)
            assertFalse(member.preview)
            assertNotNull(member.pose)
        }
        assertEquals(setOf(a,b),result.topology.membership.keys)
    }

    @Test fun minimizedMemberKeepsSlotMemoryButNeverPresentsABody() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b, minimized = true))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val column = solved.topology.rows.single().columns.single()
        assertEquals(10, column.members.last().heightCells)
        val bWindow = solved.windows.getValue(b)
        assertNull(bWindow.pose)
        assertFalse(bWindow.interactive)
        assertFalse(bWindow.preview)
        assertEquals(ShellDesktopDefaults.TITLE_M, bWindow.rect.height, 1e-6)
        assertNotNull(solved.windows.getValue(a).pose)
    }

    @Test fun outboardPanelsWidenTheSlotAndShiftTheBodyInsideIt() {
        val facts = mapOf(a to desktopFact(a, width = 160, height = 160, minWidth = 160, maxWidth = 160,
            accessoryRightM = .1))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), facts, flat) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        // The shared slot covers the unified default width even when the body plus panels is narrower.
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M, window.rect.width, 1e-6)
        assertEquals(ShellDesktopDefaults.TITLE_M + 10 * ShellDesktopDefaults.CELL_M, window.rect.height, 1e-6)
        // The presented pose is the body, shifted left of the slot centre by the panel offset.
        assertEquals(.05, window.rect.x - window.pose!!.position.x.toDouble(), .01)
    }

    @Test fun aClosedMemberLeavesNoGhostInTheNextAffectedSet() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val previous = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b)))), facts)
            as ShellPlanResult.Success).plan
        assertNotNull(previous.windows.getValue(b).pose)
        val next = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a))), selected = a), facts)
            as ShellPlanResult.Success).plan
        assertFalse(b in next.windows)
        assertFalse(b in affectedPlanWindows(previous, next.windows))
    }

    @Test fun wideningAColumnMovesFollowingColumns() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val base = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b))), selected = a)
        val first = (plan(base, facts) as ShellPlanResult.Success).plan
        val wider = base.withTopology(rows = listOf(base.topology.rows.single().copy(columns = listOf(
            base.topology.rows.single().columns.first().copy(widthCells = 31), base.topology.rows.single().columns.last()))))
        val second = (plan(wider, facts) as ShellPlanResult.Success).plan
        assertTrue(second.windows.getValue(b).rect.x > first.windows.getValue(b).rect.x)
    }

    @Test fun editedColumnOutsideSharedRangeIsRejected() {
        val facts = mapOf(a to desktopFact(a))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 100, locked = true)))
        val result = plan(snapshot, facts)
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellPlanResult.Rejected).reason)
    }

    @Test fun columnTallerThanRowIsRejectedWithItsMembers() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), desktopSlot(b), desktopSlot(c))))
        val result = plan(snapshot, facts)
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellPlanResult.Rejected).reason)
        assertEquals(setOf(a, b, c), result.windows.toSet())
    }
}
