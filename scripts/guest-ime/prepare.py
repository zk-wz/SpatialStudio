#!/usr/bin/env python3
"""Build a pinned, private Fcitx component; never change pacman's database."""
import hashlib
import json
from pathlib import Path
import tarfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
PLUGINS = ("dbus", "dbusfrontend", "pinyin", "punctuation")
FILES = {
    "usr/bin/fcitx5",
    "usr/share/fcitx5/inputmethod/pinyin.conf",
    "usr/share/libime/sc.dict",
    "usr/share/libime/extb.dict",
    "usr/share/fcitx5/pinyin/chaizi.dict",
    "usr/share/fcitx5/pinyin/symbols",
    *(f"usr/lib/fcitx5/lib{plugin}.so" for plugin in PLUGINS),
    *(f"usr/share/fcitx5/addon/{plugin}.conf" for plugin in ("keyboard", *PLUGINS)),
}
PREFIXES = (
    "usr/lib/libFcitx5Core.so", "usr/lib/libFcitx5Config.so", "usr/lib/libFcitx5Utils.so",
    "usr/lib/libIMECore.so", "usr/lib/libIMEPinyin.so", "usr/lib/libime/zh_CN.lm",
    "usr/share/fcitx5/punctuation/", "usr/share/licenses/",
)

manifest = ROOT / "scripts/guest-ime/packages.json"
cache = ROOT / "downloads/guest-ime"
cache.mkdir(parents=True, exist_ok=True)
out = ROOT / "SpatialStudio/app/guest-ime-asset/chinese-ime"
out.mkdir(parents=True, exist_ok=True)
selected = {}
for row in json.loads(manifest.read_bytes())["packages"]:
    package = cache / row["filename"]
    if not package.exists():
        with urllib.request.urlopen(row["url"], timeout=90) as source:
            package.write_bytes(source.read())
    with tarfile.open(package) as archive:
        for member in archive:
            name = member.name.removeprefix("./")
            if name not in FILES and not name.startswith(PREFIXES):
                continue
            if member.isfile() or member.issym() or member.islnk():
                stream = archive.extractfile(member)
                if stream:
                    selected[name] = (stream.read(), bool(member.mode & 0o111))

selected["packages.json"] = (manifest.read_bytes(), False)
record = {
    "schemaVersion": 1,
    "files": {
        name: {"sha256": hashlib.sha256(body).hexdigest(), "bytes": len(body), "executable": executable}
        for name, (body, executable) in sorted(selected.items())
    },
}
encoded = json.dumps(record, sort_keys=True, separators=(",", ":")).encode()
record["identity"] = hashlib.sha256(encoded).hexdigest()
component = out / "component.zip"
with zipfile.ZipFile(component, "w", zipfile.ZIP_DEFLATED, compresslevel=1) as archive:
    for name, (body, _) in sorted(selected.items()):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        archive.writestr(info, body)
with component.open("rb") as stream:
    record["archiveSha256"] = hashlib.file_digest(stream, "sha256").hexdigest()
(out / "manifest.json").write_text(json.dumps(record, sort_keys=True, separators=(",", ":")) + "\n")
print("Prepared private Fcitx/pinyin component:", len(selected), "files")
