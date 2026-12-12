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
    private val flat = DesktopPreferences()

    private fun tiled(vararg rows: ShellDesktopRow, selected: WindowId? = null) =
        ShellDesktopSnapshot(mode = ShellDesktopMode.TILED, activeRow = rows.first().id, selected = selected)
            .withTopology(rows = rows.toList())



    private fun plan(snapshot: ShellDesktopSnapshot, facts: Map<WindowId, ShellWindowFacts>,
        preferences: DesktopPreferences = DesktopPreferences()): ShellPlanResult =
        layout.plan(ShellLayoutInput(snapshot, snapshot, 0, facts, reference, preferences))

    /** Ordered separation along the mid tangent: the right column must stay right of the left one. */
    private fun orderedGap(plan: ShellDesktopPlan, left: WindowId, right: WindowId,
        preferences: DesktopPreferences = DesktopPreferences()): Double {
        val row = plan.topology.rows.single()
        val geometry = checkNotNull(plan.tiledGeometry).rows.getValue(row.id)
        val viewport = ShellCurvedViewport(preferences)
        val band = plan.tiledGeometry?.tracks?.get(row.id)
            ?: ShellTrackLayout.layout(1, 0, preferences.layoutDistanceM.toDouble())[0]
        val i = geometry.positions.getValue(left)
        val j = geometry.positions.getValue(right)
        // The layout solves each pair in its own local frame: left at 0, right at the step.
        val step = geometry.arcs[j] - geometry.arcs[i]
        val axis = viewport.trackPoint(step / 2, 0.0, 0.0, band)
            .rotation.rotateVector(Vector3(1f, 0f, 0f))
        val length = kotlin.math.hypot(axis.x.toDouble(), axis.z.toDouble())
        val tx = axis.x / length
        val tz = axis.z / length
        var rightmostLeft = Double.NEGATIVE_INFINITY
        var leftmostRight = Double.POSITIVE_INFINITY
        for (corner in corners(viewport, band, 0.0, 0.0, geometry.rects[i]))
            rightmostLeft = maxOf(rightmostLeft, corner.first * tx + corner.second * tz)
        for (corner in corners(viewport, band, 0.0, step, geometry.rects[j]))
            leftmostRight = minOf(leftmostRight, corner.first * tx + corner.second * tz)
        return (leftmostRight - rightmostLeft) / viewport.trackPoint(step / 2, 0.0, 0.0, band).scale
    }

    /**
     * Smallest angular clearance from the fixed reading eye over the three reference focuses the
     * layout guards: left column centred, right column centred and the midpoint.
     */
    private fun observationGap(plan: ShellDesktopPlan, left: WindowId, right: WindowId,
        preferences: DesktopPreferences = DesktopPreferences()): Double {
        val row = plan.topology.rows.single()
        val geometry = checkNotNull(plan.tiledGeometry).rows.getValue(row.id)
        val viewport = ShellCurvedViewport(preferences)
        val band = plan.tiledGeometry?.tracks?.get(row.id)
            ?: ShellTrackLayout.layout(1, 0, preferences.layoutDistanceM.toDouble())[0]
        val i = geometry.positions.getValue(left)
        val j = geometry.positions.getValue(right)
        val step = geometry.arcs[j] - geometry.arcs[i]
        var minimum = Double.POSITIVE_INFINITY
        for (focus in doubleArrayOf(0.0, step, step / 2)) {
            val a = span(viewport, band, focus, 0.0, geometry.rects[i]) ?: continue
            val b = span(viewport, band, focus, step, geometry.rects[j]) ?: continue
            minimum = minOf(minimum, (b.first - a.second) * minOf(a.third, b.third))
        }
        return minimum
    }

    private fun corners(viewport: ShellCurvedViewport, band: ShellRowTrack, focus: Double,
        u: Double, rect: ShellRect): List<Pair<Double, Double>> {
        val pose = viewport.trackPoint(u, rect.y, focus, band)
        val hw = (rect.width * pose.scale / 2).toFloat()
        val hh = (rect.height * pose.scale / 2).toFloat()
        val result = ArrayList<Pair<Double, Double>>(4)
        for (sy in 0..1) for (sx in 0..1) {
            val p = pose.position + pose.rotation.rotateVector(
                Vector3(if (sx == 0) -hw else hw, if (sy == 0) -hh else hh, 0f))
            result += p.x.toDouble() to p.z.toDouble()
        }
        return result
    }

    /** (left yaw, right yaw, nearest depth) of one rect as seen from the fixed reading eye. */
    private fun span(viewport: ShellCurvedViewport, band: ShellRowTrack, focus: Double,
        u: Double, rect: ShellRect): Triple<Double, Double, Double>? {
        val pose = viewport.trackPoint(u, rect.y, focus, band)
        val hw = (rect.width * pose.scale / 2).toFloat()
        val hh = (rect.height * pose.scale / 2).toFloat()
        var left = Double.POSITIVE_INFINITY
        var right = Double.NEGATIVE_INFINITY
        var near = Double.POSITIVE_INFINITY
        for (sy in 0..1) for (sx in 0..1) {
            val p = pose.position + pose.rotation.rotateVector(
                Vector3(if (sx == 0) -hw else hw, if (sy == 0) -hh else hh, 0f))
            val depth = viewport.eyeDistanceM - p.z.toDouble()
            if (depth <= .1) return null
            val yaw = kotlin.math.atan2(p.x.toDouble(), depth)
            left = minOf(left, yaw)
            right = maxOf(right, yaw)
            near = minOf(near, depth)
        }
        return Triple(left, right, near)
    }

    @Test fun reducedHeightAndContinuousPreviewCenterTheActualOccupiedBlock() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val full = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a, height = 20), width = 28)))
        val source = (plan(full, facts, flat) as ShellPlanResult.Success).plan
        val short = full.withTopology(rows = listOf(full.rows.single().copy(columns = listOf(
            full.rows.single().columns.single().copy(slot = desktopSlot(a, height = 8, locked = true))))))
        val committed = (plan(short, facts, flat) as ShellPlanResult.Success).plan
        assertEquals(0.0, committed.windows.getValue(a).rect.y, 1e-8)
        assertEquals(.32 + facts.getValue(a).bottomExtentM, committed.windows.getValue(a).rect.height, 1e-8)
        val preview = layout.previewSpan(ShellLayoutInput(source.topology, source.topology, 0, facts,
            reference, flat, geometrySource = source), source.tiledGeometry!!, ShellSpanPreview(a, 1.12f, .32f))
            as ShellPlanResult.Success
        assertEquals(0.0, preview.plan.windows.getValue(a).rect.y, 1e-8)
        assertEquals(committed.windows.getValue(a).rect.height, preview.plan.windows.getValue(a).rect.height, 1e-6)
    }

    @Test fun fixedNarrowBodiesDoNotReserveTheirOldWideIntegerSlotsOrHiddenCornerOutlines() {
        val facts = mapOf(a to desktopFact(a, width = 160, minWidth = 160, maxWidth = 160),
            b to desktopFact(b, width = 160, minWidth = 160, maxWidth = 160))
        val state = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a, height = 8), width = 28),
            desktopColumn(2, desktopSlot(b, height = 8), width = 28)))
        val result = (plan(state, facts, flat) as ShellPlanResult.Success).plan
        assertEquals(ModelWindowChrome.WIDTH_M.toDouble(), result.windows.getValue(a).rect.width, 1e-6)
        assertEquals(28, result.topology.rows.single().columns.first().slot.widthCells)
        assertTrue(orderedGap(result, a, b, flat) >= ShellDesktopDefaults.SNAP_STEP_M - 1e-5)
        assertTrue(observationGap(result, a, b, flat) >= -1e-5)
    }

    @Test fun defaultMemberWidthsAndIntegerHeightsComeFromRealConstraints() {
        val facts = mapOf(a to desktopFact(a, width = 480), b to desktopFact(b, width = 320))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val slots = solved.topology.rows.single().columns.map { it.slot }
        assertEquals(List(2) { ShellDesktopDefaults.DEFAULT_COLUMN_CELLS }, slots.map { it.widthCells })
        assertEquals(listOf(10, 10), slots.map { it.heightCells })
        val defaultWidth = (ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M * 400).toInt()
        assertEquals(defaultWidth, solved.windows.getValue(a).size.width)
        assertEquals(defaultWidth, solved.windows.getValue(b).size.width)
    }

    @Test fun editedHeightLockStaysExactWithoutResizingTheNeighbor() {
        val facts = mapOf(a to desktopFact(a, height = 160), b to desktopFact(b, height = 192))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b, height = 12, locked = true))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val slots = solved.topology.rows.single().columns.map { it.slot }
        assertEquals(10, slots.first().heightCells)
        assertEquals(12, slots.last().heightCells)
    }

    @Test fun fixedContentKeepsNaturalPixelsAndPadsTheSlot() {
        val fixed = desktopFact(a, width = 160, height = 100, minWidth = 160, minHeight = 100, maxWidth = 160, maxHeight = 100)
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), mapOf(a to fixed)) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(ShellContentSize(160, 100), window.size)
        assertTrue(window.rect.width > window.size.width / fixed.pixelsPerMeter)
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, solved.topology.rows.single().columns.single().slot.widthCells)
    }

    @Test fun fixedWidthStillResizesItsFlexibleHeight() {
        val facts = mapOf(a to desktopFact(a, width = 160, height = 160, minWidth = 160, maxWidth = 160))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), facts) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(160, window.size.width)
        assertEquals(10, solved.topology.rows.single().columns.single().slot.heightCells)
        assertEquals(160, window.size.height)
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, solved.topology.rows.single().columns.single().slot.widthCells)
    }

    @Test fun fixedHeightStillResizesItsFlexibleWidth() {
        val facts = mapOf(a to desktopFact(a, width = 480, height = 100, minHeight = 100, maxHeight = 100))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a,height=0)))), facts) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        assertEquals(100, window.size.height)
        assertEquals(ShellDesktopDefaults.MAX_HEIGHT, solved.topology.rows.single().columns.single().slot.heightCells)
        assertEquals((ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M * 400).toInt(), window.size.width)
    }

    @Test fun frozenTransactionNeverChangesFlexiblePixels() {
        val facts = mapOf(a to desktopFact(a, width = 470, height = 150))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a,height=0))))
        val frozen = (layout.plan(ShellLayoutInput(snapshot, snapshot, 0, facts, reference, flat,
            allowResize = false)) as ShellPlanResult.Success).plan
        val column = frozen.topology.rows.single().columns.single()
        assertEquals(ShellContentSize(470, 150), frozen.windows.getValue(a).size)
        assertEquals(10, column.slot.heightCells)
        // The ordinary plan takes the unified defaults; the freeze is the only difference.
        val resized = (plan(snapshot, facts, flat) as ShellPlanResult.Success).plan
        val resizedColumn = resized.topology.rows.single().columns.single()
        assertEquals(ShellDesktopDefaults.DEFAULT_COLUMN_CELLS, resizedColumn.slot.widthCells)
        assertEquals(ShellDesktopDefaults.MAX_HEIGHT, resizedColumn.slot.heightCells)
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
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b))))
        val solved = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val column = solved.topology.rows.single().columns.last()
        assertEquals(10, column.slot.heightCells)
        val bWindow = solved.windows.getValue(b)
        assertNull(bWindow.pose)
        assertFalse(bWindow.interactive)
        assertFalse(bWindow.preview)
        assertEquals(ShellDesktopDefaults.FREE_BOTTOM_M, bWindow.rect.height, 1e-6)
        assertNotNull(solved.windows.getValue(a).pose)
    }

    @Test fun outboardPanelsWidenTheSlotAndShiftTheBodyInsideIt() {
        val facts = mapOf(a to desktopFact(a, width = 160, height = 160, minWidth = 160, maxWidth = 160,
            accessoryRightM = .1))
        val solved = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)))), facts, flat) as ShellPlanResult.Success).plan
        val window = solved.windows.getValue(a)
        // Integer width memory does not create blank space around a fixed-size body.
        assertEquals(.53, window.rect.width, 1e-6)
        assertEquals(ShellDesktopDefaults.FREE_BOTTOM_M + 10 * ShellDesktopDefaults.CELL_M, window.rect.height, 1e-6)
        // The presented pose is the body, shifted left of the slot centre by the panel offset.
        val right = maxOf(ModelWindowChrome.WIDTH_M.toDouble() / 2, .2 + .1)
        val left = maxOf(ModelWindowChrome.WIDTH_M.toDouble() / 2, .2)
        assertEquals(-(right - left) / 2, window.pose!!.position.x.toDouble(), 1e-3)
    }

    @Test fun aClosedMemberLeavesNoGhostInTheNextAffectedSet() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val previous = (plan(tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b)))), facts)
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
            base.topology.rows.single().columns.first().let { it.copy(slot = it.slot.copy(widthCells = 31)) }, base.topology.rows.single().columns.last()))))
        val second = (plan(wider, facts) as ShellPlanResult.Success).plan
        assertTrue(second.windows.getValue(b).rect.x > first.windows.getValue(b).rect.x)
    }

    @Test fun editedMemberOutsideItsOwnWidthRangeIsRejected() {
        val facts = mapOf(a to desktopFact(a))
        val snapshot = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 100, locked = true)))
        val result = plan(snapshot, facts)
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellPlanResult.Rejected).reason)
    }

    @Test fun threeEqualColumnsKeepTheRealEdgeGap() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b)), desktopColumn(3, desktopSlot(c))))
        val first = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val geometry = checkNotNull(first.tiledGeometry)
        val centered = layout.reproject(ShellLayoutInput(first.topology, first.topology, first.metadataRevision,
            facts, reference, DesktopPreferences(), navigation = ShellNavigation(center = b)), geometry)
        assertTrue(centered is ShellPlanResult.Success)
        val plan = (centered as ShellPlanResult.Success).plan
        assertTrue(observationGap(plan, a, b) >= -1e-5)
        assertTrue(observationGap(plan, b, c) >= -1e-5)
        assertTrue("the right column never crosses the left one",
            orderedGap(plan, a, b) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
        assertTrue("the right column never crosses the left one",
            orderedGap(plan, b, c) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
        for (id in listOf(a, b, c)) assertNotNull(plan.windows.getValue(id).pose)
    }

    @Test fun differentWidthsKeepTheRealEdgeGap() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 20),
            desktopColumn(2, desktopSlot(b), width = 28),
            desktopColumn(3, desktopSlot(c), width = 36)))
        val first = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val geometry = checkNotNull(first.tiledGeometry)
        val centered = layout.reproject(ShellLayoutInput(first.topology, first.topology, first.metadataRevision,
            facts, reference, DesktopPreferences(), navigation = ShellNavigation(center = b)), geometry)
        val plan = (centered as ShellPlanResult.Success).plan
        assertTrue(observationGap(plan, a, b) >= -1e-5)
        assertTrue(observationGap(plan, b, c) >= -1e-5)
        assertTrue(orderedGap(plan, a, b) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
        assertTrue(orderedGap(plan, b, c) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
    }

    @Test fun resizingAColumnRecomputesTheArcGap() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val base = tiled(desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b))), selected = a)
        val first = (plan(base, facts) as ShellPlanResult.Success).plan
        val wider = base.withTopology(rows = listOf(base.topology.rows.single().copy(columns = listOf(
            base.topology.rows.single().columns.first().let { it.copy(slot = it.slot.copy(widthCells = 31)) },
            base.topology.rows.single().columns.last()))))
        val second = (plan(wider, facts) as ShellPlanResult.Success).plan
        assertTrue(second.windows.getValue(b).rect.x > first.windows.getValue(b).rect.x)
        assertTrue(observationGap(second, a, b) >= -1e-5)
        assertTrue(orderedGap(second, a, b) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
    }

    @Test fun mixedHeightsKeepColumnsSeparated() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a, height = 10)), desktopColumn(2, desktopSlot(b, height = 8)),
            desktopColumn(3, desktopSlot(c, height = 12))))
        val result = plan(snapshot, facts)
        assertTrue(result is ShellPlanResult.Success)
        val plan = (result as ShellPlanResult.Success).plan
        val row = plan.topology.rows.single()
        val geometry = checkNotNull(plan.tiledGeometry).rows.getValue(row.id)
        assertTrue(geometry.arcs[geometry.positions.getValue(c)] > geometry.arcs[geometry.positions.getValue(a)])
        assertNotNull(plan.windows.getValue(a).pose)
        assertNotNull(plan.windows.getValue(c).pose)
    }

    @Test fun fiveColumnsKeepThreeSolidAndFadeTheSecondNeighbors() {
        val ids = (0 until 6).map { WindowId("fade-$it") }
        val facts = ids.associateWith { desktopFact(it) }
        val columns = ids.mapIndexed { index, id -> desktopColumn(index + 1L, desktopSlot(id)) }.toTypedArray()
        val first = (plan(tiled(desktopRow(1, *columns)), facts) as ShellPlanResult.Success).plan
        val centered = layout.reproject(ShellLayoutInput(first.topology, first.topology, first.metadataRevision,
            facts, reference, DesktopPreferences(), navigation = ShellNavigation(center = ids[2])),
            checkNotNull(first.tiledGeometry))
        assertTrue(centered is ShellPlanResult.Success)
        val plan = (centered as ShellPlanResult.Success).plan
        for (index in ids.indices) {
            val window = plan.windows.getValue(ids[index])
            when (index) {
                0, 4 -> {
                    assertTrue("second neighbor stays presented", window.interactive)
                    assertEquals(1f, window.visibility, 0f)
                    assertEquals(if (index == 0) ModelHorizontalEdge.LEFT else ModelHorizontalEdge.RIGHT,
                        window.edgeFade?.horizontal)
                    assertEquals(.5f, window.edgeFade?.fraction)
                }
                1, 2, 3 -> {
                    assertTrue("the focus and its first neighbors stay solid", window.interactive)
                    assertNull(window.edgeFade)
                    assertEquals(1f, window.visibility, 0f)
                }
                else -> {
                    assertFalse("the third neighbor is hidden", window.interactive)
                    assertNull(window.pose)
                    assertEquals(0f, window.visibility, 0f)
                }
            }
        }
    }

    @Test fun focusingTheRightEdgeFadesTheSecondColumnOnTheLeft() {
        val ids = (0 until 3).map { WindowId("edge3-$it") }
        val facts = ids.associateWith { desktopFact(it) }
        val columns = ids.mapIndexed { index, id -> desktopColumn(index + 1L, desktopSlot(id)) }.toTypedArray()
        val first = (plan(tiled(desktopRow(1, *columns)), facts) as ShellPlanResult.Success).plan
        val centered = layout.reproject(ShellLayoutInput(first.topology, first.topology, first.metadataRevision,
            facts, reference, DesktopPreferences(), navigation = ShellNavigation(center = ids[2])),
            checkNotNull(first.tiledGeometry))
        assertTrue(centered is ShellPlanResult.Success)
        val plan = (centered as ShellPlanResult.Success).plan
        assertEquals(ModelHorizontalEdge.LEFT, plan.windows.getValue(ids[0]).edgeFade?.horizontal)
        assertEquals(.5f, plan.windows.getValue(ids[0]).edgeFade?.fraction)
        assertNull(plan.windows.getValue(ids[1]).edgeFade)
        assertNull(plan.windows.getValue(ids[2]).edgeFade)
    }

    @Test fun fourColumnsFadeTheSecondNeighborForEveryFocus() {
        val ids = (0 until 4).map { WindowId("edge4-$it") }
        val facts = ids.associateWith { desktopFact(it) }
        val columns = ids.mapIndexed { index, id -> desktopColumn(index + 1L, desktopSlot(id)) }.toTypedArray()
        val first = (plan(tiled(desktopRow(1, *columns)), facts) as ShellPlanResult.Success).plan
        val geometry = checkNotNull(first.tiledGeometry)
        fun centeredAt(index: Int): ShellDesktopPlan {
            val result = layout.reproject(ShellLayoutInput(first.topology, first.topology, first.metadataRevision,
                facts, reference, DesktopPreferences(), navigation = ShellNavigation(center = ids[index])), geometry)
            assertTrue(result is ShellPlanResult.Success)
            return (result as ShellPlanResult.Success).plan
        }
        val atA = centeredAt(0)
        assertEquals(ModelHorizontalEdge.RIGHT, atA.windows.getValue(ids[2]).edgeFade?.horizontal)
        val atB = centeredAt(1)
        assertEquals(ModelHorizontalEdge.RIGHT, atB.windows.getValue(ids[3]).edgeFade?.horizontal)
        val atC = centeredAt(2)
        assertEquals(ModelHorizontalEdge.LEFT, atC.windows.getValue(ids[0]).edgeFade?.horizontal)
        val atD = centeredAt(3)
        assertEquals(ModelHorizontalEdge.LEFT, atD.windows.getValue(ids[1]).edgeFade?.horizontal)
    }

    @Test fun resizingAnyColumnKeepsTheReadingColumnCenteredInBothPreviewAndFullSolve() {
        val facts = listOf(a, b, c).associateWith { desktopFact(it) }
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28),
            desktopColumn(3, desktopSlot(c), width = 28)))
        val initial = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val centered = (layout.reproject(ShellLayoutInput(initial.topology, initial.topology, 0,
            facts, reference, flat, navigation = ShellNavigation(center = b)), initial.tiledGeometry!!)
            as ShellPlanResult.Success).plan
        val source = centered.topology
        val row = source.rows.single()
        val geometry = centered.tiledGeometry!!
        for (edited in listOf(a, b, c)) for (width in listOf(20, 36)) {
            val draft = ShellSpanPreview(edited, (width * ShellDesktopDefaults.CELL_M).toFloat(), .4f)
            val preview = (layout.previewSpan(ShellLayoutInput(source, source, 0, facts,
                reference, flat, geometrySource = centered), geometry, draft) as ShellPlanResult.Success).plan
            val columns = row.columns.map { column ->
                if (column.slot.id == edited) column.copy(slot = column.slot.copy(widthCells = width)) else column
            }
            val target = source.withTopology(rows = listOf(row.copy(columns = columns)))
            // Invalidating slot reuse must not discard the committed reading coordinates.
            for (reuse in listOf(false, true)) {
                val solved = (layout.plan(ShellLayoutInput(source, target, 0, facts, reference, flat,
                    geometrySource = centered, reuseGeometry = reuse)) as ShellPlanResult.Success).plan
                for (result in listOf(preview, solved)) {
                    val current = result.tiledGeometry!!.rows.getValue(row.id)
                    assertEquals(current.arcs[current.positions.getValue(b)],
                        result.topology.rows.single().focusU, 1e-9)
                    val pose = reference.relative(result.windows.getValue(b).pose!!)
                    assertEquals("the reading body stays on the central axis", 0f, pose.position.x, 1e-5f)
                    val normal = pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
                    assertEquals("no residual yaw after changing widths", 0f, normal.x, 1e-5f)
                    assertEquals(1f, normal.z, 1e-5f)
                }
            }
            assertEquals(row.focusU, source.rows.single().focusU, 0.0)
            assertTrue(preview.topology.membership === source.membership)
        }
    }

    @Test fun insertingColumnsBeforeOrAfterTheReadingColumnKeepsItsBodyFacingCentre() {
        val added=WindowId("inserted")
        val facts=listOf(a,b,c,added).associateWith {desktopFact(it)}
        val snapshot=tiled(desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),
            desktopColumn(2,desktopSlot(b),width=28),desktopColumn(3,desktopSlot(c),width=28)))
        val initial=(plan(snapshot,facts) as ShellPlanResult.Success).plan
        val centered=(layout.reproject(ShellLayoutInput(initial.topology,initial.topology,0,facts,
            reference,flat,navigation=ShellNavigation(center=b)),initial.tiledGeometry!!) as ShellPlanResult.Success).plan
        val row=centered.topology.rows.single()
        for(index in 0..3) for(reuse in listOf(false,true)) {
            val columns=row.columns.toMutableList().apply {add(index,desktopColumn(4,desktopSlot(added),width=20))}
            val target=centered.topology.withTopology(rows=listOf(row.copy(columns=columns)))
            val result=(layout.plan(ShellLayoutInput(centered.topology,target,0,facts,reference,flat,
                geometrySource=centered,reuseGeometry=reuse)) as ShellPlanResult.Success).plan
            val geometry=result.tiledGeometry!!.rows.getValue(row.id)
            assertEquals(geometry.arcs[geometry.positions.getValue(b)],result.topology.rows.single().focusU,1e-9)
            val body=reference.relative(result.windows.getValue(b).pose!!)
            assertEquals(0f,body.position.x,1e-5f)
            assertEquals(0f,body.rotation.rotateVector(Vector3(0f,0f,1f)).x,1e-5f)
        }
    }

    @Test fun removingMembersCentersASurvivingColumnInsteadOfTheVacatedReadingPosition() {
        val facts=listOf(a,b,c).associateWith {desktopFact(it)}
        val snapshot=tiled(desktopRow(1,desktopColumn(1,desktopSlot(a),width=38),
            desktopColumn(2,desktopSlot(b),width=28),desktopColumn(3,desktopSlot(c),width=28)))
        val initial=(plan(snapshot,facts) as ShellPlanResult.Success).plan
        val cases=listOf(Triple(b,setOf(b),a),Triple(b,setOf(c),b),Triple(a,setOf(a),b),Triple(c,setOf(c),b),
            Triple(b,setOf(a),b),Triple(a,setOf(b,c),a),Triple(b,setOf(a,b),c),
            Triple(c,setOf(b,c),a),Triple(a,setOf(a,b),c))
        for((reading,removed,expected) in cases) for(reuse in listOf(false,true)) {
            val centered=(layout.reproject(ShellLayoutInput(initial.topology,initial.topology,0,facts,
                reference,flat,navigation=ShellNavigation(center=reading)),initial.tiledGeometry!!) as ShellPlanResult.Success).plan
            val target=centered.topology.without(removed)
            val result=(layout.plan(ShellLayoutInput(target,target,0,facts - removed,reference,flat,
                geometrySource=centered,reuseGeometry=reuse)) as ShellPlanResult.Success).plan
            val row=result.topology.rows.single()
            val geometry=result.tiledGeometry!!.rows.getValue(row.id)
            assertEquals(geometry.arcs[geometry.positions.getValue(expected)],row.focusU,1e-9)
            val body=reference.relative(result.windows.getValue(expected).pose!!)
            assertEquals(0f,body.position.x,1e-5f)
            assertEquals(0f,body.rotation.rotateVector(Vector3(0f,0f,1f)).x,1e-5f)
        }
    }

    @Test fun removalDoesNotChooseAMinimizedSurvivorAsTheNewReadingCentre() {
        val facts=listOf(a,b,c).associateWith {desktopFact(it)}
        val snapshot=tiled(desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),
            desktopColumn(2,desktopSlot(b),width=28),desktopColumn(3,desktopSlot(c),width=28)))
        val source=(plan(snapshot,facts) as ShellPlanResult.Success).plan
        val result=(layout.plan(ShellLayoutInput(source.topology,source.topology.without(setOf(a)),0,
            facts+(b to facts.getValue(b).copy(minimized=true)),reference,flat,geometrySource=source))
            as ShellPlanResult.Success).plan
        val row=result.topology.rows.single()
        val geometry=result.tiledGeometry!!.rows.getValue(row.id)
        assertEquals(geometry.arcs[geometry.positions.getValue(c)],row.focusU,1e-9)
        assertEquals(0f,reference.relative(result.windows.getValue(c).pose!!).position.x,1e-5f)
    }

    @Test fun previewSpanPushesFollowingColumnsAndKeepsTopology() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28),
            desktopColumn(3, desktopSlot(c), width = 28)))
        val committed = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val input = ShellLayoutInput(committed.topology, committed.topology, 0, facts, reference, flat)
        val draft = ShellSpanPreview(a, 30 * ShellDesktopDefaults.CELL_M.toFloat(),
            10 * ShellDesktopDefaults.CELL_M.toFloat())
        val preview = (layout.previewSpan(input, checkNotNull(committed.tiledGeometry), draft)
            as ShellPlanResult.Success).plan
        assertTrue(preview.topology === committed.topology)
        assertEquals(28, preview.topology.rows.single().columns.first().slot.widthCells)
        // The slot is the visible envelope now: wider than the body but narrower than the old
        // corner-hit reserve, so the nominal gap is what the user actually sees.
        assertTrue(preview.windows.getValue(a).rect.width > 30 * ShellDesktopDefaults.CELL_M)
        assertTrue(preview.windows.getValue(a).rect.width <
            30 * ShellDesktopDefaults.CELL_M + 2 * ShellDesktopDefaults.FREE_SIDE_M)
        assertTrue(preview.windows.getValue(b).rect.left > committed.windows.getValue(b).rect.left)
    }

    @Test fun narrowPreviewKeepsTheFixedEnvelopeGap() {
        val facts = mapOf(a to desktopFact(a, minWidth = 160), b to desktopFact(b))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28)))
        val committed = (plan(snapshot, facts, flat) as ShellPlanResult.Success).plan
        val input = ShellLayoutInput(committed.topology, committed.topology, 0, facts, reference, flat)
        val draft = ShellSpanPreview(a, 12 * ShellDesktopDefaults.CELL_M.toFloat(),
            10 * ShellDesktopDefaults.CELL_M.toFloat())
        val preview = (layout.previewSpan(input, checkNotNull(committed.tiledGeometry), draft)
            as ShellPlanResult.Success).plan
        // The body can get very narrow; the painted frame still leaves the same visible gap as a
        // wide body instead of letting the two frames overlap.
        assertTrue(observationGap(preview, a, b, flat) >= -1e-5)
        assertTrue(orderedGap(preview, a, b, flat) >= ShellDesktopDefaults.TILED_GAP_M - 1e-3)
        assertTrue(preview.windows.getValue(a).rect.width > 12 * ShellDesktopDefaults.CELL_M)
    }

    @Test fun anEmptyActiveRowKeepsItsLowerNeighbourHiddenAndShowsOnlyABoundaryHint() {
        val empty = desktopRow(1)
        val occupied = desktopRow(2, desktopColumn(2, desktopSlot(a)))
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED,
            activeRow = empty.id, selected = null).withTopology(rows = listOf(empty, occupied))
        val plan = (plan(snapshot, mapOf(a to desktopFact(a))) as ShellPlanResult.Success).plan
        assertEquals(2, plan.topology.rows.size)
        val window = plan.windows.getValue(a)
        assertNull(window.pose)
        assertEquals(0f, window.visibility, 0f)
        assertFalse(window.interactive)
        assertNull(window.edgeFade)
        assertEquals(listOf(occupied.id), shellRowHints(plan).map { it.workspace })
    }

    @Test fun foldBoundaryUsesMaximumHeightNotTheShortWindowHeight() {
        val rows = listOf(
            desktopRow(1, desktopColumn(1, desktopSlot(a))),
            desktopRow(2, desktopColumn(2, desktopSlot(b))),
            desktopRow(3, desktopColumn(3, desktopSlot(c))))
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED,
            activeRow = rows[1].id, selected = b).withTopology(rows = rows)
        val plan = (plan(snapshot, mapOf(a to desktopFact(a), b to desktopFact(b, height = 80),
            c to desktopFact(c))) as ShellPlanResult.Success).plan
        val band = checkNotNull(plan.tiledGeometry).tracks.getValue(rows[1].id)
        assertEquals(ShellTrackLayout.HEIGHT_M, band.height, 0.0)
        assertEquals(-ShellTrackLayout.HEIGHT_M / 2, band.lowerY, 1e-9)
        assertEquals(ShellTrackLayout.HEIGHT_M / 2, band.upperY, 1e-9)
    }

    @Test fun fiveRowsExpandOnlyZeroAndPlusOneWithoutVerticalContentFades() {
        val ids = (0 until 5).map { WindowId("row-lane-$it") }
        val facts = ids.associateWith { desktopFact(it) }
        val rows = ids.mapIndexed { index, id ->
            desktopRow(index + 1L, desktopColumn(index + 1L, desktopSlot(id)))
        }
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED,
            activeRow = rows[2].id, selected = ids[2]).withTopology(rows = rows)
        val plan = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        for (index in ids.indices) {
            val window = plan.windows.getValue(ids[index])
            if (index == 1 || index == 2) {
                assertNotNull(window.pose)
                assertTrue(window.interactive)
                assertEquals(1f, window.visibility, 0f)
            } else {
                assertNull(window.pose)
                assertFalse(window.interactive)
                assertEquals(0f, window.visibility, 0f)
            }
            assertNull(window.edgeFade?.vertical)
        }
        assertEquals(listOf(2, -1), shellRowHints(plan).map { it.relativeRow })
        assertEquals(listOf(rows[0].id, rows[3].id), shellRowHints(plan).map { it.workspace })
    }

    @Test fun previewSpanContentSizeFollowsDraft() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val snapshot = tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28)))
        val committed = (plan(snapshot, facts) as ShellPlanResult.Success).plan
        val input = ShellLayoutInput(committed.topology, committed.topology, 0, facts, reference, flat)
        val draft = ShellSpanPreview(a, 30 * ShellDesktopDefaults.CELL_M.toFloat(),
            12 * ShellDesktopDefaults.CELL_M.toFloat())
        val preview = (layout.previewSpan(input, checkNotNull(committed.tiledGeometry), draft)
            as ShellPlanResult.Success).plan
        val size = preview.windows.getValue(a).size
        assertEquals((30 * ShellDesktopDefaults.CELL_M * 400).toInt(), size.width)
        assertEquals((12 * ShellDesktopDefaults.CELL_M * 400).toInt(), size.height)
    }
}
