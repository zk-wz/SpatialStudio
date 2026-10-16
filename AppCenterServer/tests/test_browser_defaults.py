import hashlib
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest

TOOLS = Path(__file__).resolve().parents[1] / 'apps/tools'
PROJECT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(TOOLS))
from browser_defaults import SCRIPT, stage_defaults


class BrowserPackageTest(unittest.TestCase):
    def test_browser_package_requires_locked_policy(self):
        with tempfile.TemporaryDirectory(dir=PROJECT / 'tmp') as tmp:
            with self.assertRaises(ValueError):
                stage_defaults(Path(tmp), {'packageName': 'browser', 'client': [
                    {'categories': ['WebBrowser'], 'desktopId': 'browser.desktop'}]}, {})

    def test_nonbrowser_does_not_get_an_install_action(self):
        with tempfile.TemporaryDirectory(dir=PROJECT / 'tmp') as tmp:
            stage_defaults(Path(tmp), {'client': [{'categories': ['Development']}]}, {})
            self.assertEqual([], list(Path(tmp).iterdir()))

    def test_generated_hook_targets_only_its_browser(self):
        with tempfile.TemporaryDirectory(dir=PROJECT / 'tmp') as tmp:
            root = Path(tmp)
            p = root / 'usr/share/applications/browser.desktop'
            p.parent.mkdir(parents=True)
            p.write_text('[Desktop Entry]\nType=Application\nCategories=Network;WebBrowser;\n'
                         'MimeType=x-scheme-handler/http;x-scheme-handler/https;\n')
            stage_defaults(root, {'packageName': 'browser', 'client': [
                {'categories': ['WebBrowser'], 'desktopId': 'browser.desktop'}]}, {
                'browserDefaults': {'schemaVersion': 1, 'scriptSha256': hashlib.sha256(SCRIPT.read_bytes()).hexdigest()}})
            hook = (root / 'usr/share/libalpm/hooks/95-browser-default-browser.hook').read_text()
            self.assertIn('When = PostTransaction', hook)
            self.assertIn('Target = browser\n', hook)
            self.assertIn('--install browser.desktop\n', hook)
            self.assertEqual(SCRIPT.read_bytes(), (root / 'usr/lib/browser/spatialdesktop-default-browser').read_bytes())


@unittest.skipUnless(Path('/usr/bin/xdg-settings').exists(), 'requires real xdg-utils in the Arch test domain')
class BrowserDefaultsIntegrationTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(dir=Path(__file__).resolve().parents[2] / 'tmp')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.config = self.root / 'config'
        self.data = self.root / 'data'
        self.apps = self.data / 'applications'
        self.config.mkdir()
        self.apps.mkdir(parents=True)
        self.env = {'PATH': '/usr/bin:/bin', 'HOME': str(self.root), 'XDG_CONFIG_HOME': str(self.config),
                    'XDG_CONFIG_DIRS': str(self.root / 'system-config'), 'XDG_DATA_HOME': str(self.data),
                    'XDG_DATA_DIRS': str(self.root / 'system-data')}
        for name in ('browser', 'other', 'fallback'):
            self.desktop(name)
        subprocess.run(['/usr/bin/update-desktop-database', str(self.apps)], check=True, env=self.env)

    def desktop(self, name, hidden=False):
        (self.apps / (name + '.desktop')).write_text(
            '[Desktop Entry]\nType=Application\nName=' + name + '\nExec=/usr/bin/true %U\n'
            'Categories=Network;WebBrowser;\nMimeType=text/html;x-scheme-handler/http;x-scheme-handler/https;\n'
            + ('Hidden=true\n' if hidden else ''))

    def run_policy(self):
        return subprocess.run(['/bin/bash', str(SCRIPT), '--user', 'browser.desktop'],
                              check=True, env=self.env, text=True, capture_output=True).stdout

    def defaults(self, content):
        (self.config / 'mimeapps.list').write_text('[Default Applications]\n' + content)

    def query(self, mime):
        return subprocess.check_output(['/usr/bin/xdg-mime', 'query', 'default', mime], env=self.env, text=True).strip()

    def test_implicit_fallback_is_replaced_with_explicit_default(self):
        self.defaults('x-scheme-handler/codex=chatgpt.desktop\n')
        self.assertIn('initialized', self.run_policy())
        for mime in ('x-scheme-handler/http', 'x-scheme-handler/https', 'text/html'):
            self.assertEqual('browser.desktop', self.query(mime))
        self.assertIn('x-scheme-handler/codex=chatgpt.desktop', (self.config / 'mimeapps.list').read_text())

    def test_existing_selection_and_second_install_are_preserved(self):
        self.defaults('x-scheme-handler/http=other.desktop;\nx-scheme-handler/https=other.desktop;\ntext/html=other.desktop;\n')
        before = (self.config / 'mimeapps.list').read_bytes()
        self.assertIn('preserved', self.run_policy())
        self.assertEqual(before, (self.config / 'mimeapps.list').read_bytes())

    def test_partial_defaults_only_fill_missing_associations(self):
        self.defaults('x-scheme-handler/http=other.desktop;\n')
        self.assertIn('completed', self.run_policy())
        self.assertEqual('other.desktop', self.query('x-scheme-handler/http'))
        self.assertEqual('browser.desktop', self.query('x-scheme-handler/https'))

    def test_removed_and_hidden_handlers_do_not_block_initialization(self):
        self.desktop('hidden', hidden=True)
        self.defaults('x-scheme-handler/http=removed.desktop;\nx-scheme-handler/https=hidden.desktop;\n')
        self.assertIn('initialized', self.run_policy())
        self.assertEqual('browser.desktop', self.query('x-scheme-handler/https'))

    def test_system_explicit_default_is_preserved(self):
        directory = Path(self.env['XDG_CONFIG_DIRS'])
        directory.mkdir()
        (directory / 'mimeapps.list').write_text('[Default Applications]\nx-scheme-handler/https=other.desktop;\n')
        self.run_policy()
        self.assertEqual('other.desktop', self.query('x-scheme-handler/https'))

    def test_gio_style_user_association_without_desktop_mime_type_is_preserved(self):
        file = self.apps / 'other.desktop'
        file.write_text('[Desktop Entry]\nType=Application\nName=Other\nExec=/usr/bin/true %U\n')
        self.defaults('x-scheme-handler/https=other.desktop;\n[Added Associations]\nx-scheme-handler/https=other.desktop;\n')
        self.run_policy()
        self.assertEqual('other.desktop', self.query('x-scheme-handler/https'))

    def test_browser_native_style_change_is_kept_on_next_install(self):
        self.run_policy()
        subprocess.run(['/usr/bin/xdg-settings', 'set', 'default-web-browser', 'other.desktop'], check=True, env=self.env)
        self.assertIn('preserved', self.run_policy())
        self.assertEqual('other.desktop', self.query('x-scheme-handler/https'))


if __name__ == '__main__':
    unittest.main()
