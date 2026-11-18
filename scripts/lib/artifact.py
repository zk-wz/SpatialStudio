"""Final artifacts: validated volumes, bounded transport, complete-file identity."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import urllib.request
from urllib.parse import urlsplit

PART_BYTES = 1_900_000_000
MAX_BYTES = 64 * 1024**3

def sha(path):
    digest = hashlib.sha256()
    with Path(path).open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
    return digest.hexdigest()

def safe_name(name):
    if not isinstance(name, str) or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,239}', name) or '..' in name:
        raise ValueError('Unsafe artifact name')
    return name

def https(url):
    p = urlsplit(url)
    if len(url) > 4096 or p.scheme != 'https' or not p.hostname or p.username or p.password or p.fragment:
        raise ValueError('Artifact requires HTTPS')
    return url

def validate(row, *, verify_patch=False, allow_extra_fields=False):
    safe_name(row.get('fileName', row.get('filename')))
    size = row['size']
    if type(size) is not int or not 1 <= size <= MAX_BYTES or (verify_patch and not re.fullmatch('[a-f0-9]{64}', row.get('sha256', ''))):
        raise ValueError('Invalid artifact identity')
    parts = row['parts']
    if not isinstance(parts, list) or not 1 <= len(parts) <= 128:
        raise ValueError('Invalid volume count')
    offset = 0
    for index, part in enumerate(parts, 1):
        if not allow_extra_fields and set(part) - {'sha256'} != {'index','offset','fileName','size','urls'}:
            raise ValueError('Invalid volume fields')
        safe_name(part['fileName'])
        if (type(part['index']) is not int or type(part['offset']) is not int or type(part['size']) is not int
            or part['index'] != index or part['offset'] != offset or not 1 <= part['size'] <= size - offset
            or (verify_patch and not re.fullmatch('[a-f0-9]{64}', part.get('sha256', '')))):
            raise ValueError('Invalid volume identity/order')
        if not isinstance(part['urls'], list) or not 1 <= len(part['urls']) <= 16 or len(set(part['urls'])) != len(part['urls']):
            raise ValueError('Invalid mirror list')
        for url in part['urls']: https(url)
        offset += part['size']
    if offset != size or (verify_patch and len(parts)==1 and parts[0]['sha256'] != row['sha256']):
        raise ValueError('Invalid aggregate identity')
    return row

def split(path, output, part_bytes=PART_BYTES, single_file_limit=None):
    path, output = Path(path), Path(output)
    safe_name(path.name)
    if type(part_bytes) is not int or part_bytes <= 0 or (single_file_limit is not None and not 0 < part_bytes < single_file_limit):
        raise ValueError('Invalid volume/platform limit')
    size = path.stat().st_size
    if not 0 < size <= MAX_BYTES: raise ValueError('Invalid artifact size')
    output.mkdir(parents=True, exist_ok=True)
    rows = []
    overall = hashlib.sha256()
    offset = 0
    with path.open('rb') as source:
        while offset < size:
            count = min(part_bytes, size-offset)
            name = path.name if size <= part_bytes else path.name + f'.part{len(rows)+1:04d}'
            target = output/name
            if target.resolve() == path.resolve():
                digest = sha(path)
                overall.update(b'')
            else:
                temporary = output/(name+'.partial')
                digest_state = hashlib.sha256()
                with temporary.open('wb') as sink:
                    remaining = count
                    while remaining:
                        block = source.read(min(1024*1024, remaining))
                        if not block: raise ValueError('Source truncated')
                        sink.write(block); digest_state.update(block); overall.update(block); remaining -= len(block)
                    sink.flush(); os.fsync(sink.fileno())
                temporary.replace(target)
                digest = digest_state.hexdigest()
            rows.append(dict(index=len(rows)+1, offset=offset, fileName=name, size=count, sha256=digest, urls=[]))
            offset += count
    return dict(schemaVersion=1,fileName=path.name,size=size,sha256=sha(path),parts=rows)

class Redirect(urllib.request.HTTPRedirectHandler):
    max_redirections = 5
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        https(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)

def download(row, target, offline=False, *, verify_patch=False, allow_extra_fields=False):
    validate(row, verify_patch=verify_patch, allow_extra_fields=allow_extra_fields)
    target=Path(target)
    target.parent.mkdir(parents=True,exist_ok=True)
    if target.is_symlink(): raise ValueError('Artifact symlink')
    if target.is_file() and target.stat().st_size==row['size'] and (not verify_patch or sha(target)==row['sha256']): return target
    if offline: raise ValueError('Verified artifact unavailable offline')
    cache=target.parent/'.volumes'
    cache.mkdir(exist_ok=True)
    files=[]
    for part in row['parts']:
        file=cache/part.get('sha256',part['fileName'])
        if not (file.is_file() and file.stat().st_size==part['size'] and (not verify_patch or sha(file)==part['sha256'])):
            ok=False
            for url in part['urls']:
                temporary=cache/(part.get('sha256',part['fileName'])+'.partial')
                try:
                    # curl persists a partial only for this fixed immutable URL; final SHA remains mandatory.
                    import subprocess
                    subprocess.run(['curl','--fail','--location','--proto','=https','--proto-redir','=https',
                                    '--retry','2','--max-redirs','5','--max-filesize',str(part['size']),'--connect-timeout','20','--continue-at','-', '--output',str(temporary),https(url)],check=True)
                    if temporary.stat().st_size!=part['size'] or (verify_patch and sha(temporary)!=part['sha256']):
                        temporary.unlink(missing_ok=True)
                        raise ValueError('Volume checksum mismatch')
                    temporary.replace(file); ok=True; break
                except (ValueError, OSError, subprocess.CalledProcessError):
                    continue
            if not ok: raise ValueError('All volume mirrors failed')
        files.append(file)
    temporary=target.with_name(target.name+'.assembling')
    with temporary.open('wb') as sink:
        for file in files:
            with file.open('rb') as source: shutil.copyfileobj(source,sink,1024*1024)
        sink.flush(); os.fsync(sink.fileno())
    if temporary.stat().st_size!=row['size'] or (verify_patch and sha(temporary)!=row['sha256']):
        temporary.unlink(missing_ok=True)
        raise ValueError('Aggregate checksum mismatch')
    temporary.replace(target)
    return target

from contextlib import contextmanager

@contextmanager
def open_tar(path):
    """Seekable tar reader for the supported final archive formats; temporary bytes stay local."""
    import subprocess
    import tarfile
    import tempfile
    path=Path(path)
    temporary=None
    with path.open('rb') as source: magic=source.read(4)
    try:
        if magic==b'\x28\xb5\x2f\xfd':
            with tempfile.NamedTemporaryFile(dir=path.parent,prefix='.expanded-',suffix='.tar',delete=False) as sink:
                temporary=Path(sink.name)
                subprocess.run(['zstd','-dc',str(path)],stdout=sink,check=True)
            source=temporary
        else: source=path
        with tarfile.open(source,'r:*') as archive: yield archive
    finally:
        if temporary is not None: temporary.unlink(missing_ok=True)

def materialize(row, source, output):
    """Cut a local verified source according to an existing signed/public volume layout."""
    validate(row)
    source,output=Path(source),Path(output)
    if source.stat().st_size!=row['size']: raise ValueError('Local artifact differs from volume descriptor')
    output.mkdir(parents=True,exist_ok=True)
    with source.open('rb') as stream:
        for part in row['parts']:
            target=output/part['fileName']
            if target.resolve()==source.resolve():
                if len(row['parts'])!=1: raise ValueError('Volume would overwrite its source')
                continue
            temporary=target.with_name(target.name+'.partial')
            stream.seek(part['offset'])
            with temporary.open('wb') as sink:
                remaining=part['size']
                while remaining:
                    block=stream.read(min(1024*1024,remaining))
                    if not block: raise ValueError('Volume source truncated')
                    sink.write(block);remaining-=len(block)
            temporary.replace(target)
    return row
