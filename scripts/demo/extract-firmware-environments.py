#!/usr/bin/env python3
"""Extract complete local firmware environments and prepare one unchanged demo bundle."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import shutil
import zipfile

ROOT = Path(__file__).resolve().parents[2]
EXPECTED_APK_SHA256 = "24ab81b7ea0affa7157f74cd19c5c38892d3febc47686eef7cbfb5634dcb11fd"
SELECTED = "HeiduMountain"
EXTRACT = ("HeiduMountain", "CoastalRetreat", "MinimalistBlack")


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, default=ROOT / "downloads/pico-firmware-environments/SpatialSystemEnv.apk")
    parser.add_argument("--all", action="store_true", help="Extract all registered environment bundles")
    args = parser.parse_args()
    apk = args.apk.resolve(strict=True)
    if not apk.is_relative_to(ROOT):
        parser.error("Place the extracted APK in the project downloads directory first")
    if sha256(apk) != EXPECTED_APK_SHA256:
        parser.error("APK identity differs from the selected 20261001 firmware")
    output = ROOT / "downloads/pico-firmware-environments"
    inventory = {"firmware": "20261001", "package": "com.picoxr.systemenv", "apkSha256": EXPECTED_APK_SHA256, "available": [], "extracted": []}
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            if entry.filename.startswith("assets/scene/") and entry.filename.endswith(".bundle"):
                inventory["available"].append({"member": entry.filename, "bytes": entry.file_size})
        selected_names = [Path(r["member"]).parts[2] for r in inventory["available"]] if args.all else EXTRACT
        for name in selected_names:
            prefix = f"assets/scene/{name}/"
            bundle_name = next(r["member"] for r in inventory["available"] if r["member"].startswith(prefix))
            data = archive.read(bundle_name)  # zipfile checks the member's CRC.
            folder = output / "extracted" / name
            folder.mkdir(parents=True, exist_ok=True)
            bundle_path = folder / (name + ".bundle")
            bundle_path.write_bytes(data)
            for entry in archive.infolist():
                if entry.filename.startswith(prefix) and entry.filename.endswith(".png"):
                    (folder / Path(entry.filename).name).write_bytes(archive.read(entry))
            with zipfile.ZipFile(io.BytesIO(data)) as bundle:
                damaged = bundle.testzip()
                if damaged:
                    raise ValueError(f"Invalid bundle member: {damaged}")
                scenes = [json.loads(bundle.read(n)) for n in bundle.namelist() if n.endswith(".scene.data")]
                info = json.loads(bundle.read("AssetInfo.json"))["assetInfo"]["__elements"]
                paths = {r["path"] for r in info}
                if {dep for r in info for dep in r.get("dependencies", []) if dep not in paths}:
                    raise ValueError("Environment has dependencies outside its bundle: " + name)
                summary = {"name": name, "member": bundle_name, "bytes": len(data), "sha256": sha256(bundle_path), "bundleEntries": len(bundle.infolist()), "scenes": [s["info"]["sceneName"] for s in scenes]}
                if len(scenes) == 1:
                    kinds = [c["typeName"] for e in scenes[0]["entities"] for c in e.get("elements", [])]
                    summary.update(entityCount=len(scenes[0]["entities"]), modelCount=kinds.count("ModelComponent"),
                                   environmentLightCount=kinds.count("StageEnvironmentLightingComponent"))
                inventory["extracted"].append(summary)
                if name == SELECTED:
                    if len(scenes) != 1:
                        raise ValueError("Expected one environment scene")
                    info = json.loads(bundle.read("AssetInfo.json"))["assetInfo"]["__elements"]
                    paths = {r["path"] for r in info}
                    missing = {dep for r in info for dep in r.get("dependencies", []) if dep not in paths}
                    if missing:
                        raise ValueError("Environment has dependencies outside its bundle")
                    entities = scenes[0]["entities"]
                    types = [c["typeName"] for e in entities for c in e.get("elements", [])]
                    if types.count("StageEnvironmentLightingComponent") != 1 or types.count("ModelComponent") < 1:
                        raise ValueError("Environment lacks geometry or its own IBL")
                    selection = {**summary, "modelName": scenes[0]["info"]["sceneName"], "entityCount": len(entities), "modelCount": types.count("ModelComponent"), "environmentLightCount": 1, "origin": "20261001 system.img!/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk", "sourceApkSha256": EXPECTED_APK_SHA256, "revision": "firmware-heidu-1"}
    assets = output / "demo-assets/firmware-environment"
    assets.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(output / "extracted" / SELECTED / (SELECTED + ".bundle"), assets / "environment.bundle")
    (assets / "selection.json").write_text(json.dumps(selection, ensure_ascii=False, indent=2) + "\n")
    (output / "inventory.json").write_text(json.dumps(inventory, ensure_ascii=False, indent=2) + "\n")
    print(json.dumps({"available": len(inventory["available"]), "extracted": [s["name"] for s in inventory["extracted"]], "selected": selection["name"], "modelName": selection["modelName"], "sha256": selection["sha256"]}))


if __name__ == "__main__":
    main()
