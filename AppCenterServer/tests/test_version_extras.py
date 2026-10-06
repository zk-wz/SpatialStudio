import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from recipes import recipe, client_documents


class VersionExtraPackagesTest(unittest.TestCase):
    def test_uploaded_client_retains_vnc_only_contract(self):
        old = client_documents('AppCenterServer/apps/client-versions/1.0.5.json')[0]
        new = client_documents('AppCenterServer/apps/client-versions/1.0.6.json')[0]
        self.assertEqual(next(a for a in old['apps'] if a['packageName'] == 'remmina')['extraPackages'], ['libvncserver'])
        self.assertEqual(next(a for a in new['apps'] if a['packageName'] == 'remmina')['extraPackages'], ['libvncserver', 'freerdp'])

    def test_version_override_is_validated_and_drives_build_targets(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp', prefix='version-extras.') as directory:
            root = Path(directory)
            shutil.copytree(ROOT / 'AppCenterServer/apps/remmina', root / 'remmina', ignore=shutil.ignore_patterns('workspace'))
            path = root / 'remmina/versions/1:1.4.43-3-input2.json'
            lock = json.loads(path.read_text())
            _, app, _ = recipe('remmina', lock['version'], root)
            self.assertEqual(app['management']['installPackages'], ['remmina', 'libvncserver', 'spatialdesktop-app-entries'])
            for extras in (['undeclared'], ['libvncserver', 'libvncserver'], 'libvncserver', [None]):
                with self.subTest(extras=extras):
                    lock['installExtraPackages'] = extras; path.write_text(json.dumps(lock))
                    with self.assertRaises(ValueError): recipe('remmina', lock['version'], root)
