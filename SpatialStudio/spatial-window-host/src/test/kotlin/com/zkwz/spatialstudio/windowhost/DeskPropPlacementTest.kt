package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeskPropPlacementTest {
    private val table = PlacementModel.Prop(DeskPropKind.TABLE)
    private val board = PlacementModel.Prop(DeskPropKind.BLACKBOARD)
    private val tableHalf = Vector3(.46774f,.395824f,.46774f)
    private val tableCenter = Vector3(0f,tableHalf.y,0f)
    private val boardHalf = Vector3(.5f,.46300966f,.04794826f)
    private val boardCenter = Vector3(0f,1.3583539f,.003654473f)
    private val floorTable = ShellPose(tableCenter)
    private val paperBounds = ContactBounds(Vector3(-.10f,-.14f,-.005f),Vector3(.10f,.14f,.005f))
    private fun assertPoint(expected: Vector3, actual: Vector3) = assertEquals(0f,(expected-actual).length(),1e-5f)
    private fun PropSurfaces.addTable(id: String, pose: ShellPose = floorTable) =
        add(id,tableHalf,pose,DeskPropPatch(table.kind,tableCenter))

    @Test fun allFourWidgetBasesTouchClothUprightEvenWhenPickedUpTilted() {
        val registry = PropSurfaces().apply { addTable("table") }
        val half = Vector3(.08f,.135f,.035f)
        for (kind in DeskWidgetKind.entries) {
            // The notebook's rigid back and its tabletop footprint are different contacts.
            val back = if (kind == DeskWidgetKind.NOTEBOOK) ContactBounds(Vector3(-.04f,-.05f,-.02f),Vector3(.04f,.05f,.01f)) else null
            val body = MountBody.model(PlacementModel.Widget(kind,"item"),half,Vector3.ZERO,back)!!
            val free = ShellPose(Vector3(.11f,.790f + half.y * .8f + .023f,.03f),EulerAngles(yaw=35f,pitch=18f).toQuat(),.8f)
            val pose = registry.preview("widget:item",free,body)
            registry.finish("widget:item",pose,body)
            assertEquals(kind.name, CuboidFace.TOP,registry.snapshot()["widget:item"]?.face)
            val up = pose.rotation.rotateVector(Vector3(0f,1f,0f))
            assertPoint(Vector3(0f,1f,0f),up)
            assertPoint(Vector3(.11f,.790f,.03f),pose.position - up*(half.y*pose.scale))
            if (kind == DeskWidgetKind.NOTEBOOK) assertNotebookLeaves(pose,half,registry.presentedKind("widget:item",false),-30f)
        }
        val audio = MountBody.model(PlacementModel.Widget(DeskWidgetKind.AUDIO_VISUALIZER,"disc"),half,Vector3.ZERO,null)!!
        val edge = ShellPose(Vector3(.36f,.790f+half.y,0f))
        assertSame(edge,registry.preview("widget:disc",edge,audio))
    }

    private fun assertNotebookLeaves(pose: ShellPose, half: Vector3, contact: DeskPropKind?, relativeYaw: Float) {
        val writer = WidgetMenuTarget("pad",DeskWidgetKind.NOTEBOOK)
        val clipboard = writer.copy(clipboardFor = com.zkwz.spatialstudio.runtime.api.WindowId("writer"))
        val first = writer.menuPose(pose,half,.52f,.44f,contact=contact)
        val second = clipboard.menuPose(pose,half,.36f,.44f,.52f/.44f,contact)
        val expected = pose.rotation.times(EulerAngles(yaw=relativeYaw).toQuat())
        for (panel in listOf(first,second)) {
            assertPoint(expected.rotateVector(Vector3(0f,0f,1f)),panel.rotation.rotateVector(Vector3(0f,0f,1f)))
            assertPoint(expected.rotateVector(Vector3(0f,1f,0f)),panel.rotation.rotateVector(Vector3(0f,1f,0f)))
        }
        assertPoint(expected.rotateVector(Vector3((.52f+.36f)*.5f*first.scale + NOTE_GAP_M*pose.scale,0f,0f)),
            second.position-first.position)
    }

    @Test fun notebookSitsFlushOnItsRigidBackAndResumesItsFreePresentationTurnWhenPulledOff() {
        val registry = PropSurfaces()
        val boardPose = ShellPose(Vector3(.5f,.8f,-1.7f),EulerAngles(yaw=65f,pitch=-13f).toQuat(),1.4f)
        registry.add("board", boardHalf, boardPose, DeskPropPatch(board.kind, boardCenter))
        val book = PlacementModel.Widget(DeskWidgetKind.NOTEBOOK,"pad")
        val half = Vector3(.12f,.15f,.055f)
        val back = ContactBounds(Vector3(-.09f,-.12f,-.027f),Vector3(.105f,.11f,-.022f))
        val mount = MountBody.model(book,half,Vector3.ZERO,back)!!
        val writingZ = BlackboardGeometry.WRITING_Z + .0007f - boardCenter.z
        val front = Vector3(0f,0f,1f)
        val free = boardPose.compose(ShellPose(Vector3(0f,0f,writingZ+.055f),book.kind.designTurn!!,.8f))
        assertNotebookLeaves(free,half,registry.presentedKind("book:pad",false),-30f)
        val placed = registry.preview("book:pad",free,mount)
        val local = boardPose.relative(placed)
        assertPoint(front,local.rotation.rotateVector(front))
        assertEquals(writingZ,local.position.z + back.min.z*local.scale,1e-5f)
        assertNotebookLeaves(placed,half,registry.presentedKind("book:pad",true),0f)
        registry.finish("book:pad",placed,mount)
        assertEquals("board",registry.snapshot().getValue("book:pad").propId)
        assertNotebookLeaves(placed,half,registry.presentedKind("book:pad",false),0f)
        registry.load(registry.snapshot())
        var restored = placed
        registry.restore("book:pad") { restored = it }!!.use {
            val shifted = boardPose.copy(position = boardPose.position + Vector3(.2f,0f,0f),rotation = EulerAngles(yaw=31f,roll=12f).toQuat())
            registry.move("board",shifted)
            assertPoint(shifted.compose(boardPose.relative(placed)).position,restored.position)
            assertPoint(shifted.rotation.rotateVector(front),restored.rotation.rotateVector(front))
            assertNotebookLeaves(restored,half,registry.presentedKind("book:pad",false),0f)
            registry.move("board",boardPose)
        }
        registry.begin("book:pad")
        val grip = WidgetGripFrame.BODY
        val drag = grip.beginDrag(placed,placed.position)
        val outward = boardPose.rotation.rotateVector(front)*.7f
        drag.followPoint(placed.position+outward,placed.position+outward*3f,placed.scale,1f/60f)
        val wanted = grip.alignedBody(drag,placed,book.kind.designTurn) { boardPose.rotation }
        val detached = registry.preview("book:pad",wanted,mount,placed)
        assertNotebookLeaves(detached,half,registry.presentedKind("book:pad",true),-30f)
        registry.clearPreview() // Cancel restores the pre-drag relation, not the free preview.
        registry.restore("book:pad") { assertNotebookLeaves(it,half,registry.presentedKind("book:pad",false),0f) }!!.close()
        registry.begin("book:pad")
        registry.finish("book:pad",registry.preview("book:pad",wanted,mount,placed),mount)
        assertFalse(registry.bound("book:pad"))
        assertPoint(free.rotation.rotateVector(front),detached.rotation.rotateVector(front))
        assertNotebookLeaves(detached,half,registry.presentedKind("book:pad",false),-30f)
        for (kind in listOf(DeskWidgetKind.CALENDAR,DeskWidgetKind.CLOCK,DeskWidgetKind.AUDIO_VISUALIZER)) {
            assertNull(MountBody.model(PlacementModel.Widget(kind,"w"),half,Vector3.ZERO,null)!!.contact(board.kind,CuboidFace.FRONT))
        }
    }

    @Test fun tornPaperTouchesRecessedWritingPlaneNotTrayOrFrame() {
        val props = PropSurfaces()
        val yaw = EulerAngles(yaw=73f).toQuat()
        val root = ShellPose(Vector3(.4f,.9f,-2f),yaw,1.2f)
        props.add("board",boardHalf,root,DeskPropPatch(board.kind,boardCenter))
        val paper = MountBody.panel(paperBounds,paper=true)
        val writingPlane = Vector3(.19f,1.25f,-.0177042875f)-boardCenter
        val localContact = writingPlane + Vector3(0f,0f,.0007f)
        fun near(local: Vector3) = root.compose(ShellPose(local + Vector3(0f,0f,.035f)))
        val free = near(localContact)
        val pose = props.preview("paper:leaf",free,paper)
        props.finish("paper:leaf",pose,paper)
        assertEquals(CuboidFace.FRONT,props.snapshot()["paper:leaf"]?.face)
        val rear = pose.position + pose.rotation.rotateVector(Vector3(0f,0f,paperBounds.min.z*pose.scale))
        assertPoint(root.compose(ShellPose(localContact)).position,rear)
        val belowFrame = near(Vector3(0f,.8f,-.017704f)-boardCenter)
        assertSame(belowFrame,props.preview("paper:other",belowFrame,paper))
        val frame = near(localContact + Vector3(.23f,0f,0f))
        assertSame(frame,props.preview("paper:other",frame,paper))
        assertSame(free,props.preview("window:terminal",free,MountBody.panel(paperBounds,paper=false)))
    }

    @Test fun boardRestsOnItsLowerEdgeWithoutInvisibleFeet() {
        val props = PropSurfaces().apply { addTable("table") }
        val mount = MountBody.model(board,boardHalf,boardCenter,null)!!
        val centerAboveEdge = boardCenter.y - .89534426f
        val free = ShellPose(Vector3(0f,.790f+centerAboveEdge+.01f,0f))
        assertSame(free,props.preview("prop:board",free,mount)) // Even without feet, the full-size bottom edge overhangs.
        val small = free.copy(position=Vector3(0f,.790f+centerAboveEdge*.8f+.02f,0f),scale=.8f)
        val placed = props.preview("prop:board",small,mount)
        props.finish("prop:board",placed,mount)
        assertEquals("table",props.snapshot()["prop:board"]?.propId)
        assertEquals(.790f,placed.position.y - centerAboveEdge*placed.scale,1e-5f)
    }

    @Test fun restoredStackFollowsMovedAndScaledParentWithoutResizingContentsOrCreatingCycles() {
        val props = PropSurfaces().apply { addTable("lower"); addTable("upper",ShellPose(Vector3(3f))) }
        val tableMount = MountBody.model(table,tableHalf,tableCenter,null)!!
        val upper = props.preview("prop:upper",ShellPose(Vector3(0f,.81f+tableCenter.y,0f)),tableMount)
        props.finish("prop:upper",upper,tableMount)
        props.move("upper",upper)
        val widget = PlacementModel.Widget(DeskWidgetKind.CLOCK,"one")
        val clock = MountBody.model(widget,Vector3(.05f),Vector3.ZERO,null)!!
        val clockPose = props.preview("widget:one",ShellPose(Vector3(.09f,2f*.790f+.06f,0f)),clock)
        props.finish("widget:one",clockPose,clock)
        // Only the upper table is near this position: a parent cannot be mounted to its descendant, nor to itself.
        val overUpper = ShellPose(Vector3(0f,2f*.790f + tableCenter.y + .01f,0f))
        assertSame(overUpper,props.preview("prop:lower",overUpper,tableMount))
        assertSame(overUpper,props.preview("prop:upper",overUpper,tableMount))
        val models = listOf(ModelWorldObject(table,floorTable.position,floorTable.rotation,1f,"lower"),
            ModelWorldObject(table,upper.position,upper.rotation,1f,"upper"),ModelWorldObject(widget,clockPose.position,clockPose.rotation,1f))
        val saved = ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(ModelWorldRecord("id","stack",null,models,propBindings=props.snapshot())))).single()
        assertEquals(models.map { it.model to it.propId }, saved.objects.map { it.model to it.propId })
        val restored = PropSurfaces().apply { addTable("lower"); addTable("upper"); load(saved.propBindings) }
        var top = upper
        var display = clockPose
        restored.restore("widget:one") { display = it } // Reverse dependency order must work too.
        restored.restore("prop:upper") { top = it; restored.move("upper",it) }
        val moved = ShellPose(Vector3(1.2f,.6f,-2f),EulerAngles(yaw=90f).toQuat(),2f)
        restored.move("lower",moved)
        val topHeight = (.790f-tableCenter.y)*2f + tableCenter.y
        assertPoint(moved.position+Vector3(0f,topHeight,0f),top.position)
        val clockOffset = Vector3(.09f,.790f-tableCenter.y+.05f,0f)
        assertPoint(top.position + moved.rotation.rotateVector(clockOffset),display.position)
        assertEquals(1f,display.scale,0f)
        assertEquals(1f,top.scale,0f)
        restored.delete("lower")
        assertFalse(restored.bound("prop:upper"))
        assertTrue(restored.bound("widget:one"))
        val freeUpper = ShellPose(Vector3(-1f,.6f,1f))
        restored.move("upper",freeUpper)
        assertPoint(freeUpper.position+clockOffset,display.position)
    }

    @Test fun oldRotatedBoardAndPaperKeepTheirWorldPositionsAcrossRepeatedImports() {
        val oldCenter = Vector3(.000000868f,.9106818f,-.01545402f)
        val oldPose = ShellPose(Vector3(.7f,1.2f,-2f),EulerAngles(yaw=40f,pitch=25f).toQuat(),.75f)
        val contact = Vector3(.2f,1.30f,-.01700429f) - oldCenter
        val root = ModelWorldObject(board,oldPose.position,oldPose.rotation,oldPose.scale,"board")
        val leaf = PropBinding("board",CuboidFace.FRONT,ShellPose(contact,scale=.6f),Vector3(0f,0f,-.006f))
        val world = ModelWorldRecord("old","board with note",null,listOf(root),propBindings=mapOf("paper:leaf" to leaf))
        val json = JSONObject(ModelWorldCodec.encode(listOf(world))).put("schemaVersion",7)
        val saved = json.getJSONArray("worlds").getJSONObject(0)
        saved.getJSONArray("models").getJSONObject(0).remove("hangingBoardPivot")
        saved.getJSONObject("propBindings").getJSONObject("paper:leaf").remove("hangingBoardPivot")
        val restored = ModelWorldCodec.decode(json.toString())
        for (record in listOf(restored.single(),ModelWorldCodec.decode(ModelWorldCodec.encode(restored)).single())) {
            val obj = record.objects.single()
            val pose = ShellPose(obj.position,obj.rotation,obj.scale)
            assertPoint(oldPose.compose(ShellPose(contact)).position,
                pose.compose(ShellPose(Vector3(.2f,1.30f,-.01700429f)-boardCenter)).position)
            assertPoint(leaf.resolve(oldPose).position,record.propBindings.getValue("paper:leaf").resolve(pose).position)
        }
    }

    @Test fun oldMountedBoardNowContactsTheTableAtItsFrameAndTheWallAtItsPin() {
        val root = ModelWorldObject(board,Vector3.ZERO,floorTable.rotation,.5f,"board")
        val reader = ModelWorldCodec.BindingReader(listOf(root))
        fun restoredMount(face: CuboidFace, at: Vector3, anchor: Vector3): ShellPose {
            val binding = PropBinding("support",face,ShellPose(at,scale=.5f),anchor)
            val row = ModelWorldCodec.encodeBinding(binding).apply { remove("hangingBoardPivot") }
            return reader.decode("prop:board",row).resolve(ShellPose(Vector3.ZERO))
        }
        val onTable = restoredMount(CuboidFace.TOP,Vector3(.1f,.79f,0f),Vector3(0f,-.9106818f,0f))
        assertEquals(.79f,onTable.position.y + (.89534426f-boardCenter.y)*onTable.scale,1e-5f)
        val onWall = restoredMount(CuboidFace.FRONT,Vector3(0f,1.45f,-2f),Vector3(0f,0f,-.256179f))
        assertEquals(-2f,onWall.position.z + (-.04429379f-boardCenter.z)*onWall.scale,1e-5f)
    }

    @Test fun legacyBackZRemainsARearContactNotABottomContact() {
        val old = JSONObject("""{"propId":"block","face":"TOP","position":[0,1,0],"rotation":[0,0,0,1],"scale":0.5,"backZ":-0.1}""")
        val pose = ModelWorldCodec.BindingReader(emptyList()).decode("paper:leaf",old).resolve(ShellPose(Vector3.ZERO,scale=2f))
        assertPoint(Vector3(0f,2f,.05f),pose.position)
    }
}
