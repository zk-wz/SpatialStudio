"""Package the prepared ARM64 Mesa driver and incremental operation, never rebuild the baseline."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]

def main():
    artifact = ROOT / 'downloads/mesa-artifacts/gpu-mesa.tar.zst'
    payload = HERE / 'workspace/output/payload'; payload.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(artifact, payload / 'gpu-mesa.tar.zst')
    shutil.copyfile(HERE / 'steps.py', payload / 'steps.py')
    rows = []
    process = subprocess.Popen(['zstd', '-dc', str(artifact)], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=process.stdout, mode='r|') as archive:
            for member in archive:
                name = member.name.removeprefix('./')
                if member.isdir(): continue
                if not name or name.startswith('/') or '..' in Path(name).parts: raise ValueError('Unsafe GPU member')
                if member.issym(): rows.append(dict(path=name, type='link', target=member.linkname))
                elif member.isfile(): rows.append(dict(path=name, type='file', size=member.size, mode=member.mode))
                else: raise ValueError('Unsupported GPU member')
        if process.wait(): raise ValueError('Driver archive decompression failed')
    finally:
        process.stdout.close()
        if process.poll() is None: process.terminate(); process.wait()
    if 'lib/libgallium-26.3.0.so' not in {r['path'] for r in rows}: raise ValueError('Wrong driver version')
    (payload / 'gpu-files.json').write_text(json.dumps(rows, indent=2) + '\n')
    (payload / 'gpu-provision.json').write_text(json.dumps(dict(schemaVersion=1, version='26.3.0', revision='gpu-rev-19-mesa-26.3.0-incremental'), indent=2) + '\n')
    provenance = payload / 'sources'; provenance.mkdir(exist_ok=True)
    mesa = json.loads((ROOT / 'versions/manifest.json').read_text())['upstream']['mesa']
    (provenance / 'mesa.json').write_text(json.dumps(mesa, ensure_ascii=False, indent=2) + '\n')
    for patch in mesa['patches']: shutil.copyfile(ROOT / patch['file'], provenance / Path(patch['file']).name)
    subprocess.run(['tar', '-xOf', str(ROOT / 'downloads/mesa/mesa-26.3.0.tar.xz'), 'mesa-26.3.0/docs/license.rst'], check=True, stdout=(provenance / 'LICENSE-Mesa.rst').open('wb'))
    (provenance / 'NOTICE.txt').write_text('Mesa 26.3.0, MIT and retained component licenses. Source: https://archive.mesa3d.org/mesa-26.3.0.tar.xz\nARM64 Turnip/KGSL and Zink only. Based on completed environment 261105; no rootfs, Wine, apps or user data.\n')
    subprocess.run([sys.executable, str(ROOT / 'scripts/initial-software/prepare.py'), '--build-only', '--version', HERE.name], check=True)

if __name__ == '__main__': main()
