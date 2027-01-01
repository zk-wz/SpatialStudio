"""Read the vendor's nested archives without running its Windows installer."""
import errno
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile


HERE = Path(__file__).parent
PROGRAM = Path('/opt/spatial-apps/netease-mailmaster')
OWNED = HERE / 'installed-files.json'


def inner_archive(temp, source):
    packed = temp / 'packed.7z'
    with (HERE / source['filename']).open('rb') as installer, packed.open('wb') as out:
        installer.seek(source['packedOffset'])
        left = source['packedSize']
        while left:
            chunk = installer.read(min(left, 1024 * 1024))
            if not chunk:
                break
            out.write(chunk)
            left -= len(chunk)
    archive = temp / source['innerArchive']
    with archive.open('wb') as out:
        subprocess.run(['bsdtar', '-xOf', packed, source['innerArchive']], stdout=out, check=True)
    packed.unlink()
    return archive


def remove_previous(keep):
    if not OWNED.exists():
        return
    obsolete = set(json.loads(OWNED.read_text())) - keep
    for path in sorted(PROGRAM.rglob('*'), reverse=True):
        if str(path.relative_to(PROGRAM)) not in obsolete:
            continue
        if path.is_symlink() or not path.is_dir():
            path.unlink()
        else:
            try:
                path.rmdir()
            except OSError as error:
                if error.errno != errno.ENOTEMPTY:
                    raise


def install(temp, archive, spec):
    root = temp / spec['archiveRoot']
    subprocess.run(['bsdtar', '-xf', archive, '-C', temp, spec['archiveRoot']], check=True)
    (root / spec['executable']).chmod(0o755)
    paths = sorted(path.relative_to(root) for path in root.rglob('*'))
    owned = [str(path) for path in paths]
    # Keep the current program intact until both archives have been extracted.
    for path in paths:
        if (root / path).is_dir():
            (PROGRAM / path).mkdir(exist_ok=True)
        else:
            (root / path).replace(PROGRAM / path)
    remove_previous(set(owned))
    OWNED.write_text(json.dumps(owned))


def main(action):
    if action == 'remove':
        remove_previous(set())
        OWNED.unlink(missing_ok=True)
        return
    layout = json.loads((HERE / 'layout.json').read_text())
    spec = layout['build']
    os.umask(0o022)
    with tempfile.TemporaryDirectory(dir=HERE if action == 'inspect' else PROGRAM) as folder:
        temp = Path(folder)
        archive = inner_archive(temp, layout['source'])
        if action == 'inspect':
            member = spec['archiveRoot'] + '/' + spec['executable']
            with Path(sys.argv[2]).open('wb') as out:
                subprocess.run(['bsdtar', '-xOf', archive, member], stdout=out, check=True)
        elif action == 'install':
            install(temp, archive, spec)


if __name__ == '__main__':
    main(sys.argv[1])
