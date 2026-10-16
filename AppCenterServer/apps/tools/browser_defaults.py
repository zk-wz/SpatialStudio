"""Build one shared browser-default policy into each browser's own package."""
from pathlib import Path
import re

from recipes import digest

SCRIPT = Path(__file__).with_name('browser-defaults.sh')


def stage_defaults(stage, app, lock):
    browsers = [row for row in app['client'] if 'WebBrowser' in row['categories']]
    if not browsers:
        return
    policy = lock.get('browserDefaults')
    if (len(browsers) != 1 or not isinstance(policy, dict) or
            set(policy) != {'schemaVersion', 'scriptSha256'} or
            policy['schemaVersion'] != 1 or policy['scriptSha256'] != digest(SCRIPT)):
        raise ValueError('浏览器安装包必须锁定当前browserDefaults脚本并提升包修订')
    package = app['packageName']
    desktop = browsers[0]['desktopId']
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]*', package):
        raise ValueError('浏览器包身份不合法')
    entry = stage / 'usr/share/applications' / desktop
    if entry.is_symlink() or not entry.is_file():
        raise ValueError('浏览器包缺少实际WebBrowser入口')
    values = {}
    active = False
    for line in entry.read_text().splitlines():
        if line.startswith('['):
            active = line == '[Desktop Entry]'
        elif active and '=' in line:
            key, value = line.split('=', 1)
            values[key] = value
    if (values.get('Type') != 'Application' or
            'WebBrowser' not in values.get('Categories', '').split(';') or
            not {'x-scheme-handler/http', 'x-scheme-handler/https'}.issubset(values.get('MimeType', '').split(';'))):
        raise ValueError('浏览器入口必须声明实际WebBrowser及HTTP/HTTPS能力')
    helper = stage / 'usr/lib' / package / 'spatialdesktop-default-browser'
    if helper.is_symlink() or not helper.parent.resolve().is_relative_to(stage.resolve()):
        raise ValueError('浏览器安装策略路径越界')
    helper.parent.mkdir(parents=True, exist_ok=True)
    helper.write_bytes(SCRIPT.read_bytes())
    helper.chmod(0o755)
    hook = stage / 'usr/share/libalpm/hooks' / f'95-{package}-default-browser.hook'
    hook.parent.mkdir(parents=True, exist_ok=True)
    hook.write_text(f'''[Trigger]
Operation = Install
Operation = Upgrade
Type = Package
Target = {package}

[Action]
Description = Initialize missing default browser associations
When = PostTransaction
Depends = xdg-utils
Depends = util-linux
Exec = /usr/lib/{package}/spatialdesktop-default-browser --install {desktop}
''')
