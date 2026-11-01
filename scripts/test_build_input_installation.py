"""Exercise fresh build inputs with local downloads and no historical artifacts."""
import json
import os
import importlib.util
from unittest.mock import patch
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class BuildInputInstallationTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        (self.root / 'scripts/lib').mkdir(parents=True)
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        self.env = dict(os.environ, PATH=str(self.bin) + ':' + os.environ['PATH'])
        # Load the production download implementation without global SDK discovery.
        common = (ROOT / 'scripts/lib/linux-common.sh').read_text()
        download = common[common.index('download_file() {'):common.index('\nconfigure_java_proxy()')]
        (self.root / 'scripts/lib/linux-common.sh').write_text('''REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DOWNLOADS_DIR="$REPO_ROOT/downloads"
log() { :; }
die() { echo "$*" >&2; exit 1; }
require_file() { test -f "$1"; }
''' + download)

    def command(self, name, body):
        path = self.bin / name
        path.write_text('#!/usr/bin/env python3\n' + body)
        path.chmod(0o755)

    def test_fresh_rootfs_transcode_accepts_local_result(self):
        shutil.copyfile(ROOT / 'scripts/fetch-rootfs-linux.sh', self.root / 'scripts/fetch-rootfs-linux.sh')
        source = self.root / 'downloads/archlinuxarm/ArchLinuxARM-aarch64-latest.tar.gz'
        source.parent.mkdir(parents=True)
        source.write_bytes(b'new official source, different from original developer')
        self.command('cargo', '''import json,sys
from pathlib import Path
source,asset,stats=map(Path,sys.argv[-3:])
asset.write_bytes(b'new locally transcoded rootfs')
stats.write_text(json.dumps(dict(entryCount=2,totalBytes=42,topLevelSymlinks=[])))
''')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        manifest = json.loads((self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json').read_text())
        self.assertEqual(2, manifest['entryCount'])
        self.assertEqual(42, manifest['totalBytes'])
        self.assertEqual(64, len(manifest['assetSha256']))
        # Unchanged installed output is reused without rebuilding on every invocation.
        self.command('cargo', 'raise SystemExit("unexpected rebuild")\n')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)

    def test_rootfs_first_download_creates_cache_directory(self):
        shutil.copyfile(ROOT / 'scripts/fetch-rootfs-linux.sh', self.root / 'scripts/fetch-rootfs-linux.sh')
        self.command('curl', 'from pathlib import Path\nimport sys\noutput=Path(sys.argv[sys.argv.index("--output")+1])\nassert output.parent.is_dir()\noutput.write_bytes(b"newly downloaded rootfs")\n')
        self.command('cargo', 'import json,sys\nfrom pathlib import Path\nsource,asset,stats=map(Path,sys.argv[-3:])\nasset.write_bytes(b"new locally transcoded rootfs")\nstats.write_text(json.dumps(dict(entryCount=2,totalBytes=42,topLevelSymlinks=[])))\n')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        self.assertEqual(b'newly downloaded rootfs', (self.root / 'downloads/archlinuxarm/ArchLinuxARM-aarch64-latest.tar.gz').read_bytes())

    def test_locally_available_fonts_use_actual_metadata(self):
        spec = importlib.util.spec_from_file_location('build_fonts', ROOT / 'scripts/fonts/prepare.py')
        fonts = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(fonts)
        sources = {'example': ('example', 'example/fonts', ('font.ttf', 'LICENSE.txt'))}
        directory = self.root / 'scripts/fonts'
        directory.mkdir()
        cache = self.root / 'downloads/fonts/example'
        cache.mkdir(parents=True)
        files = []
        for name, body in [('font.ttf', b'new local font bytes'), ('LICENSE.txt', b'license')]:
            (cache / name).write_bytes(body)
            files.append(dict(name=name, bytes=1, sha256='historical', url='https://raw.githubusercontent.com/example/fonts/' + 'a' * 40 + '/' + name))
        (directory / 'example.json').write_text(json.dumps(dict(schemaVersion=1, commit='a' * 40, family='example', version='current', files=files)))
        output = self.root / 'fonts-output'
        with patch.object(fonts, 'ROOT', self.root), patch.object(fonts, 'SOURCES', sources), patch.object(fonts, 'OUTPUT', output):
            fonts.main()
        manifest = json.loads((output / 'manifest.json').read_text())
        self.assertEqual(len(b'new local font bytes'), manifest['files'][0]['bytes'])
        self.assertEqual(b'new local font bytes', (output / 'font.ttf').read_bytes())

    def test_missing_guest_base_installs_without_snapshot(self):
        shutil.copyfile(ROOT / 'scripts/fetch-guest-base-linux.sh', self.root / 'scripts/fetch-guest-base-linux.sh')
        manifest = self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json'
        manifest.parent.mkdir(parents=True)
        manifest.write_text('{}')
        recipe = self.root / 'scripts/guest-base/build-in-wsl.sh'
        recipe.parent.mkdir()
        recipe.write_text('# local recipe\n')
        (self.root / 'scripts/run-arch-linux.sh').write_text('''#!/usr/bin/env bash
set -e
mkdir -p downloads/guest-base
printf 'installed locally' > downloads/guest-base/guest-base.tar.zst
printf '{}' > downloads/guest-base/guest-base-manifest.json
''')
        subprocess.run(['bash', 'scripts/fetch-guest-base-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        target = self.root / 'SpatialStudio/app/guest-base-asset/guest-base.tar.zst'
        self.assertEqual(b'installed locally', target.read_bytes())
        self.assertFalse((self.root / 'downloads/guest-base/frozen').exists())


if __name__ == '__main__':
    unittest.main()
