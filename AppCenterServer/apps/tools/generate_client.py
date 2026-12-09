#!/usr/bin/env python3
"""从同一选择列表生成APK本地应用身份与启动策略，无下载/编译/发布副作用。"""
import argparse
import json
from recipes import APPS, ROOT, DEFAULT_SELECTION, application_resources, client_documents, inside, write


def kotlin_string(value):
    return json.dumps(value, ensure_ascii=False).replace('$', r'\$')


def write_guest_defaults(output, setup):
    wrappers = ',\n'.join(
        '        GuiWrapper(' + ', '.join(kotlin_string(row[key]) for key in ('name', 'program')) +
        ', ' + (kotlin_string(row['officeModule']) if 'officeModule' in row else 'null') + ')'
        for row in setup['wrappers'])
    gimp_size = ' '.join(map(str, setup['gimp']['initialWindowSize']))
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(
        'package com.zkwz.spatialstudio.runtime.api\n\n'
        'object GuestApplicationDefaults {\n'
        '    data class GuiWrapper(val name: String, val program: String, val officeModule: String?)\n\n'
        '    val chromiumFlags = listOf(' + ', '.join(map(kotlin_string, setup['chromiumFlags'])) + ')\n'
        '    val mpvOptions = listOf(' + ', '.join(map(kotlin_string, setup['mpvOptions'])) + ')\n'
        f'    const val footInitialWindowSize = {kotlin_string(setup["footInitialWindowSize"])}\n'
        f'    const val gimpInitialWindowSize = {kotlin_string(gimp_size)}\n'
        f'    const val gimpDockWindowHint = {kotlin_string(setup["gimp"]["dockWindowHint"])}\n'
        f'    val guiWrappers = listOf(\n{wrappers}\n    )\n'
        '}\n', encoding='utf-8')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--selection', default=str(DEFAULT_SELECTION.relative_to(ROOT)))
    p.add_argument('--output', required=True)
    args = p.parse_args()
    registry, launches = client_documents(inside(args.selection))
    output = inside(args.output)
    translations, guest_setup = application_resources(APPS)
    # Public download data is shipped separately from APK-owned launch policy.
    publication = json.loads((ROOT / 'AppCenterServer/bootstrap/gitcode-app.json').read_text())
    published_apps = {(row['appId'], row['desktopId'], row['packageName'], row['version']) for row in publication['catalog']['apps']}
    published_bundles = {(row['packageName'], row['version']): row for row in publication['bundles']}
    entries = [row for row in registry['apps']
               if (row['appId'], row['desktopId'], row['packageName'], row['version']) in published_apps]
    bundles = list(dict.fromkeys((row['packageName'], row['version']) for row in entries))
    write(output / 'app-assets/appcenter/public-catalog.json', {
        'schemaVersion': 1, 'catalogVersion': launches['clientVersion'],
        'releaseId': publication['sourceReleaseUrl'].rstrip('/').rsplit('/', 1)[-1],
        'apps': [{key: row[key] for key in ('appId', 'desktopId', 'packageName', 'version', 'name')} for row in entries],
        'files': [published_bundles[key] for key in bundles],
    })
    write(output / 'package-manager/candidate-apps.json', registry)
    write(output / 'app-catalog/curated-catalog.json', launches)
    write(output / 'app-catalog/catalog-translations.json', translations)
    write_guest_defaults(output / 'runtime-supervisor-api/GuestApplicationDefaults.kt', guest_setup)
    icons = registry['apps'] + launches['builtinApps'] + registry['entryPolicy']['visibleEntries']
    icon_source = output / 'app/StoreIcons.kt'
    icon_source.parent.mkdir(parents=True, exist_ok=True)
    cases = '\n'.join(f'    {kotlin_string(row["desktopId"])} -> R.drawable.{row["iconResource"]}' for row in icons)
    icon_source.write_text(
        'package com.zkwz.spatialstudio.content.store\n\n'
        'import com.zkwz.spatialstudio.R\n\n'
        'internal fun bundledStoreIcon(desktopId: String?): Int? = when (desktopId) {\n'
        f'{cases}\n    else -> null\n}}\n', encoding='utf-8')
    print(f'应用配方生成：{len(registry["apps"])}入口')


if __name__ == '__main__':
    main()
