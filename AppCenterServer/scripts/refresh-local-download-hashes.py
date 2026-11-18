#!/usr/bin/env python3
"""从本地实际供给文件补全应用下载摘要；不改包、不上传、不请求设备。"""
import argparse
import json
from pathlib import Path
import sys
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config
from lib.app_download import describe


def write(path, body):
    temporary = path.with_name(path.name + '.hash-update')
    temporary.write_text(json.dumps(body, ensure_ascii=False, sort_keys=True, separators=(',', ':')))
    temporary.replace(path)


def refresh(cfg, release_id):
    release = cfg.path_value('appcenter.data_dir') / 'releases' / release_id
    storage = cfg.path_value('appcenter_files.data_dir').resolve()
    origin = urlsplit(cfg.get('appcenter_files.device_base_url'))
    catalog = json.loads((release / 'catalog.json').read_text())
    rows = []
    for row in catalog['files']:
        sources = []
        parts = row.get('parts', [dict(urls=[row.get('url')])])
        for part in parts:
            url = next((urlsplit(url) for url in part['urls'] if url and
                        urlsplit(url).netloc == origin.netloc and urlsplit(url).scheme == origin.scheme), None)
            if url is None or not url.path.startswith('/files/'):
                raise ValueError('指定目录包含非本地下载地址，不能根据本地文件重写远端摘要')
            source = (storage / unquote(url.path.removeprefix('/files/'))).resolve()
            if not source.is_relative_to(storage):
                raise ValueError('下载路径越界')
            sources.append(source)
        rows.append(describe(row, sources))
        print('已生成下载摘要：' + row['packageName'], flush=True)
    # Compute all metadata before replacing anything; retain every link and archive byte.
    responses = []
    by_package = {row['packageName']: row for row in rows}
    for app in catalog['apps']:
        path = release / 'applications' / app['appId'] / app['version'] / 'install.json'
        body = json.loads(path.read_text())
        row = by_package[app['packageName']]
        body['sha256'] = row['sha256']
        if 'parts' in row:
            body['parts'] = row['parts']
        responses.append((path, body))
    catalog['files'] = rows
    for path, body in responses:
        write(path, body)
    write(release / 'catalog.json', catalog)
    print(json.dumps(dict(releaseId=release_id, applications=len(rows), archivesModified=0), ensure_ascii=False))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--release-id', help='缺省为本地配置选中的目录')
    args = parser.parse_args()
    cfg = load_config()
    release_id = args.release_id or cfg.get('appcenter.release_id')
    from lib.artifact import safe_name
    safe_name(release_id)
    refresh(cfg, release_id)


if __name__ == '__main__':
    main()
