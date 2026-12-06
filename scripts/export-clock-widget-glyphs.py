"""Blender 5.3: blender -b Clock/Blender/Clock.blend -P scripts/export-clock-widget-glyphs.py -- <glyphs.bin>

Evaluate the original four String-to-Curves / fill / extrude branches, including
Blender's font fallback, offsets and different extrusion depths. Never save the blend.
"""
import math
from pathlib import Path
import struct
import sys

import bpy
from mathutils import Matrix, Vector


scene = bpy.data.scenes['时钟']
bpy.context.window.scene = scene
obj = scene.objects['Cube.010']
graph = obj.modifiers[0].node_group
view = bpy.context.view_layer
deps = bpy.context.evaluated_depsgraph_get()

# Same donor pivot and scale as Clock/Exchange/export_clock.py; then convert
# the normalized Blender -Y front/Z up to the delivered USD +Z front/Y up.
points = [ev.matrix_world @ v.co for ob in scene.objects for ev in [ob.evaluated_get(deps)] for v in ev.data.vertices]
pivot = Vector(((min(p.x for p in points) + max(p.x for p in points)) / 2,
                (min(p.y for p in points) + max(p.y for p in points)) / 2, min(p.z for p in points)))
transform = Matrix.Rotation(-math.pi / 2, 4, 'X') @ Matrix.Scale(.06, 4) @ Matrix.Rotation(math.pi, 4, 'Z') @ Matrix.Translation(-pivot) @ obj.matrix_world
normal_matrix = transform.to_3x3().inverted().transposed()
output = graph.nodes['Group Output'].inputs['Geometry']


def evaluated():
    graph.update_tag()
    view.update()
    return obj.evaluated_get(deps).data


def right_edge(socket, text):
    socket.default_value = text
    return max((transform @ v.co).x for v in evaluated().vertices)


def geometry(out):
    mesh = evaluated()
    mesh.calc_loop_triangles()
    coords = [tuple(transform @ v.co) for v in mesh.vertices]
    normals = [tuple((normal_matrix @ n.vector).normalized()) for n in mesh.corner_normals]
    vertices, indices = {}, []
    for tri in mesh.loop_triangles:
        for loop in tri.loops:
            vertex = coords[mesh.loops[loop].vertex_index] + normals[loop]
            indices.append(vertices.setdefault(vertex, len(vertices)))
    out.write(struct.pack('>II', len(vertices), len(indices)))
    for vertex in vertices:
        out.write(struct.pack('>6f', *vertex))
    out.write(struct.pack('>%dH' % len(indices), *indices))


rows = ['0123456789:', '0123456789/', 'MonTueWdsThFriSatSun周一二三四五六日',
        '0123456789/Leap Month正一二三四五六七八九十冬腊月廿初闰三日']
with Path(sys.argv[sys.argv.index('--') + 1]).open('wb') as out:
    # The divider is the unchanged fifth geometry branch, not generated artwork.
    graph.links.new(graph.nodes['Transform Geometry.005'].outputs['Geometry'], output)
    geometry(out)
    for row, alphabet in enumerate(rows):
        suffix = '' if row == 0 else '.%03d' % row
        graph.links.new(graph.nodes['Set Position' + suffix].outputs['Geometry'], output)
        socket = graph.nodes['String to Curves' + suffix].inputs['String']
        marker = right_edge(socket, '|')
        letters = sorted(set(alphabet))
        out.write(struct.pack('>H', len(letters)))
        for char in letters:
            # Difference of the identical trailing marker measures the author's
            # typographic advance rather than assuming equal digit widths.
            advance = right_edge(socket, char + '|') - marker
            socket.default_value = char
            out.write(struct.pack('>Hf', ord(char), advance))
            geometry(out)
