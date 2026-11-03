"""APK-pinned environment import consumes verified cache files, never bundled system payloads."""
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch
import zipfile
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import download
spec=importlib.util.spec_from_file_location('emulator_artifacts',ROOT/'scripts/prepare-emulator-artifacts.py')
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)

class DownloadManifestImportTests(unittest.TestCase):
    def setUp(self):
        (ROOT/'tmp').mkdir(exist_ok=True)
        self.temporary=tempfile.TemporaryDirectory(dir=ROOT/'tmp')
        self.root=Path(self.temporary.name)
        self.output=self.root/'cache';self.output.mkdir()
        self.image=self.output/'rootfs-20260815.tar.gz';self.image.write_bytes(b'fixed original image')
        self.archive=self.output/'initial.tar'
        self.overlay=b'verified overlay'
        metadata=json.dumps(dict(assetSha256=hashlib.sha256(self.overlay).hexdigest())).encode()
        with tarfile.open(self.archive,'w') as archive:
            for name,body in [('payload/guest-base.tar.zst',self.overlay),('payload/guest-base-manifest.json',metadata)]:
                member=tarfile.TarInfo(name);member.size=len(body);archive.addfile(member,io.BytesIO(body))
        def descriptor(path):
            digest=hashlib.sha256(path.read_bytes()).hexdigest()
            return dict(fileName=path.name,size=path.stat().st_size,sha256=digest,
                parts=[dict(index=1,offset=0,fileName=path.name,size=path.stat().st_size,sha256=digest,urls=['https://example.invalid/'+path.name])])
        body=dict(rootfs=dict(rootfsVersion='20260815',artifact=descriptor(self.image),
            installManifest=dict(rootfsVersion='20260815',assetSha256=descriptor(self.image)['sha256'])),
            patches=[dict(artifact=descriptor(self.archive))])
        self.apk=self.root/'app.apk'
        with zipfile.ZipFile(self.apk,'w') as archive: archive.writestr('assets/environment-patches/downloads.json',json.dumps(body))
    def tearDown(self):self.temporary.cleanup()
    def run_import(self,output=None):
        argv=['prepare-emulator-artifacts.py','--apk',str(self.apk),'--output',str(output or self.output)]
        with patch.object(module,'ROOT',self.root),patch.object(sys,'argv',argv),patch.object(module,'download',side_effect=lambda row,target:download(row,target,offline=True)):
            module.main()
    def test_only_metadata_is_required_from_apk(self):
        self.run_import()
        self.assertEqual((self.output/'guest-base.tar.zst').read_bytes(),self.overlay)
        self.assertEqual(self.image.read_bytes(),b'fixed original image')
    def test_corrupt_original_is_not_replaced_by_an_unverified_cache(self):
        self.image.write_bytes(b'corruption')
        with self.assertRaises(ValueError):self.run_import()
        self.assertFalse((self.output/'guest-base.tar.zst').exists())
    def test_output_must_stay_within_project(self):
        with self.assertRaises(ValueError):self.run_import(self.root.parent/'outside-import')

if __name__=='__main__':unittest.main()
