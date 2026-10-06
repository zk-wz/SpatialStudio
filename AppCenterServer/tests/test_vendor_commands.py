import copy
import hashlib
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
from build_vendor import build, command_wrapper, install_command_entries, validate_lock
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

    def test_vscode_cli_defaults_match_existing_gui_launch_contract(self):
        source = (ROOT / 'SpatialStudio/app-catalog/src/main/kotlin/com/zkwz/spatialstudio/catalog/ChromiumLaunch.kt').read_text()
        flags = source.split('val FLAGS = listOf(', 1)[1].split('\n    )', 1)[0]
        _, _, lock = recipe('vscode', '1.140.0-4')
        self.assertEqual(re.findall(r'"(--[^"]+)"', flags), lock['build']['commandEntries'][0]['arguments'])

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
