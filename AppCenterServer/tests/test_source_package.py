import importlib.util
import io
import json
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / 'AppCenterServer/apps/tools'
sys.path.insert(0, str(TOOLS))
spec = importlib.util.spec_from_file_location('source_package_build', TOOLS / 'build_app.py')
build = importlib.util.module_from_spec(spec)
spec.loader.exec_module(build)
from recipes import standalone_source


class SourcePackageTest(unittest.TestCase):
    def new_lock(self):
        return {'mode': 'source', 'version': '1.0-1', 'packageVersion': '1.0-1',
                'package': {'name': 'sample', 'version': '1.0-1', 'architecture': 'aarch64', 'license': ['MIT']},
                'patches': [], 'source': {'url': 'https://example.org/source.tar.gz'},
                'build': {'newPackage': {'description': 'Sample', 'url': 'https://example.org', 'depends': ['glibc>=2.40']},
                          'executor': 'linux-host', 'replace': {}, 'replaceTree': {}}}

    def test_standalone_metadata_rejects_injection_and_wrong_mode(self):
        for key, value in [('description', 'sample\npkgname = injected'), ('depends', ['glibc;true'])]:
            lock = self.new_lock()
            lock['build']['newPackage'][key] = value
            with self.assertRaises(ValueError): standalone_source(lock)
        lock = self.new_lock()
        lock['mode'] = 'binary'
        with self.assertRaises(ValueError): standalone_source(lock)
        lock = self.new_lock()
        lock['build']['executor'] = 'arch-native'
        self.assertTrue(standalone_source(lock))
        lock['build']['executor'] = 'arch-native;true'
        with self.assertRaises(ValueError): standalone_source(lock)

    def test_standalone_package_has_real_identity_dependencies_and_root_owners(self):
        lock = self.new_lock()
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            root = Path(directory)
            (root / 'toolchain.json').write_text(json.dumps({'node': '24.21.0'}))
            with patch.object(build, 'recipe', return_value=(root, {'client': []}, lock)):
                package = build.pack(root, lock, root, None)
            with tarfile.open(package) as archive:
                metadata = build.fields(archive.extractfile('.PKGINFO').read().decode())
                self.assertEqual(['sample'], metadata['pkgname'])
                self.assertEqual(['1.0-1'], metadata['pkgver'])
                self.assertEqual(['glibc>=2.40'], metadata['depend'])
                self.assertTrue(all(m.uid == 0 and m.gid == 0 for m in archive.getmembers()))

    def test_source_tree_rejects_wrong_architecture(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            root = Path(directory)
            source, stage = root / 'product', root / 'stage'
            source.mkdir()
            stage.mkdir()
            (source / 'program').write_bytes(b'\x7fELF\x02\x01' + bytes(12) + (62).to_bytes(2, 'little'))
            with self.assertRaises(ValueError): build.replace_tree(stage, root, 'usr/lib/sample', 'product')

    def archive(self, members):
        stream = io.BytesIO()
        with tarfile.open(fileobj=stream, mode='w') as archive:
            for name, target in members:
                member = tarfile.TarInfo(name)
                if target is None:
                    member.size = 4
                    archive.addfile(member, io.BytesIO(b'data'))
                else:
                    member.type = tarfile.SYMTYPE
                    member.linkname = target
                    archive.addfile(member)
        stream.seek(0)
        return tarfile.open(fileobj=stream)

    def test_guest_absolute_program_link_is_preserved_without_host_resolution(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            stage = Path(directory)
            with self.archive([('usr/lib/app/real', None), ('usr/bin/app', '/usr/lib/app/real')]) as archive:
                build.extract_guest_package(archive, stage)
            self.assertEqual('/usr/lib/app/real', (stage / 'usr/bin/app').readlink().as_posix())
            self.assertEqual(b'data', (stage / 'usr/lib/app/real').read_bytes())

    def test_guest_directory_link_can_be_used_during_safe_extraction(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            stage = Path(directory)
            with self.archive([('usr/lib/base', None), ('lib', '/usr/lib'), ('lib/nested', '/usr/lib/base')]) as archive:
                build.extract_guest_package(archive, stage)
            self.assertEqual('/usr/lib', (stage / 'lib').readlink().as_posix())
            self.assertEqual('/usr/lib/base', (stage / 'usr/lib/nested').readlink().as_posix())

    def test_traversal_and_host_symlink_escape_are_rejected(self):
        for members in [[('../escape', None)], [('link', '../../escape'), ('link/file', None)],
                        [('link', '/../../escape')]]:
            with self.subTest(members=members), tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
                with self.archive(members) as archive:
                    with self.assertRaises((tarfile.FilterError, ValueError)):
                        build.extract_guest_package(archive, Path(directory))


if __name__ == '__main__':
    unittest.main()
