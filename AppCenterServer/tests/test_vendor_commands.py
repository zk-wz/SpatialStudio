import copy
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from build_vendor import apply_payload_patches, build, command_wrapper, install_command_entries, validate_lock
from recipes import recipe


class VendorCommandsTest(unittest.TestCase):
    def setUp(self):
        self.directory, self.app, self.lock = recipe('vscode', '1.140.0-4')
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='vendor-cli.')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.stage = self.root / 'payload'
        self.target = self.stage / 'usr/share/code/bin/code'
        self.target.parent.mkdir(parents=True)
        self.target.write_text('#!/bin/sh\nprintf "fixture-cli\\n"\n')
        self.target.chmod(0o755)
        self.lock['build']['commandEntries'][0].pop('arguments', None)
        self.lock['build']['commandEntries'][0]['sha256'] = hashlib.sha256(self.target.read_bytes()).hexdigest()

    def test_built_package_contains_working_relative_command_link(self):
        control = self.stage / 'DEBIAN/control'
        control.parent.mkdir()
        source = self.lock['source']
        control.write_text(f"Package: code\nVersion: {source['version']}\nArchitecture: arm64\n"
                           'Maintainer: Fixture <fixture@example.invalid>\nDescription: CLI fixture\n')
        binary = self.stage / self.lock['build']['primaryBinary']
        binary.write_bytes(b'\x7fELF' + bytes(14) + (183).to_bytes(2, 'little'))
        binary.chmod(0o755)
        self.lock['build']['primaryBinarySha256'] = hashlib.sha256(binary.read_bytes()).hexdigest()
        work = self.root / 'work'; work.mkdir()
        subprocess.run(['dpkg-deb', '--build', str(self.stage), str(work / source['filename'])],
                       check=True, capture_output=True)
        with patch('build_app.download'), patch('build_vendor.dependency_files'):
            package = build(self.app, self.lock, work, None)
        unpacked = self.root / 'installed'; unpacked.mkdir()
        with tarfile.open(package) as archive:
            link = archive.getmember('usr/bin/code')
            self.assertTrue(link.issym())
            self.assertEqual('../share/code/bin/code', link.linkname)
            archive.extractall(unpacked, filter='data')
        command = unpacked / 'usr/bin/code'
        env = dict(os.environ, PATH=str(command.parent))
        self.assertEqual('fixture-cli\n', subprocess.check_output(['code'], env=env, text=True))

    def test_unsafe_duplicate_or_unlocked_commands_are_rejected(self):
        for field, value in [('path', '/usr/bin/code'), ('path', 'usr/bin/../code'),
                             ('target', 'usr/share/../../outside'), ('target', '/outside'),
                             ('sha256', 'invalid')]:
            with self.subTest(field=field, value=value):
                lock = copy.deepcopy(self.lock)
                lock['build']['commandEntries'][0][field] = value
                with self.assertRaises(ValueError): validate_lock(lock)
        lock = copy.deepcopy(self.lock)
        lock['build']['commandEntries'] *= 2
        with self.assertRaises(ValueError): validate_lock(lock)

    def test_opt_payload_command_is_relative_and_runs_without_vendor_hooks(self):
        target = self.stage / 'opt/vendor/app'
        target.parent.mkdir(parents=True)
        target.write_bytes(self.target.read_bytes())
        target.chmod(0o755)
        self.lock['build']['commandEntries'] = [dict(
            path='usr/bin/vendor', target='opt/vendor/app',
            sha256=hashlib.sha256(target.read_bytes()).hexdigest())]
        validate_lock(self.lock)
        install_command_entries(self.stage, self.lock)
        command = self.stage / 'usr/bin/vendor'
        self.assertEqual('../../opt/vendor/app', os.readlink(command))
        self.assertEqual('fixture-cli\n', subprocess.check_output([str(command)], text=True))
        target.unlink()
        target.symlink_to(self.target)
        command.unlink()
        with self.assertRaisesRegex(ValueError, '包内锁定'):
            install_command_entries(self.stage, self.lock)

    def test_opt_command_rejects_traversal_and_nonpayload_roots(self):
        for target in ('opt/vendor/../../outside', 'opt/../outside',
                       '/opt/vendor/app', 'tmp/vendor/app', 'home/vendor/app'):
            with self.subTest(target=target):
                self.lock['build']['commandEntries'][0]['target'] = target
                with self.assertRaises(ValueError):
                    validate_lock(self.lock)

    def test_wrapper_preserves_arguments_overrides_and_option_terminator(self):
        self.target.write_text('#!/bin/sh\nprintf "%s\\n" "$@"\n')
        row = dict(target=str(self.target).lstrip('/'),
                   arguments=['--ozone-platform=wayland', '--no-sandbox', '--use-gl=angle'])
        wrapper = self.root / 'code'; wrapper.write_text(command_wrapper(row)); wrapper.chmod(0o755)
        args = ['--ozone-platform', 'x11', '--use-gl=desktop', 'folder with spaces', '$(touch unexpected)']
        actual = subprocess.check_output([str(wrapper), *args], text=True).splitlines()
        self.assertEqual(['--no-sandbox', *args], actual)
        args = ['--', '--ozone-platform=x11', 'folder with spaces']
        actual = subprocess.check_output([str(wrapper), *args], text=True).splitlines()
        self.assertEqual([*row['arguments'], *args], actual)
        self.assertFalse((self.root / 'unexpected').exists())

    def test_default_arguments_reject_shell_text_and_duplicate_options(self):
        for arguments in [['--flag=$(id)'], ['--flag', '--flag=other'], ['file.txt'], 'invalid']:
            with self.subTest(arguments=arguments):
                lock = copy.deepcopy(self.lock)
                lock['build']['commandEntries'][0]['arguments'] = arguments
                with self.assertRaisesRegex(ValueError, '默认参数'):
                    validate_lock(lock)

    def test_frozen_vscode_cli_preserves_scoped_protection_and_versioned_backend(self):
        source = (ROOT / 'SpatialStudio/app-catalog/src/main/kotlin/com/zkwz/spatialstudio/catalog/ChromiumLaunch.kt').read_text()
        flags = source.split('val FLAGS = listOf(', 1)[1].split('\n    )', 1)[0]
        _, app, lock = recipe('vscode', '1.140.0-7')
        shared = re.findall(r'"(--[^"]+)"', flags)
        scoped = app['launch'][0]['execOverride'][1:]
        self.assertEqual(['--no-sandbox'], scoped)
        self.assertNotIn('--no-sandbox', shared)
        # A shared default update must not mutate an already signed version.
        # This released CLI retains GLES until a new package revision is signed.
        frozen = lock['build']['commandEntries'][0]['arguments']
        self.assertIn('--use-angle=gles', frozen)
        without_backend = lambda flags: {f for f in flags if not f.startswith('--use-angle=')}
        self.assertEqual(without_backend(shared + scoped), without_backend(frozen))

    def test_tabby_candidate_cli_matches_corrected_gui_backend(self):
        _, app, lock = recipe('tabby', '1.0.238-6')
        gui = app['launch'][0]['execOverride'][1:]
        cli = lock['build']['commandEntries'][0]['arguments']
        self.assertEqual(gui, cli)
        self.assertIn('--use-angle=vulkan', cli)
        self.assertNotIn('--disable-gpu', cli)

    def payload_patch(self, path='usr/share/code/bin/code', after=None):
        data = self.target.read_bytes()
        result = data.replace(b'fixture-cli', b'patched-cli')
        document = dict(schemaVersion=1, files=[dict(
            path=path, beforeSha256=hashlib.sha256(data).hexdigest(),
            afterSha256=after or hashlib.sha256(result).hexdigest(),
            replacements=[dict(old='fixture-cli', new='patched-cli')])])
        patch = self.root / 'cli.json'
        patch.write_text(json.dumps(document))
        self.lock['patches'] = [dict(file=patch.name, sha256=hashlib.sha256(patch.read_bytes()).hexdigest())]
        return result

    def test_locked_text_patch_preserves_executable_and_rejects_reapplication(self):
        expected = self.payload_patch()
        apply_payload_patches(self.stage, self.lock, self.root)
        self.assertEqual(expected, self.target.read_bytes())
        self.assertEqual('patched-cli\n', subprocess.check_output([str(self.target)], text=True))
        with self.assertRaisesRegex(ValueError, '漂移'):
            apply_payload_patches(self.stage, self.lock, self.root)

    def test_text_patch_rejects_drift_bad_result_and_escaping_targets_without_writing(self):
        original = self.target.read_bytes()
        self.payload_patch(after='0' * 64)
        with self.assertRaisesRegex(ValueError, '结果hash'):
            apply_payload_patches(self.stage, self.lock, self.root)
        self.assertEqual(original, self.target.read_bytes())
        self.payload_patch()
        self.target.write_bytes(original + b'# changed\n')
        with self.assertRaisesRegex(ValueError, '漂移'):
            apply_payload_patches(self.stage, self.lock, self.root)
        self.target.write_bytes(original)
        outside = self.root / 'outside'; outside.write_bytes(original)
        self.target.unlink(); self.target.symlink_to(outside)
        with self.assertRaisesRegex(ValueError, '越界'):
            apply_payload_patches(self.stage, self.lock, self.root)
        self.assertEqual(original, outside.read_bytes())

    def test_text_patch_rejects_primary_binary_and_parent_traversal(self):
        for path in [self.lock['build']['primaryBinary'], 'usr/share/../outside']:
            self.payload_patch(path=path)
            with self.assertRaisesRegex(ValueError, '声明无效'):
                apply_payload_patches(self.stage, self.lock, self.root)

    def test_missing_changed_or_nonexecutable_target_is_rejected(self):
        for mutation in ('missing', 'changed', 'mode'):
            with self.subTest(mutation=mutation):
                original = self.target.read_bytes()
                if mutation == 'missing': self.target.unlink()
                elif mutation == 'changed': self.target.write_bytes(b'changed')
                else: self.target.chmod(0o644)
                with self.assertRaisesRegex(ValueError, '包内锁定'):
                    install_command_entries(self.stage, self.lock)
                self.target.write_bytes(original); self.target.chmod(0o755)

    def test_payload_conflict_and_escaping_parent_are_rejected(self):
        destination = self.stage / 'usr/bin/code'
        destination.parent.mkdir()
        destination.symlink_to('missing')
        with self.assertRaisesRegex(ValueError, '不能覆盖'):
            install_command_entries(self.stage, self.lock)
        destination.unlink(); destination.parent.rmdir()
        outside = self.root / 'outside'; outside.mkdir()
        destination.parent.symlink_to(outside)
        with self.assertRaisesRegex(ValueError, '父目录越界'):
            install_command_entries(self.stage, self.lock)
        self.assertEqual([], list(outside.iterdir()))


if __name__ == '__main__':
    unittest.main()
