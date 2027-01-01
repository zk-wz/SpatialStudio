"""Generate one Fontconfig fragment. Keep requested family names ahead of substitutes."""
import sys
from xml.etree import ElementTree as ET

ALTERNATES = {
    'Inter': ('-apple-system', 'BlinkMacSystemFont', 'SF Pro', 'SF Pro Text', 'SF Pro Display',
              'San Francisco', 'Segoe UI', 'Segoe UI Variable', 'Segoe UI Semibold', 'Helvetica Neue', 'Aptos'),
    'Liberation Sans': ('Arial', 'Helvetica', 'Microsoft Sans Serif'),
    'Liberation Serif': ('Times New Roman', 'Times'),
    'Liberation Mono': ('Courier New', 'Courier', 'Lucida Console'),
    'JetBrains Mono': ('Consolas', 'Menlo', 'Monaco'),
    'Noto Sans': ('Tahoma',),
    'Noto Serif': ('Georgia',),
    'DejaVu Sans': ('Verdana', 'Segoe UI Symbol', 'Arial Unicode MS'),
    'Carlito': ('Calibri', 'Calibri Light'),
    'Caladea': ('Cambria',),
    'STIX Two Math': ('Cambria Math',),
    'Noto Color Emoji': ('Segoe UI Emoji', 'Apple Color Emoji'),
    'Noto Sans CJK SC': ('Microsoft YaHei', 'Microsoft YaHei UI', '微软雅黑', '微软雅黑 UI',
                         'SimHei', '黑体', 'DengXian', '等线', 'PingFang SC', '苹方', '苹方-简',
                         'Hiragino Sans GB', '冬青黑体'),
    'Noto Serif CJK SC': ('SimSun', '宋体', 'FangSong', '仿宋', '仿宋_GB2312'),
    'Noto Sans Mono CJK SC': ('NSimSun', '新宋体'),
    'LXGW WenKai': ('KaiTi', '楷体', '楷体_GB2312'),
    'Noto Sans CJK TC': ('Microsoft JhengHei', 'Microsoft JhengHei UI', '微軟正黑體', 'PingFang TC'),
    'Noto Serif CJK TC': ('MingLiU', 'PMingLiU', '細明體', '新細明體'),
    'Noto Sans CJK HK': ('PingFang HK',),
    'Noto Sans CJK JP': ('MS Gothic', 'MS PGothic', 'MS UI Gothic', 'ＭＳ ゴシック', 'ＭＳ Ｐゴシック',
                         'Yu Gothic', 'Yu Gothic UI', 'Meiryo', 'メイリオ'),
    'Noto Serif CJK JP': ('MS Mincho', 'MS PMincho', 'Yu Mincho'),
    'Noto Sans CJK KR': ('Malgun Gothic', '맑은 고딕', 'Gulim'),
    'Noto Serif CJK KR': ('Batang',),
}
GENERIC = {
    'sans-serif': (('Inter', 'Noto Sans', 'Liberation Sans'), 'Noto Sans CJK'),
    'serif': (('Liberation Serif', 'Noto Serif'), 'Noto Serif CJK'),
    'monospace': (('JetBrains Mono', 'DejaVu Sans Mono', 'Liberation Mono'), 'Noto Sans Mono CJK'),
}
REGIONS = {'ja': 'JP', 'ko': 'KR', 'zh-tw': 'TC', 'zh-hk': 'HK', 'zh-mo': 'HK', 'zh-hant': 'TC'}


def alias(root, family, priority, faces):
    node = ET.SubElement(root, 'alias', binding='same')
    ET.SubElement(node, 'family').text = family
    group = ET.SubElement(node, priority)
    for face in faces:
        ET.SubElement(group, 'family').text = face


def generate(path):
    root = ET.Element('fontconfig')
    ET.SubElement(root, 'description').text = 'SpatialStudio desktop fonts and symbols'
    for face, families in ALTERNATES.items():
        for name in families:
            alias(root, name, 'accept', (face,))
    for family in ('system-ui', 'sans', 'Sans Serif'):
        alias(root, family, 'accept', ('sans-serif',))
    alias(root, 'emoji', 'prefer', ('Noto Color Emoji', 'Noto Emoji'))
    alias(root, 'math', 'prefer', ('STIX Two Math', 'Latin Modern Math', 'Noto Sans Math'))
    for family, (latin, cjk) in GENERIC.items():
        # Resolve an explicit regional language before the generic Latin defaults.
        for language, region in REGIONS.items():
            rule = ET.SubElement(root, 'match', target='pattern')
            ET.SubElement(ET.SubElement(rule, 'test', name='lang', compare='contains'), 'string').text = language
            ET.SubElement(ET.SubElement(rule, 'test', name='family'), 'string').text = family
            edit = ET.SubElement(rule, 'edit', name='family', mode='prepend', binding='same')
            ET.SubElement(edit, 'string').text = f'{cjk} {region}'
        # The CJK mono family supplies half-width ASCII and full-width Han together.
        fallback = [] if family == 'monospace' else list(latin)
        fallback.append(f'{cjk} SC')
        if family == 'monospace':
            fallback.extend((*latin, 'Symbols Nerd Font Mono'))
        fallback += ['Noto Sans Symbols', 'Noto Sans Symbols 2', 'Noto Sans Thai',
                     'Noto Sans Devanagari', 'Noto Sans Bengali', 'Noto Sans Myanmar',
                     'Noto Sans Khmer', 'Noto Serif Tibetan', 'Noto Sans Mongolian']
        fallback += ['Noto Naskh Arabic' if family == 'serif' else 'Noto Sans Arabic', 'Noto Sans Hebrew',
                     'Noto Color Emoji', 'Noto Emoji']
        alias(root, family, 'prefer', fallback)
    ET.indent(root)
    with open(path, 'w', encoding='utf-8') as out:
        out.write('<?xml version="1.0"?>\n<!DOCTYPE fontconfig SYSTEM "urn:fontconfig:fonts.dtd">\n')
        out.write(ET.tostring(root, encoding='unicode') + '\n')


if __name__ == '__main__':
    generate(sys.argv[1])
