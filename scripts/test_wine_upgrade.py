#!/usr/bin/env python3
"""Prefix ownership regressions. Never invoke Wine, a game, or a device."""
import json
from pathlib import Path
import runpy
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
launcher = runpy.run_path(str(ROOT / 'SpatialStudio/app/src/main/assets/guest-bin/spatial-wine'))


class WineUpgradeTest(unittest.TestCase):
    def setUp(self):
        (ROOT / 'tmp').mkdir(exist_ok=True)
        temp = tempfile.TemporaryDirectory(dir=ROOT / 'tmp')
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.old = root / 'versions/261214-1/runtime'
        self.new = root / 'versions/261215/runtime'
        self.prefix = root / 'prefix'
        self.windows = self.prefix / 'drive_c/windows'
        self.marker = self.prefix / '.spatialstudio-dxvk.json'
        for arch, name, key in [('x64', 'dxgi.dll', 'system32'), ('x64', 'd3d11.dll', 'system32'),
                                ('x32', 'd3d9.dll', 'syswow64')]:
            for runtime in (self.old, self.new):
                source = runtime / 'dxvk' / arch / name
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text(runtime.parent.name + name)
            target = self.windows / key / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes((self.old / 'dxvk' / arch / name).read_bytes())
        (self.prefix / 'system.reg').touch()
        self.marker.write_text(json.dumps({'runtimeVersion': '261214-1', 'system32/dxgi.dll': True,
                                           'system32/d3d11.dll': True, 'syswow64/d3d9.dll': '261214-1'}))

    def upgrade(self, d3d9=True):
        # Observe the first client's environment and the prefix visible to it.
        # Exclusive creation catches a second bootstrap of the same version.
        command = [sys.executable, '-c', """
import os
from pathlib import Path
prefix = Path(os.environ['WINEPREFIX'])
with (prefix / 'boot').open('x') as receipt:
    print(os.environ['WINEDLLOVERRIDES'], file=receipt)
    receipt.write((prefix / 'drive_c/windows/system32/d3d11.dll').read_text())
"""]
        env = {'WINEPREFIX': str(self.prefix), 'WINEDLLOVERRIDES': 'dxgi,d3d11=n'}
        launcher['prepare_prefix'](self.prefix, self.new, '261215', command, env, False, d3d9, None)
        self.assertEqual(env['WINEDLLOVERRIDES'], 'dxgi,d3d11=n')

    def test_offline_boot_before_dxvk_only_on_version_change(self):
        self.upgrade()
        self.assertEqual((self.prefix / 'boot').read_text(), 'mscoree,mshtml=\n261214-1d3d11.dll')
        self.upgrade()
        self.assertFalse(self.prefix.with_suffix('.spatialstudio-initializing').exists())

    def test_failed_boot_does_not_publish_or_repeat_an_upgrade(self):
        with self.assertRaises(launcher['InitializationFailed']):
            launcher['prepare_prefix'](self.prefix, self.new, '261215', [str(self.new / 'missing')],
                                       {}, False, True, None)
        self.assertEqual(json.loads(self.marker.read_text())['runtimeVersion'], '261214-1')
        self.assertEqual((self.windows / 'system32/d3d11.dll').read_text(), '261214-1d3d11.dll')
        with self.assertRaises(launcher['InitializationFailed']):
            self.upgrade()
        self.assertFalse((self.prefix / 'boot').exists())

    def test_updates_untouched_modules_only_when_requested(self):
        d3d9 = self.windows / 'syswow64/d3d9.dll'
        self.upgrade(d3d9=False)
        self.assertEqual(d3d9.read_text(), '261214-1d3d9.dll')
        for name in ('dxgi.dll', 'd3d11.dll'):
            self.assertEqual((self.windows / 'system32' / name).read_text(), '261215' + name)
        self.upgrade()
        self.assertEqual(d3d9.read_text(), '261215d3d9.dll')
        self.assertEqual(json.loads(self.marker.read_text())['syswow64/d3d9.dll'], '261215')

    def test_first_optional_install_recognizes_builtin_from_before_upgrade(self):
        previous = json.loads(self.marker.read_text())
        del previous['syswow64/d3d9.dll']
        self.marker.write_text(json.dumps(previous))
        builtin = self.old / 'wine/lib/wine/i386-windows/d3d9.dll'
        builtin.parent.mkdir(parents=True)
        builtin.write_text('old Wine builtin')
        target = self.windows / 'syswow64/d3d9.dll'
        target.write_bytes(builtin.read_bytes())
        self.upgrade(d3d9=False)
        self.assertEqual(target.read_text(), 'old Wine builtin')
        self.upgrade()
        self.assertEqual(target.read_text(), '261215d3d9.dll')

    def test_marker_cannot_authorize_overwriting_replaced_module(self):
        dll = self.windows / 'syswow64/d3d9.dll'
        dll.write_bytes(b'X' * dll.stat().st_size)
        custom = dll.read_bytes()
        with self.assertRaisesRegex(ValueError, 'Custom DXVK'):
            self.upgrade()
        self.assertEqual(dll.read_bytes(), custom)
        self.assertFalse((self.prefix / 'boot').exists())
        self.assertEqual((self.windows / 'system32/dxgi.dll').read_text(), '261214-1dxgi.dll')
        self.assertEqual(json.loads(self.marker.read_text())['runtimeVersion'], '261214-1')

    def test_dangling_custom_link_survives(self):
        dll = self.windows / 'system32/d3d11.dll'
        dll.unlink()
        dll.symlink_to('user-d3d11.dll')
        with self.assertRaisesRegex(ValueError, 'Custom DXVK'):
            self.upgrade()
        self.assertEqual(dll.readlink(), Path('user-d3d11.dll'))

    def test_previous_builtin_and_interrupted_new_copy_are_managed(self):
        builtin = self.old / 'wine/lib/wine/x86_64-windows/d3d11.dll'
        builtin.parent.mkdir(parents=True)
        builtin.write_text('old builtin')
        (self.windows / 'system32/d3d11.dll').write_bytes(builtin.read_bytes())
        (self.windows / 'system32/dxgi.dll').write_bytes((self.new / 'dxvk/x64/dxgi.dll').read_bytes())
        self.upgrade()
        self.assertEqual((self.windows / 'system32/d3d11.dll').read_text(), '261215d3d11.dll')
        self.assertEqual(json.loads(self.marker.read_text())['runtimeVersion'], '261215')

    def test_native_upgrade_reuses_prefix_and_bootstraps_only_once(self):
        self.upgrade()
        runtime = self.new.parent.parent / '261228/runtime'
        for _, arch, project, name in launcher['graphics_modules']('261228', True):
            source = runtime / project / arch / name
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(f'{project}/{arch}/{name}')
        builtin = self.new / 'wine/lib/wine/x86_64-windows/d3d12.dll'
        builtin.parent.mkdir(parents=True)
        builtin.write_text('old builtin')
        (self.windows / 'system32/d3d12.dll').write_bytes(builtin.read_bytes())
        save = self.prefix / 'drive_c/save.dat'
        save.write_bytes(b'keep')
        drive = self.prefix / 'dosdevices/z:'
        drive.parent.mkdir()
        drive.symlink_to('/')
        command, env, _ = launcher['wine_environment'](runtime, '261228', self.prefix, True)
        self.assertEqual(command, [str(runtime / 'wine/bin/wine')])
        self.assertFalse(any(key.startswith('QEMU_') for key in env))
        boot = [sys.executable, '-c', """
import os, sys
from pathlib import Path
prefix = Path(os.environ['WINEPREFIX'])
with (prefix / 'native-boot').open('x') as receipt:
    print(os.environ['WINEBOOTSTRAPMODE'], os.environ['WINEARCH'], sys.argv[-1], file=receipt)
    receipt.write((prefix / 'drive_c/windows/system32/d3d12.dll').read_text())
"""]
        for _ in range(2):
            launcher['prepare_prefix'](self.prefix, runtime, '261228', boot, env, False, True, None)
        self.assertEqual((self.prefix / 'native-boot').read_text(), '1 wow64 --update\nold builtin')
        self.assertNotIn('WINEBOOTSTRAPMODE', env)
        self.assertEqual(save.read_bytes(), b'keep')
        self.assertFalse(drive.is_symlink())
        self.assertEqual(drive.read_bytes(), b'SpatialStudio Wine Z:/\n')
        for system, arch in [('system32', 'x64'), ('syswow64', 'x32')]:
            for project, name in [('dxvk', 'd3d9.dll'), ('dxvk', 'd3d11.dll'), ('vkd3d-proton', 'd3d12.dll')]:
                self.assertEqual((self.windows / system / name).read_text(), f'{project}/{arch}/{name}')
        custom = self.windows / 'system32/d3d12.dll'
        custom.write_bytes(b'user')
        with self.assertRaisesRegex(ValueError, 'Custom VKD3D-Proton'):
            launcher['prepare_prefix'](self.prefix, runtime, '261228', boot, env, True, True, None)
        self.assertEqual(custom.read_bytes(), b'user')


if __name__ == '__main__':
    unittest.main()
