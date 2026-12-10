from pathlib import Path
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from desktop_metadata import stage_desktop_metadata
from recipes import recipe


class DesktopMetadataTest(unittest.TestCase):
    def test_package_entries_preserve_actions_and_publish_associations(self):
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as directory:
            stage = Path(directory)
            for app, version in [('obsidian', '1.14.4-2'), ('postman', '12.32.1-2'),
                                 ('zotero', '10.0.7-4'), ('osu', '2026.1005-3')]:
                with self.subTest(app=app):
                    _, _, lock = recipe(app, version)
                    entry = lock['desktopEntries'][0]
                    path = stage / 'usr/share/applications' / entry['desktopId']
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text('[Desktop Entry]\nName=Example\nExec=/usr/bin/example %U\n'
                                    'Type=Application\n[Desktop Action Other]\nExec=/usr/bin/example --other\n')
                    stage_desktop_metadata(stage, lock)
                    content = path.read_text()
                    self.assertIn('MimeType=' + ';'.join(entry['mimeTypes']) + ';\n', content)
                    self.assertIn('Exec=' + entry.get('exec', '/usr/bin/example %U') + '\n', content)
                    self.assertIn('[Desktop Action Other]\nExec=/usr/bin/example --other\n', content)
                    if lock.get('mimeDefinitions'):
                        actual = ET.parse(stage / 'usr/share/mime/packages/osu-lazer.xml').getroot()
                        ns = {'m': 'http://www.freedesktop.org/standards/shared-mime-info'}
                        self.assertEqual({g.get('pattern') for g in actual.findall('.//m:glob', ns)},
                                         {'*.osz', '*.olz', '*.osk', '*.osr'})
