package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellFocusLayoutTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")
    private val d = WindowId("win-d")
    private val layout = ShellFocusLayout()
    private val reference = ShellPose(Vector3.ZERO)

    private fun plan(tasks: List<ShellTask>, active: ShellTaskId, facts: Map<WindowId, ShellWindowFacts>,
        focusEdit: WindowId? = null): ShellPlanResult {
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.FOCUS, activeTask = active)
            .withTopology(tasks = tasks)
        val input = ShellLayoutInput(snapshot, snapshot, 0, facts, reference, DesktopPreferences(),
            focusEdit = focusEdit)
        return layout.plan(input)
    }

    @Test fun validRelativeLayoutIsKeptWithoutRepacking() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, -.35, 0.0), ShellTaskMember(b, .35, 0.0)))
        val arranged = layout.arrange(task, facts)!!
        assertEquals(-.35, arranged.members.first().xM, 1e-9)
        assertEquals(.35, arranged.members.last().xM, 1e-9)
    }

    @Test fun overlappingMemoryIsRepackedInReadingOrderWithoutScaling() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, 0.0, 0.0), ShellTaskMember(b, 0.0, 0.0)))
        val arranged = layout.arrange(task, facts)!!
        assertEquals(listOf(a, b), arranged.members.map { it.id })
        assertTrue(arranged.members.first().xM != arranged.members.last().xM)
        val first = arranged.members.first()
        val second = arranged.members.last()
        assertTrue(first.xM + facts.getValue(a).envelopeWidthM / 2 <= second.xM - facts.getValue(b).envelopeWidthM / 2 + 1e-9)
    }

    @Test fun memberPoseStaysTheBodyWhileTheEnvelopeCarriesThePanel() {
        val facts = mapOf(a to desktopFact(a, width = 240, accessoryRightM = .1))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, 0.0, 0.0)))
        val window = (plan(listOf(task), task.id, facts) as ShellPlanResult.Success).plan.windows.getValue(a)
        val body = window.pose!!.position
        assertEquals(.05, window.rect.x - body.x.toDouble(), 1e-9)
        assertEquals(-ShellDesktopDefaults.FREE_BOTTOM_M / 2, window.rect.y - body.y.toDouble(), 1e-9)
        assertEquals(.6 + .1, window.rect.width, 1e-9)
        assertEquals(.4 + ShellDesktopDefaults.FREE_BOTTOM_M, window.rect.height, 1e-9)
    }

    @Test fun explicitTaskThatCannotFitIsRejectedNotSplit() {
        val facts = mapOf(a to desktopFact(a, width = 240, height = 480), b to desktopFact(b, width = 240, height = 480))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, 0.0, 0.0), ShellTaskMember(b, 0.0, 0.0)))
        assertEquals(null, layout.arrange(task, facts))
        val rejected = plan(listOf(task), task.id, facts) as ShellPlanResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rejected.reason)
        assertEquals(setOf(a, b), rejected.windows.toSet())
    }

    @Test fun explicitFitRejectsImpossibleFixedAxesWithoutSplittingTheTask() {
        val facts=mapOf(a to desktopFact(a,width=1040,minWidth=1040,maxWidth=1040),
            b to desktopFact(b,width=1040,minWidth=1040,maxWidth=1040))
        val task=ShellTask(ShellTaskId(1),listOf(ShellTaskMember(a,0.0,0.0),ShellTaskMember(b,0.0,0.0)))
        assertNull(layout.fit(task,facts))
        assertEquals(listOf(a,b),task.members.map {it.id})
    }

    @Test fun onlyTheActiveTaskIsPresentedWithItsRealContentSize() {
        val facts = mapOf(a to desktopFact(a, width = 320), b to desktopFact(b, width = 320))
        val first = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, 0.0, 0.0)))
        val second = ShellTask(ShellTaskId(2), listOf(ShellTaskMember(b, 0.0, 0.0)))
        val solved = (plan(listOf(first, second), first.id, facts) as ShellPlanResult.Success).plan
        assertTrue(solved.windows.getValue(a).pose != null)
        assertNull(solved.windows.getValue(b).pose)
        assertEquals(ShellContentSize(320, 160), solved.windows.getValue(a).size)
    }

    @Test fun pinnedMoveKeepsTheUserTargetAndMovesTheNeighbourClear() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, -.45, 0.0), ShellTaskMember(b, -.45, 0.0)))
        val solved = (plan(listOf(task), task.id, facts, focusEdit = a) as ShellPlanResult.Success).plan
        val pinned = solved.topology.tasks.single().members.first { it.id == a }
        assertEquals(-.45, pinned.xM, 1e-9)
        assertEquals(0.0, pinned.yM, 1e-9)
        assertEquals(-.45, solved.windows.getValue(a).pose!!.position.x.toDouble(), 1e-6)
        assertEquals(setOf(a, b), solved.windows.filterValues { it.pose != null }.keys)
        val first = solved.windows.getValue(a).rect
        val second = solved.windows.getValue(b).rect
        assertTrue(first.right <= second.left + 1e-9 || second.right <= first.left + 1e-9 ||
            first.top <= second.bottom + 1e-9 || second.top <= first.bottom + 1e-9)
    }

    @Test fun pinnedTargetOutsideTheFocusAreaIsRejectedWithoutMovingIt() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, -1.4, 0.0), ShellTaskMember(b, .45, 0.0)))
        assertNull(layout.arrange(task, facts, a))
        val rejected = plan(listOf(task), task.id, facts, focusEdit = a) as ShellPlanResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rejected.reason)
    }

    @Test fun pinnedEditWithoutRoomForTheOthersIsRejectedInsteadOfMovedAway() {
        val facts = mapOf(a to desktopFact(a, width = 480), b to desktopFact(b, width = 320),
            c to desktopFact(c, width = 240))
        val task = ShellTask(ShellTaskId(1), listOf(ShellTaskMember(a, 0.0, 0.0),
            ShellTaskMember(b, 0.0, 0.0), ShellTaskMember(c, 0.0, 0.0)))
        assertNull(layout.arrange(task, facts, a))
    }

    @Test fun wholeColumnIsIndivisibleDuringConversion() {
        val facts = mapOf(a to desktopFact(a, width = 240, height = 300), b to desktopFact(b, width = 240, height = 300))
        var next = 0L
        val conversion = layout.convert(listOf(listOf(a, b)), facts) { ShellTaskId(++next) }
        assertEquals(setOf(a, b), conversion.unmigratable.toSet())
        assertTrue(conversion.tasks.isEmpty())
    }

    @Test fun conversionPacksColumnsThenStartsANewTask() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240),
            c to desktopFact(c, width = 240), d to desktopFact(d, width = 240))
        var next = 0L
        val conversion = layout.convert(listOf(listOf(a), listOf(b), listOf(c), listOf(d)), facts) { ShellTaskId(++next) }
        assertTrue(conversion.unmigratable.isEmpty())
        assertEquals(2, conversion.tasks.size)
        assertEquals(listOf(a, b, c), conversion.tasks.first().members.map { it.id })
        assertEquals(listOf(d), conversion.tasks.last().members.map { it.id })
    }
}
