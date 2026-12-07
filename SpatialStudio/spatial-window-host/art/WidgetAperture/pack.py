"""Build the widget aperture shaders or, with --props, the built-in prop glass shaders.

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


def widget_scene():
    objects = []
    for name, guid, roughness in [('Pbr','07faaa29-155e-454d-b7ea-34ae4781abc0',0.5),
                                  ('Unlit','4e49af62-9f94-492f-b919-d95c4e16cb01',1.0)]:
        objects.append(f'''def Material "{name}" (customData = {{
            string materialType = "SHADER_GRAPH"
            string shaderGraphGuid = "{guid}"
            string blendingMode = "MASKED"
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
    if kind in ('Pbr','Unlit'):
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
        return f'''material {{
{identity}
{params}
    shadingModel : {shading}, requires : [uv0], blending : masked, maskThreshold : 0.0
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
    parser.add_argument('--props',action='store_true',help='build the Table and Blackboard glass graphs instead of the widgets')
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
        scenes = ({s:{f'{s}/{prop}_Glass':'Glass'} for s,(prop,_) in PROP_GLASS.items()} if args.props else
                  {'WidgetAperture':{'Pbr':'Pbr','Unlit':'Unlit'},'DeskNote':{'DeskNoteGlass':'Glass','DeskNote_TearOffPaper':'Tear'}})
        for scene,graphs in scenes.items():
            work = root/scene
            sources = work/'Sources'
            usd = sources/'Scenes'/f'{scene}.usda'
            out = ASSETS/('materials/WidgetAperture.bundle' if scene=='WidgetAperture' else f'models/{scene}/{scene}.bundle')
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
                source = widget_scene()
                for name in graphs:
                    source = expose(source,name,APERTURE|DONOR|(LIT if name=='Pbr' else {}),'White.png')
            usd.write_text(source,encoding='utf-8')
            template = work/'template.bundle'
            run('bundle','pack','-s',sources,'-p',work,'-o',template,'--formats','usda','--scene-files',usd,'--compress-textures','astc4x4')
            final = work/f'{scene}.bundle'
            with ZipFile(template) as generated, ZipFile(template if scene=='WidgetAperture' else out) as donor, ZipFile(final,'w') as dest:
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
