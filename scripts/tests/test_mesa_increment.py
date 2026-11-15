"""Incremental GPU updates must preserve the layered environment and reject a bare rootfs."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('mesa_increment', ROOT / 'environment-patches/261115/steps.py')
module = importlib.util.module_from_spec(spec); spec.loader.exec_module(module)


class MesaIncrementTest(unittest.TestCase):
    def test_requires_completed_historical_gpu_provision(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as tmp:
            base = Path(tmp); prefix = base / 'gpu'; prefix.mkdir(); marker = base / 'marker'
            with patch.multiple(module, PREFIX=prefix, MARKER=marker):
                with self.assertRaises(ValueError): module.admission()
                marker.write_text('v1\nmesa-26.2.2\ngpu-rev-17\n')
                with self.assertRaises(ValueError): module.admission()

    def test_a_copied_gpu_marker_does_not_admit_a_clean_baseline(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as tmp:
            base = Path(tmp); prefix = base / 'gpu'; prefix.mkdir(); marker = base / 'marker'
            marker.write_text('v1\nmesa-26.2.2\n' + module.OLD_REVISION + '\n')
            version = base / 'environment-version'; version.write_text('notice\nnotice\n260815\n')
            def local_path(value):
                return version if value == '/etc/spatialdesktop/.environment-version' else Path(value)
            with patch.multiple(module, PREFIX=prefix, MARKER=marker), patch.object(module, 'Path', side_effect=local_path):
                with self.assertRaises(ValueError): module.admission()
                version.write_text('notice\nnotice\n261105\nwine=261112-3\n')
                module.admission()

    def test_redirected_managed_directory_rejected(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as tmp:
            base = Path(tmp); (base / 'target').mkdir(); (base / 'alias').symlink_to(base / 'target')
            with self.assertRaises(ValueError): module.safe(base / 'alias' / 'file')

    def test_same_size_member_is_not_subject_to_a_hash_gate(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as tmp:
            base = Path(tmp); (base / 'lib').mkdir()
            library = base / 'lib/libgallium-26.3.0.so'; library.write_bytes(b'actual-content'); library.chmod(0o644)
            payload = base / 'payload'; payload.mkdir()
            (payload / 'gpu-files.json').write_text(json.dumps([dict(path='lib/libgallium-26.3.0.so', type='file', size=14, mode=0o644)]))
            for relative, name in [('share/vulkan/icd.d/spatial_freedreno.json','libvulkan_freedreno.so'),
                                   ('share/glvnd/egl_vendor.d/50_spatial.json','libEGL_mesa.so')]:
                p = base / relative; p.parent.mkdir(parents=True); p.write_text(json.dumps({'ICD':{'library_path':'../../../lib/'+name}}))
            personal = base / 'personal.conf'; personal.write_text('preserve')
            with patch.object(module, 'PAYLOAD', payload):
                module.check_tree(base)
                library.write_bytes(b'other--content')
                module.check_tree(base)
                self.assertEqual(personal.read_text(), 'preserve')
                library.write_bytes(b'bad-length')
                with self.assertRaises(ValueError): module.check_tree(base)


if __name__ == '__main__': unittest.main()
