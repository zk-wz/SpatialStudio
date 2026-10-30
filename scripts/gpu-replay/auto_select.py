"""One explicitly armed viewport selection in the fixed reference scene; never saves."""
import json
import os
from pathlib import Path
import time

import bpy
import gpu
from bpy_extras.view3d_utils import location_3d_to_region_2d
from mathutils import Vector

DIRECTORY = Path(__file__).resolve().parent
OUTPUT = DIRECTORY / 'automation.jsonl'
START = time.monotonic()
attempts = 0
scenario = os.environ.get('SPATIAL_GPU_REPLAY_SCENARIO', 'startup')
loaded = scenario == 'startup'


def emit(event, **fields):
    with OUTPUT.open('a') as stream:
        stream.write(json.dumps(dict(event=event, pid=os.getpid(), wallNs=time.time_ns(),
                                    monoNs=time.monotonic_ns(), **fields)) + '\n')


def finish():
    emit('automation_quit')
    bpy.ops.wm.quit_blender()


def tick():
    global attempts, loaded
    if time.monotonic() - START > 150:
        emit('automation_not_armed_or_view_missing')
        finish()
        return None
    if not loaded:
        if not (DIRECTORY / 'load.once').exists():
            return 0.5
        (DIRECTORY / 'load.once').unlink()
        loaded = True
        emit('load_begin')
        bpy.ops.wm.open_mainfile(filepath='/home/spatialdesktop/SpatialStudioTestCases/models/blender-reference/Avocado.blend',
                                 load_ui=True, use_scripts=False)
        emit('load_end', engine=bpy.context.scene.render.engine)
        return 0.5
    trigger = DIRECTORY / ('select-' + str(attempts + 1) + '.once')
    if not trigger.exists():
        return 0.5
    maximum = 2 if scenario == 'reload' else 1
    if attempts >= maximum:
        return None
    for window in bpy.context.window_manager.windows:
        for area in window.screen.areas:
            if area.type != 'VIEW_3D':
                continue
            region = next((item for item in area.regions if item.type == 'WINDOW'), None)
            if not region or region.width < 64 or region.height < 64:
                continue
            mesh = next((obj for obj in bpy.context.scene.objects if obj.type == 'MESH'), None)
            if mesh is None:
                emit('automation_no_mesh')
                finish()
                return None
            center = sum((mesh.matrix_world @ Vector(corner) for corner in mesh.bound_box), Vector()) / 8
            point = location_3d_to_region_2d(region, area.spaces.active.region_3d, center)
            if point is None or not (0 <= point.x < region.width and 0 <= point.y < region.height):
                emit('automation_mesh_not_in_view')
                finish()
                return None
            attempts += 1  # Set before invoking; a blocked call can never cause a retry.
            trigger.unlink()
            emit('selection_begin', selection=attempts, regionWidth=region.width, regionHeight=region.height,
                 x=int(point.x), y=int(point.y), renderer=gpu.platform.renderer_get(),
                 backend=gpu.platform.backend_type_get(), engine=bpy.context.scene.render.engine)
            try:
                with bpy.context.temp_override(window=window, area=area, region=region):
                    result = bpy.ops.view3d.select('EXEC_DEFAULT', location=(int(point.x), int(point.y)),
                                                 extend=False, deselect=False, toggle=False)
                emit('selection_end', selection=attempts, result=sorted(result))
            except Exception as exc:
                emit('selection_error', kind=type(exc).__name__)
            if attempts == maximum:
                bpy.app.timers.register(finish, first_interval=5.0)
                return None
            return 0.5
    return 0.5


emit('automation_ready', version=bpy.app.version_string,
     engine=bpy.context.scene.render.engine, meshes=sum(obj.type == 'MESH' for obj in bpy.context.scene.objects))
bpy.app.timers.register(tick, first_interval=1.0, persistent=True)
