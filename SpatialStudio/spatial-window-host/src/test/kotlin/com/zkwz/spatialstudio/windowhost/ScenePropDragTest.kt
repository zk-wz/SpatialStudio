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

    @Test fun galleryFloorReceiversParticipateInGroundButNotDecorativeShadowGeometry() {
        assertEquals(SceneryRole.FLOOR,sceneryRole("ArtGallery","SM_PicoGallery_001_shadow_01"))
        assertEquals(SceneryRole.FLOOR,sceneryRole("ArtGallery","SM_PicoGallery_002_shadow_01"))
        assertEquals(SceneryRole.FLOOR,sceneryRole("ArtGallery","SM_PicoGallery_007_shadow_01"))
        assertEquals(SceneryRole.STRUCTURE,sceneryRole("ArtGallery","SM_PicoGallery_001"))
        assertNull(sceneryRole("ArtGallery","SM_PicoGallery_006_shadow_01"))
        assertNull(sceneryRole("ArtGallery","SM_sky_001"))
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

    @Test fun sightProjectedFloorStopsDepthGrowthOnTheSameRayAndUsesActualDistanceScale() {
        val contact = drag(DeskPropKind.TABLE)
        val eye=Vector3(0f,1.6f,0f)
        val direction=Vector3(0f,-.55f,-1f).normalize()
        val curve=ModelDistanceScale(2f,1f)
        val sight=SceneFloorSight(eye) { curve.factor(it).coerceIn(.5f..2f) }
        fun wanted(distance: Float)=ShellPose(eye+direction*distance,scale=sight.scaleAt(distance))
        val first=contact.project(start,wanted(5f),sight)
        val pushed=contact.project(first,wanted(12f),sight)
        assertNotNull(contact.floorPatch)
        for (pose in listOf(first,pushed)) {
            val actual=pose.position-eye
            assertEquals(0f,(actual.normalize()-direction).length(),1e-5f)
            assertEquals(floorY,pose.position.y-tableHalf.y*pose.scale,1e-5f)
            assertEquals(sight.scaleAt(actual.length()),pose.scale,1e-5f)
        }
        assertEquals(0f,(first.position-pushed.position).length(),1e-5f)
        assertEquals(first.scale,pushed.scale,1e-5f)
        assertTrue(first.scale<wanted(12f).scale)
        val lifted=ShellPose(Vector3(0f,1.5f,-1f),scale=.7f)
        assertSame(lifted,contact.project(pushed,lifted,sight))
        assertNull(contact.floorPatch)
    }

    @Test fun realOffCenterMouseGripDoesNotKeepTravelingAfterFloorConsumesItsDepth() {
        val eye=Vector3(0f,1.6f,0f)
        val pickup=ShellPose(Vector3(0f,floorY+tableHalf.y,-2f))
        val localGrip=Vector3(.10f,tableHalf.y,.10f)
        val body=MountBody.model(PlacementModel.Prop(DeskPropKind.TABLE),tableHalf,Vector3(0f,tableHalf.y,0f),null)!!
        val contact=ScenePropDrag(planes,DeskPropKind.TABLE,body,pickup)
        val driver=checkNotNull(ModelTitleDepthMotion.begin(pickup,eye,localGrip,scaleRange=.5f..2f))
        val originalDirection=(pickup.compose(ShellPose(localGrip)).position-eye).normalize()
        var prior=pickup
        var first: ShellPose?=null
        repeat(40) {
            driver.queue(4f)
            val free=driver.advance(1f/90f,finish=true)
            val actual=contact.project(prior,free,driver.floorSight())
            assertNotNull(contact.floorPatch)
            assertEquals(floorY,actual.position.y-tableHalf.y*actual.scale,1e-5f)
            assertEquals(0f,((actual.compose(ShellPose(localGrip)).position-eye).normalize()-originalDirection).length(),1e-5f)
            if (first==null) first=actual else assertEquals(first,actual)
            driver.constrainTo(actual)
            repeat(8) { assertEquals(actual,driver.advance(1f/90f)) }
            assertEquals(actual,driver.advance(1f/90f,finish=true))
            prior=actual
        }
        driver.queue(-4f)
        val lifted=contact.project(prior,driver.advance(1f/90f,finish=true),driver.floorSight())
        assertNull(contact.floorPatch)
        assertTrue(lifted.position.y-tableHalf.y*lifted.scale>floorY)
    }

    @Test fun sightFloorChecksTheResolvedFootprintRatherThanTheRemoteRawHorizontalLocation() {
        val contact=drag(DeskPropKind.TABLE)
        val eye=Vector3(0f,1.6f,0f)
        val sight=SceneFloorSight(eye) { 1f }
        val deep=ShellPose(Vector3(3f,-5f,-5f))
        val landed=contact.project(start,deep,sight)
        assertNotNull(contact.floorPatch)
        assertTrue(landed.position.x<1f)
        assertEquals(floorY,landed.position.y-tableHalf.y,1e-5f)
        assertEquals(0f,((landed.position-eye).normalize()-(deep.position-eye).normalize()).length(),1e-5f)
        val outside=ShellPose(Vector3(10f,-1f,-1f))
        assertSame(outside,contact.project(landed,outside,sight))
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

    @Test fun naturalTerrainFitsLocalGroundRatherThanHugeDistantTerrain() {
        val context = kotlin.coroutines.EmptyCoroutineContext
        val local = SceneryTriangles(floatArrayOf(-3f,0f,-3f, -3f,.2f,3f, 3f,.2f,-3f, 3f,.4f,3f),
            intArrayOf(0,1,2, 2,1,3), false, context)
        val distant = SceneryTriangles(floatArrayOf(-250f,-.7f,-250f, -250f,-.7f,250f, 250f,-.7f,-250f, 250f,-.7f,250f),
            intArrayOf(0,1,2, 2,1,3), false, context)
        val floor = checkNotNull(FittedTerrainFloor.fit(listOf(local, distant), Vector3(0f,1.6f,0f)))
        assertEquals(.2f, floor.height, 1e-5f)
        for (point in listOf(Vector3(.2f,1f,.2f), Vector3(1.8f,1f,1.8f), Vector3(20f,1f,20f))) {
            val hit = checkNotNull(floor.hit(point, up * -1f, 2f))
            assertEquals(.2f, hit.point.y, 1e-5f)
            assertEquals(up, hit.normal)
        }
        assertNull(floor.hit(Vector3(251f,1f,1f), up * -1f, 2f))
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
