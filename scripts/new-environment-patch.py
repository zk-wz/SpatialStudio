#!/usr/bin/env python3
"""Create a local-script-v1 recipe from the shared template without building or publishing it."""
import argparse
import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
from string import Template

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
from contract import load_recipe
from environment_version import version_key


def create(version, source, step, title_zh, title_en, installation_bytes):
    if version_key(source) >= version_key(version):
        raise ValueError('Source must precede target')
    if not re.fullmatch('[a-z][a-z0-9-]{0,47}', step) or step == 'catalog':
        raise ValueError('Invalid patch step')
    base = ROOT / 'environment-patches'
    target = base / version
    if target.exists() or target.is_symlink():
        raise ValueError('Patch directory already exists; published versions must not be overwritten')
    values = {key: json.dumps(value, ensure_ascii=False) for key, value in {
        'version': version, 'source': source, 'step': step, 'title_zh': title_zh,
        'title_en': title_en, 'installation_bytes': installation_bytes}.items()}
    values['identity'] = version
    templates = base / 'templates/local-script-v1'
    # Keep partial recipes isolated until the whole contract has passed static admission.
    with tempfile.TemporaryDirectory(prefix='.new-patch-', dir=ROOT / 'tmp') as staging:
        recipe = Path(staging) / version
        recipe.mkdir()
        for name in ('patch.json', 'install-plan.json', 'progress.json', 'build.sh'):
            (recipe / name).write_text(Template((templates / (name + '.in')).read_text()).substitute(values), encoding='utf-8')
        (recipe / 'steps.py').write_text(Template((templates / 'steps.py.in').read_text()).substitute(values), encoding='utf-8')
        for mode in ('apply', 'verify'):
            (recipe / (mode + '.sh')).write_text(
                Template((templates / 'entry.sh.in').read_text()).substitute(values, mode=mode), encoding='utf-8')
        for name in ('build.sh', 'apply.sh', 'verify.sh'):
            (recipe / name).chmod(0o755)
        (recipe / 'README.md').write_text(f'# {version} 环境补丁\n\n支持起点为{source}，执行步骤为{step}。构建前完成steps.py的apply和verify，补齐受管范围、用户变体、依赖、空间预算、来源及许可证；构建与发布按[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)执行。\n', encoding='utf-8')
        load_recipe(recipe)
        shutil.move(str(recipe), target)
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--version', required=True)
    parser.add_argument('--source', required=True)
    parser.add_argument('--step', required=True)
    parser.add_argument('--title-zh', required=True)
    parser.add_argument('--title-en', required=True)
    parser.add_argument('--installation-bytes', required=True, type=int)
    args = parser.parse_args()
    (ROOT / 'tmp').mkdir(exist_ok=True)
    print(create(args.version, args.source, args.step, args.title_zh, args.title_en,
                 args.installation_bytes).relative_to(ROOT))


if __name__ == '__main__':
    main()
