package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class PropSurfaceStopTest {
    private val tableCenter = Vector3(0f,.400378f,0f)
    private val tableHalf = Vector3(.46774f,tableCenter.y,.46774f)
    private val table = DeskPropPatch(DeskPropKind.TABLE,tableCenter)
    private val foot = Vector3(.12f,.09f,.025f)
    private val calendar = MountBody.model(PlacementModel.Widget(DeskWidgetKind.CALENDAR,"cal"),foot,Vector3.ZERO,null)!!
    private val sheet = ContactBounds(Vector3(-.08f,-.095f,-.004f),Vector3(.08f,.095f,.004f))
    private val paper = MountBody.panel(sheet,paper = true)
    private val board = DeskPropPatch(DeskPropKind.BLACKBOARD,BlackboardGeometry.center)
    private val boardRoot = ShellPose(Vector3(.55f,1.27f,-1.8f),EulerAngles(yaw=67f,pitch=-19f).toQuat(),1.35f)
    private val key = "widget:cal"

    private fun tableScene() = PropSurfaces().apply { add("desk",tableHalf,ShellPose(tableCenter),table) }
    private fun boardScene() = PropSurfaces().apply { add("board",Vector3(.5f,.463f,.048f),boardRoot,board) }
    private fun atTable(gap: Float, x: Float = 0f, z: Float = 0f, scale: Float = 1f, yaw: Float = 0f) =
        ShellPose(Vector3(x,TABLETOP_Y+foot.y*scale+gap,z),EulerAngles(yaw=yaw).toQuat(),scale)
    private fun atBoard(gap: Float, x: Float = 0f, y: Float = 1.25f, scale: Float = 1f) = boardRoot.compose(
        ShellPose(Vector3(x,y-BlackboardGeometry.center.y,board.depth-sheet.min.z*scale+gap),scale=scale))
    private fun samePoint(expected: ShellPose, actual: ShellPose) = assertEquals(0f,(expected.position-actual.position).length(),1e-5f)

    @Test fun nearApproachThenDeepPushCanSlideReleaseAndRegrab() {
        val props = tableScene()
        var shown = props.preview(key,atTable(.045f),calendar,atTable(.2f))
        samePoint(atTable(0f),shown)
        for (depth in listOf(-.24f,-.6f,-.5f)) {
            shown = props.preview(key,atTable(depth,.13f,-.03f,.85f,41f),calendar,shown)
            samePoint(atTable(0f,.13f,-.03f,.85f),shown)
            assertEquals(.85f,shown.scale,1e-6f)
        }
        assertEquals(PropDrop.BOUND,props.finish(key,shown,calendar))
        assertEquals("desk",props.snapshot()[key]?.propId)
        var displayed = shown
        props.restore(key) { displayed = it }!!.use {
            val delta = Vector3(.3f,.17f,-.5f)
            props.move("desk",ShellPose(tableCenter+delta))
            samePoint(shown.copy(position=shown.position+delta),displayed)
            props.move("desk",ShellPose(tableCenter))
        }
        props.begin(key)
        val again = props.preview(key,atTable(-.4f,-.09f),calendar,shown)
        samePoint(atTable(0f,-.09f),again)
        props.clearPreview() // Cancel: a preview never overwrites the prior committed attachment.
        props.restore(key) { samePoint(shown,it) }!!.close()
        props.begin(key)
        val lifted = atTable(.22f,.13f)
        assertSame(lifted,props.preview(key,lifted,calendar,shown))
        props.finish(key,lifted,calendar)
        assertFalse(props.bound(key))
    }

    @Test fun fastDropHitsFirstTableEvenWhenLastSampleIsNearLowerTable() {
        val props = tableScene()
        props.add("upper",tableHalf,ShellPose(tableCenter+Vector3(0f,.42f,0f)),table)
        val shown = props.preview(key,atTable(.015f,.07f),calendar,atTable(.85f))
        samePoint(atTable(.42f,.07f),shown)
        props.finish(key,shown,calendar)
        assertEquals("upper",props.snapshot()[key]?.propId)
    }

    @Test fun rotatedScaledOverhangBlocksWithoutBindingUntilEntireFootClearsRoundTable() {
        val props = tableScene()
        val nearEdge = atTable(.24f,.53f,scale=1.5f)
        var shown = props.preview(key,atTable(-.43f,.53f,scale=1.5f),calendar,nearEdge)
        samePoint(atTable(0f,.53f,scale=1.5f),shown) // Only the long end of the foot overlaps the cloth.
        assertEquals(PropDrop.EDGE_UNBOUND,props.finish(key,shown,calendar))
        assertFalse(props.bound(key))
        props.begin(key)
        shown = props.preview(key,atTable(-.65f,.53f,scale=1.5f),calendar,shown)
        samePoint(atTable(0f,.53f,scale=1.5f),shown)
        val beyond = atTable(-.65f,.53f,scale=1.5f,yaw=90f) // The short end no longer reaches the cloth.
        assertSame(beyond,props.preview(key,beyond,calendar,shown))
        val underneath = atTable(-.65f)
        assertSame(underneath,props.preview(key,underneath,calendar,beyond))
        assertEquals(PropDrop.NO_CANDIDATE,props.finish(key,underneath,calendar))
        assertFalse(props.bound(key))
    }

    @Test fun roundPedestalDoesNotBlockOnAnEmptyBoundingSquareCorner() {
        val props = tableScene()
        val pedestal = MountBody.model(PlacementModel.Prop(DeskPropKind.TABLE),tableHalf,tableCenter,null)!!
        fun at(gap: Float, diagonal: Float) = ShellPose(Vector3(diagonal,TABLETOP_Y+tableCenter.y+gap,diagonal))
        val blocked = props.preview("prop:other",at(-.45f,.41f),pedestal,at(.2f,.41f))
        samePoint(at(0f,.41f),blocked)
        val clear = at(-.45f,.48f) // Circles are disjoint but their axis-aligned bounding squares overlap.
        assertSame(clear,props.preview("prop:other",clear,pedestal,blocked))
    }

    @Test fun crossingOutsidePatchCannotTeleportFromBelowToTheTable() {
        val props = tableScene()
        val end = atTable(-.55f)
        assertSame(end,props.preview(key,end,calendar,atTable(.1f,.90f)))
        val below = atTable(-.025f)
        assertSame(below,props.preview(key,below,calendar,end))
        val above = atTable(.025f)
        assertSame(above,props.preview(key,above,calendar,below))
        props.finish(key,above,calendar)
        assertFalse(props.bound(key))
    }

    @Test fun paperStopsAtRotatedRecessedWritingSurfaceAndCanLeavePastItsTopEdge() {
        val props = boardScene()
        val id = "paper:one"
        var shown = props.preview(id,atBoard(-.55f,.05f),paper,atBoard(.25f))
        samePoint(atBoard(0f,.05f),shown)
        shown = props.preview(id,atBoard(-.7f,.2f,scale=.8f),paper,shown)
        samePoint(atBoard(0f,.2f,scale=.8f),shown)
        props.finish(id,shown,paper)
        assertEquals(CuboidFace.FRONT,props.snapshot()[id]?.face)
        props.begin(id)
        shown = props.preview(id,atBoard(-.8f,y=1.66f),paper,shown)
        samePoint(atBoard(0f,y=1.66f),shown)
        props.finish(id,shown,paper)
        assertFalse(props.bound(id)) // Contact without full containment does not follow the board.
        props.begin(id)
        val clear = atBoard(-.7f,y=1.75f)
        assertSame(clear,props.preview(id,clear,paper,shown))
        val behind = atBoard(-.02f)
        assertSame(behind,props.preview(id,behind,paper,clear))
        assertFalse(props.contacting)
    }

    @Test fun ordinaryWindowIsNotABoardSourceAndCuboidRetainsItsTwoSidedBand() {
        val props = boardScene()
        val ordinary = MountBody.panel(sheet,paper = false)
        val behind = atBoard(-.03f)
        assertSame(behind,props.preview("window",behind,ordinary,atBoard(.4f)))
        val cube = PropSurfaces().apply { add("block",Vector3(1f),ShellPose(Vector3.ZERO)) }
        fun near(gap: Float) = ShellPose(Vector3(0f,0f,1f-sheet.min.z+gap))
        val snap = cube.preview("window",near(-.045f),ordinary,near(-.4f))
        samePoint(near(0f),snap)
        val through = near(-.45f)
        assertSame(through,cube.preview("window",through,ordinary,snap))
    }
}
