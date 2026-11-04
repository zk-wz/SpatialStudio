"""Install public archives as resource-only APK splits; no companion process or storage grant."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import zipfile

from .artifact import validate
from .device_common import DeviceError, REPO_ROOT
from .project_config import load_config, toolchain_values

CACHE_PACKAGE = 'com.zkwz.spatialstudio.debugcache'
SPLIT_FORMAT = 2


def artifacts():
    rootfs = json.loads((REPO_ROOT / 'versions/rootfs-artifact.json').read_text())
    rows = [(rootfs, REPO_ROOT / 'downloads/archlinuxarm' / rootfs['fileName'])]
    selection = json.loads((REPO_ROOT / 'versions/environment-patches.json').read_text())
    for identity in selection['selectedPatches']:
        if not re.fullmatch(r'[0-9]{6}(?:-[1-9][0-9]*)?', identity):
            raise DeviceError('Invalid selected patch identity')
        recipe = REPO_ROOT / 'environment-patches' / identity
        descriptor = json.loads((recipe / 'artifact.json').read_text())
        rows.append((descriptor, recipe / 'workspace/final' / descriptor['fileName']))
    catalog = json.loads((REPO_ROOT / 'versions/spatial-environments.json').read_text())
    if catalog['schemaVersion'] != 1:
        raise DeviceError('Unsupported spatial environment catalog')
    for scene in catalog['scenes']:
        descriptor = scene['artifact']
        if not re.fullmatch(r'[0-9]{6}(?:-[1-9][0-9]*)?', scene['version']) or descriptor.get('format') != 'spatial-bundle':
            raise DeviceError('Invalid spatial environment identity')
        rows.append((descriptor, REPO_ROOT / 'downloads/pico-firmware-environments/published' / scene['version'] / descriptor['fileName']))
    for descriptor, _ in rows:
        validate(descriptor)
    return sorted(rows, key=lambda row: row[0]['size'])


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def run(args, *, env=None):
    result = subprocess.run(list(map(str, args)), text=True, capture_output=True, timeout=900, env=env)
    if result.returncode:
        raise DeviceError('Debug static archive packaging failed: ' + result.stdout + result.stderr)
    return result.stdout


def certificate(apksigner, apk, env):
    output = run([apksigner, 'verify', '--print-certs', apk], env=env)
    matches = re.findall(r'^Signer #1 certificate SHA-256 digest: ([a-f0-9]+)$', output, re.MULTILINE)
    if len(matches) != 1:
        raise DeviceError('Missing Debug APK certificate')
    return matches[0]


def package_splits(base, rows):
    """One uncompressed archive per signed split keeps each APK below the ZIP32 size limit."""
    sdk, _, java, _ = toolchain_values(load_config())
    candidates = [p for p in (sdk / 'build-tools').glob('*')
                  if re.fullmatch(r'\d+(?:\.\d+)*', p.name) and (p / 'aapt2').is_file()]
    if not candidates:
        raise DeviceError('Android build-tools unavailable')
    build_tools = max(candidates, key=lambda p: tuple(map(int, p.name.split('.'))))
    env = dict(os.environ, JAVA_HOME=str(java))
    env['PATH'] = str(java / 'bin') + os.pathsep + env.get('PATH', '')
    apksigner = build_tools / 'apksigner'
    base_cert = certificate(apksigner, base, env)
    android = json.loads((REPO_ROOT / 'versions/manifest.json').read_text())['android']
    output = REPO_ROOT / 'downloads/debug-artifact-splits'
    output.mkdir(parents=True, exist_ok=True)
    outputs = [base]
    for descriptor, source in rows:
        sha = descriptor['sha256']
        name = 'assets/archives/' + sha + '.artifact'
        apk = output / f'archive-v{SPLIT_FORMAT}-{sha}.apk'
        receipt = apk.with_suffix('.json')
        # Verify the whole cached APK and certificate, not just its filename or mtime.
        if apk.is_file() and receipt.is_file():
            metadata = json.loads(receipt.read_text())
            if metadata.get('artifact') == descriptor and metadata.get('apk_sha256') == digest(apk):
                if certificate(apksigner, apk, env) == base_cert:
                    outputs.append(apk)
                    continue
        if not source.is_file() or source.is_symlink() or source.stat().st_size != descriptor['size'] or digest(source) != sha:
            raise DeviceError('Debug archive missing or invalid; no download: ' + str(source.relative_to(REPO_ROOT)))
        print('Packaging static Debug archive:', source.name, descriptor['size'], 'bytes', flush=True)
        work = output / ('work-' + sha)
        work.mkdir(exist_ok=True)
        manifest = work / 'AndroidManifest.xml'
        manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{CACHE_PACKAGE}" split="archive_{sha}" android:versionCode="1" android:isFeatureSplit="true"><uses-sdk android:minSdkVersion="{android['minSdk']}" android:targetSdkVersion="{android['targetSdk']}"/><application android:hasCode="false"/></manifest>''')
        unsigned, aligned = work / 'unsigned.apk', work / 'aligned.apk'
        run([build_tools / 'aapt2', 'link', '-I', sdk / f"platforms/android-{android['compileSdk']}/android.jar",
             '--manifest', manifest, '-o', unsigned], env=env)
        with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_STORED, allowZip64=False) as archive:
            archive.write(source, name)
        run([build_tools / 'zipalign', '-f', '4', unsigned, aligned], env=env)
        temporary = apk.with_suffix('.partial.apk')
        # AGP's standard development certificate only; this is never a Release signing path.
        run([apksigner, 'sign', '--ks', Path.home() / '.android/debug.keystore', '--ks-key-alias', 'androiddebugkey',
             '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--out', temporary, aligned], env=env)
        if certificate(apksigner, temporary, env) != base_cert:
            raise DeviceError('Debug cache base/split signing mismatch; existing installation retained')
        with zipfile.ZipFile(temporary) as archive:
            member = archive.getinfo(name)
            with archive.open(member) as stream:
                actual = hashlib.file_digest(stream, 'sha256').hexdigest()
            if member.file_size != descriptor['size'] or actual != sha:
                raise DeviceError('Packaged artifact integrity mismatch')
        temporary.replace(apk)
        receipt.write_text(json.dumps({'artifact': descriptor, 'apk_sha256': digest(apk)}, indent=2) + '\n')
        unsigned.unlink()
        aligned.unlink()
        manifest.unlink()
        work.rmdir()
        outputs.append(apk)
    return outputs


def prepare_shared_environment(adb):
    """Prepare every public asset before the client APK, without starting any app or Guest."""
    base = REPO_ROOT / 'SpatialStudio/debug-artifact-cache/build/outputs/apk/debug/debug-artifact-cache-debug.apk'
    if not base.is_file():
        raise DeviceError('Build :debug-artifact-cache:assembleDebug first')
    metadata = json.loads((base.parent / 'output-metadata.json').read_text())
    if metadata.get('applicationId') != CACHE_PACKAGE or metadata.get('variantName') != 'debug':
        raise DeviceError('Unexpected Debug cache base APK identity')
    (REPO_ROOT / 'tmp').mkdir(exist_ok=True)
    with (REPO_ROOT / 'tmp/debug-artifact-cache.lock').open('w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        apks = package_splits(base, artifacts())
        expected = sorted(digest(apk) for apk in apks)
        paths = [line.removeprefix('package:') for line in adb.text(
            ['shell', 'pm', 'path', CACHE_PACKAGE], check=False).splitlines() if line.startswith('package:')]
        actual = sorted(line.split()[0] for line in adb.text(['shell', 'sha256sum', *paths],
                        check=False, timeout=180).splitlines() if re.match(r'^[a-f0-9]{64}\s', line)) if paths else []
        if actual != expected:
            print('Installing resource-only Debug cache base and', len(apks) - 1, 'archive splits', flush=True)
            result = adb.command(['install-multiple', '-r', *map(str, apks)], check=False, timeout=900)
            if result.returncode or 'Success' not in result.stdout:
                raise DeviceError('Static cache install failed; data retained: ' + result.stdout + result.stderr)
            paths = [line.removeprefix('package:') for line in adb.text(
                ['shell', 'pm', 'path', CACHE_PACKAGE]).splitlines() if line.startswith('package:')]
            actual = sorted(line.split()[0] for line in adb.text(['shell', 'sha256sum', *paths], timeout=180).splitlines())
            if actual != expected:
                raise DeviceError('Installed static cache APK integrity mismatch')
        else:
            print('Static Debug cache unchanged; all installed APK digests match', flush=True)
    print('Debug static cache ready:', len(apks) - 1, 'verified archives; package', CACHE_PACKAGE, flush=True)
