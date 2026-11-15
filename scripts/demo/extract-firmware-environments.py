#!/usr/bin/env python3
"""Extract complete local firmware environments and prepare one unchanged demo bundle."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import shutil
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[2]
SELECTED = "HeiduMountain"
EXTRACT = ("HeiduMountain", "CoastalRetreat", "MinimalistBlack")


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def varint(data, offset):
    value = 0
    for shift in range(0, 70, 7):
        byte = data[offset]
        offset += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, offset
    raise ValueError("Invalid binary metadata integer")


def typed_body(data, expected):
    if data[0] != 2:
        raise ValueError("Unsupported binary metadata encoding")
    length, start = varint(data, 1)
    if data[start:start + length].decode() != expected:
        raise ValueError("Unexpected binary metadata type: " + expected)
    return data[start + length:]


def wire_fields(data):
    offset = 0
    while offset < len(data):
        tag, offset = varint(data, offset)
        field, wire = tag >> 3, tag & 7
        if not field:
            raise ValueError("Invalid binary metadata field")
        if wire == 0:
            value, offset = varint(data, offset)
        elif wire in (1, 2, 5):
            if wire == 2:
                length, offset = varint(data, offset)
            else:
                length = 8 if wire == 1 else 4
            value = data[offset:offset + length]
            if len(value) != length:
                raise ValueError("Truncated binary metadata")
            offset += length
        else:
            raise ValueError("Unsupported binary metadata wire type")
        yield field, value


def asset_info(data):
    if data.startswith(b"{"):
        return json.loads(data)["assetInfo"]["__elements"]
    body = typed_body(data, "spatial::asset::AssetInfoMap")
    if body[0] != 10:
        raise ValueError("Missing binary asset vector")
    rows = wire_fields(typed_body(body[1:], "spatial::asset::AssetInfo"))
    result = []
    for field, value in rows:
        if field != 1:
            raise ValueError("Unexpected binary asset vector field")
        fields = list(wire_fields(value))
        path = next(v.decode() for f, v in fields if f == 4)
        result.append({"path": path, "dependencies": [v.decode() for f, v in fields if f == 5]})
    return result


def scene_info(data):
    if data.startswith(b"{"):
        scene = json.loads(data)
        kinds = [c["typeName"] for e in scene["entities"] for c in e.get("elements", [])]
        return scene["info"]["sceneName"], len(scene["entities"]), kinds
    # Observed firmware layout: section boundaries, typed summaries, then packed entity records.
    magic, header_end, summary_end, entity_start, total = struct.unpack_from("<5I", data)
    if magic != 0xa69bea24 or not 20 < header_end < summary_end < entity_start < total == len(data):
        raise ValueError("Unsupported binary scene header")
    typed_body(data[20:header_end], "spatial::ecs::SceneAssetHeader")
    summary = dict(wire_fields(typed_body(data[header_end:summary_end], "spatial::ecs::SceneSummaryInfo")))
    typed_body(data[summary_end:entity_start], "spatial::ecs::AssetReferenceInfoVector")
    offset = entity_start

    def take(length):
        nonlocal offset
        if not 0 <= length <= len(data) - offset:
            raise ValueError("Truncated binary scene record")
        value = data[offset:offset + length]
        offset += length
        return value

    def integer():
        return struct.unpack("<I", take(4))[0]

    def string():
        return take(integer()).decode()

    count = integer()
    if count != summary[3]:
        raise ValueError("Binary scene entity count differs")
    kinds = []
    for index in range(count):
        if integer() != index:
            raise ValueError("Unexpected binary scene entity order")
        string()
        parent = integer()
        children = [integer() for _ in range(integer())]
        if (parent != 0xffffffff and parent >= count) or any(child >= count for child in children):
            raise ValueError("Invalid binary scene hierarchy")
        if take(1) not in (b"\x00", b"\x01"):
            raise ValueError("Invalid binary scene enabled flag")
        for _ in range(integer()):
            take(8)
            kind = string()
            payload = take(integer())
            if not payload.startswith(b"\x02"):
                raise ValueError("Unsupported binary component encoding")
            kinds.append(kind)
    if offset != len(data):
        raise ValueError("Unparsed binary scene records")
    return summary[2].decode(), count, kinds


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, default=ROOT / "downloads/pico-firmware-environments/SpatialSystemEnv.apk")
    parser.add_argument("--all", action="store_true", help="Extract all registered environment bundles")
    parser.add_argument("--firmware", default="20261001", help="Source firmware version or build identity")
    parser.add_argument("--output", type=Path, default=ROOT / "downloads/pico-firmware-environments")
    parser.add_argument("--no-demo", action="store_true", help="Extract resources without preparing the legacy demo")
    args = parser.parse_args()
    apk = args.apk.resolve(strict=True)
    if not apk.is_relative_to(ROOT):
        parser.error("Place the extracted APK in the project downloads directory first")
    output = args.output.resolve()
    if not output.is_relative_to(ROOT / "downloads"):
        parser.error("Extraction output must stay in the project downloads directory")
    apk_sha256 = sha256(apk)
    inventory = {"firmware": args.firmware, "package": "com.picoxr.systemenv", "apkSha256": apk_sha256, "available": [], "extracted": []}
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            if entry.filename.startswith("assets/scene/") and entry.filename.endswith(".bundle"):
                inventory["available"].append({"member": entry.filename, "bytes": entry.file_size})
        selected_names = [Path(r["member"]).parts[2] for r in inventory["available"]] if args.all else EXTRACT
        if len(selected_names) != len(set(selected_names)) or any(not name.isalnum() for name in selected_names):
            raise ValueError("Invalid or duplicate environment identity")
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
                scenes = [scene_info(bundle.read(n)) for n in bundle.namelist() if n.endswith(".scene.data")]
                info = asset_info(bundle.read("AssetInfo.json"))
                paths = {r["path"] for r in info}
                if {dep for r in info for dep in r.get("dependencies", []) if dep not in paths}:
                    raise ValueError("Environment has dependencies outside its bundle: " + name)
                summary = {"name": name, "member": bundle_name, "bytes": len(data), "sha256": sha256(bundle_path), "bundleEntries": len(bundle.infolist()), "scenes": [s[0] for s in scenes]}
                if len(scenes) == 1:
                    kinds = scenes[0][2]
                    summary.update(entityCount=scenes[0][1], modelCount=kinds.count("ModelComponent"),
                                   environmentLightCount=kinds.count("StageEnvironmentLightingComponent"))
                inventory["extracted"].append(summary)
                if name == SELECTED and not args.no_demo:
                    if len(scenes) != 1:
                        raise ValueError("Expected one environment scene")
                    info = asset_info(bundle.read("AssetInfo.json"))
                    paths = {r["path"] for r in info}
                    missing = {dep for r in info for dep in r.get("dependencies", []) if dep not in paths}
                    if missing:
                        raise ValueError("Environment has dependencies outside its bundle")
                    types = scenes[0][2]
                    if types.count("StageEnvironmentLightingComponent") != 1 or types.count("ModelComponent") < 1:
                        raise ValueError("Environment lacks geometry or its own IBL")
                    selection = {**summary, "modelName": scenes[0][0], "entityCount": scenes[0][1], "modelCount": types.count("ModelComponent"), "environmentLightCount": 1, "origin": args.firmware + " system.img!/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk", "sourceApkSha256": apk_sha256, "revision": "firmware-heidu-1"}
    if not args.no_demo:
        assets = output / "demo-assets/firmware-environment"
        assets.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(output / "extracted" / SELECTED / (SELECTED + ".bundle"), assets / "environment.bundle")
        (assets / "selection.json").write_text(json.dumps(selection, ensure_ascii=False, indent=2) + "\n")
    (output / "inventory.json").write_text(json.dumps(inventory, ensure_ascii=False, indent=2) + "\n")
    print(json.dumps(inventory, ensure_ascii=False))


if __name__ == "__main__":
    main()
