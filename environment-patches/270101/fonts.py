"""Collect redistributable fonts and notices without installing host packages."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile

WORK = Path(__file__).resolve().parent / 'workspace'
CACHE = WORK / 'downloads'
POOL = 'https://deb.debian.org/debian/pool/main'
# source directory, exact binary release and the faces used from each release.
DEBS = {
    'fonts-noto-cjk_20240730+repack1-1_all.deb': ('f/fonts-noto-cjk', 'Noto*CJK-*.ttc'),
    'fonts-lxgw-wenkai_1.511+repack-1_all.deb': ('f/fonts-lxgw-wenkai', 'LXGWWenKai-Regular.ttf LXGWWenKai-Medium.ttf'),
    'fonts-noto-core_20201225-6_all.deb': ('f/fonts-noto',
        'NotoSans-*.ttf NotoSerif-*.ttf NotoSansSymbols-*.ttf NotoNaskhArabic-*.ttf NotoSerifTibetan-*.ttf '
        'NotoSansArabic-*.ttf NotoSansHebrew-*.ttf NotoSansThai-*.ttf NotoSansDevanagari-*.ttf '
        'NotoSansBengali-*.ttf NotoSansMyanmar-*.ttf NotoSansKhmer-*.ttf NotoSansMongolian-*.ttf'),
    'fonts-inter_4.1+ds-1_all.deb': ('f/fonts-inter', 'Inter-*.otf'),
    'fonts-liberation2_2.1.5-1_all.deb': ('f/fonts-liberation2', 'Liberation*.ttf'),
    'fonts-crosextra-carlito_20230309-2_all.deb': ('f/fonts-crosextra-carlito', 'Carlito-*.ttf'),
    'fonts-crosextra-caladea_20200211-2_all.deb': ('f/fonts-crosextra-caladea', 'Caladea-*.ttf'),
    'fonts-jetbrains-mono_2.304+ds-5_all.deb': ('f/fonts-jetbrains-mono', 'JetBrainsMono-*.ttf'),
    'fonts-cascadia-code_2407.24+ds-1_all.deb': ('f/fonts-cascadia-code', 'CascadiaMono.ttf CascadiaMonoItalic.ttf'),
    'fonts-firacode_6.2-3_all.deb': ('f/fonts-firacode', 'FiraCode-*.ttf'),
    'fonts-stix_2.13b171+ds-2_all.deb': ('f/fonts-stix', 'STIXTwo*.otf'),
    'fonts-lmodern_2.005-2_all.deb': ('l/lmodern', 'latinmodern-math.otf'),
}

GOOGLE = 'https://raw.githubusercontent.com/google/fonts/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl'
CJK = 'https://raw.githubusercontent.com/notofonts/noto-cjk/f8d157532fbfaeda587e826d4cd5b21a49186f7c/Sans'
NERD = 'https://raw.githubusercontent.com/ryanoasis/nerd-fonts/v3.4.0/patched-fonts/NerdFontsSymbolsOnly'
RAW = {
    "Apache-2.0.txt": "https://www.apache.org/licenses/LICENSE-2.0.txt",
    "NerdFonts-LICENSE.txt": "https://raw.githubusercontent.com/ryanoasis/nerd-fonts/v3.4.0/LICENSE",
    "NerdFontsSymbolsOnly-README.txt": f"{NERD}/README.md",
    'OFL-NotoSansCJK.txt': f'{CJK}/LICENSE',
    'SymbolsNerdFontMono-Regular.ttf': f'{NERD}/SymbolsNerdFontMono-Regular.ttf',
    'NerdFontsSymbolsOnly-LICENSE.txt': f'{NERD}/LICENSE',
}
for weight in ('Light', 'Medium', 'Black'):
    name = f'NotoSansCJKsc-{weight}.otf'
    RAW[name] = f'{CJK}/OTF/SimplifiedChinese/{name}'
for family, names in {
    'sourcecodepro': ('SourceCodePro[wght].ttf', 'SourceCodePro-Italic[wght].ttf'),
    'notoemoji': ('NotoEmoji[wght].ttf',),
    'notosansmath': ('NotoSansMath-Regular.ttf',),
    'roboto': ('Roboto[wdth,wght].ttf', 'Roboto-Italic[wdth,wght].ttf'),
}.items():
    RAW[f'OFL-{family}.txt'] = f'{GOOGLE}/{family}/OFL.txt'
    for name in names:
        RAW[name] = f'{GOOGLE}/{family}/{name}'


def fetch(pair):
    name, url = pair
    dest = CACHE / name
    if not dest.exists():
        part = CACHE / (name + '.part')
        subprocess.run(['curl', '-fgLsS', '--retry', '2', '-o', part, url], check=True)
        part.replace(dest)


def extract(deb, selection, dest):
    package = deb.name.split('_')[0]
    notice = f'usr/share/doc/{package}/copyright'
    with subprocess.Popen(['bsdtar', '-xOf', deb, 'data.tar.*'], stdout=subprocess.PIPE) as data:
        with tarfile.open(fileobj=data.stdout, mode='r|*') as archive:
            for member in archive:
                name = Path(member.name)
                if not member.isfile():
                    continue
                if name.as_posix() == notice:
                    target = dest / 'licenses' / (package + '.copyright')
                elif any(name.match(pattern) for pattern in selection.split()):
                    target = dest / name.name
                else:
                    continue
                with archive.extractfile(member) as src, target.open('wb') as out:
                    shutil.copyfileobj(src, out)
        data.stdout.read()
        if data.wait():
            raise subprocess.CalledProcessError(data.returncode, data.args)


def collect(dest):
    CACHE.mkdir(parents=True, exist_ok=True)
    (dest / 'licenses').mkdir(parents=True)
    sources = {name: f'{POOL}/{path}/{name}' for name, (path, _) in DEBS.items()}
    sources.update(RAW)
    with ThreadPoolExecutor(max_workers=5) as pool:
        list(pool.map(fetch, sources.items()))
    for name, (_, selection) in DEBS.items():
        extract(CACHE / name, selection, dest)
    for name in RAW:
        folder = dest / 'licenses' if name.endswith('.txt') else dest
        shutil.copyfile(CACHE / name, folder / name)
    (dest / 'licenses' / 'sources.txt').write_text(''.join(f'{k} {v}\n' for k, v in sources.items()))


if __name__ == '__main__':
    collect(Path(sys.argv[1]))
