"""The registry patch must modify the nested crate, rather than silently skip it."""
import hashlib
import io
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class GlycinPrepareTests(unittest.TestCase):
    def test_patch_in_nested_git_worktree_reaches_compiled_crate(self):
        (ROOT / 'tmp').mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=ROOT / 'tmp') as temporary:
            app = Path(temporary) / 'glycin'
            app.mkdir()
            tools = app.parent / 'tools'
            tools.mkdir()
            shutil.copyfile(ROOT / 'AppCenterServer/apps/tools/recipe_path.py', tools / 'recipe_path.py')
            script = app / 'prepare-build.py'
            shutil.copyfile(ROOT / 'AppCenterServer/apps/glycin/prepare-build.py', script)
            work = app / 'workspace/test'
            source = work / 'source'
            source.mkdir(parents=True)
            (source / 'Cargo.toml').write_text('[workspace]\nmembers = ["libglycin"]\ndefault-members = ["libglycin"]\n')
            subprocess.run(['git', '-C', str(source), 'init', '-q'], check=True)
            archive = work / 'crate.tar.gz'
            with tarfile.open(archive, 'w:gz') as package:
                member = tarfile.TarInfo('crate/src/config.rs')
                content = b'const BACKEND: bool = false;\n'
                member.size = len(content)
                package.addfile(member, io.BytesIO(content))
            (app / 'patches').mkdir()
            patch = app / 'patches/backend.patch'
            patch.write_text('--- a/src/config.rs\n+++ b/src/config.rs\n@@ -1 +1 @@\n-const BACKEND: bool = false;\n+const BACKEND: bool = true;\n')
            (app / 'proxy').mkdir()
            (app / 'proxy/Cargo.toml').write_text('[package]\nname = "proxy"\n')
            digest = lambda path: hashlib.sha256(path.read_bytes()).hexdigest()
            lock = {'build': {'prepareScriptSha256': digest(script), 'proxySourceSha256': {'proxy/Cargo.toml': digest(app / 'proxy/Cargo.toml')},
                    'crates': [{'filename': archive.name, 'directory': 'crate', 'sha256': digest(archive), 'patch': {'file': 'patches/backend.patch', 'sha256': digest(patch)}}]}}
            (app / 'versions').mkdir()
            (app / 'versions/test.json').write_text(json.dumps(lock))
            subprocess.run([sys.executable, str(script), 'test'], check=True, capture_output=True)
            crate = source / 'vendor/crate'
            self.assertEqual('const BACKEND: bool = true;\n', (crate / 'src/config.rs').read_text())
            subprocess.run(['git', '-C', str(crate), 'apply', '--reverse', '--check', str(patch)], check=True, capture_output=True)


if __name__ == '__main__':
    unittest.main()
