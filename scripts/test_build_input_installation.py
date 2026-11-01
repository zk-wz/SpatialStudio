"""Exercise fresh build inputs with local downloads and no historical artifacts."""
import json
import hashlib
import os
import importlib.util
from unittest.mock import patch
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import zipfile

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
TOOLS_DIR="$REPO_ROOT/tools"
require_command() { command -v "$1" >/dev/null; }
log() { :; }
die() { echo "$*" >&2; exit 1; }
require_file() { test -f "$1"; }
''' + download)

        shutil.copyfile(ROOT / 'scripts/lib/build-inputs.sh', self.root / 'scripts/lib/build-inputs.sh')
        (self.root / 'versions').mkdir()
        self.config = json.loads((ROOT / 'versions/manifest.json').read_text())
        self.config['upstream']['rootfs']['assetSha256'] = '0' * 64
        self.config['upstream']['rootfs']['sourceArchive'] = 'ArchLinuxARM-aarch64-fixture.tar.gz'
        self.config['upstream']['rootfs']['url'] = 'https://example.invalid/fixed-rootfs.tar.gz'
        self.configure_source(b'newly downloaded rootfs')

    def configure_source(self, body):
        self.config['upstream']['rootfs']['sha256'] = hashlib.sha256(body).hexdigest()
        (self.root / 'versions/manifest.json').write_text(json.dumps(self.config))

    def command(self, name, body):
        path = self.bin / name
        path.write_text('#!/usr/bin/env python3\n' + body)
        path.chmod(0o755)

    def test_fresh_rootfs_transcode_accepts_local_result(self):
        shutil.copyfile(ROOT / 'scripts/fetch-rootfs-linux.sh', self.root / 'scripts/fetch-rootfs-linux.sh')
        source = self.root / 'downloads/archlinuxarm/ArchLinuxARM-aarch64-fixture.tar.gz'
        source.parent.mkdir(parents=True)
        source.write_bytes(b'fixed official source')
        self.config['upstream']['rootfs']['rootfsVersion'] = 'configured-baseline'
        self.config['upstream']['rootfs']['asset'] = 'rootfs-configured-baseline.tar.zst'
        self.configure_source(source.read_bytes())
        self.command('cargo', '''import json,sys
