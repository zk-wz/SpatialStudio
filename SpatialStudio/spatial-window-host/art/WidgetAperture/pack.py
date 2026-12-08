"""Build the widget aperture shaders, --props glass or --audio crystal, burst and masked filaments.

Use Python 3.14+, --editor-root, and (on WSL) --windows-runner SCRIPT CONFIG
--temp-dir WINDOWS_MOUNT. Existing DeskNote meshes, animation, textures and scene stay intact.
"""
import argparse
import json
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
from string import Template
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo
from uuid import UUID, uuid5

from interfaces import APERTURE, DONOR, LIT, expose, white_texel

ART = Path(__file__).resolve().parent
ASSETS = ART.parents[1] / 'src/main/assets'
bundle_wire = runpy.run_path(str(ART.parent / 'PassthroughFeather/pack.py'))
portable_index, read_int, typed = (bundle_wire[key] for key in ('portable_index','read_int','typed'))

PROP_GLASS = {
    'Table': ('PedestalTable', 'fe2d90db-7776-4c98-8916-fbb8a3727a12'),
    'Blackboard': ('BoardClip', '07aa45b8-47d9-4c28-bdde-488282533512'),
}


WIDGET_GRAPHS = {
    'Pbr': ('07faaa29-155e-454d-b7ea-34ae4781abc0', 0.5, 'MASKED'),
    'Unlit': ('4e49af62-9f94-492f-b919-d95c4e16cb01', 1.0, 'MASKED'),
}
AUDIO_GRAPHS = {
    'Crystal': ('9c2f62a2-3b3e-44b2-ae2c-0eb823897c63', 1.0, 'OPAQUE'),
    'Burst': ('6af9edce-e349-4e55-835a-c24980bc8594', 1.0, 'ADD'),
    'Filament': ('3e817bdf-949c-45f6-baab-a1d6352be0e3', 1.0, 'TRANSPARENT'),
    'FilamentGlow': ('01f33c6e-7e7e-43d2-b275-45e463c96b81', 1.0, 'ADD'),
}
PRISM_STATES = {'Crystal': ('BACK', True), 'Burst': ('NONE', False)}


def widget_scene(definitions):
    objects = []
    for name, (guid, roughness, blending) in definitions.items():
        state = ''
        if name in PRISM_STATES:
            culling, depth_write = PRISM_STATES[name]
            state = f'''
            string cullingMode = "{culling}"
            bool depthWrite = {int(depth_write)}'''
        objects.append(f'''def Material "{name}" (customData = {{
            string materialType = "SHADER_GRAPH"
            string shaderGraphGuid = "{guid}"
            string blendingMode = "{blending}"{state}
            bool applyToneMapping = {int(name=='Pbr')}
        }}) {{
        token outputs:mtlx:surface.connect = </Root/{name}/Surface.outputs:out>
        def Shader "Surface" {{
            uniform token info:id = "ND_UsdPreviewSurface_surfaceshader"
            float inputs:roughness = {roughness}
            token outputs:out
        }}
    }}
    def Mesh "{name}Triangle" (prepend apiSchemas = ["MaterialBindingAPI"]) {{
        rel material:binding = </Root/{name}>
        int[] faceVertexCounts = [3]
        int[] faceVertexIndices = [0, 1, 2]
        point3f[] points = [(0,0,0),(1,0,0),(0,1,0)]
        uniform token subdivisionScheme = "none"
    }}''')
    return '#usda 1.0\n(defaultPrim = "Root")\ndef Xform "Root" {\n' + '\n'.join(objects) + '\n}\n'


def entries(bundle):
    data = bundle.read('AssetInfo.json')
    pos = len(typed(b'spatial::asset::AssetInfoMap') + b'\x0a' + typed(b'spatial::asset::AssetInfo'))
    result = {}
    while pos < len(data):
        _, pos = read_int(data,pos)
        size,pos = read_int(data,pos)
        row = data[pos:pos+size]
        pos += size
        p = 0
        values = {}
        while p < len(row):
            tag,p = read_int(row,p)
            value,p = read_int(row,p)
            if tag & 7 == 2:
                value,p = row[p:p+value],p+value
            values[tag>>3] = value
        result[values[4]] = f'{values[2]}.{values[1].decode()}.data'
    return result


