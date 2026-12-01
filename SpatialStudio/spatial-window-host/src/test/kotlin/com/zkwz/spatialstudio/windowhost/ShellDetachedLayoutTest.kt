package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Placement specifications are compiled here; execution still requires session authorization. */
class ShellDetachedLayoutTest {
    private val a=WindowId("detach-a")
    private val b=WindowId("detach-b")
    private val c=WindowId("detach-c")
    private val preferences=DesktopPreferences()
    private val reference=preferences.centralReference(1.6f)
    private val eye=Vector3(0f,1.6f,0f)
    private fun fact(id: WindowId,x: Float,y: Float=1.3f,minimized: Boolean=false)=desktopFact(id,
        width=240,height=160,minWidth=160,pose=ShellPose(Vector3(x,y,-9f),scale=reference.scale),minimized=minimized)
    private fun container(vararg facts: ShellWindowFacts): ShellDesktopPlan {
        val row=desktopRow(1,*facts.mapIndexed {index,fact ->desktopColumn(index.toLong()+1,desktopSlot(fact.id),width=28)}.toTypedArray())
        val topology=tiledTopology(row,active=row.id,selected=facts.firstOrNull()?.id)
        return ShellDesktopPlan(0,0,topology,facts.associate {fact ->fact.id to ShellPlannedWindow(fact.id,
            // A theoretical slot is much wider than the actual body and must not drive exit placement.
            ShellRect(0.0,0.0,40.0,8.0),ShellContentSize(fact.sizing.width,fact.sizing.height),fact.pose,true)},
            emptySet(),reference=reference,preferences=preferences)
    }
    private fun distance(a: Vector3,b: Vector3): Float {
        val d=a-b
        return sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
    }
    private fun theta(p: ShellPose)=atan2(p.position.x.toDouble(),-p.position.z.toDouble())

    @Test fun leftAndRightExitsKeepHeightAndReadingDistanceAndFaceTheActualViewer() {
        for(x in listOf(-2f,2f)) {
            val leaving=fact(a,x)
            val retained=fact(b,0f)
            val result=ShellDetachedLayout.plan(listOf(a),emptySet(),mapOf(a to leaving,b to retained),emptyMap(),container(retained),eye)
            val pose=result.windows.getValue(a).pose!!
            assertEquals(leaving.pose.position.y,pose.position.y,1e-6f)
            assertEquals(distance(leaving.pose.position,eye),distance(pose.position,eye),1e-5f)
            assertTrue("the old side determines the exit side",pose.position.x*x>0f)
            assertTrue("actual content bounds replace the oversized logical slot",abs(theta(pose))<1.0)
            val normal=pose.rotation.rotateVector(Vector3(0f,0f,1f))
            val toward=eye-pose.position
            val length=distance(eye,pose.position)
            assertEquals(toward.x/length,normal.x,1e-5f)
            assertEquals(toward.y/length,normal.y,1e-5f)
            assertEquals(toward.z/length,normal.z,1e-5f)
        }
    }

    @Test fun explicitReleaseUsesTheActualWindowRayAndKeepsFreeSizeMemory() {
        val leaving=fact(a,2f,y=1.45f)
        val retained=fact(b,0f)
        val memory=ShellFreeLayoutMemory(300,200,400f,2f,.75f)
        val window=ShellDetachedLayout.plan(listOf(a),emptySet(),mapOf(a to leaving,b to retained),
            mapOf(a to memory),container(retained),eye,releaseInPlace=true).windows.getValue(a)
        val pose=window.pose!!
        val expected=eye+(leaving.pose.position-eye)*.8f
        assertEquals(expected.x,pose.position.x,1e-5f)
        assertEquals(expected.y,pose.position.y,1e-5f)
        assertEquals(expected.z,pose.position.z,1e-5f)
        assertEquals(ShellContentSize(300,200),window.size)
        assertEquals(ModelDistanceScale(distance(leaving.pose.position,eye),leaving.pose.scale)
            .factor(distance(pose.position,eye)),pose.scale,1e-5f)
        assertEquals(shellReleasePose(leaving.pose,eye),pose)
    }

    @Test fun closeReleaseDoesNotCrossTheExistingFreeWindowNearLimit() {
        val start=ShellPose(eye+Vector3(0f,0f,-.5f))
        val released=shellReleasePose(start,eye)
        assertEquals(ModelWindowLimits.MIN_DISTANCE_M,distance(released.position,eye),1e-5f)
        val alreadyNear=start.copy(position=eye+Vector3(0f,0f,-.3f))
        assertEquals(alreadyNear.position,shellReleasePose(alreadyNear,eye).position)
    }

    @Test fun restoredPixelsAndDistanceBaselineBelongToTheDetachedWindow() {
        val leaving=fact(a,2f)
        val retained=fact(b,0f)
        val memory=ShellFreeLayoutMemory(300,200,400f,2f,.75f)
        val window=ShellDetachedLayout.plan(listOf(a),emptySet(),mapOf(a to leaving,b to retained),mapOf(a to memory),container(retained),eye)
            .windows.getValue(a)
        assertEquals(ShellContentSize(300,200),window.size)
        assertEquals(ModelDistanceScale(2f,.75f).factor(distance(window.pose!!.position,eye)),window.pose!!.scale,1e-6f)
    }

    @Test fun theLastMemberLeavesBesideTheRealEmptyContainerAtItsOriginalHeight() {
        val leaving=fact(a,-2f,y=1.45f)
        val window=ShellDetachedLayout.plan(listOf(a),emptySet(),mapOf(a to leaving),emptyMap(),container(),eye).windows.getValue(a)
        assertEquals(1.45f,window.pose!!.position.y,1e-6f)
        assertTrue(window.pose!!.position.x < -EMPTY_REGION_WIDTH_M*reference.scale/2)
    }

    @Test fun anExistingFreeWindowMakesRoomOutwardWithoutBeingMoved() {
        val leaving=fact(a,2f)
        val retained=fact(b,0f)
        val facts=mapOf(a to leaving,b to retained)
        val first=ShellDetachedLayout.plan(listOf(a),emptySet(),facts,emptyMap(),container(retained),eye).windows.getValue(a).pose!!
        val obstacle=fact(c,first.position.x).copy(pose=first)
        val result=ShellDetachedLayout.plan(listOf(a),emptySet(),facts+(c to obstacle),emptyMap(),container(retained),eye)
        assertTrue(theta(result.windows.getValue(a).pose!!)>theta(first))
        assertFalse("only the selected exiting window gets a target",c in result.windows)
    }

    @Test fun batchExitsShareTheOuterLaneAndMinimizedMembersStayMinimized() {
        val leaving=fact(a,2f)
        val second=fact(c,3f)
        val retained=fact(b,0f)
        val result=ShellDetachedLayout.plan(listOf(a,c),emptySet(),mapOf(a to leaving,b to retained,c to second),emptyMap(),container(retained),eye)
        assertTrue(theta(result.windows.getValue(c).pose!!)>theta(result.windows.getValue(a).pose!!))
        val hidden=ShellDetachedLayout.plan(emptyList(),setOf(a),mapOf(a to leaving.copy(minimized=true),b to retained),emptyMap(),container(retained),eye)
        assertNull(hidden.windows.getValue(a).pose)
        assertFalse(hidden.windows.getValue(a).interactive)
    }
}
