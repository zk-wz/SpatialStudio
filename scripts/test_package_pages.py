"""Real libalpm fixture/production-emitter paging regression; no device access."""
import json
import sys
import shutil
import tarfile
import io
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / 'tmp/package-pages-test'

def desktop_path(i):
    # Legal 255-byte Linux basenames; escaping forces pages to hit the byte budget.
    if i % 4 == 0:
        basename = f'{i:04d}' + '"' * 243 + '.desktop'
    elif i % 4 == 1:
        basename = f'{i:04d}' + '\\' * 243 + '.desktop'
    elif i % 4 == 2:
        basename = f'{i:04d}' + '中文' * 40 + '.desktop'
    else:
        basename = f'{i:04d}' + '\t' * 150 + '.desktop'
    return 'usr/share/applications/' + basename

if sys.argv[1] == 'prepare':
    for report in ['integrity-report.txt', 'desc-report.txt', 'request-service-report.txt']:
        (ROOT / report).unlink(missing_ok=True)
    (ROOT / 'root').mkdir(parents=True, exist_ok=True)
    etc = ROOT / 'root/etc'
    (etc / 'pacman.d').mkdir(parents=True, exist_ok=True)
    (etc / 'pacman.conf').write_text('[options]\n# user setting retained\nArchitecture = aarch64\nIgnorePkg = user-managed-*\nIgnoreGroup = user-group\n')
    (etc / 'pacman.d/spatialstudio-ignore.conf').unlink(missing_ok=True)
    local = ROOT / 'db/local'
    if local.exists():
        shutil.rmtree(local)
    local.mkdir(parents=True, exist_ok=True)
    (local / 'ALPM_DB_VERSION').write_text('9\n')
    for i in range(2000):
        name = f'fixture-{i:04d}'
        package = local / f'{name}-1.0-1'
        package.mkdir(exist_ok=True)
        description = 'description-' * 15 if i % 2 == 0 else '中文简介' * 40
        files = [desktop_path(j) for j in range(1000)] if i == 0 else []
        if i == 0:
            files += ['usr/bin/unrelated', 'usr/share/applications/nested/ignored.desktop', 'usr/share/applications/not-desktop.txt']
        (package / 'files').write_text('%FILES%\n' + '\n'.join(files) + '\n\n')
        (package / 'desc').write_text(f'%NAME%\n{name}\n\n%VERSION%\n1.0-1\n\n%DESC%\n' + description + '\n\n%ARCH%\naarch64\n\n')
    sync = ROOT / 'db/sync'
    sync.mkdir(exist_ok=True)
    with tarfile.open(sync / 'fixture.db', 'w:gz') as archive:
        for i in range(2000):
            desc = local / f'fixture-{i:04d}-1.0-1/desc'
            data = desc.read_bytes().replace(b'1.0-1', b'2.0-1') + f'%FILENAME%\nfixture-{i:04d}-2.0-1-aarch64.pkg.tar.zst\n\n%CSIZE%\n123\n\n%ISIZE%\n456\n\n%SHA256SUM%\n0000000000000000000000000000000000000000000000000000000000000000\n\n'.encode()
            entry = tarfile.TarInfo(f'fixture-{i:04d}-2.0-1/desc')
            entry.size = len(data)
            archive.addfile(entry, io.BytesIO(data))
    external = ROOT / 'db-external'
    if external.exists():
        shutil.rmtree(external)
    shutil.copytree(ROOT / 'db', external)
    with tarfile.open(external / 'fixture-next.db', 'w:gz') as archive, tarfile.open(sync / 'fixture.db', 'r:gz') as original:
        for i in range(2000):
            item = original.getmember(f'fixture-{i:04d}-2.0-1/desc')
            data = original.extractfile(item).read().replace(b'2.0-1', b'3.0-1')
            entry = tarfile.TarInfo(f'fixture-{i:04d}-3.0-1/desc')
            entry.size = len(data)
            archive.addfile(entry, io.BytesIO(data))
    empty_db = ROOT / 'db-empty'
    if empty_db.exists():
        shutil.rmtree(empty_db)
    (empty_db / 'local').mkdir(parents=True)
    (empty_db / 'local/ALPM_DB_VERSION').write_text('9\n')
    (empty_db / 'sync').mkdir()
    shutil.copyfile(sync / 'fixture.db', empty_db / 'sync/fixture.db')
