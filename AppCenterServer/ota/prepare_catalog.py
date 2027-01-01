"""Build a complete workbench 1.3 directory from a publication or prior public directory."""

import argparse
import base64
import io
import json
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
sys.path.insert(0, str(ROOT / "AppCenterServer/apps/tools"))
from lib.app_download import require_hashes
from recipes import DEFAULT_SELECTION, client_documents, project_entry_attributes, client_presentation


def icon_png(resource):
    from PIL import Image
    with Image.open(ROOT / "AppCenterServer/icons" / (resource + ".png")) as image:
        thumbnail = image.convert("RGBA")
        thumbnail.thumbnail((128, 128), Image.Resampling.LANCZOS)
        output = io.BytesIO()
        thumbnail.save(output, "PNG", optimize=True)
        return base64.b64encode(output.getvalue()).decode("ascii")


def directory_apps(entries, apps_root, selection=DEFAULT_SELECTION):
    _, client = client_documents(selection, apps_root)
    recipes = {}
    for path in apps_root.glob("*/app.json"):
        app = project_entry_attributes(json.loads(path.read_text()))
        for profile in app["client"]:
            recipes[profile["appId"], profile["desktopId"], profile["packageName"]] = app, profile
    rows = []
    for entry in entries:
        desktop, package, version = (entry[k] for k in ("desktopId", "packageName", "version"))
        app, profile = recipes[entry["appId"], desktop, package]
        display = next(d for d in app["display"] if d["desktopId"] == desktop)
        attributes = display["attributes"]
        row = client_presentation(display, package, version)
        row.update(appId=entry["appId"], iconPngBase64=icon_png(display["iconResource"]),
                   translations=display.get("translations", {}), softwareVersions=display.get("softwareVersions", {}),
                   openFromCenter=attributes.get("openFromCenter", True))
        launch = next(a.copy() for a in app["launch"] if a["appId"] == entry["appId"])
        launch.pop("validation", None)
        launch.update(homepage=profile["homepage"], license=profile["license"])
        resize = attributes.get("windowResize", {})
        if resize.get("enabled"):
            launch["windowResize"] = dict(waylandAppId=resize["waylandAppId"], mode="aspect-locked-fixed")
        variants = attributes["launch"].get("versions", {})
        if version in variants:
            previous = {}
            for v, changes in variants.items():
                if v == version:
                    break
                previous[v] = dict(launch, **changes)
            if previous:
                row["priorLaunches"] = previous
            launch.update(variants[version])
        for config in [launch, *row.get("priorLaunches", {}).values()]:
            config["relatedDesktops"] = attributes["launch"].get("relatedDesktops", [])
        row["launch"] = launch
        row["profile"] = {k: v for k, v in profile.items() if k != "iconResource"}
        row["profile"].update(version=version, extraPackages=entry.get("extraPackages", app.get("installExtraPackages", [])))
        for requirement in profile.get("prerequisites", []):
            if requirement["capability"] == "wine":
                row["minimumWineVersion"] = requirement["minVersion"]
        rows.append(row)
    order = {key: i for i, key in enumerate(client["recommendationOrder"])}
    return sorted(rows, key=lambda row: order.get(row["desktopId"], len(order)))


def prepare(manifest, apps_root, catalog_version, selection=DEFAULT_SELECTION):
    data = json.loads(manifest.read_text())
    if "catalog" in data:
        entries, bundles = data["catalog"]["apps"], data["bundles"]
        release = data["sourceReleaseUrl"].rstrip("/").rsplit("/", 1)[-1]
    else:
        entries, bundles, release = data["apps"], data["files"], data["releaseId"]
    return dict(schemaVersion=1, catalogVersion=catalog_version, releaseId=release,
                apps=directory_apps(entries, apps_root, selection), files=[require_hashes(bundle) for bundle in bundles])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--catalog-version", required=True, help="Displayed catalog version, e.g. 1.3.0")
    parser.add_argument("--selection", type=Path, default=DEFAULT_SELECTION)
    args = parser.parse_args()
    catalog = prepare(args.manifest, ROOT / "AppCenterServer/apps", args.catalog_version, args.selection)
    args.output.write_text(json.dumps(catalog, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"Prepared {len(catalog['apps'])} entries, {len(catalog['files'])} bundles")
