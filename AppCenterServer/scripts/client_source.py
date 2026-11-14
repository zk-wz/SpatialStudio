"""应用合集下载恢复时核对发布来源；不参与 APK 编译。"""

IDENTITY_FIELDS = ('appId', 'desktopId', 'packageName', 'version', 'launchProfileId')
BUNDLE_FIELDS = ('runtimeId', 'architecture', 'rootfsVersion')


def validate_client_source(catalog, registry, baseline):
    for field in ('rootfsVersion', 'environmentVersion'):
        if catalog.get(field) != baseline[field]:
            raise ValueError(f'应用中心发布与 APK 环境版本不匹配：{field}')
    def identities(rows):
        return {tuple(row[field] for field in IDENTITY_FIELDS) for row in rows}
    if identities(catalog['apps']) != identities(registry['apps']):
        raise ValueError('应用中心发布与所选客户端应用版本/启动契约不匹配；请先发布匹配清单，再构建 APK')


def validate_bundle_source(manifest, row, catalog, registry):
    if manifest.get('schemaVersion') != 2:
        raise ValueError('合集须使用环境版本协议schemaVersion=2')
    if (any(manifest[k] != catalog[k] for k in BUNDLE_FIELDS)
            or any(manifest[k] != row[k] for k in ('packageName', 'version'))):
        raise ValueError('合集应用或APK基线/数据库不匹配')
    from pathlib import Path
    import json
    known = json.loads((Path(__file__).resolve().parents[2] / 'versions/environment-patches.json').read_text())['knownVersions']
    if manifest['environmentVersion'] not in known: raise ValueError('应用合集环境版本不在支持范围')
    packages = {p['name']: p for p in manifest['packages']}
    policy = packages.get(registry['entryPolicy']['packageName'])
    if policy is None or policy['version'] != registry['entryPolicy']['version']:
        raise ValueError('合集共享入口版本与客户端不匹配；请使用该供给对应的selection')
    required = {p for app in registry['apps'] if app['packageName'] == row['packageName'] for p in app.get('extraPackages', [])}
    if not required.issubset(packages):
        raise ValueError('合集缺少客户端锁定的附加运行包')