elif sys.argv[1] == 'verify':
    # A traced orphan may outlive a failed parent; do not trust the wrapper status alone.
    assert 'local desc framing: 23 cases PASS' in (ROOT / 'desc-report.txt').read_text()
    integrity = (ROOT / 'integrity-report.txt').read_text()
    assert 'local integrity: 34 production RPC cases and host writer PASS' in integrity, integrity
    report = (ROOT / 'request-service-report.txt').read_text()
    assert 'request service: 10 production socket cases PASS' in report, report
    assert 'request schema: 16 production state cases PASS' in report, report
    raw = (ROOT / 'pages.jsonl').read_bytes().splitlines()
    assert all(len(row) <= 65534 for row in raw)
    rows = [json.loads(row) for row in raw]
    for name in ['page-test', 'search-test']:
        pages = [row for row in rows if row.get('id') == name]
        packages = []
        for page in pages:
            assert page['v'] == 5 and page['ok'] and page['generation'] == 7
            assert page['epoch'] == 'fixture-epoch' and page['offset'] == len(packages)
            assert len(page['packages']) <= 128
            packages.extend(page['packages'])
            assert page['nextOffset'] == (len(packages) if len(packages) < 2000 else None)
        assert len(packages) == 2000
        assert {p['name'] for p in packages} == {f'fixture-{i:04d}' for i in range(2000)}
        assert any('中文' in p['description'] for p in packages)
    empty = next(row for row in rows if row.get('id') == 'empty-test')
    assert empty['packages'] == [] and empty['nextOffset'] is None
    assert [r['errorCode'] for r in rows if r['id'] in ['stale', 'epoch', '']] == [7003, 7003, 7001]
    for test, action, total in [('upgrade-plan', 'upgrades', 2000), ('remove-plan', 'removes', 1000), ('add-plan', 'adds', 1000)]:
        pages = [row for row in rows if row.get('id') == test]
        items = []
        assert len(pages) == (total + 127) // 128
        for page in pages:
            assert page['v'] == 5 and page['ok'] and page['offset'] == len(items)
            assert page['totalItems'] == total
            for key in ['tx', 'generation', 'planHash', 'downloadBytes', 'installBytes', 'unknownSizes']:
                assert page[key] == pages[0][key]
            assert sum(len(page[key]) for key in ['adds', 'upgrades', 'removes']) <= 128
            assert all(page[key] == [] for key in ['adds', 'upgrades', 'removes'] if key != action)
            items.extend(page[action])
            assert page['nextOffset'] == (len(items) if len(items) < total else None)
        assert len(items) == total and len({p['name'] for p in items}) == total
        if action == 'upgrades':
            assert pages[0]['downloadBytes'] == total * 123 and pages[0]['installBytes'] == total * 456
    details = [r for r in rows if r['id'] == 'details-test']
    files = []
    for page in details:
        assert page['v'] == 5 and page['ok'] and page['offset'] == len(files)
        assert page['totalFiles'] == 1000 and page['generation'] == 7 and page['epoch'] == 'fixture-epoch'
        assert len(page['desktopFiles']) <= 128
        files.extend(page['desktopFiles'])
        assert page['nextOffset'] == (len(files) if len(files) < 1000 else None)
    assert files == [desktop_path(i) for i in range(1000)]
    assert any(len(r['desktopFiles']) < 128 and r['nextOffset'] is not None for r in details)
    assert next(r for r in rows if r['id'] == 'details-empty')['desktopFiles'] == []
    missing = next(r for r in rows if r['id'] == 'details-missing-files')
    assert not missing['ok'] and missing['errorCode'] == 7007
    for kind in ['directory', 'fifo']:
        invalid = next(r for r in rows if r['id'] == f'details-{kind}-files')
        assert not invalid['ok'] and invalid['errorCode'] == 7007
    for i in range(6):
        invalid = next(r for r in rows if r['id'] == f'metadata-{i}')
        assert not invalid['ok'] and invalid['errorCode'] == 7007, invalid
    for i in range(6, 10):
        valid = next(r for r in rows if r['id'] == f'metadata-{i}')
        assert valid['ok'] and valid['desktopFiles'] == ([] if i < 9 else ['usr/share/applications/good.desktop']), valid
    assert next(r for r in rows if r['id'] == 'metadata-cached-count')['errorCode'] == 7007
    assert next(r for r in rows if r['id'] == 'metadata-filename-bytes')['desktopFiles'] == ['usr/share/applications/a\tb\r.desktop']
    assert next(r for r in rows if r['id'] == 'metadata-line-0')['ok']
    assert next(r for r in rows if r['id'] == 'metadata-line-1')['errorCode'] == 7007
    print('production libalpm: metadata framing faults / legitimate empty and backup-only / cached count drift / legal filename bytes / line boundary PASS')
    assert [r['errorCode'] for r in rows if r['id'].startswith('details-invalid')] == [7003, 7003, 7001]
    assert len(next(row for row in raw if b'reply-limit' in row)) == 65534
    print(f'production libalpm: 1000 complete escaped desktop paths in {len(details)} byte-bounded pages / empty details / stale snapshots / reply limits PASS')
    assert [r['errorCode'] for r in rows if r['id'].startswith('invalid-plan')] == [7003, 7003, 7003, 7001, 7003]
    assert next(r for r in rows if r['id'] == 'empty-plan')['totalItems'] == 0
    assert next(r for r in rows if r['id'] == 'cancel-plan')['ok']
    print('production libalpm: 2000-upgrade / 1000-add / 1000-remove plan snapshots, stale plan pages and empty plan PASS')
    page_count = sum(r['id'] == 'page-test' for r in rows)
    print(f'production libalpm: list+search each {page_count} pages / 2000 packages / empty search / stale epoch-generation / v2 rejection PASS')
    database = {r['id']: r for r in rows if r['id'].startswith('db-')}
    assert database['db-initial']['generation'] == database['db-unchanged']['generation'] == 42
    assert database['db-empty-before']['desktopFiles'] == []
    assert database['db-files-grown']['desktopFiles'] == ['usr/share/applications/first.desktop']
    assert database['db-same-count-size-mtime']['desktopFiles'] == ['usr/share/applications/other.desktop']
    assert database['db-atomic-desc']['description'] == 'External description'
    assert database['db-sync-replaced']['packages'][0]['version'] == '3.0-1'
    assert database['db-concurrent-read']['ok']
    assert database['db-package-replaced']['version'] == '1.1-1'
    assert len(database['db-package-removed']['packages']) == 79
    assert database['db-package-added']['installed'] and database['db-package-added']['description'] == 'Added externally'
    for key in ['db-stale-list', 'db-stale-search', 'db-stale-details', 'db-stale-plan', 'db-stale-commit', 'db-late-commit']:
        assert database[key]['errorCode'] == 7003, database[key]
    assert database['db-failed-tx']['phase'] == database['db-tx-after-reload']['phase'] == 'Failed'
    assert database['db-failed-tx']['tx'] == database['db-plan']['tx']
    assert database['db-tx-after-reload']['tx'] == database['db-plan-late']['tx']
    assert database['db-locked-read']['errorCode'] == 7002
    assert database['db-locked-status']['ok'] and database['db-lock-released']['ok']
    assert database['db-scan-failed']['errorCode'] == 7007 and database['db-scan-restored']['ok']
    assert database['db-after-send-timeout']['ok']
    assert database['db-empty-plan']['totalItems'] == 0
    for key in ['db-empty-commit-known', 'db-completed-after-reload']:
        assert database[key]['phase'] == 'Completed' and database[key]['tx'] == database['db-empty-plan']['tx']
    assert database['db-local-missing']['errorCode'] == 7007 and database['db-local-restored']['ok']
    print('production libalpm: external files/desc/sync mutation reload / stale pages-plans-commit / under-lock commit guard / policy preservation / external lock retained / scan failure recovery PASS')
else:
    raise ValueError('expected prepare or verify')