from pathlib import Path
source,asset,stats=map(Path,sys.argv[-3:])
asset.write_bytes(b'new locally transcoded rootfs')
stats.write_text(json.dumps(dict(entryCount=2,totalBytes=42,topLevelSymlinks=[])))
''')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        manifest = json.loads((self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json').read_text())
        self.assertEqual('configured-baseline', manifest['rootfsVersion'])
        self.assertTrue((self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-configured-baseline.tar.zst').is_file())
        self.assertEqual(2, manifest['entryCount'])
        self.assertEqual(42, manifest['totalBytes'])
        self.assertEqual(64, len(manifest['assetSha256']))
        self.assertNotEqual(self.config['upstream']['rootfs']['assetSha256'], manifest['assetSha256'])
        # Unchanged installed output is reused without rebuilding on every invocation.
        self.command('cargo', 'raise SystemExit("unexpected rebuild")\n')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)

    def test_rootfs_first_download_creates_cache_directory(self):
        shutil.copyfile(ROOT / 'scripts/fetch-rootfs-linux.sh', self.root / 'scripts/fetch-rootfs-linux.sh')
        self.command('curl', 'from pathlib import Path\nimport sys\noutput=Path(sys.argv[sys.argv.index("--output")+1])\nassert output.parent.is_dir()\noutput.write_bytes(b"newly downloaded rootfs")\n')
        self.command('cargo', 'import json,sys\nfrom pathlib import Path\nsource,asset,stats=map(Path,sys.argv[-3:])\nasset.write_bytes(b"new locally transcoded rootfs")\nstats.write_text(json.dumps(dict(entryCount=2,totalBytes=42,topLevelSymlinks=[])))\n')
        subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        self.assertEqual(b'newly downloaded rootfs', (self.root / 'downloads/archlinuxarm/ArchLinuxARM-aarch64-fixture.tar.gz').read_bytes())

    def test_source_image_checksum_is_required_but_output_checksum_is_not(self):
        shutil.copyfile(ROOT / 'scripts/fetch-rootfs-linux.sh', self.root / 'scripts/fetch-rootfs-linux.sh')
        source = self.root / 'downloads/archlinuxarm/ArchLinuxARM-aarch64-fixture.tar.gz'
        source.parent.mkdir(parents=True)
        source.write_bytes(b'wrong original image')
        self.command('cargo', 'raise SystemExit("transcode must not run")\n')
        result = subprocess.run(['bash', 'scripts/fetch-rootfs-linux.sh'], cwd=self.root, env=self.env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn(b'official rootfs source differs', result.stderr)
        self.assertFalse((self.root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json').exists())

    def emulator_asset_fixture(self, *, damaged=False, wrong_base=False):
        rootfs = b'another developer rootfs archive'
        overlay = b'another developer overlay archive'
        rootfs_sha = hashlib.sha256(rootfs).hexdigest()
        root_manifest = dict(rootfsVersion='other-baseline', assetSha256=rootfs_sha, sourceUrl='https://example.invalid/base.tar.gz')
        overlay_manifest = dict(assetSha256=hashlib.sha256(overlay).hexdigest(), rootfsAssetSha256='0' * 64 if wrong_base else rootfs_sha)
        apk = self.root / 'candidate.apk'
        with zipfile.ZipFile(apk, 'w') as archive:
            archive.writestr('assets/rootfs/rootfs-other-baseline.tar.zst', b'corruption' if damaged else rootfs)
            archive.writestr('assets/rootfs/rootfs-manifest.json', json.dumps(root_manifest))
            archive.writestr('assets/guest-base.tar.zst', overlay)
            archive.writestr('assets/guest-base-manifest.json', json.dumps(overlay_manifest))
            archive.writestr('lib/arm64-v8a/libspatial_guestinit.so', b'guest-init')
        production = (ROOT / 'scripts/benchmark-emulator-linux.sh').read_text()
        prefix = production.split('\ncommand=${1:-smoke}', 1)[0]
        harness = self.root / 'scripts/emulator-assets.sh'
        harness.write_text(prefix + '\nensure_assets\nexpected_state\n')
        env = dict(self.env, BENCH_EMULATOR_ASSET_MODE='apk', BENCH_EMULATOR_APK=str(apk))
        return subprocess.run(['bash', str(harness)], cwd=self.root, env=env, capture_output=True)

    def test_emulator_accepts_own_apk_metadata_from_another_builder(self):
        result = self.emulator_asset_fixture()
        self.assertEqual(0, result.returncode, result.stderr.decode())
        self.assertIn(b'other-baseline', result.stdout)

    def test_emulator_rejects_corrupt_selected_apk_asset(self):
        result = self.emulator_asset_fixture(damaged=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn(b'rootfs differs from its own manifest', result.stderr)

    def test_emulator_rejects_mixed_rootfs_and_overlay(self):
        result = self.emulator_asset_fixture(wrong_base=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn(b'do not belong to the same build', result.stderr)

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
        # Unrelated APK version edits must not reinstall a rolling Linux base.
        (self.root / 'scripts/run-arch-linux.sh').write_text('exit 99\n')
        self.config['android']['versionCode'] += 1
        self.configure_source(b'newly downloaded rootfs')
        subprocess.run(['bash', 'scripts/fetch-guest-base-linux.sh'], cwd=self.root, env=self.env, check=True, capture_output=True)
        # A real dependency selection change must invoke the producer.
        self.config['upstream']['guestBase']['packages'].append('new-dependency')
        self.configure_source(b'newly downloaded rootfs')
        result = subprocess.run(['bash', 'scripts/fetch-guest-base-linux.sh'], cwd=self.root, env=self.env, capture_output=True)
        self.assertEqual(99, result.returncode)



if __name__ == '__main__':
    unittest.main()
