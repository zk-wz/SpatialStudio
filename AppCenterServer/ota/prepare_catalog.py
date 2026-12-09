"""Combine existing published bundles with the application presentation recipes."""

import argparse
import json
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from lib.app_download import require_hashes


def prepare(manifest, apps_root, catalog_version):
    data = json.loads(manifest.read_text())
    displays = {}
    for recipe_path in apps_root.glob("*/app.json"):
        recipe = json.loads(recipe_path.read_text())
        by_desktop = {row["desktopId"]: row for row in recipe["display"]}
        for entry in recipe["client"]:
            key = (entry["appId"], entry["desktopId"], entry["packageName"])
            displays[key] = by_desktop[entry["desktopId"]]

    apps = []
    for entry in data["catalog"]["apps"]:
        row = {key: entry[key] for key in ("appId", "desktopId", "packageName", "version")}
        display = displays[(row["appId"], row["desktopId"], row["packageName"])]
        for key in ("name", "summary", "description", "notice", "usageInstructions", "translations", "iconResource", "softwareVersions"):
            if key in display:
                row[key] = display[key]
        row["categories"] = display["attributes"]["categories"]
        apps.append(row)

    return {"schemaVersion": 1, "catalogVersion": catalog_version, "releaseId": data["sourceReleaseUrl"].rstrip("/").rsplit("/", 1)[-1],
            "apps": apps, "files": [require_hashes(bundle) for bundle in data["bundles"]]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--catalog-version", required=True, help="Displayed catalog version, e.g. 1.0.59-debug")
    args = parser.parse_args()
    catalog = prepare(args.manifest, ROOT / "AppCenterServer/apps", args.catalog_version)
    args.output.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n")
    print(f"Prepared {len(catalog['apps'])} entries, {len(catalog['files'])} bundles")
