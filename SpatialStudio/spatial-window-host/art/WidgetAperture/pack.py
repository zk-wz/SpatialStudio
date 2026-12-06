"""Build the two widget donor shaders and extend the two authored DeskNote graphs.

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
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo

from interfaces import APERTURE, DONOR, LIT, expose, white_texel

ART = Path(__file__).resolve().parent
ASSETS = ART.parents[1] / 'src/main/assets'
bundle_wire = runpy.run_path(str(ART.parent / 'PassthroughFeather/pack.py'))
portable_index, read_int, typed = (bundle_wire[key] for key in ('portable_index','read_int','typed'))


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


def specialize(graph, old_name, kind):
    clip = (ART/'Aperture.glsl').read_text()
    graph = re.sub(r'(?m)^    name : [^,]+,','    name : '+old_name+',',graph)
    if kind in ('Pbr','Unlit'):
        identity = re.search(r'(?m)^    name : [^\n]+\n    guid : [^\n]+',graph)[0]
        lit = kind == 'Pbr'
        shading = 'lit' if lit else 'unlit'
        params = re.search(r'(?ms)^    parameters : \[.*?^    \],',graph)[0]
        lighting = '''material.metallic = materialParams.metallic;
        material.roughness = materialParams.roughness;
        material.ambientOcclusion = materialParams.occlusion;
        material.emissive = materialParams.emissive;''' if lit else ''
        return f'''material {{
{identity}
{params}
    shadingModel : {shading}, requires : [uv0], blending : masked, maskThreshold : 0.0
}}
fragment {{
{clip}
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--editor-root',type=Path,required=True)
    parser.add_argument('--windows-runner',nargs=2,metavar=('SCRIPT','CONFIG'))
    parser.add_argument('--temp-dir',type=Path)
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
        for scene,graphs in [('WidgetAperture',{'Pbr':'Pbr','Unlit':'Unlit'}),('DeskNote',{'DeskNoteGlass':'Glass','DeskNote_TearOffPaper':'Tear'})]:
            work = root/scene
            sources = work/'Sources'
            usd = sources/'Scenes'/f'{scene}.usda'
            out = ASSETS/('materials/WidgetAperture.bundle' if scene=='WidgetAperture' else 'models/DeskNote/DeskNote.bundle')
            if scene=='DeskNote':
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
            with ZipFile(template) as generated, ZipFile(out if scene=='DeskNote' else template) as donor, ZipFile(final,'w') as dest:
                changes = {}
                src,dst = entries(generated),entries(donor)
                folder = native(work).replace('\\','/')
                for suffix,kind in graphs.items():
                    (path,) = (work/'.CacheData/MaterialCache').glob(f'*_{suffix}_*.mat')
                    graph = path.read_text(encoding='utf-8')
                    key = f'Scenes/{scene}/Root/{suffix}'.encode()
                    template_instance,instance = generated.read(src[key]),donor.read(dst[key])
                    a,b = graph_address(template_instance),graph_address(instance)
                    changes[dst[key]] = template_instance.replace(a,b)
                    if kind == 'Unlit':
                        # The Editor 6.2 compiler no longer accepts toneMappingEnabled.
                        # Enable its declared TONE_MAPPING_OFF specialization, alongside
                        # the Editor-generated enabled keywords (instance field 26).
                        changes[dst[key]] += bundle_wire['string_field'](26,b'TONE_MAPPING_OFF')
                    meta = json.loads(generated.read(src[a+b'_parm_info']))
                    changes[dst[b+b'_parm_info']] = json.dumps(portable_paths(meta,folder),separators=(',',':')).encode()
                    mtlx = generated.read(src[a+b'_mtlx']).replace(folder.encode()+b'/',b'').replace(folder.replace('/','\\').encode()+b'\\',b'')
                    changes[dst[b+b'_mtlx']] = mtlx
                    entry = dst[b]
                    name = re.search(rb'MAT_NAME\x00.{4}([^\0]+)',donor.read(entry),re.S)[1].decode()
                    mat = work/f'{kind}.mat'
                    mat.write_text(specialize(graph,name,kind),encoding='utf-8')
                    binary = mat.with_suffix('.material')
                    run('matc','--platform=android','--api=vulkan','--shader-sdk='+sdk,'--output='+native(binary),mat)
                    changes[entry] = binary.read_bytes()
                first = f'Scenes/{scene}/Root/{next(iter(graphs))}'.encode()
                changes['AssetInfo.json'] = portable_index(donor.read('AssetInfo.json'),first)
                for item in donor.infolist():
                    data = changes[item.filename] if item.filename in changes else donor.read(item)
                    dest.writestr(ZipInfo(item.filename),data,compress_type=item.compress_type)
            products.append((final,out))
        for src,dst in products:
            shutil.copyfile(src,dst)


if __name__=='__main__':
    main()
