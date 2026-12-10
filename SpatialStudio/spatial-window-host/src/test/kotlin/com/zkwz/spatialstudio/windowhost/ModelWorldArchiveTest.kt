package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelWorldArchiveTest {
    @Test fun defaultNamesStartAtOneAndSkipExistingNames() {
        assertEquals("世界-1", nextModelWorldName("世界", emptyList()))
        assertEquals("世界-2", nextModelWorldName("世界", listOf("世界-1", "自定义")))
        assertEquals("世界-4", nextModelWorldName("世界", listOf("世界-3", "世界-1", "世界-2")))
        assertEquals("世界-2", nextModelWorldName("世界", listOf("世界-1", "世界-3")))
    }

    @Test fun importedModelReferenceRoundTripsIndependentlyOfCatalog() {
        val asset = PlacementModel.Imported("asset-identity", "My model", PlacementFileFormat.GLB)
        val objectRecord = ModelWorldObject(asset, Vector3(1f, 2f, -3f), EulerAngles(yaw = 20f).toQuat(), .5f)
        val record = ModelWorldRecord("saved", "环境-1", null, listOf(objectRecord))
        val restored = ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(record))).single()
        assertEquals(asset, restored.objects.single().model)
        // Existing installations keep asset bytes by ID, not by the editable display name.
        val root = java.io.File("placement-models")
        assertEquals(java.io.File(root, "asset-identity/model.glb"),
            PlacementModelLibrary(root).file(restored.objects.single().model as PlacementModel.Imported))
        assertEquals(.5f, restored.objects.single().scale, 0f)
    }

    @Test fun importedModelsRetainTheOriginalNormalizedPlacementSize() {
        val model = PlacementModel.Imported("asset", "Model", PlacementFileFormat.STL)
        val size = Vector3(10f, 80f, 40f)
        assertEquals(.6f, size.y * model.defaultScale(size), .00001f)
        assertEquals(.3f, size.y * model.scaleRange(size).start, .00001f)
        assertEquals(1.2f, size.y * model.scaleRange(size).endInclusive, .00001f)
    }

    @Test fun widgetsRetainTheirOwnKindsAndIdentitiesAcrossWorldImports() {
        val a = ModelWorldObject(PlacementModel.Widget(DeskWidgetKind.NOTEBOOK, "first"), Vector3.ZERO, EulerAngles(yaw = 10f).toQuat(), 1f)
        val items = listOf(a) + DeskWidgetKind.entries.map { kind -> a.copy(model = PlacementModel.Widget(kind, "second-$kind")) }
        val world = ModelWorldRecord("world", "desktop", null, items)
        assertEquals(items.map { it.model }, ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(world)))
            .single().objects.map { it.model })
    }

    @Test fun widgetMenuExpansionIsRememberedPerInstanceIncludingLockedObjects() {
        val items = DeskWidgetKind.entries.flatMap { kind ->
            listOf(false,true).map { open ->
                ModelWorldObject(PlacementModel.Widget(kind,"${kind.name}-$open"),Vector3.ZERO,
                    EulerAngles(yaw=0f).toQuat(),kind.defaultScale,locked=open,menuExpanded=open)
            }
        }
        val world=ModelWorldRecord("world","desktop",null,items)
        assertEquals(items,ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(world))).single().objects)
        for (item in items) {
            val row=ModelWorldCodec.encodeObject(item)
            assertEquals(item,ModelWorldCodec.decodeObject(row))
            row.remove("menuExpanded")
            assertEquals(item.copy(menuExpanded=false),ModelWorldCodec.decodeObject(row))
        }
    }

    @Test fun widgetManualYawPersistsWithoutChangingTheSavedBodyPose() {
        val widget = ModelWorldObject(PlacementModel.Widget(DeskWidgetKind.CLOCK, "clock"),
            Vector3(1f,2f,3f), EulerAngles(yaw=70f).toQuat(), .7f, widgetYaw=45f)
        val row = ModelWorldCodec.encodeObject(widget)
        assertEquals(widget,ModelWorldCodec.decodeObject(row))
        row.remove("widgetYaw")
        assertEquals(widget.copy(widgetYaw=0f),ModelWorldCodec.decodeObject(row))
    }

    @Test fun cappedDisplaySizeAndManualSizeReferenceRoundTripSeparately() {
        val item = ModelWorldObject(PlacementModel.Prop(DeskPropKind.TABLE), Vector3(0f,0f,-10f),
            EulerAngles(yaw=0f).toQuat(), 2f, "table", scaleReferenceDistance=2f, scaleReferenceSize=1f)
        val row = ModelWorldCodec.encodeObject(item)
        assertEquals(item, ModelWorldCodec.decodeObject(row))
        row.remove("scaleReferenceDistance")
        row.remove("scaleReferenceSize")
        val legacy = ModelWorldCodec.decodeObject(row)
        assertNull(legacy.scaleReferenceDistance)
        assertEquals(legacy.scale, legacy.scaleReferenceSize, 0f)
    }

    @Test fun distanceCurveKeepsItsReferenceAndSavedSize() {
        val saved = ModelWorldObject(PlacementModel.Prop(DeskPropKind.TABLE), Vector3(0f,0f,-3f),
            EulerAngles(yaw=0f).toQuat(), 1.7f, "table", scaleReferenceDistance=3f, scaleReferenceSize=1.7f)
        val restored = ModelWorldCodec.decodeObject(ModelWorldCodec.encodeObject(saved)).restoredDistanceScale()
        assertEquals(3f,restored.referenceDistance!!,0f)
        assertEquals(ModelDistanceProfile.OBJECT,restored.profile)
        assertEquals(1.7f,restored.factor(3f),0f)
    }

    @Test fun lockPersistsPerInstance() {
        val table = PlacementModel.Prop(DeskPropKind.TABLE)
        val first = ModelWorldObject(table, Vector3.ZERO, EulerAngles(yaw = 30f).toQuat(), .8f, "table-1", locked = true)
        val second = first.copy(propId = "table-2", locked = false)
        val widget = ModelWorldObject(PlacementModel.Widget(DeskWidgetKind.CLOCK, "clock-1"),
            Vector3.ZERO, first.rotation, .8f, locked = true)
        val world = ModelWorldRecord("scene", "Desk", null, listOf(first, second, widget))
        val restored = ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(world))).single()
        assertEquals(world.objects, restored.objects)
    }

    @Test fun savedAttachmentsAddressAnInstanceNotItsAssetAndKeepTheirOwnScale() {
        val target = ModelWorldObject(PlacementModel.CUBOID,Vector3.ZERO,EulerAngles(yaw = 0f).toQuat(),1f,"second")
        val binding = PropBinding.at("second",CuboidFace.FRONT,ShellPose(Vector3.ZERO),
            ShellPose(Vector3(.25f,0f,.55f),scale = .5f),Vector3(0f,0f,-.1f))
        val world = ModelWorldRecord("scene","Desk",null,listOf(target.copy(propId = "first"),target),
            propBindings = mapOf("paper:entry" to binding))
        val restored = ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(world))).single()
        val props = PropSurfaces()
        for (obj in restored.objects) props.add(checkNotNull(obj.propId),Vector3(1f),ShellPose(obj.position,obj.rotation,obj.scale))
        props.load(restored.propBindings)
        var pose: ShellPose? = null
        props.restore("paper:entry") { pose = it }
        props.move("first",ShellPose(Vector3(9f)))
        assertEquals(.25f,checkNotNull(pose).position.x,.00001f)
        val turn = EulerAngles(yaw = 90f).toQuat()
        props.move("second",ShellPose(Vector3(1f,2f,3f),turn,2f))
        val expected = Vector3(1f,2f,3f) + turn.rotateVector(Vector3(.5f,0f,1.05f))
        assertEquals(0f,(checkNotNull(pose).position - expected).length(),.00001f)
        assertEquals(.5f,checkNotNull(pose).scale,0f)
        val last = pose
        props.delete("second")
        props.load(restored.propBindings)
        assertNull(props.restore("paper:entry") { pose = it })
        assertEquals(last,pose)
    }

    @Test fun everyActualFaceSupportsContactButTheBevelIsNotASeventhFace() {
        val props = PropSurfaces()
        val half = Vector3(2f,1f,1f/3f)
        props.add("cube",half,ShellPose(Vector3.ZERO))
        val body = MountBody.panel(ContactBounds(Vector3(-.02f,-.02f,-.01f),Vector3(.02f,.02f,.01f)),paper = false)
        for (side in CuboidFace.entries) {
            val support = side.normal * kotlin.math.abs(Vector3.dot(side.normal,half))
            val placed = props.preview("book:one",ShellPose(support + side.normal * .03f),body)
            props.finish("book:one",placed,body)
            assertEquals(side,props.snapshot()["book:one"]?.face)
            val back = placed.position + placed.rotation.rotateVector(Vector3(0f,0f,-.01f))
            assertEquals(0f,(back - support).length(),.00001f)
        }
        val bevel = ShellPose(Vector3(1.95f,.95f,half.z + .02f))
        assertEquals(bevel,props.preview("book:one",bevel,body))
    }

    @Test fun archiveRetainsAllTransformsAndBothEnvironmentKinds() {
        val first = ModelWorldObject(PlacementModel.CUBOID, Vector3(1.25f, .7f, -3.5f),
            EulerAngles(yaw = 38f).toQuat(), .15f)
        val second = ModelWorldObject(PlacementModel.CUBOID, Vector3(-1.6f, 2.4f, -4f),
            EulerAngles(yaw = -73f).toQuat(), .37f)
        val records = listOf(
            ModelWorldRecord("a", "世界-1", "virtual-environment", listOf(first, second)),
            ModelWorldRecord("b", "世界-2", null, emptyList()),
        )
        val restored = ModelWorldCodec.decode(ModelWorldCodec.encode(records))
        assertEquals(records.map { it.summary }, restored.map { it.summary })
        assertEquals("virtual-environment", restored[0].environmentId)
        assertNull(restored[1].environmentId)
        assertEquals(0, restored[1].objects.size)
        for ((expected, actual) in records[0].objects.zip(restored[0].objects)) {
            assertEquals(expected.model, actual.model)
            assertEquals(expected.position.x, actual.position.x, 0f)
            assertEquals(expected.position.y, actual.position.y, 0f)
            assertEquals(expected.position.z, actual.position.z, 0f)
            assertEquals(expected.rotation.x, actual.rotation.x, 0f)
            assertEquals(expected.rotation.y, actual.rotation.y, 0f)
            assertEquals(expected.rotation.z, actual.rotation.z, 0f)
            assertEquals(expected.rotation.w, actual.rotation.w, 0f)
            assertEquals(expected.scale, actual.scale, 0f)
        }
    }

    @Test fun archiveRestoresRectangleAndPolygonAtTheirSavedDepths() {
        val rectangle = EnvironmentCutoutOpening(Vector3(.3f, 1.6f, -.2f),
            EnvironmentCutoutDirection(.18f, -.12f), .61f, 19f, 12f)
        val polygon = checkNotNull(PassthroughPolygon.fromOutline(listOf(
            Vector3(-1f, -1f, 0f), Vector3(1f, -.5f, 0f), Vector3(.45f, 1f, 0f), Vector3(-.7f, .75f, 0f))))
        val drawn = EnvironmentCutoutOpening(Vector3(-.4f, 1.4f, .2f),
            EnvironmentCutoutDirection(-.4f, .21f), .73f, 24f, 17f, polygon,
            stereoView = PassthroughStereoView(Vector3(-.35f, 1.42f, .18f), Vector3(.06f, .01f, .02f)))
        val saved = listOf(rectangle, drawn)
        val restored = ModelWorldCodec.decode(ModelWorldCodec.encode(listOf(
            ModelWorldRecord("regions", "环境-1", "ArtGallery", emptyList(), saved)
        ))).single().passthroughRegions
        assertEquals(2, restored.size)
        for ((expected, actual) in saved.zip(restored)) {
            assertEquals(expected.polygon == null, actual.polygon == null)
            assertEquals(expected.origin, actual.origin)
            assertEquals(expected.direction, actual.direction)
            assertEquals(expected.distance, actual.distance, 0f)
            assertEquals(expected.widthDegrees, actual.widthDegrees, 0f)
            assertEquals(expected.heightDegrees, actual.heightDegrees, 0f)
            assertEquals(expected.outline, actual.outline)
            assertEquals(expected.creationStereoView, actual.creationStereoView)
        }
    }

}
