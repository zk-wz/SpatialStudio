#!/usr/bin/env python3
"""Publish complete spatial scenes and pin accessible URLs in the APK catalog."""
import argparse
import datetime
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import urllib.parse

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from lib.project_config import load_config

NAMES = {
    "ArtGallery": ("艺术馆", "Art Gallery"),
    "BeachfrontCinema": ("海滩剧院", "Beachfront Cinema"),
    "CoastalRetreat": ("海滨别院", "Coastal Retreat"),
    "HeiduMountain": ("黑独山", "Heidu Mountain"),
    "MadagascarIsland": ("马达加斯加岛", "Madagascar Island"),
    "MinimalistBlack": ("极简黑", "Minimalist Black"),
    "Seychelles": ("塞舌尔", "Seychelles"),
    "XiataAncientPath": ("夏塔古道", "Xiata Ancient Path"),
    "YangShuo": ("阳朔", "Yangshuo"),
}


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", default="scenes-" + datetime.date.today().isoformat())
    parser.add_argument("--version", default="261001-1")
    parser.add_argument("--input", type=Path, default=ROOT / "downloads/pico-firmware-environments")
    parser.add_argument("--only-changed", action="store_true", help="Compare source hashes and preserve unchanged published scenes")
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9]{6}(?:-[1-9][0-9]*)?", args.version):
        parser.error("Scene version must be YYMMDD or YYMMDD-N")
    if not re.fullmatch(r"scenes-[0-9]{4}-[0-9]{2}-[0-9]{2}(?:-[1-9][0-9]*)?", args.tag):
        parser.error("Scene tag must be scenes-YYYY-MM-DD or scenes-YYYY-MM-DD-N")
    datetime.date.fromisoformat(args.tag[7:17])
    base = args.input.resolve()
    if not base.is_relative_to(ROOT / "downloads"):
        parser.error("Scene inputs must stay in the project downloads directory")
    inventory = json.loads((base / "inventory.json").read_text())
    rows = {row["name"]: row for row in inventory["extracted"]}
    if not rows or set(rows) - set(NAMES) or len(rows) != len(inventory["extracted"]) or len(rows) != len(inventory["available"]):
        raise ValueError("Extract every environment and register its localized name before publishing")
    destination = ROOT / "versions/spatial-environments.json"
    previous = json.loads(destination.read_text())
    old = {row["id"]: row for row in previous["scenes"]}
    if set(old) - set(rows):
        raise ValueError("Source omits existing scenes; review removal separately")
    final = ROOT / "downloads/pico-firmware-environments/published" / args.version
    final.mkdir(parents=True, exist_ok=True)
    catalog = {"schemaVersion": 1, "sourceFirmware": inventory["firmware"], "sourceApkSha256": inventory["apkSha256"], "scenes": []}
    changed = []
    for identity, row in rows.items():
        names = NAMES[identity]
        if len(row["scenes"]) != 1 or row["modelCount"] < 1 or row["environmentLightCount"] != 1:
            raise ValueError("Unexpected scene structure: " + identity)
        source = base / "extracted" / identity / (identity + ".bundle")
        if source.stat().st_size != row['bytes']:
            raise ValueError("Source bundle differs: " + identity)
        if args.only_changed and identity in old and digest(source) == old[identity]["artifact"].get("sha256"):
            catalog["scenes"].append(old[identity])
            print("Scene unchanged; keeping version and URLs:", identity, flush=True)
            continue
        if identity in old and old[identity]["version"] == args.version:
            raise ValueError("Changed scenes need a new version: " + identity)
        target = final / f"spatial-scene-{identity}-{args.version}.bundle"
        shutil.copyfile(source, target)
        descriptor = final / (identity + ".json")
        subprocess.run([sys.executable, str(ROOT / "AppCenterServer/scripts/publish-artifact.py"),
            "--file", str(target), "--tag", args.tag, "--descriptor", str(descriptor),
            "--scene-id", identity, "--scene-version", args.version], cwd=ROOT, check=True)
        artifact = json.loads(descriptor.read_text())
        catalog["scenes"].append({"id": identity, "version": args.version, "nameZh": names[0], "nameEn": names[1],
            "modelName": row["scenes"][0], "modelCount": row["modelCount"], "environmentLightCount": row["environmentLightCount"],
            "sourceMember": row["member"], "artifact": artifact})
        changed.append(catalog["scenes"][-1])
        print("Scene published and anonymously accessible:", identity, flush=True)
    if not changed:
        print("All scenes unchanged; catalog kept", flush=True)
        return
    spec = importlib.util.spec_from_file_location("gitcode_upload", ROOT / "AppCenterServer/scripts/upload-gitcode.py")
    uploader = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(uploader)
    cfg = load_config()
    api = uploader.GitCode(cfg.get("gitcode.owner"), cfg.get("gitcode.repo"), uploader.token_from_file(cfg.path_value("gitcode.token_file")))
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    description = ["类别：scenes", "批次：" + args.tag, "源码基准commit：" + revision,
        "消费入口：versions/spatial-environments.json", "保留状态：使用中",
        "来源：用户指定" + inventory["firmware"] + "固件SpatialSystemEnv.apk；资源原始字节保持，版权归PICO及原权利人。",
        "源APK SHA-256：" + inventory["apkSha256"], "主APK仅含目录，场景以完整Bundle分发。"]
    for row in changed:
        artifact = row["artifact"]
        description.append(f'{row["id"]} | {row["version"]} | {artifact["size"]} bytes | SHA-256 {artifact["sha256"]}')
        description.extend(part["urls"][0] for part in artifact["parts"])
    api.api("PATCH", "/" + urllib.parse.quote(args.tag, safe=""), body={"tag_name": args.tag,
        "name": "空间环境｜" + args.version + "｜" + args.tag, "body": "\n".join(description)})
    temporary = destination.with_suffix(".json.partial")
    temporary.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n")
    temporary.replace(destination)
    print("Pinned scene catalog written:", destination.relative_to(ROOT), flush=True)


if __name__ == "__main__":
    main()
