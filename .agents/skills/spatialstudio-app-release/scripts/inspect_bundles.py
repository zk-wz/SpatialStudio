#!/usr/bin/env python3
"""按指定批次核对本地发布归档，只输出入口证据，不授予审核或改写清单。"""
import argparse
import gzip
import io
import json
from pathlib import Path
import sys
import tarfile

ROOT = Path(__file__).resolve().parents[4]
SERVER = ROOT / 'AppCenterServer'
sys.path.insert(0, str(SERVER / 'apps/tools'))
from recipes import DEFAULT_SELECTION, client_documents, selection


def evidence(path, package):
    """顺序读取已打包的本地成品，无需解包到磁盘。"""
    with gzip.open(path, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|', bufsize=1024 ** 2) as bundle:
        manifest = json.load(bundle.extractfile(bundle.next()))
        packages = {r['name']: r['filename'] for r in manifest['packages']}
        policy = packages['spatialdesktop-app-entries']
        main = packages[package]
        entries, audit, metadata = {}, {}, []
        for item in bundle:
            if item.name == policy:
                with tarfile.open(fileobj=io.BytesIO(bundle.extractfile(item).read())) as archive:
                    doc = json.load(archive.extractfile('usr/share/spatialdesktop/appcenter/desktop-policy.json'))
                    audit = {r['desktopId']: r for r in doc['suppliedEntries']}
            elif item.name == main:
                with tarfile.open(fileobj=bundle.extractfile(item), mode='r|*', bufsize=1024 ** 2) as archive:
                    for member in archive:
                        name = member.name.removeprefix('./')
                        if name == '.PKGINFO':
                            metadata = [s for s in archive.extractfile(member).read().decode().splitlines()
                                        if s.startswith(('pkgname = ', 'pkgver = ', 'arch = ', 'license = '))]
                        if name.startswith('usr/share/applications/') and name.endswith('.desktop'):
                            desktop = name.split('/applications/', 1)[1].replace('/', '-')
                            if member.isfile():
                                lines = archive.extractfile(member).read().decode(errors='replace').splitlines()
                                entries[desktop] = [s for s in lines if s.startswith(('Exec=', 'Icon=', 'MimeType=', 'NoDisplay='))]
                            else:
                                entries[desktop] = {'link': member.linkname}
    return dict(main=main, policy=policy, packageInfo=metadata, packages=len(packages), desktopFiles=entries), audit


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--selection', type=Path, default=DEFAULT_SELECTION)
    parser.add_argument('--manifest', type=Path, action='append', help='按时间从早到晚追加独立发布清单')
    args = parser.parse_args()
    documents = [SERVER / 'bootstrap/gitcode-app.json', *(args.manifest or [])]
    published = {}
    for document in documents:
        for row in json.loads(document.read_text())['bundles']:
            published[row['packageName'], row['version']] = row
    registry = client_documents(args.selection.resolve())[0]
    for directory, app, lock, _ in selection(args.selection.resolve())[1]:
        name = app['packageName']
        desktops = [a['desktopId'] for a in registry['apps'] if a['packageName'] == name]
        if not desktops:
            continue
        version = lock['packageVersion']
        row = published.get((name, version))
        result = dict(recipe=app['id'], packageName=name, version=version, desktopIds=desktops)
        if not row:
            result['note'] = '所选清单中没有该包版本的发布记录'
        else:
            path = directory / 'workspace' / lock['version'] / 'bundles' / row['filename']
            result.update(filename=path.name, publishedSize=row['size'])
            if path.is_file():
                result.update(localSize=path.stat().st_size)
                try:
                    info, audit = evidence(path, name)
                    result.update(info)
                    result['entries'] = {key: audit.get(key) for key in desktops}
                    result['review'] = [key for key in desktops if key not in info['desktopFiles']
                                        or audit.get(key, {}).get('package') != info['main']]
                except (KeyError, OSError, tarfile.TarError, ValueError, EOFError) as error:
                    result['note'] = str(error)
            else:
                result['note'] = '工作区缺少发布文件'
        print(json.dumps(result, ensure_ascii=False), flush=True)


if __name__ == '__main__':
    main()
