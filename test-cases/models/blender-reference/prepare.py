"""Run with Blender --background --factory-startup --python prepare.py -- <directory>."""
import hashlib
import json
from pathlib import Path
import sys

import bpy
from mathutils import Vector


root = Path(sys.argv[sys.argv.index("--") + 1]).resolve()
sources = json.loads((root / "sources.json").read_text())
reports = []
for asset in sources["assets"]:
    source = root / asset["file"]
    assert source.stat().st_size == asset["bytes"]
    assert hashlib.sha256(source.read_bytes()).hexdigest() == asset["sha256"]
    destination = source.with_suffix(".blend")
    if destination.exists():
        raise RuntimeError(f"Refusing to replace existing {destination.name}; preserve edits first")
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(source))
    meshes = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
    assert meshes, source.name
    bounds = [obj.matrix_world @ Vector(corner) for obj in meshes for corner in obj.bound_box]
    low = Vector(tuple(min(point[i] for point in bounds) for i in range(3)))
    high = Vector(tuple(max(point[i] for point in bounds) for i in range(3)))
    center = (low + high) * 0.5
    scale = 3.0 / max(high - low)
    parent = bpy.data.objects.new("Reference display transform", None)
    bpy.context.scene.collection.objects.link(parent)
    for obj in list(bpy.context.scene.objects):
        if obj != parent and obj.parent is None:
            obj.parent = parent
    parent.scale = (scale,) * 3
    parent.location = -center * scale
    scene = bpy.context.scene
    scene["source_url"] = asset["url"]
    scene["source_license"] = sources["license"]
    scene["source_sha256"] = asset["sha256"]
    camera = bpy.data.objects.new("Reference camera", bpy.data.cameras.new("Reference camera"))
    scene.collection.objects.link(camera)
    camera.location = (5, -6, 4)
    camera.rotation_euler = (-camera.location).to_track_quat("-Z", "Y").to_euler()
    scene.camera = camera
    lamp = bpy.data.lights.new("Reference area light", "AREA")
    lamp.energy, lamp.size = 1200, 5
    light = bpy.data.objects.new(lamp.name, lamp)
    scene.collection.objects.link(light)
    light.location = (3, -4, 6)
    light.rotation_euler = (-light.location).to_track_quat("-Z", "Y").to_euler()
    scene.world = bpy.data.worlds.new("Reference world")
    scene.world.color = (0.15, 0.15, 0.15)
    scene.render.resolution_x = scene.render.resolution_y = 512
    scene.render.resolution_percentage = 100
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type == "VIEW_3D":
                space = area.spaces.active
                space.shading.type = "MATERIAL"
                space.region_3d.view_location = (0, 0, 0)
                space.region_3d.view_distance = 7
                space.region_3d.view_rotation = camera.rotation_euler.to_quaternion()
    bpy.ops.object.select_all(action="DESELECT")
    for obj in meshes:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    bpy.ops.file.pack_all()
    mesh_count = len(meshes)
    bpy.ops.wm.save_as_mainfile(filepath=str(destination), check_existing=False, compress=False)
    bpy.ops.wm.open_mainfile(filepath=str(destination), load_ui=False, use_scripts=False)
    assert len([obj for obj in bpy.context.scene.objects if obj.type == "MESH"]) == mesh_count
    images = [image for image in bpy.data.images if image.source == "FILE"]
    assert all(image.packed_file or image.packed_files for image in images)
    reports.append({"file": destination.name, "bytes": destination.stat().st_size,
                    "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
                    "meshObjects": mesh_count, "packedImages": len(images),
                    "sourceTriangles": asset["triangles"], "reopened": True})

(root / "prepared.json").write_text(json.dumps({"blenderVersion": bpy.app.version_string,
    "files": reports}, indent=2) + "\n")
print("REFERENCE_MODELS_PREPARED", flush=True)