def graph_address(instance):
    return re.search(rb'/__shadergraphs/[a-f0-9]{32}',instance)[0]


def portable_paths(data, folder):
    if isinstance(data,dict):
        return {k:portable_paths(v,folder) for k,v in data.items()}
    if isinstance(data,list):
        return [portable_paths(v,folder) for v in data]
    if isinstance(data,str):
        normalized = data.replace('\\','/')
        if normalized.startswith(folder+'/'):
            return normalized[len(folder)+1:]
    return data


def specialize(graph, kind):
    clip = (ART/'Aperture.glsl').read_text()
    # The Editor-generated name includes the staging path, not just the graph.
    graph = re.sub(r'(?m)^    name : [^,]+,','    name : Aperture,',graph)
    if kind in PRISM_STATES:
        identity = re.search(r'(?m)^    name : [^\n]+\n    guid : [^\n]+',graph)[0]
        params = re.search(r'(?ms)^    parameters : \[.*?^    \],',graph)[0]
        culling, depth_write = PRISM_STATES[kind]
        blending = AUDIO_GRAPHS[kind][2].lower()
        crystal = kind == 'Crystal'
        # Evaluate derivatives before the aperture's non-uniform discard.
        view = '''// Normals and eye are both in the per-eye aperture frame.
        highp vec3 p = getPositionWorldSpace();
        highp vec3 n = normalize(cross(dFdx(p), dFdy(p)));
        highp vec3 v = normalize(getCameraPositionWorldSpace() - p);
        float facing = abs(dot(n, v));''' if crystal else ''
        surface = '''// Each face owns a constant palette key. The upper quarter of
        // each band marks a narrow reflective cut instead of a broad face.
        const vec3 palette[4] = vec3[4](
            vec3(0.59, 0.46, 0.95), vec3(0.34, 0.83, 0.90),
            vec3(0.90, 0.43, 0.69), vec3(0.93, 0.76, 0.59));
        float key = 4.0 * uv.x;
        int band = min(int(key), 3);
        float cut = step(0.75, key - float(band));
        vec3 body = palette[band];
        float mid = 1.0 - smoothstep(0.03, 0.35, abs(uv.y - 0.5));
        float faceLight = smoothstep(0.10, 0.94, facing);
        vec3 radiance = body * mix(0.26, 0.86, faceLight) * (0.76 + 0.24 * mid);
        vec3 whiteCore = mix(body, vec3(0.98, 0.96, 0.94), 0.82);
        radiance = mix(radiance, whiteCore, mid * faceLight * (0.50 + 0.30 * pulse));
        float glint = smoothstep(0.20, 0.46, facing) * (1.0 - smoothstep(0.60, 0.84, facing));
        vec3 reflected = mix(palette[(band + 2) % 4], vec3(0.97, 0.96, 1.0), 0.54);
        vec3 bevel = mix(body * 0.19, reflected, glint * (0.68 + 0.21 * mid + 0.11 * pulse));
        material.baseColor = vec4(mix(radiance, bevel, cut), 1.0);''' if crystal else '''// A textureless 32-row atlas: row zero is the symmetric center quad.
        highp float atlas = uv.y * 32.0;
        int row = int(atlas);
        float across = fract(atlas);
        float u = uv.x;
        vec3 radiance;
        if (row == 0) {
            vec2 xy = 2.0 * vec2(u, across) - 1.0;
            float r = length(xy) / (1.0 + 0.18 * pulse);
            float core = 1.0 - smoothstep(0.04, 0.32, r);
            float halo = 1.0 - smoothstep(0.13, 0.73, r);
            radiance = vec3(1.0, 0.97, 0.92) * core * (0.42 + 0.14 * pulse)
                     + vec3(0.56, 0.46, 0.96) * halo * halo * 0.10;
        } else {
            const vec3 palette[5] = vec3[5](
                vec3(0.62, 0.40, 1.0), vec3(0.28, 0.85, 1.0),
                vec3(1.0, 0.45, 0.68), vec3(0.60, 0.66, 1.0),
                vec3(1.0, 0.76, 0.39));
            vec3 tint = palette[(row - 1) % 5];
            float side = abs(2.0 * across - 1.0);
            if (row <= 11) {
                bool mainRay = row <= 5;
                float tip = (mainRay ? 0.89 : 0.75) + 0.10 * pulse;
                float envelope = smoothstep(0.02, 0.14, u)
                               * (1.0 - smoothstep(0.32, tip, u));
                float width = (1.0 - 0.58 * u) * (0.89 + 0.16 * pulse);
                float spine = 1.0 - smoothstep(0.03, 0.21 * width, side);
                float fringe = 1.0 - smoothstep(0.04, 0.80 * width, side);
                vec3 hot = mix(tint, vec3(1.0, 0.98, 0.95), mainRay ? 0.82 : 0.45);
                radiance = (hot * spine + tint * fringe * fringe * 0.24) * envelope
                         * (mainRay ? 0.32 + 0.21 * pulse : 0.14 + 0.15 * pulse);
            } else {
                // Fade to zero at each wrap; offsets stagger the outward passes.
                float travel = fract(materialParams.phase + float(row - 12) * 0.618034);
                float life = smoothstep(0.0, 0.21, travel) * (1.0 - smoothstep(0.63, 1.0, travel));
                float delta = u - mix(0.11, 0.96, travel);
                float tail = 0.085 + 0.030 * pulse;
                float glimmer = smoothstep(-tail, -0.012, delta) * (1.0 - smoothstep(0.0, 0.034, delta));
                float spine = 1.0 - smoothstep(0.04, 0.28, side);
                float fringe = 1.0 - smoothstep(0.10, 0.67, side);
                radiance = (mix(tint, vec3(1.0), 0.45) * spine + tint * fringe * 0.24)
                         * life * glimmer * (0.13 + 0.24 * pulse);
            }
        }
        material.baseColor = vec4(radiance, 1.0);'''
        return f'''material {{
{identity}
{params}
    shadingModel : unlit, requires : [uv0], blending : {blending},
    culling : {culling.lower()}, depthWrite : {str(depth_write).lower()}
}}
common {{
    #include "engine/common/common_shader_graph.glsl"
}}
fragment {{
{clip}
    #define toneMapping(color) (color)
    void material(inout MaterialInputs material) {{
        {view}
        clipWidgetApertures();
        prepareMaterial(material);
        highp vec2 uv = getUV0();
        float pulse = clamp(materialParams.pulse, 0.0, 1.0);
        {surface}
    }}
}}
'''
    if kind in ('Pbr','Unlit','Filament','FilamentGlow'):
        identity = re.search(r'(?m)^    name : [^\n]+\n    guid : [^\n]+',graph)[0]
        lit = kind == 'Pbr'
        shading = 'lit' if lit else 'unlit'
        params = re.search(r'(?ms)^    parameters : \[.*?^    \],',graph)[0]
        lighting = '''material.metallic = materialParams.metallic;
        material.roughness = materialParams.roughness;
        material.ambientOcclusion = materialParams.occlusion;
        material.emissive = materialParams.emissive;''' if lit else ''
        # This SDK applies a view tone LUT after the user fragment. Bypass it
        # only for the authored unlit colour, independently of instance keywords.
        tone = '' if lit else '#define toneMapping(color) (color)'
        vertex = kind in ('Filament','FilamentGlow')
        attrs = 'uv0, color' if vertex else 'uv0'
        blend = {'Filament': 'transparent', 'FilamentGlow': 'add'}.get(kind, 'masked')
        # Native RGBA8 is white RGB + alpha mask for straight-alpha Filament,
        # and RGB mask + alpha one for additive FilamentGlow. The same graph
        # and blend apply with apertureCount zero or with the clip active.
        ink = 'c *= getGeometryColor();' if vertex else ''
        return f'''material {{
{identity}
{params}
    shadingModel : {shading}, requires : [{attrs}], blending : {blend}, maskThreshold : 0.0
}}
common {{
    #include "engine/common/common_shader_graph.glsl"
}}
fragment {{
{clip}
    {tone}
    void material(inout MaterialInputs material) {{
        clipWidgetApertures();
        prepareMaterial(material);
        vec4 c = materialParams.baseColor;
        if (materialParams.hasBaseMap != 0) c *= texture(materialParams_baseMap,getUV0());
        {ink}
        material.baseColor = vec4(c.rgb,BLEND_MODE_MASKED ? 1.0 : c.a * materialParams.opacity);
        {lighting}
    }}
}}
'''
    # Keep artist vertex and fragment code and include the skinned variants.
    graph = re.sub(r'(?m)^    variantFilter : \[skinning\],\n','',graph)
    graph = graph.replace('fragment {','fragment {\n'+clip,1)
    return graph.replace('void material(inout MaterialInputs material) {','void material(inout MaterialInputs material) {\n        clipWidgetApertures();',1)


