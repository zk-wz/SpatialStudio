package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class ShellFocusProjectionTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val layout = ShellFocusLayout()
    private val identity = ShellPose(Vector3.ZERO)

    private fun input(source: ShellDesktopSnapshot, facts: Map<WindowId, ShellWindowFacts>,
        reference: ShellPose = identity) =
        ShellLayoutInput(source = source, target = source, metadataRevision = 0, facts = facts,
            reference = reference, preferences = DesktopPreferences())

    private fun solve(facts: Map<WindowId, ShellWindowFacts>, vararg tasks: ShellTask,
        active: ShellTaskId, selected: WindowId?): ShellDesktopPlan =
        (layout.plan(input(focusTopology(*tasks, active = active, selected = selected), facts))
            as ShellPlanResult.Success).plan

    @Test fun switchingTaskHidesThePreviousBodyWithoutSolvingTheLayoutAgain() {
        val facts = mapOf(a to desktopFact(a, width = 320), b to desktopFact(b, width = 320))
        val first = desktopTask(1, desktopTaskMember(a))
        val second = desktopTask(2, desktopTaskMember(b))
        val solved = solve(facts, first, second, active = first.id, selected = a)
        val geometry = checkNotNull(solved.focusGeometry)
        val priorA = solved.windows.getValue(a)
        val priorB = solved.windows.getValue(b)
        val priorTasks = solved.topology.tasks
        assertNotNull(priorA.pose)
        assertNull(priorB.pose)

        val switched = solved.topology.copy(activeTask = second.id)
        val plan = (layout.reproject(input(switched, facts), geometry) as ShellPlanResult.Success).plan

        assertNull(plan.windows.getValue(a).pose)
        assertFalse(plan.windows.getValue(a).interactive)
        assertNotNull(plan.windows.getValue(b).pose)
        assertTrue(plan.windows.getValue(b).interactive)
        assertEquals(priorTasks, plan.topology.tasks)
        // Switching only reprojects: real content size and solved envelopes are untouched.
        assertEquals(priorA.size, plan.windows.getValue(a).size)
        assertEquals(priorA.rect, plan.windows.getValue(a).rect)
        assertEquals(priorB.size, plan.windows.getValue(b).size)
        assertEquals(priorB.rect, plan.windows.getValue(b).rect)
        // A cancelled preview or a later projection never rewrites the published plan.
        assertNull(geometry.windows.getValue(a).pose)
        assertEquals(priorA, solved.windows.getValue(a))
        assertNull(solved.windows.getValue(b).pose)
        assertEquals(priorTasks, solved.topology.tasks)
    }

    @Test fun switchingTaskReadsOnlyActiveTaskFacts() {
        val facts = mapOf(a to desktopFact(a, width = 320), b to desktopFact(b, width = 320))
        val first = desktopTask(1, desktopTaskMember(a))
        val second = desktopTask(2, desktopTaskMember(b))
        val solved = solve(facts, first, second, active = first.id, selected = a)
        val geometry = checkNotNull(solved.focusGeometry)

        // The background member has no fact in this map: any background scan would reject it.
        val switched = solved.topology.copy(activeTask = second.id)
        val plan = (layout.reproject(input(switched, mapOf(b to facts.getValue(b))), geometry)
            as ShellPlanResult.Success).plan

        assertNotNull(plan.windows.getValue(b).pose)
        assertNull(plan.windows.getValue(a).pose)
        assertEquals(setOf(b), plan.windows.filterValues { it.pose != null }.keys)
    }

    @Test fun activeMembersKeepTheirBodyOffsetsWhileUserMinimizedOnesStayCold() {
        val facts = mapOf(a to desktopFact(a, width = 240), b to desktopFact(b, width = 240))
        val task = desktopTask(1, desktopTaskMember(a, -.35, 0.0), desktopTaskMember(b, .35, 0.0))
        val solved = solve(facts, task, active = task.id, selected = a)
        val geometry = checkNotNull(solved.focusGeometry)
        val members = solved.topology.tasks.single().members
        val memberA = members.first { it.id == a }
        val coldB = geometry.windows.getValue(b)

        val minimized = facts + (b to desktopFact(b, width = 240, minimized = true))
        val plan = (layout.reproject(input(solved.topology, minimized), geometry)
            as ShellPlanResult.Success).plan

        val poseA = plan.windows.getValue(a).pose!!
        assertEquals(memberA.xM, poseA.position.x.toDouble(), 1e-6)
        assertEquals(memberA.yM, poseA.position.y.toDouble(), 1e-6)
        assertTrue(plan.windows.getValue(a).interactive)
        // The minimized member keeps its real size and slot but must not own a body pose.
        assertNull(plan.windows.getValue(b).pose)
        assertFalse(plan.windows.getValue(b).interactive)
        assertEquals(coldB.size, plan.windows.getValue(b).size)
        assertEquals(coldB.rect, plan.windows.getValue(b).rect)
        assertEquals(setOf(a), plan.windows.filterValues { it.pose != null }.keys)
        assertEquals(solved.windows.getValue(a).size, plan.windows.getValue(a).size)
        assertEquals(solved.windows.getValue(a).rect, plan.windows.getValue(a).rect)
    }

    @Test fun rotatedReferenceComposesTheSameBodyOffset() {
        val facts = mapOf(a to desktopFact(a, width = 240))
        val task = desktopTask(1, desktopTaskMember(a, .2, .1))
        val solved = solve(facts, task, active = task.id, selected = a)
        val geometry = checkNotNull(solved.focusGeometry)
        val member = solved.topology.tasks.single().members.single()
        val reference = ShellPose(Vector3(1f, .5f, -2f), Quat(Vector3(0f, 0f, 1f), PI.toFloat() / 2f))

        val plan = (layout.reproject(input(solved.topology, facts, reference), geometry)
            as ShellPlanResult.Success).plan
        val pose = plan.windows.getValue(a).pose!!

        // +90 degrees around Z maps the local offset (x, y) to (-y, x) in the reference frame.
        assertEquals((1f - .1f).toDouble(), pose.position.x.toDouble(), 1e-5)
        assertEquals((.5f + .2f).toDouble(), pose.position.y.toDouble(), 1e-5)
        assertEquals(-2.0, pose.position.z.toDouble(), 1e-5)
        val local = reference.relative(pose).position
        assertEquals(member.xM, local.x.toDouble(), 1e-5)
        assertEquals(member.yM, local.y.toDouble(), 1e-5)
    }

    @Test fun missingActiveTaskIsRejectedAtTheBoundary() {
        val facts = mapOf(a to desktopFact(a, width = 240))
        val task = desktopTask(1, desktopTaskMember(a))
        val solved = solve(facts, task, active = task.id, selected = a)
        val geometry = checkNotNull(solved.focusGeometry)

        val missing = solved.topology.copy(activeTask = ShellTaskId(99))
        val result = layout.reproject(input(missing, facts), geometry)
        assertTrue(result is ShellPlanResult.Rejected)
    }
}
