#!/usr/bin/env python3
"""Publish the nine original environment samples as independent GitCode attachments."""
import importlib.util
import json
from pathlib import Path
import sys

from lib.project_config import load_config

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "AppCenterServer/scripts"))


def main(tag, source):
    spec = importlib.util.spec_from_file_location("gitcode_upload", ROOT / "AppCenterServer/scripts/upload-gitcode.py")
    uploader = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(uploader)
    cfg = load_config()
    api = uploader.GitCode(cfg.get("gitcode.owner"), cfg.get("gitcode.repo"),
                          uploader.token_from_file(cfg.path_value("gitcode.token_file")))
    title = "环境图库示例原图｜" + tag
    description = "SpatialStudio 2D 照片和 180° 全景示例。全景图来自 Poly Haven，Greg Zaal，CC0。"
    if api.release(tag) is None:
        api.create(tag, title, [], description)
    catalog = {}
    for kind, count, suffix in (("photo", 6, "png"), ("panorama", 3, "jpg")):
        catalog[kind] = []
        for index in range(1, count + 1):
            path = source / f"{kind}-{index:02}.{suffix}"
            size = path.stat().st_size
            if not any(row.get("name") == path.name for row in api.release(tag)["assets"]):
                api.upload(tag, path)
            url = uploader.public_asset(api.release(tag), path.name, api.owner, api.repo, tag)
            uploader.anonymous_range(url, size)
            part = dict(index=1, offset=0, fileName=path.name, size=size, urls=[url])
            catalog[kind].append(dict(fileName=path.name, size=size, parts=[part]))
            print("Published", path.name, size, flush=True)
    target = ROOT / "versions/environment-samples.json"
    target.write_text(json.dumps(catalog, indent=2) + "\n")


if __name__ == "__main__":
    main(sys.argv[1], Path(sys.argv[2]))
