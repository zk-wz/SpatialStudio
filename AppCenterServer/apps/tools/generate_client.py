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
    # Only host entries and package management constraints are available before the first OTA.
    host = launches['builtinApps'] + registry['entryPolicy']['visibleEntries']
    host_ids = {row['desktopId'] for row in host + launches['localLaunchers']}
    reviewed = {row['desktopId'] for row in launches['apps'] if row['validation'] == 'verified'}
    launches['reviewedVersions'] = {row['desktopId']: [row['packageName'], row['version']]
                                    for row in registry['apps'] if row['desktopId'] in reviewed}
    for key in ('apps', 'presentations', 'storeOpenPolicies'):
        launches[key] = [row for row in launches[key] if row['desktopId'] in host_ids]
    launches['recommendationOrder'] = [key for key in launches['recommendationOrder'] if key in host_ids]
    launches['clientVersion'] = ''
    translations = {lang: {k: v for k, v in rows.items() if k in host_ids}
                    for lang, rows in translations.items()}
    for entry in registry['apps']:
        entry.pop('iconResource', None)
        entry.pop('name', None)
    registry['entryPolicy'] = {key: registry['entryPolicy'][key] for key in ('packageName', 'version')}
    registry['desktopIntegration']['environments'] = []
    write(output / 'app-assets/appcenter/public-catalog.json', {
        'schemaVersion': 1, 'releaseId': 'offline', 'apps': [], 'files': [],
    })
    write(output / 'package-manager/candidate-apps.json', registry)
    write(output / 'app-catalog/curated-catalog.json', launches)
    write(output / 'app-catalog/catalog-translations.json', translations)
    write_guest_defaults(output / 'runtime-supervisor-api/GuestApplicationDefaults.kt', guest_setup)
    icons = host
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
