"""应用配方的共同输入校验；不读取远端启动命令。"""
import copy
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[3]
APPS = ROOT / 'AppCenterServer/apps'
DEFAULT_SELECTION = ROOT / json.loads((APPS / 'defaults.json').read_text())['selection']
ENTRY_POLICY_PACKAGE = 'spatialdesktop-app-entries'
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config


def digest(path):
    with Path(path).open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def inside(value, base=ROOT):
    path = (base / value).resolve()
    if not path.is_relative_to(base.resolve()):
        raise ValueError('路径超出允许的项目目录')
    return path


def read(path):
    return json.loads(Path(path).read_text())


def write(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    part = path.with_name(path.name + '.part')
    part.write_text(json.dumps(value, ensure_ascii=False, sort_keys=True, indent=2) + '\n')
    part.replace(path)


def project_entry_attributes(app):
    """Project recipe-owned entry properties into the existing build and client records."""
    displays = {display['desktopId']: display for display in app['display']}
    for row in app['client']:
        display = displays.get(row['desktopId'], {})
        attributes = display.get('attributes', {})
        for field in ('name', 'iconResource'):
            if field in display:
                row[field] = display[field]
        if 'categories' in attributes:
            row['categories'] = copy.deepcopy(attributes['categories'])
        requirements = attributes.get('installationRequirements')
        if requirements is not None:
            for field in ('minimumSystemVersion', 'prerequisites'):
                row.pop(field, None)
                if requirements.get('enabled') is True and field in requirements:
                    row[field] = copy.deepcopy(requirements[field])
    for row in app['launch']:
        display = displays.get(row['desktopId'], {})
        attributes = display.get('attributes', {})
        if 'categories' in attributes:
            row['categories'] = copy.deepcopy(attributes['categories'])
        launch = attributes.get('launch', {})
        for field in ('backend', 'execOverride'):
            if field in launch:
                row[field] = copy.deepcopy(launch[field])
        for target, source in (('name', 'windowName'), ('comment', 'windowComment'), ('icon', 'guestIcon')):
            value = launch.get(source, display.get('name') if target == 'name' else None)
            if value is not None:
                row[target] = value
    return app


def build_inputs(app):
    inputs = project_entry_attributes(copy.deepcopy(app))
    inputs.pop('display', None)
    inputs.pop('guestSetup', None)
    inputs.get('management', {}).pop('dataPolicy', None)
    return inputs


def recipe_state(directory, lock):
    """本机构建输入变化只使缓存失效；不限定编译结果的字节。"""
    paths = set()
    for base in (directory, APPS / 'tools'):
        for path in base.rglob('*'):
            relative = path.relative_to(base)
            if ('workspace' in relative.parts or '__pycache__' in relative.parts
                    or 'versions' in relative.parts or path.name == 'app.json'
                    or path.suffix not in ('.py', '.sh', '.rs', '.c', '.cc', '.cpp', '.h', '.hpp', '.mjs', '.js', '.cjs',
                                           '.ts', '.json', '.patch', '.gn', '.gni', '.toml', '.yaml', '.yml')
                    or not path.is_file()):
                continue
            paths.add(path)
    build = lock.get('build', {})
    for entry in [*lock.get('patches', []), *build.get('lockedFiles', [])]:
        paths.add(inside(entry['file'], directory))
    for name in build.get('inputs', []):
        paths.add(inside(name, directory))
    if build.get('script'):
        paths.add(inside(build['script'], directory))
    files = []
    for path in sorted(paths):
        stat = path.stat()
        files.append([str(path.relative_to(ROOT)), stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns])
    return files


def artifact_matches_recipe(receipt, directory, app, lock=None):
    return (receipt.get('buildInputs') == build_inputs(app)
            and (lock is None or receipt.get('localInputs') == recipe_state(directory, lock)))


def identifier(value, pattern=r'[a-z0-9][a-z0-9-]*'):
    if not isinstance(value, str) or not re.fullmatch(pattern, value) or '..' in value:
        raise ValueError('配方身份/版本不合法')
    return value


def community_client(display):
    return display.get('attributes', {}).get('communityClient', display.get('communityClient', False))


def validate_display(row):
    if 'name' in row and (not isinstance(row['name'], str) or not 1 <= len(row['name']) <= 160):
        raise ValueError('应用展示名称不合法')
    if type(community_client(row)) is not bool:
        raise ValueError('社区客户端标记必须为布尔值')
    if not isinstance(row.get('notice', ''), str) or len(row.get('notice', '')) > 256:
        raise ValueError('详情提示必须为有界纯文本')
    versions = row.get('softwareVersions', {})
    if not isinstance(versions, dict) or len(versions) > 32:
        raise ValueError('软件版本映射必须为有界对象')
    for package_version, software_version in versions.items():
        identifier(package_version, r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
        identifier(software_version, r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
    copy = ' '.join(str(row.get(field, '')) for field in ('name', 'summary', 'description', 'notice')).lower()
    if any(marker in copy for marker in ('待用户确认', '待用户验证', '待审核', '本测试供给',
                                       'await review', 'testing supply')):
        raise ValueError('应用展示文案不能包含测试或审核状态')
    if community_client(row) and any(marker in copy for marker in ('非官方', 'unofficial', 'slacky', 'vesktop')):
        raise ValueError('社区客户端来源仅在详情提示中展示')
    if not isinstance(row['summary'], str) or not row['summary'].strip() or len(row['summary']) > 80:
        raise ValueError('应用简介必须为简短的功能描述')
    if not isinstance(row['description'], str) or len(row['description']) > 1024:
        raise ValueError('应用详细简介必须为有界纯文本')
    if not isinstance(row['usageInstructions'], str) or len(row['usageInstructions']) > 4096:
        raise ValueError('使用说明必须为有界文本，未填写时使用空字符串')



def standalone_source(lock):
    """Validate a new source package that has no upstream pacman template."""
    spec = lock.get('build', {}).get('newPackage')
    if spec is None:
        return False
    if (lock['mode'] != 'source' or not isinstance(spec, dict)
            or set(spec) != {'description', 'url', 'depends'}
            or lock.get('repackFrom') or lock['package']['version'] != lock['packageVersion']):
        raise ValueError('独立源码包声明无效')
    for value in [spec['description'], spec['url'], *lock['package']['license']]:
        if not isinstance(value, str) or not value or len(value) > 512 or any(ord(c) < 32 for c in value):
            raise ValueError('独立源码包元信息无效')
    if not spec['url'].startswith('https://') or not lock['package']['license']:
        raise ValueError('独立源码包来源或许可缺失')
    dependencies = spec['depends']
    if (not isinstance(dependencies, list) or len(dependencies) > 128
            or any(not isinstance(v, str) or not re.fullmatch(r'[a-z0-9][a-z0-9_+.:<>=-]{0,127}', v)
                   for v in dependencies)):
        raise ValueError('独立源码包依赖无效')
    if lock['build'].get('executor', 'arch') not in ('arch', 'arch-native', 'linux-host'):
        raise ValueError('源码构建执行域无效')
    return True


def recipe(name, version, apps_root=APPS):
    identifier(name)
    identifier(version, r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
    directory = inside(name, apps_root)
    app = read(directory / 'app.json')
    lock = read(directory / 'versions' / (version + '.json'))
    if app['schemaVersion'] != 1 or lock['schemaVersion'] != 1 or app['id'] != name or lock['version'] != version:
        raise ValueError('配方schema或身份不一致')
    identifier(app['packageName'])
    identifier(lock['packageVersion'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
    if ('packageCompressionPreset' in lock and
            (type(lock['packageCompressionPreset']) is not int or not 0 <= lock['packageCompressionPreset'] <= 9)):
        raise ValueError('安装包压缩级别必须为0至9整数')
    if lock['mode'] not in ('repository', 'source', 'binary', 'windows', 'builtin') or app['builtin'] != (lock['mode'] == 'builtin'):
        raise ValueError('供给模式不一致')
    displays = app['display']
    desktop_ids = set()
    for row in displays:
        identifier(row['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
        if row['desktopId'] in desktop_ids:
            raise ValueError('应用展示入口重复')
        desktop_ids.add(row['desktopId'])
        validate_display(row)
    if not app['builtin'] and desktop_ids != {row['desktopId'] for row in app['client']}:
        raise ValueError('应用展示信息必须覆盖所有客户端入口')
    for field in ('installPackages', 'removePackages'):
        for package in app['management'][field]:
            identifier(package)
    if "dataPolicy" in app["management"]:
        raise ValueError("应用数据清理已移除，请删除management.dataPolicy")
    if not app['builtin'] and app['management']['removePackages'] != [app['packageName']]:
        raise ValueError('卸载目标必须为本应用软件包')
    if not app['builtin']:
        extras = app.get('installExtraPackages', [])
        if (not isinstance(extras, list) or len(extras) > 16 or
                len(set(extras)) != len(extras) or
                app['packageName'] in extras or ENTRY_POLICY_PACKAGE in extras):
            raise ValueError('附加运行包必须有界、无重复且不包含主包或入口包')
        for package in extras:
            identifier(package)
            if package not in app['extraPackages']:
                raise ValueError('附加运行包必须纳入冻结供给')
        expected_install = [app['packageName'], *extras, ENTRY_POLICY_PACKAGE]
        if (app['management']['installPackages'] != expected_install or
                app['management']['installArgv'] != ['pacman', '-Syu', '--'] + expected_install or
                app['management']['removeArgv'] != ['pacman', '-Rns', '--', app['packageName']]):
            raise ValueError('管理声明与客户端包事务契约不一致')
    project_entry_attributes(app)
    for row in app['launch']:
        argv = row['execOverride']
        if (not argv or not argv[0].startswith('/') or
                any(not isinstance(a, str) or any(c in a for c in ('\x00', '\n', '\r')) for a in argv)):
            raise ValueError('启动策略需要有效的结构化argv')
        if row['backend'] != 'native-wayland' or row['validation'] != 'unverified':
            raise ValueError('当前配方只支持未验证的原生Wayland候选')
    for row in app['client']:
        if row.get('minimumSystemVersion'):
            sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
            from environment_version import version_key
            version_key(row['minimumSystemVersion'])
        requirements = row.get('prerequisites', [])
        if not isinstance(requirements, list) or len(requirements) > 4 or len({r.get('capability') for r in requirements if isinstance(r, dict)}) != len(requirements):
            raise ValueError('应用前置能力必须有界且无重复')
        for requirement in requirements:
            if not isinstance(requirement, dict) or set(requirement) != {'capability', 'minVersion'}:
                raise ValueError('未知应用前置能力')
            sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
            from environment_version import version_key
            version_key(requirement['minVersion'])
    if lock['mode'] != 'builtin':
        pkg = lock['package']
        if pkg['name'] != app['packageName'] or pkg['architecture'] not in ('aarch64', 'any'):
            raise ValueError('包身份或架构不一致')
        if lock['mode'] == 'repository' and pkg['version'] != lock['packageVersion']:
            raise ValueError('仓库包版本不一致')
    if lock['mode'] == 'repository':
        dependencies = lock.get('dependencies', [])
        if not isinstance(dependencies, list) or len(dependencies) > 128:
            raise ValueError('仓库附加依赖必须为有界列表')
        names = {app['packageName']}
        for package in dependencies:
            identifier(package['name'], r'[a-z0-9][a-z0-9_+.-]*')
            identifier(package['version'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
            if (package['name'] in names or package['architecture'] not in ('aarch64', 'any')
                    or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]*\.pkg\.tar\.xz', package['filename'])
                    or '..' in package['filename'] or not package['source'].startswith('https://')
                    or not package['source'].endswith('/' + package['filename'])
                    or type(package['size']) is not int or not 0 < package['size'] <= 1024 * 1024 * 1024
                    or not isinstance(package['license'], list) or not package['license']
                    or any(not isinstance(value, str) or not value for value in package['license'])):
                raise ValueError('仓库附加依赖身份、来源或hash无效')
            names.add(package['name'])
    for patch in lock['patches']:
        p = inside(patch['file'], directory)
        if not p.is_file() or p.is_symlink():
            raise ValueError('补丁未锁定或内容改变')
    if lock['mode'] == 'source':
        source = lock['source']
        if not source['url'].startswith('https://'):
            raise ValueError('源码来源未锁定')
        if not inside(lock['build']['script'], directory).is_file():
            raise ValueError('编译脚本缺失')
        locked_files = lock['build'].get('lockedFiles', [])
        if not isinstance(locked_files, list) or len(locked_files) > 32:
            raise ValueError('源码构建附加输入必须为有界列表')
        for entry in locked_files:
            if (not isinstance(entry, dict) or set(entry) != {'file'}
                    or not inside(entry['file'], directory).is_file()):
                raise ValueError('源码构建附加输入改变，需要维护版本锁与包修订')
    if 'browserDefaults' in lock:
        policy = lock['browserDefaults']
        if (not isinstance(policy, dict) or set(policy) != {'schemaVersion'} or
                type(policy['schemaVersion']) is not int or policy['schemaVersion'] != 1):
            raise ValueError('浏览器默认关联脚本未锁定')
    if 'geckoWindowContext' in lock:
        from gecko_window_context import validate_declaration
        validate_declaration(lock)
    if lock['mode'] == 'binary':
        from build_vendor import validate_lock
        validate_lock(lock)
    if lock['mode'] == 'windows':
        from build_windows import validate_lock
        validate_lock(app, lock)
    if 'installExtraPackages' in lock:
        extras = lock['installExtraPackages']
        if (not isinstance(extras, list) or len(extras) > 16 or any(not isinstance(p, str) for p in extras)
                or len(set(extras)) != len(extras) or any(p not in app['extraPackages'] for p in extras)
                or app['packageName'] in extras or ENTRY_POLICY_PACKAGE in extras):
            raise ValueError('版本锁附加运行包必须有界、唯一并来自已声明供给')
        app['installExtraPackages'] = extras
        targets = [app['packageName']] + extras + [ENTRY_POLICY_PACKAGE]
        app['management']['installPackages'] = targets
        app['management']['installArgv'] = ['pacman', '-Syu', '--'] + targets
    return directory, app, lock


def client_manifest(path=DEFAULT_SELECTION):
    path = inside(path)
    body = read(path)
    if body['schemaVersion'] != 1 or body['channel'] != 'testing':
        raise ValueError('当前生成器仅支持显式testing候选')
    identifier(body['clientVersion'], r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}')
    if path.stem != body['clientVersion']:
        raise ValueError('客户端版本必须与清单文件名一致')
    return body


def entry_policy(body):
    """完整输入锁版本；运行时只输出它实际消费的入口显示字段。"""
    policy = body['entryPolicy']
    if policy['packageName'] != ENTRY_POLICY_PACKAGE:
        raise ValueError('入口规则包身份不一致')
    identifier(policy['version'], r'[0-9.]+-[0-9]+')
    identities = set()
    for row in policy['entries'] + policy['visibleEntries']:
        desktop = identifier(row['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
        if desktop in identities:
            raise ValueError('入口显示规则重复')
        identities.add(desktop)
        identifier(row['packageName'])
        identifier(row['version'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
        if type(row.get('manualOnly', False)) is not bool or row.get('manualOnly', False) and row in policy['visibleEntries']:
            raise ValueError('仅隐藏入口可声明命令行手动供给')
    result = {key: policy[key] for key in ('packageName', 'version', 'buildDate')}
    result['entries'] = [{key: row[key] for key in ('desktopId', 'name', 'exec', 'reason')} for row in policy['entries']]
    result['visibleEntries'] = [{key: row[key] for key in ('desktopId', 'iconResource', 'reason') if key in row}
                                for row in policy['visibleEntries']]
    return result


def selection(path=DEFAULT_SELECTION, apps_root=APPS):
    body = client_manifest(path)
    entry_policy(body)
    grouped, identities, desktops, profiles = {}, set(), set(), set()
    for pick in body['apps']:
        expected = identifier(pick['version'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
        if pick.get('validation', 'unverified') not in ('unverified', 'verified'):
            raise ValueError('应用版本验证状态不合法')
        directory, app, lock = recipe(pick['recipe'], pick.get('recipeVersion', expected), apps_root)
        if app['builtin']:
            raise ValueError('下载选择不能含内置配方')
        if lock['packageVersion'] != expected:
            raise ValueError('清单支持的安装包版本与配方不一致')
        existing = grouped.get(app['id'])
        if existing and existing[2]['version'] != lock['version']:
            raise ValueError('同一软件包不能混用不同配方版本')
        name = pick['appId']
        clients = {a['appId']: a for a in app['client']}
        launches = {a['appId']: a for a in app['launch']}
        if name not in clients or name not in launches:
            raise ValueError('选择了未知应用入口')
        c, l = clients[name], launches[name]
        if c['desktopId'] != l['desktopId'] or c['packageName'] != app['packageName'] or l['packageName'] != app['packageName']:
            raise ValueError('客户端与启动策略身份不一致')
        for key, seen in [('appId', identities), ('desktopId', desktops), ('launchProfileId', profiles)]:
            if c[key] in seen:
                raise ValueError('应用/desktop/profile身份重复')
            seen.add(c[key])
        if existing:
            existing[3].append(name)
        else:
            grouped[app['id']] = (directory, app, lock, [name])
    # Shared runtime recipes are signed supply inputs without application cards.
    # They must have no launch/display entry, and cannot replace a selected application.
    runtimes = body.get('runtimeRecipes', [])
    if not isinstance(runtimes, list) or len(runtimes) > 16:
        raise ValueError('共享运行配方必须为有界列表')
    runtime_packages = set()
    for pick in runtimes:
        directory, app, lock = recipe(pick['recipe'], pick['version'], apps_root)
        if (app['builtin'] or app['client'] or app['launch'] or app['display'] or
                app['id'] in grouped or app['packageName'] in runtime_packages or
                app['packageName'] != pick['packageName'] or lock['packageVersion'] != pick['packageVersion']):
            raise ValueError('共享运行配方身份重复或包含应用入口')
        runtime_packages.add(app['packageName'])
        grouped[app['id']] = (directory, app, lock, [])
    if not 1 <= len(identities) <= 32:
        raise ValueError('应用入口数量必须为1～32')
    initial = body.get('initialApps', [])
    if (not isinstance(initial, list) or len(initial) > 16 or
            any(not isinstance(app_id, str) for app_id in initial) or
            len(set(initial)) != len(initial) or not set(initial).issubset(identities)):
        raise ValueError('默认安装应用必须绑定清单中唯一的正式应用身份')
    return body, list(grouped.values())


def client_presentation(display, package_name, version):
    attributes = display.get('attributes', {})
    startup_notice = attributes.get('launchNotice')
    launch_notice = display.get('launchNotice', '')
    if startup_notice is not None:
        launch_notice = startup_notice.get('text', '') if startup_notice.get('enabled') is True else ''
    return dict(desktopId=display['desktopId'], name=display.get('name', ''),
                communityClient=community_client(display), summary=display['summary'],
                description=display['description'], notice=display.get('notice', ''),
                launchNotice=launch_notice, resourceIntensive=attributes.get('resourceIntensive') is True,
                categories=copy.deepcopy(attributes.get('categories', [])),
                usageInstructions=display['usageInstructions'], packageName=package_name, version=version)


def client_input_capabilities(apps_root):
    # Local installations of known applications use the same input contract.
    capabilities = {}
    for file in sorted(apps_root.glob('*/app.json')):
        for display in read(file)['display']:
            back = display.get('attributes', {}).get('backBehavior', {})
            if back.get('enabled') is True:
                for app_id in back.get('waylandAppIds', []):
                    capabilities[app_id] = back.get('mode', 'pico-system')
    return [dict(appId=app_id, backBehavior=mode) for app_id, mode in capabilities.items()]


def application_resources(apps_root):
    translations = {}
    guest_setup = {}
    wrappers = []
    for file in sorted(apps_root.glob('*/app.json')):
        app = read(file)
        for display in app['display']:
            for language, fields in display.get('translations', {}).items():
                translations.setdefault(language, {})[display['desktopId']] = fields
        setup = app.get('guestSetup', {})
        wrappers.extend(setup.get('wrappers', []))
        for key, value in setup.items():
            if key != 'wrappers':
                guest_setup[key] = value
    return translations, dict(guest_setup, wrappers=wrappers)


def client_documents(path=DEFAULT_SELECTION, apps_root=APPS):
    body, rows = selection(path, apps_root)
    policy = entry_policy(body)
    clients, launches, presentations = [], [], []
    entry_attributes = {}
    for _, app, lock, ids in rows:
        for name in ids:
            row = copy.deepcopy(next(a for a in app['client'] if a['appId'] == name))
            row['version'] = lock['packageVersion']
            row['extraPackages'] = app.get('installExtraPackages', [])
            clients.append(row)
            launch = copy.deepcopy(next(a for a in app['launch'] if a['appId'] == name))
            pick = next(a for a in body['apps'] if a['appId'] == name)
            launch['validation'] = pick.get('validation', 'unverified')
            launch['homepage'] = row['homepage']
            launch['license'] = row['license']
            display = next(d for d in app['display'] if d['desktopId'] == row['desktopId'])
            attributes = display.get('attributes', {})
            entry_attributes[row['desktopId']] = attributes
            resize = attributes.get('windowResize')
            if resize is not None:
                launch.pop('windowResize', None)
                if resize.get('enabled') is True:
                    launch['windowResize'] = dict(waylandAppId=resize.get('waylandAppId', ''),
                                                  mode='aspect-locked-fixed')
            launches.append(launch)
            presentation = client_presentation(display, app['packageName'], lock['packageVersion'])
            presentation['softwareVersions'] = copy.deepcopy(display.get('softwareVersions', {}))
            presentations.append(presentation)
    for visible in body['entryPolicy']['visibleEntries']:
        directory = apps_root / visible['packageName']
        if not (directory / 'app.json').is_file() or not read(directory / 'app.json')['builtin']:
            raise ValueError('额外展示入口必须来自平台内置配方；本地应用由客户端发现并归其他应用')
        _, app, lock = recipe(visible['packageName'], visible['version'], apps_root)
        if visible['desktopId'] not in {row['desktopId'] for row in app['display']}:
            raise ValueError('额外展示入口不属于平台内置配方')
        display = next(d for d in app['display'] if d['desktopId'] == visible['desktopId'])
        policy_row = next(row for row in policy['visibleEntries'] if row['desktopId'] == visible['desktopId'])
        policy_row['iconResource'] = display.get('iconResource', visible.get('iconResource'))
        entry_attributes[visible['desktopId']] = display.get('attributes', {})
        presentations.append(client_presentation(display, app['packageName'], lock['packageVersion']))
    # APK-owned Host apps have no Linux desktop/package or signed download transaction.
    builtins = body.get('builtinApps', [])
    if not isinstance(builtins, list) or len(builtins) > 8:
        raise ValueError('APK内置应用必须为有界列表')
    seen_builtins = {row['desktopId'] for row in clients + body['entryPolicy']['visibleEntries']}
    compiled_builtins = []
    for visible in builtins:
        _, app, lock = recipe(visible['recipe'], visible['version'], apps_root)
        desktop = identifier(visible['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
        display = next(d for d in app['display'] if d['desktopId'] == desktop)
        attributes = display.get('attributes', {})
        visible = dict(visible, name=display.get('name', visible.get('name')),
                       iconResource=display.get('iconResource', visible.get('iconResource')),
                       backend=attributes.get('launch', {}).get('backend', visible.get('backend')))
        if (not app['builtin'] or app['packageName'] != visible['packageName']
                or desktop in seen_builtins or (visible['backend'], visible['recipe'], visible['appId'], desktop) not in {
                    ('host-media', 'spatialstudio-player', 'com.zkwz.spatialstudio.player', 'spatialstudio-player.desktop'),
                    ('host-files', 'spatialstudio-files', 'com.zkwz.spatialstudio.files', 'spatialstudio-files.desktop')}
                or visible.get('validation', 'unverified') not in ('unverified', 'verified')):
            raise ValueError('APK内置Host入口身份或后端不合法')
        identifier(visible['appId'], r'[A-Za-z0-9._-]+')
        identifier(visible['iconResource'], r'store_[a-z0-9_]+')
        if not isinstance(visible['name'], str) or not 1 <= len(visible['name']) <= 160:
            raise ValueError('APK内置应用名称不合法')
        categories = attributes.get('categories', visible.get('categories', []))
        if not isinstance(categories, list) or len(categories) > 16 or any(not isinstance(x, str) for x in categories):
            raise ValueError('APK内置应用分类不合法')
        seen_builtins.add(desktop)
        entry_attributes[desktop] = attributes
        compiled_builtins.append(dict(visible, categories=copy.deepcopy(categories)))
        presentations.append(client_presentation(display, app['packageName'], lock['packageVersion']))
    local_launchers = body.get('localLaunchers', [])
    if not isinstance(local_launchers, list) or len(local_launchers) > 16:
        raise ValueError('本地打开入口必须为有界列表')
    seen_local = set(seen_builtins)
    for row in local_launchers:
        if not isinstance(row, dict) or set(row) != {'desktopId', 'names', 'summaries', 'categories', 'version'}:
            raise ValueError('本地打开入口只允许身份与展示字段，不接受执行或安装配置')
        desktop = identifier(row['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
        if desktop in seen_local:
            raise ValueError('本地打开入口身份冲突')
        seen_local.add(desktop)
        identifier(row['version'], r'[A-Za-z0-9][A-Za-z0-9._+-]{0,99}')
        for key in ('names', 'summaries'):
            values = row[key]
            if (not isinstance(values, dict) or not 1 <= len(values) <= 16 or '' not in values or
                    any(not isinstance(k, str) or not isinstance(v, str) or not 1 <= len(v) <= 500 or
                        any(ord(c) < 32 for c in v) for k, v in values.items())):
                raise ValueError('本地打开入口的本地化文字不合法')
        if not isinstance(row['categories'], list) or not 1 <= len(row['categories']) <= 16 or any(not isinstance(c, str) for c in row['categories']):
            raise ValueError('本地打开入口分类不合法')
    order = body.get('recommendationOrder', [])
    if not isinstance(order, list) or len(order) > 64 or any(not isinstance(d, str) for d in order) or len(order) != len(set(order)):
        raise ValueError('推荐顺序必须是无重复的desktopId列表')
    for desktop in order:
        identifier(desktop, r'[A-Za-z0-9._-]+\.desktop')
    supported = {row['desktopId'] for row in clients} | {row['desktopId'] for row in body['entryPolicy']['visibleEntries'] + builtins + local_launchers}
    identities = {row['desktopId']: row['packageName'] for row in clients + body['entryPolicy']['visibleEntries']}
    open_policies = body.get('storeOpenPolicies', [])
    if not isinstance(open_policies, list) or len(open_policies) > 64:
        raise ValueError('应用中心打开策略必须为有界列表')
    seen = set()
    for policy in open_policies:
        if (not isinstance(policy, dict) or set(policy) != {'desktopId', 'packageName', 'openFromCenter'}
                or type(policy['openFromCenter']) is not bool
                or not isinstance(policy['desktopId'], str) or not isinstance(policy['packageName'], str)
                or policy['desktopId'] in seen
                or identities.get(policy['desktopId']) != policy['packageName']):
            raise ValueError('应用中心打开策略必须绑定唯一入口及真实包身份')
        seen.add(policy['desktopId'])
    policies_by_desktop = {policy['desktopId']: policy for policy in open_policies}
    for presentation in presentations:
        desktop = presentation['desktopId']
        attributes = entry_attributes[desktop]
        if 'openFromCenter' in attributes:
            if attributes['openFromCenter'] is False:
                policies_by_desktop[desktop] = dict(desktopId=desktop, packageName=presentation['packageName'],
                                                    openFromCenter=False)
            else:
                policies_by_desktop.pop(desktop, None)
    order = [desktop for desktop in order if desktop in supported]
    order += [row['desktopId'] for row in clients + body['entryPolicy']['visibleEntries'] if row['desktopId'] not in order]
    environments = []
    for launch in launches:
        argv = launch['execOverride']
        if argv[0] != '/usr/bin/env':
            continue
        environment = {}
        for argument in argv[1:]:
            if '=' not in argument:
                break
            key, value = argument.split('=', 1)
            if not re.fullmatch(r'[A-Za-z_][A-Za-z0-9_]*', key) or key in environment:
                raise ValueError('desktop启动环境必须为唯一的变量赋值')
            environment[key] = value
        if environment:
            client = next(row for row in clients if row['desktopId'] == launch['desktopId'])
            environments.append(dict(desktopId=client['desktopId'], packageName=client['packageName'],
                                     version=client['version'], environment=environment))
    handlers = body.get('defaultHandlers')
    if handlers is None:
        configured_handlers = [(desktop, attributes.get('defaultFileHandler', {}))
                               for desktop, attributes in entry_attributes.items()]
        handlers = [dict(desktopId=desktop, mimePrefixes=value.get('mimePrefixes', []))
                    for desktop, value in sorted(configured_handlers, key=lambda entry: entry[1].get('priority', 0))
                    if value.get('enabled') is True]
    if (not isinstance(handlers, list) or len(handlers) > 16 or
            any(set(row) != {'desktopId', 'mimePrefixes'} or row['desktopId'] not in supported or
                not isinstance(row['mimePrefixes'], list) or not 1 <= len(row['mimePrefixes']) <= 16 or
                any(not isinstance(mime, str) or not re.fullmatch(r'[a-z0-9][a-z0-9.+-]*/[a-z0-9.+-]*', mime)
                    for mime in row['mimePrefixes']) for row in handlers)):
        raise ValueError('默认文件处理器必须绑定正式desktop身份和MIME类别')
    integration = dict(schemaVersion=1, environments=environments, handlers=handlers)
    return dict(schemaVersion=1, apps=clients, entryPolicy=policy, desktopIntegration=integration), dict(
        schemaVersion=2, clientVersion=body['clientVersion'], apps=launches, builtinApps=compiled_builtins, presentations=presentations,
        recommendationOrder=order, storeOpenPolicies=copy.deepcopy(list(policies_by_desktop.values())),
        localLaunchers=copy.deepcopy(local_launchers), inputCapabilities=client_input_capabilities(apps_root))



def supply_audit_registry(path=DEFAULT_SELECTION, apps_root=APPS, package_names=None):
    """完整输入可包含未选中的已知应用；入口显示规则取选定客户端版本。"""
    body = client_manifest(path)
    policy = entry_policy(body)
    manual_hidden = {row['desktopId'] for row in body['entryPolicy']['entries'] if row.get('manualOnly', False)}
    clients = []
    for file in sorted(apps_root.glob('*/app.json')):
        app = project_entry_attributes(read(file))
        icons = {row['desktopId']: row['iconResource'] for row in app['display'] if 'iconResource' in row}
        for row in policy['visibleEntries']:
            if row['desktopId'] in icons:
                row['iconResource'] = icons[row['desktopId']]
        if package_names is None or app['packageName'] in package_names:
            clients.extend(row for row in app['client'] if row['desktopId'] not in manual_hidden)
    ids = [row['desktopId'] for row in clients]
    if len(ids) != len(set(ids)):
        raise ValueError('供给desktop身份重复')
    return dict(apps=clients, entryPolicy=policy)


def validate_entry_versions(path, packages, apps_root=APPS):
    """隐藏/内置入口版本必须匹配实际冻结包或内置配方。"""
    body = client_manifest(path)
    entry_policy(body)
    versions = {row['name']: row['version'] for row in packages}
    for row in body['entryPolicy']['entries'] + body['entryPolicy']['visibleEntries']:
        expected = versions.get(row['packageName'])
        if expected is None:
            _, app, lock = recipe(row['packageName'], row['version'], apps_root)
            if not app['builtin'] and not row.get('manualOnly', False):
                raise ValueError('入口软件包不在冻结输入中')
            expected = lock['packageVersion']
        if row['version'] != expected:
            raise ValueError('入口版本与冻结安装包不一致')


def build_config():
    config = load_config()
    if 'appcenter_build' not in config.data:
        raise ValueError('请配置spatialstudio.local.toml的appcenter_build构建输入路径')
    return config


def input_snapshot(config):
    from importlib.util import spec_from_file_location, module_from_spec
    spec = spec_from_file_location('recipe_publish', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = module_from_spec(spec)
    spec.loader.exec_module(publisher)
    source = config.path_value('appcenter_build.source_release')
    body = publisher.read_source(source, None)
    names = set()
    for f in body['files']:
        identifier(f['filename'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')
        if f['filename'] in names:
            raise ValueError('快照文件重复')
        names.add(f['filename'])
        p = source / 'repo' / f['filename']
        if p.is_symlink() or not p.is_file():
            raise ValueError('已签快照内容改变')
    return source, body



def snapshot_preserves_inputs(original, current):
    """Only added packages and the data-only desktop policy may differ."""
    for field in ('rootfsVersion', 'environmentVersion', 'runtimeId', 'architecture'):
        if original.get(field) != current.get(field):
            return False
    old = {p['name']: p for p in original['packages']}
    new = {p['name']: p for p in current['packages']}
    old_files = {f['filename']: f for f in original['files']}
    new_files = {f['filename']: f for f in current['files']}
    if (len(old) != len(original['packages']) or len(new) != len(current['packages']) or
            len(old_files) != len(original['files']) or len(new_files) != len(current['files'])):
        return False
    for name, package in old.items():
        if name == ENTRY_POLICY_PACKAGE:
            continue  # generated desktop/JSON/license data; no build headers or libraries
        candidate = new.get(name)
        if candidate is None or any(package[field] != candidate[field]
                                    for field in ('version', 'architecture', 'filename')):
            return False
        for filename in (package['filename'],):
            a, b = old_files.get(filename), new_files.get(filename)
            if not a or not b:
                return False
    return True


def artifact_snapshot_compatible(receipt, current):
    """只按环境版本及依赖的包身份复用，编译产物不要求固定字节。"""
    identity = {field: current.get(field) for field in ('rootfsVersion', 'environmentVersion', 'runtimeId', 'architecture')}
    def packages(rows):
        return sorted((row['name'], row['version'], row['architecture']) for row in rows
                      if row['name'] != ENTRY_POLICY_PACKAGE)
    return (receipt.get('environment') == identity and 'sourcePackages' in receipt
            and packages(receipt['sourcePackages']) == packages(current['packages']))
