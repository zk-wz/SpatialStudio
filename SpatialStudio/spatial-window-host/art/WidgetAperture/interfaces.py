"""Generate public MaterialX graph inputs through spatialbundle rather than synthesizing its ABI."""
from pathlib import Path
import struct
import zlib

APERTURE = {'apertureMap':('asset',None), 'apertureCoverage':('asset',None), 'apertureCount':('int','0'),
            **{key:('float4','(0,0,0,0)') for key in ('plane0','u0','v0')}}
DONOR = {'baseColor':('float4','(1,1,1,1)'), 'baseMap':('asset',None), 'hasBaseMap':('int','0'), 'opacity':('float','1')}
LIT = {'metallic':('float','0'), 'roughness':('float','0.5'), 'occlusion':('float','1'), 'emissive':('float4','(0,0,0,0)')}


def white_texel(path):
    def chunk(tag, data):
        return struct.pack('>I',len(data))+tag+data+struct.pack('>I',zlib.crc32(tag+data))
    Path(path).write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',1,1,8,6,0,0,0))+
                           chunk(b'IDAT',zlib.compress(b'\x00\xff\xff\xff\xff'))+chunk(b'IEND',b''))


def expose(source, name, fields, texture):
    """Reference each public input from the PreviewSurface's unused displacement socket.

    This makes the Editor emit the official native parameter records, instance defaults,
    sampler addresses and MaterialX input maps. The final fragment uses the inputs directly.
    For DeskNote this does not touch the existing color, opacity, or vertex graph.
    """
    root = '/Root/'+name
    surface = source.index('token outputs:mtlx:surface.connect = <'+root+'/')
    node_name = source[surface:].split('/'+name+'/',1)[1].split('.outputs:',1)[0]
    insert = source.index('token outputs:out', source.index('def Shader "'+node_name+'"',surface))
    nodes = []
    previous = None
    for key,(typ,default) in fields.items():
        nodes.append(f'{typ} inputs:{key} = '+(f'@{texture}@' if typ=='asset' else default))
        address = f'<{root}.inputs:{key}>'
        reader = 'Bind_'+key
        if typ != 'float':
            op, port, extra = {'asset':('ND_image_float','file',''), 'int':('ND_convert_integer_float','in',''),
                               'float4':('ND_dotproduct_vector4','in1','float4 inputs:in2 = (1,1,1,1)')}[typ]
            nodes.extend([f'def Shader "{reader}" {{', f'uniform token info:id = "{op}"',
                          f'{typ} inputs:{port}.connect = {address}',extra,'float outputs:out','}'])
            address = f'<{root}/{reader}.outputs:out>'
        if previous:
            nodes.extend([f'def Shader "Sum_{key}" {{','uniform token info:id = "ND_add_float"',
                          f'float inputs:in1.connect = {previous}',f'float inputs:in2.connect = {address}',
                          'float outputs:out','}'])
            address = f'<{root}/Sum_{key}.outputs:out>'
        previous = address
    return (source[:surface]+'\n'.join(nodes)+'\n'+source[surface:insert]+
            'float inputs:displacement.connect = '+previous+'\n'+source[insert:])
