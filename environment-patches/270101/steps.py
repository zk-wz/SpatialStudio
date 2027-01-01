"""Publish the font directory offline. The APK commits the environment version."""
from pathlib import Path
import subprocess
import sys
import tempfile

ARCHIVE = Path(__file__).resolve().with_name('desktop.tar.zst')
FONTS = Path('/usr/local/share/fonts/spatialstudio-common/270101')
RULE = Path('/etc/fonts/conf.d/52-spatialstudio-common.conf')


def apply():
    # Only a completed extraction is visible to the scanner. Re-entry after a
    # failed cache refresh can reuse it without altering any user-managed fonts.
    if not FONTS.exists():
        FONTS.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=FONTS.parent, prefix='.install-') as stage:
            subprocess.run(['tar', '--zstd', '--no-same-owner', '-xf', ARCHIVE, '-C', stage], check=True)
            (Path(stage) / 'desktop').rename(FONTS)
    if not RULE.is_symlink():
        RULE.symlink_to(FONTS / RULE.name)
    subprocess.run(['fc-cache', '--system-only', '--force', FONTS], check=True)


def verify():
    if RULE.resolve(strict=True) != FONTS / RULE.name:
        raise RuntimeError('Desktop font configuration is not linked to the installed version')
    indexed = subprocess.check_output(['fc-list', '--format', '%{file}\n'], text=True).splitlines()
    installed = {str(file) for file in FONTS.iterdir() if file.suffix in ('.otf', '.ttf', '.ttc')}
    if not installed or installed.difference(indexed):
        raise RuntimeError('Desktop fonts unavailable in the Fontconfig index')


if __name__ == '__main__':
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or sys.argv[2:] != ['261230', '270101', 'desktop-fonts']:
        raise SystemExit('Unsupported patch invocation')
    {'apply': apply, 'verify': verify}[sys.argv[1]]()
