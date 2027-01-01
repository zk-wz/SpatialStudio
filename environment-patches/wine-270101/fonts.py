"""Open fonts for Wine. The session already supplies Noto Sans CJK SC, Symbols 2 and Emoji."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import subprocess
import tempfile

from inputs import RUNTIME, WORK, fetch, run

CJK = 'https://raw.githubusercontent.com/notofonts/noto-cjk/f8d157532fbfaeda587e826d4cd5b21a49186f7c'
MATH = 'https://raw.githubusercontent.com/google/fonts/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/notosansmath'
DEBIAN = 'https://deb.debian.org/debian/pool/main/f'
FILES = {
    'NotoSansCJKsc-Bold.otf': f'{CJK}/Sans/OTF/SimplifiedChinese/NotoSansCJKsc-Bold.otf',
    'NotoSansCJKjp-Regular.otf': f'{CJK}/Sans/OTF/Japanese/NotoSansCJKjp-Regular.otf',
    'NotoSerifCJKsc-Regular.otf': f'{CJK}/Serif/OTF/SimplifiedChinese/NotoSerifCJKsc-Regular.otf',
    'NotoSerifCJKsc-Bold.otf': f'{CJK}/Serif/OTF/SimplifiedChinese/NotoSerifCJKsc-Bold.otf',
    'NotoSansMonoCJKsc-Regular.otf': f'{CJK}/Sans/Mono/NotoSansMonoCJKsc-Regular.otf',
    'OFL-NotoSansCJK.txt': f'{CJK}/Sans/LICENSE',
    'OFL-NotoSerifCJK.txt': f'{CJK}/Serif/LICENSE',
    'NotoSansMath-Regular.ttf': f'{MATH}/NotoSansMath-Regular.ttf',
    'OFL-NotoSansMath.txt': f'{MATH}/OFL.txt',
    'LXGWWenKaiLite-Regular.ttf': 'https://github.com/lxgw/LxgwWenKai-Lite/releases/download/v1.530/LXGWWenKaiLite-Regular.ttf',
    'OFL-LXGWWenKaiLite.txt': 'https://raw.githubusercontent.com/lxgw/LxgwWenKai-Lite/v1.530/OFL.txt',
    'fonts-liberation2_2.1.5-1_all.deb': f'{DEBIAN}/fonts-liberation2/fonts-liberation2_2.1.5-1_all.deb',
    'fonts-dejavu-core_2.37-6_all.deb': f'{DEBIAN}/fonts-dejavu/fonts-dejavu-core_2.37-6_all.deb',
}

# Missing family names only. GDI and DirectWrite give an installed family priority.
FAMILIES = {
    'Noto Sans CJK SC': ('Microsoft YaHei', 'Microsoft YaHei UI', '微软雅黑', '微软雅黑 UI',
                         'SimHei', '黑体', 'DengXian', '等线', 'Microsoft JhengHei', 'Microsoft JhengHei UI', '微軟正黑體'),
    'Noto Serif CJK SC': ('SimSun', '宋体', 'FangSong', '仿宋', '仿宋_GB2312',
                          'MingLiU', 'PMingLiU', '細明體', '新細明體'),
    'LXGW WenKai Lite': ('KaiTi', '楷体', '楷体_GB2312'),
    'Noto Sans CJK JP': ('MS Gothic', 'MS PGothic', 'MS UI Gothic', 'ＭＳ ゴシック', 'ＭＳ Ｐゴシック',
                         'Meiryo', 'メイリオ', 'Yu Gothic', 'Yu Gothic UI'),
    'Noto Sans Mono CJK SC': ('NSimSun', '新宋体'),
    'Liberation Sans': ('Arial', 'Helvetica', 'Microsoft Sans Serif', 'Segoe UI', 'Segoe UI Semibold',
                        'Verdana', 'Calibri', 'Trebuchet MS'),
    'Liberation Serif': ('Times New Roman', 'Times', 'Georgia', 'Cambria', 'Palatino Linotype'),
    'Liberation Mono': ('Courier New', 'Consolas', 'Lucida Console'),
    'DejaVu Sans': ('Segoe UI Symbol', 'Arial Unicode MS'),
    'Noto Sans Math': ('Cambria Math',),
    'Noto Color Emoji': ('Segoe UI Emoji',),
}


def install_file(name):
    source = fetch(FILES[name], name)
    dest = RUNTIME / 'wine/share/wine/fonts'
    notices = RUNTIME / 'licenses/fonts'
    if name.endswith('.deb'):
        package = name.split('_')[0]
        with tempfile.TemporaryDirectory(dir=WORK) as tmp:
            with subprocess.Popen(['bsdtar', '-xOf', source, 'data.tar.*'], stdout=subprocess.PIPE) as data:
                run('bsdtar', '-xf', '-', '-C', tmp, './usr/share', stdin=data.stdout)
                if data.wait():
                    raise subprocess.CalledProcessError(data.returncode, data.args)
            share = Path(tmp) / 'usr/share'
            pattern = 'Liberation*.ttf' if package == 'fonts-liberation2' else 'DejaVuSans.ttf'
            for font in (share / 'fonts').rglob(pattern):
                shutil.copyfile(font, dest / font.name)
            shutil.copyfile(share / 'doc' / package / 'copyright', notices / (package + '.copyright'))
    else:
        shutil.copyfile(source, (notices if name.endswith('.txt') else dest) / name)


def install():
    (RUNTIME / 'licenses/fonts').mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(max_workers=5) as pool:
        list(pool.map(install_file, FILES))

    # Use the generated INF as the source on every packaging pass. SetupAPI reads
    # the BOM before interpreting localized names. NOCLOBBER preserves user choices.
    base = (WORK / 'wine-build/loader/wine.inf').read_text()
    key = r'HKCU,Software\Wine\Fonts\Replacements,'
    replacements = [f'{key}"{name}",2,"{family}"' for family, names in FAMILIES.items() for name in names]
    aliases = {name for names in FAMILIES.values() for name in names}
    lines = []
    for line in base.splitlines():
        if line.startswith(key) and line.split('"')[1] in aliases:
            continue
        lines.append(line)
        if line == '[Fonts]':
            lines.extend(replacements)
    (RUNTIME / 'wine/share/wine/wine.inf').write_bytes(('\ufeff' + '\r\n'.join(lines) + '\r\n').encode('utf-16le'))
