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
from contract import load_recipe, initial_steps
from environment_version import version_key


def create(version, source, step, title_zh, title_en, installation_bytes, capability='general'):
    if version_key(source) >= version_key(version):
        raise ValueError('Source must precede target')
    if not re.fullmatch('[a-z][a-z0-9-]{0,47}', step) or step == 'catalog':
        raise ValueError('Invalid patch step')
    base = ROOT / 'environment-patches'
    identity = ('wine-' if capability == 'wine' else '') + version
    target = base / identity
    if target.exists() or target.is_symlink():
        raise ValueError('Patch directory already exists; published versions must not be overwritten')
    values = {key: json.dumps(value, ensure_ascii=False) for key, value in {
        'version': version, 'source': source, 'step': step, 'title_zh': title_zh,
        'title_en': title_en, 'installation_bytes': installation_bytes}.items()}
    values['identity'] = identity
    templates = base / 'templates/local-script-v1'
    # Keep partial recipes isolated until the whole contract has passed static admission.
    with tempfile.TemporaryDirectory(prefix='.new-patch-', dir=ROOT / 'tmp') as staging:
        recipe = Path(staging) / identity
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


def create_initial(version, sources, manifest):
    if '260815' not in sources or any(version_key(source) >= version_key(version) for source in sources):
        raise ValueError('Combined patch requires the fixed baseline and older supported sources')
    if len(sources) != len(set(sources)):
        raise ValueError('Duplicate source version')
    target = ROOT / 'environment-patches' / version
    if target.exists() or target.is_symlink():
        raise ValueError('Patch directory already exists')
    targets = json.loads(Path(manifest).read_text())['targets']
    labels = {
        'overlay': ('展开基础组件', 'Extract base components'),
        'configuration': ('配置系统与共享字体', 'Configure system and shared fonts'),
        'session': ('准备安装会话', 'Prepare installation session'),
        'inspect': ('检查预装组件', 'Inspect preinstalled components'),
        'repository': ('准备离线安装包', 'Prepare offline packages'),
        'keyring-init': ('初始化签名密钥环', 'Initialize package signing keyring'),
        'keyring-populate': ('导入发行版公钥', 'Import distribution signing keys'),
        'trust': ('配置本地仓库信任', 'Configure local repository trust'),
        'protection-bootstrap': ('保护基础定制组件', 'Protect customized base components'),
        'gpu-inspect': ('检查图形运行库', 'Inspect graphics libraries'),
        'gpu-runtime': ('安装图形运行库', 'Install graphics libraries'),
        'gpu-files': ('安装图形驱动', 'Install graphics driver'),
        'tools': ('配置应用运行环境', 'Configure application runtime'),
        'credentials': ('准备凭据服务', 'Prepare credential service'),
        'upgrade-exclusions': ('核对全部受管更新排除', 'Verify all managed upgrade exclusions'),
        'catalog': ('刷新应用列表', 'Refresh application list'),
    }
    for name in targets:
        labels['install-' + name] = ('安装并检查 ' + name, 'Install and check ' + name)
        labels['protect-' + name] = ('保护 ' + name + ' 的更新', 'Protect upgrades for ' + name)
    steps = [dict(id=step, zh=labels[step][0], en=labels[step][1]) for step in initial_steps(targets)]
    values = {key: json.dumps(value, ensure_ascii=False, indent=2) for key, value in dict(
        version=version, sources=sources, supersedes=[source for source in sources if source != '260815'],
        targets=targets, source_modes={source: 'initialize' if source == '260815' else 'protect-installed'
                                      for source in sources}, steps=steps).items()}
    values['identity'] = version
    templates = ROOT / 'environment-patches/templates/offline-initialization'
    with tempfile.TemporaryDirectory(prefix='.new-patch-', dir=ROOT / 'tmp') as staging:
        recipe = Path(staging) / version
        recipe.mkdir()
        for name in ('patch.json', 'install-plan.json', 'progress.json', 'build.sh'):
            (recipe / name).write_text(Template((templates / (name + '.in')).read_text()).substitute(values), encoding='utf-8')
        for mode in ('apply', 'verify'):
            (recipe / (mode + '.sh')).write_text(
                Template((templates / 'entry.sh.in').read_text()).substitute(mode=mode), encoding='utf-8')
        for name in ('build.sh', 'apply.sh', 'verify.sh'):
            (recipe / name).chmod(0o755)
        load_recipe(recipe)
        shutil.move(str(recipe), target)
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--version', required=True)
    parser.add_argument('--capability', choices=['general', 'wine'], default='general')
    parser.add_argument('--source', required=True, action='append')
    parser.add_argument('--executor', choices=['local-script-v1', 'offline-initialization'], default='local-script-v1')
    parser.add_argument('--initial-manifest', type=Path)
    parser.add_argument('--step')
    parser.add_argument('--title-zh')
    parser.add_argument('--title-en')
    parser.add_argument('--installation-bytes', type=int)
    args = parser.parse_args()
    (ROOT / 'tmp').mkdir(exist_ok=True)
    if args.executor == 'offline-initialization':
        if args.capability != 'general': parser.error('optional capabilities use local-script-v1')
        if args.initial_manifest is None: parser.error('--initial-manifest is required')
        output = create_initial(args.version, args.source, args.initial_manifest)
    else:
        if len(args.source) != 1 or any(value is None for value in
                (args.step, args.title_zh, args.title_en, args.installation_bytes)):
            parser.error('local-script-v1 requires one source, step, bilingual titles and installation budget')
        output = create(args.version, args.source[0], args.step, args.title_zh, args.title_en, args.installation_bytes, args.capability)
    print(output.relative_to(ROOT))


if __name__ == '__main__':
    main()