def versioned_graph(source):
    # Use one content-derived identity for the bundle graph address, compiled
    # name and GUID. Keep the artist's GUID as the namespace for each material.
    guid = re.search(r'(?m)^    guid : "([^"]+)",',source)[1]
    version = uuid5(UUID(guid),source)
    source = source.replace('    name : Aperture,','    name : m_'+version.hex+',',1)
    source = source.replace(f'    guid : "{guid}",',f'    guid : "{version}",',1)
    return b'/__shadergraphs/'+version.hex.encode(),source


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--editor-root',type=Path,required=True)
    parser.add_argument('--windows-runner',nargs=2,metavar=('SCRIPT','CONFIG'))
    parser.add_argument('--temp-dir',type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--props',action='store_true',help='build the Table and Blackboard glass graphs')
    mode.add_argument('--audio',action='store_true',help='build only the AudioOrb and its filament materials')
    args = parser.parse_args()
    editor = args.editor_root.resolve()
    def native(p):
        return subprocess.check_output(['wslpath','-w',str(p)],text=True).strip() if args.windows_runner else str(p)
    def run(tool,*args_):
        exe = {'bundle':'spatialbundle/spatialbundle.exe','matc':'SpatialEditor/prebuilt/windows/amd64/matc.exe'}[tool]
        cmd = [str(editor/exe)]
        if args.windows_runner:
            script,config = args.windows_runner
            cmd = [sys.executable,script,'--config',config,'run',tool]
        subprocess.run(cmd+[native(x) if isinstance(x,Path) else x for x in args_],check=True)
    sdk = native(editor/'SpatialEditor/resources/shader_sdk.db')
    with TemporaryDirectory(dir=args.temp_dir) as tmp:
        root = Path(tmp).resolve()
        products = []
        if args.props:
            scenes = {s:{f'{s}/{prop}_Glass':'Glass'} for s,(prop,_) in PROP_GLASS.items()}
        elif args.audio:
            scenes = {'AudioOrb':{name:name for name in AUDIO_GRAPHS}}
        else:
            scenes = {'WidgetAperture':{'Pbr':'Pbr','Unlit':'Unlit'},'DeskNote':{'DeskNoteGlass':'Glass','DeskNote_TearOffPaper':'Tear'}}
        for scene,graphs in scenes.items():
            work = root/scene
            sources = work/'Sources'
            usd = sources/'Scenes'/f'{scene}.usda'
            material_only = scene in ('WidgetAperture','AudioOrb')
            out = ASSETS/(f'materials/{scene}.bundle' if material_only else f'models/{scene}/{scene}.bundle')
            if scene in PROP_GLASS:
                prop,guid = PROP_GLASS[scene]
                texture = f'{prop}_Albedo.png'
                usd.parent.mkdir(parents=True)
                images = sources/'AI-Asset'
                images.mkdir()
                shutil.copyfile(ART/'PropGlass'/texture,images/texture)
                source = Template((ART/'PropGlass.usda').read_text()).substitute(SCENE=scene,PROP=prop,GUID=guid)
                source = expose(source,next(iter(graphs)),APERTURE,'../AI-Asset/'+texture)
            elif scene=='DeskNote':
                shutil.copytree(ART.parent/'DeskNote/Sources',sources)
                source = usd.read_text(encoding='utf-8')
                for name,texture in [('DeskNoteGlass','FrostedCover_BaseColor.png'),('DeskNote_TearOffPaper','DeskNotePaperBase.png')]:
                    source = expose(source,name,APERTURE,'../AI-Asset/'+texture)
            else:
                usd.parent.mkdir(parents=True)
                white_texel(usd.parent/'White.png')
                source = widget_scene(AUDIO_GRAPHS if args.audio else WIDGET_GRAPHS)
                for name in graphs:
                    fields = APERTURE
                    if name in PRISM_STATES:
                        fields = fields | {'pulse':('float','0')}
                        if name == 'Burst':
                            fields['phase'] = ('float','0')
                    else:
                        fields = fields | DONOR | (LIT if name == 'Pbr' else {})
                    source = expose(source,name,fields,'White.png')
            usd.write_text(source,encoding='utf-8')
            template = work/'template.bundle'
            run('bundle','pack','-s',sources,'-p',work,'-o',template,'--formats','usda','--scene-files',usd,'--compress-textures','astc4x4')
            final = work/f'{scene}.bundle'
            with ZipFile(template) as generated, ZipFile(template if material_only else out) as donor, ZipFile(final,'w') as dest:
                changes = {}
                src,dst = entries(generated),entries(donor)
                index = donor.read('AssetInfo.json')
                scene_keys = {}
                folder = native(work).replace('\\','/')
                for suffix,kind in graphs.items():
                    (path,) = (work/'.CacheData/MaterialCache').glob(f'*_{suffix.rsplit("/",1)[-1]}_*.mat')
                    graph = path.read_text(encoding='utf-8')
                    key = f'Scenes/{scene}/Root/{suffix}'.encode()
                    template_instance,instance = generated.read(src[key]),donor.read(dst[key])
                    a,b = graph_address(template_instance),graph_address(instance)
                    version,code = versioned_graph(specialize(graph,kind))
                    index = index.replace(b,version)
                    scene_keys[b] = version
                    changes[dst[key]] = template_instance.replace(a,version)
                    meta = json.loads(generated.read(src[a+b'_parm_info']))
                    changes[dst[b+b'_parm_info']] = json.dumps(portable_paths(meta,folder),separators=(',',':')).encode()
                    mtlx = generated.read(src[a+b'_mtlx']).replace(folder.encode()+b'/',b'').replace(folder.replace('/','\\').encode()+b'\\',b'')
                    changes[dst[b+b'_mtlx']] = mtlx
                    entry = dst[b]
                    mat = work/f'{kind}.mat'
                    mat.write_text(code,encoding='utf-8')
                    binary = mat.with_suffix('.material')
                    run('matc','--platform=android','--api=vulkan','--shader-sdk='+sdk,'--output='+native(binary),mat)
                    changes[entry] = binary.read_bytes()
                if scene not in PROP_GLASS:
                    first = f'Scenes/{scene}/Root/{next(iter(graphs))}'.encode()
                    index = portable_index(index,first)
                changes['AssetInfo.json'] = index
                for item in donor.infolist():
                    data = changes[item.filename] if item.filename in changes else donor.read(item)
                    if item.filename.endswith('.scene.data'):
                        for old,new in scene_keys.items():
                            data = data.replace(old,new)
                    dest.writestr(ZipInfo(item.filename),data,compress_type=item.compress_type)
            products.append((final,out))
        for src,dst in products:
            shutil.copyfile(src,dst)


if __name__=='__main__':
    main()
