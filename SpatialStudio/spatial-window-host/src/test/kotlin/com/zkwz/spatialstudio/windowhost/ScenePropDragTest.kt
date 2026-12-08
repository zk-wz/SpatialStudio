package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ScenePropDragTest {
    private val floorY = -.42f // The measured floor need not be Stage y=0.
    private val wallZ = -1.7f
    private val up = Vector3(0f,1f,0f)
    private val front = Vector3(0f,0f,1f)
    private val tableHalf = Vector3(.46774f,.395824f,.46774f)
    private val boardHalf = Vector3(.5f,.46300966f,.04794826f)
    private val start = ShellPose(Vector3(0f,1.1f,0f))
    private val planes = object : SceneSurfaceSource {
        var available = true
        override fun ready(face: SceneFace) = available
        override fun hit(face: SceneFace, origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit? {
            val floor = face == SceneFace.FLOOR
            val normal = if (floor) up else front
            val denominator = Vector3.dot(direction, normal)
            if (denominator >= 0f) return null
            val t = ((if (floor) floorY else wallZ) - Vector3.dot(origin,normal)) / denominator
            val p = origin + direction*t
            return if (t in 0f..distance && abs(p.x) <= 1f) SceneSurfaceHit(p, normal) else null
        }
    }
    private fun drag(kind: DeskPropKind): ScenePropDrag {
        val table = kind == DeskPropKind.TABLE
        val center = if (table) Vector3(0f,tableHalf.y,0f) else BlackboardGeometry.center
        val body = MountBody.model(PlacementModel.Prop(kind),if (table) tableHalf else boardHalf,center,null)!!
        return ScenePropDrag(planes,kind,body,start)
    }

    @Test fun lateFloorStopsADeepPushAndScaledFootCanSlideThenLift() {
        val contact = drag(DeskPropKind.TABLE)
        val deep = start.copy(position = Vector3(.2f,-1.8f,0f),scale = 1.3f)
        planes.available = false
        assertSame(deep,contact.project(start,deep))
        planes.available = true
        val landing = contact.project(deep,deep)
        assertEquals(floorY,landing.position.y - tableHalf.y * landing.scale,1e-5f)
        val slide = contact.project(landing,deep.copy(position = Vector3(.5f,-3f,0f)))
        assertEquals(.5f,slide.position.x,1e-5f)
        assertEquals(landing.position.y,slide.position.y,1e-5f)
        val patch = checkNotNull(contact.floorPatch)
        assertEquals(floorY, patch.center.y, 1e-5f)
        assertEquals(slide.position.x, patch.center.x, 1e-5f)
        assertNull(contact.wallPatch)
        val lifted = slide.copy(position = slide.position + up*.3f)
        assertSame(lifted,contact.project(slide,lifted))
        assertNull(contact.floorPatch)
    }

    @Test fun blackboardCanHangOrStandAtTheIntersectionOfFloorAndWall() {
        val contact = drag(DeskPropKind.BLACKBOARD)
        val behind = start.copy(position = Vector3(0f,1.3f,wallZ-1f),rotation = EulerAngles(yaw=18f).toQuat())
        val hanging = contact.project(start,behind)
        assertEquals(wallZ,hanging.position.z-boardHalf.z,1e-5f)
        assertEquals(behind.position.y,hanging.position.y,1e-5f)
        assertEquals(0f,(hanging.rotation.rotateVector(front)-front).length(),1e-5f)
        val standing = contact.project(hanging,behind.copy(position = Vector3(.3f,-2f,wallZ-2f)))
        assertEquals(wallZ,standing.position.z-boardHalf.z,1e-5f)
        assertEquals(floorY,standing.position.y+BlackboardGeometry.bottom.min.y-BlackboardGeometry.center.y,1e-5f)
        assertEquals(wallZ, checkNotNull(contact.wallPatch).center.z, 1e-5f)
        assertEquals(floorY, checkNotNull(contact.floorPatch).center.y, 1e-5f)
        val free = start.copy(position = Vector3(.1f, .9f, wallZ+.8f))
        assertSame(free,contact.project(standing,free))
        assertNull(contact.wallPatch)
        assertNull(contact.floorPatch)
    }

    @Test fun finiteEdgesCanBeClearedAndTablesDoNotStickToWalls() {
        val contact = drag(DeskPropKind.TABLE)
        val nearWall = start.copy(position = Vector3(0f,1f,wallZ+.03f))
        assertSame(nearWall,contact.project(start,nearWall))
        val edge = start.copy(position = Vector3(1.08f,-2f,0f))
        val landed = contact.project(nearWall,edge)
        assertEquals(floorY+tableHalf.y,landed.position.y,1e-5f) // Just part of the pedestal overlaps.
        val outside = edge.copy(position = Vector3(1.7f,-2f,0f))
        assertSame(outside,contact.project(landed,outside))
    }
}
