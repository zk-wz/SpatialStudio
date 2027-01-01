"""WSGI application for SpatialStudio store catalogs and Wine manifests by workbench version."""

from base64 import b64encode
from concurrent.futures import ThreadPoolExecutor
import csv
from dataclasses import dataclass, field
from datetime import datetime, timezone
from hashlib import sha256
from hmac import compare_digest
from http import HTTPStatus
import json
import logging
import os
from pathlib import Path
import re
from tempfile import NamedTemporaryFile
from threading import Lock


BASE = "/v1/store/"
PUBLIC_CATALOG = BASE + "catalog.json"
UPLOAD = BASE + "upload"
PUBLIC_WINE = "/v1/wine/manifest.json"
UPLOAD_WINE = "/v1/wine/upload"
JSON_TYPE = "application/json; charset=utf-8"


class CatalogFormatError(ValueError):
    """An upload is missing fields needed by the catalog protocol."""


def json_bytes(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False).encode("utf-8")


def require_digest(record):
    digest = record.get("sha256")
    if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise CatalogFormatError("安装归档及每个分卷须提供对应的 SHA-256。")


@dataclass(frozen=True)
class Snapshot:
    revision: bytes
    catalog: bytes
    catalog_version: str
    etag: str = field(init=False)
    content_digest: str = field(init=False)

    def __post_init__(self):
        digest = sha256(self.catalog).digest()
        object.__setattr__(self, "etag", f'"{digest.hex()}"')
        object.__setattr__(self, "content_digest", f"sha-256=:{b64encode(digest).decode('ascii')}:")

    @classmethod
    def from_upload(cls, body):
        document = json.loads(body.decode("utf-8"))
        if (not isinstance(document, dict) or not isinstance(document.get("releaseId"), str)
                or not isinstance(document.get("apps"), list) or not isinstance(document.get("files"), list)):
            raise CatalogFormatError("目录须包含 releaseId、apps 和 files。")
        for entry in document["apps"]:
            if not isinstance(entry, dict) or any(not isinstance(entry.get(key), str)
                    for key in ("appId", "desktopId", "packageName", "version")):
                raise CatalogFormatError("每个应用入口须包含 appId、desktopId、packageName 和 version。")
        for artifact in document["files"]:
            if not isinstance(artifact, dict):
                raise CatalogFormatError("files 须包含安装归档记录。")
            require_digest(artifact)
            if "parts" in artifact:
                if not isinstance(artifact["parts"], list) or not artifact["parts"]:
                    raise CatalogFormatError("parts 须包含分卷记录。")
                for part in artifact["parts"]:
                    if not isinstance(part, dict):
                        raise CatalogFormatError("parts 须包含分卷记录。")
                    require_digest(part)

        document.pop("catalogRevision", None)
        document.setdefault("schemaVersion", 1)
        document["catalogRevision"] = sha256(json_bytes(document)).hexdigest()
        return cls(json_bytes({"catalogRevision": document["catalogRevision"]}), json_bytes(document),
                   document.get("catalogVersion", ""))

    @classmethod
    def from_saved(cls, body):
        document = json.loads(body)
        return cls(json_bytes({"catalogRevision": document["catalogRevision"]}), body,
                   document.get("catalogVersion", ""))


def version_key(value):
    if len(value) > 64 or not re.fullmatch(r"[0-9]+(?:\.[0-9]+)*(?:-[A-Za-z0-9]+(?:[.-][A-Za-z0-9]+)*)?", value):
        raise ValueError("invalid workbench version")
    if "-" in value:
        return value
    parts = [int(part) for part in value.split(".")]
    while len(parts) > 1 and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def request_version(query):
    if not query:
        return None
    name, _, value = query.partition("=")
    if name != "workbenchVersion":
        raise ValueError("invalid version parameter")
    return version_key(value)


def target_name(key):
    if key is None:
        return "default"
    return key if isinstance(key, str) else ".".join(map(str, key))


class Store:
    def __init__(self, directory):
        self.directory = directory
        self.versions = directory / "versions"
        self.lock = Lock()
        self.snapshots = {}
        try:
            self.snapshots[None] = Snapshot.from_saved((directory / "catalog.json").read_bytes())
        except FileNotFoundError:
            pass
        for path in self.versions.glob("*.json"):
            self.snapshots[version_key(path.stem)] = Snapshot.from_saved(path.read_bytes())

    def select(self, key):
        with self.lock:
            if key not in self.snapshots:
                if isinstance(key, tuple):
                    key = max((v for v in self.snapshots if isinstance(v, tuple) and v <= key), default=None)
                else:
                    key = None
            return key, self.snapshots.get(key)

    def publish(self, key, snapshot):
        with self.lock:
            path = self.directory / "catalog.json"
            if key is not None:
                self.versions.mkdir(exist_ok=True)
                path = self.versions / f"{target_name(key)}.json"
            replace_snapshot(path, snapshot.catalog)
            self.snapshots[key] = snapshot


def replace_snapshot(path, body):
    temporary = NamedTemporaryFile(dir=path.parent, prefix=".ota-", delete=False)
    staged = Path(temporary.name)
    try:
        with temporary:
            temporary.write(body)
            temporary.flush()
            os.fsync(temporary.fileno())
        staged.replace(path)
    finally:
        staged.unlink(missing_ok=True)


def send(start_response, status, body, headers=()):
    response_headers = [("Cache-Control", "no-store"), *headers]
    if status != HTTPStatus.NOT_MODIFIED:
        response_headers.extend([("Content-Type", JSON_TYPE), ("Content-Length", str(len(body)))])
    start_response(f"{status.value} {status.phrase}", response_headers)
    return [body]


def append_access(path, row):
    try:
        with path.open("a", encoding="utf-8", newline="") as output:
            writer = csv.writer(output)
            if output.tell() == 0:
                writer.writerow(("sentAtUtc", "clientIp", "workbenchVersion", "catalogVersion", "httpStatus"))
            writer.writerow(row)
    except (OSError, csv.Error, UnicodeError):
        logging.exception("Could not append OTA catalog access")


def wine_manifest(body):
    document = json.loads(body)
    selection = document["selection"]
    patches = document["patches"]
    target = selection["targetVersion"]
    if selection["capability"] != "wine" or not patches or patches[-1]["metadata"]["version"] != target:
        raise CatalogFormatError("请提供所选 Wine 版本的完整清单。")
    for patch in patches:
        artifact = patch["artifact"]
        require_digest(artifact)
        if not artifact["parts"]:
            raise CatalogFormatError("Wine 归档缺少分卷。")
        for part in artifact["parts"]:
            require_digest(part)
            if not part["urls"]:
                raise CatalogFormatError("Wine 分卷缺少下载地址。")
    return target


def create_application(state_directory=None, password_file=None):
    directory = Path(state_directory if state_directory is not None else os.environ["STATE_DIRECTORY"])
    credentials = Path(password_file) if password_file is not None else Path(os.environ["CREDENTIALS_DIRECTORY"]) / "upload-password"
    password = credentials.read_bytes().rstrip(b"\r\n")
    if not password:
        raise ValueError("OTA upload password file is empty")
    store = Store(directory)
    access_log = ThreadPoolExecutor(max_workers=1, thread_name_prefix="ota-access")

    def application(environ, start_response):
        method = environ["REQUEST_METHOD"]
        path = environ["PATH_INFO"]
        query = environ.get("QUERY_STRING", "")
        version = ""
        snapshot = None

        def respond(status, body, headers=()):
            response = send(start_response, status, body, headers)
            if path == PUBLIC_CATALOG:
                row = (datetime.now(timezone.utc).isoformat(),
                       environ.get("HTTP_X_REAL_IP") or environ.get("REMOTE_ADDR", ""),
                       version, snapshot.catalog_version if snapshot else "", status.value)
                try:
                    access_log.submit(append_access, directory / "deliveries.csv", row)
                except RuntimeError:
                    logging.exception("Could not queue OTA catalog access")
            return response

        wine = path in (PUBLIC_WINE, UPLOAD_WINE)
        uploading = method == "PUT" and path in (UPLOAD, UPLOAD_WINE)
        if uploading:
            if not compare_digest(environ.get("HTTP_X_OTA_PASSWORD", "").encode("latin-1"), password):
                return send(start_response, HTTPStatus.FORBIDDEN, json_bytes({"error": "invalid_upload_password"}))
        elif method != "GET" or path not in (PUBLIC_CATALOG, PUBLIC_WINE):
            return respond(HTTPStatus.NOT_FOUND, json_bytes({"error": "not_found"}))

        try:
            key = request_version(query)
            if wine and key is None:
                raise ValueError("Wine requires an explicit workbench version")
        except ValueError:
            return respond(HTTPStatus.BAD_REQUEST, json_bytes({"error": "invalid_workbench_version"}))

        version = query.partition("=")[2] or "default"
        if wine:
            # The launcher and executor belong to this exact APK variant.
            manifest = directory / "wine" / f"{version}.json"
            wine_headers = [("X-OTA-Wine-Target", version)]
            if not uploading:
                try:
                    return respond(HTTPStatus.OK, manifest.read_bytes(), wine_headers)
                except FileNotFoundError:
                    return respond(HTTPStatus.NOT_FOUND, json_bytes({"error": "wine_unpublished"}), wine_headers)

        if not uploading:
            selected, snapshot = store.select(key)
            if snapshot is None:
                return respond(HTTPStatus.NOT_FOUND, json_bytes({"error": "catalog_unpublished"}))
            headers = [("X-OTA-Catalog-Target", target_name(selected)), ("ETag", snapshot.etag)]
            provided_tags = environ.get("HTTP_IF_NONE_MATCH", "").split(",")
            if any(tag.strip().removeprefix("W/") in ("*", snapshot.etag) for tag in provided_tags):
                return respond(HTTPStatus.NOT_MODIFIED, b"", headers)
            return respond(HTTPStatus.OK, snapshot.catalog,
                           [*headers, ("Content-Digest", snapshot.content_digest)])

        try:
            length = int(environ.get("CONTENT_LENGTH", ""))
            if length <= 0:
                raise ValueError
            body = environ["wsgi.input"].read(length)
            if len(body) != length:
                raise ValueError
        except (OSError, ValueError):
            return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": "请上传完整的目录文件。"}))
        if wine:
            try:
                target = wine_manifest(body)
                manifest.parent.mkdir(exist_ok=True)
                replace_snapshot(manifest, body)
            except (ValueError, KeyError, TypeError, IndexError, AttributeError, RecursionError):
                return respond(HTTPStatus.BAD_REQUEST, json_bytes({"error": "invalid_wine_manifest"}))
            except OSError:
                return respond(HTTPStatus.INTERNAL_SERVER_ERROR, json_bytes({"error": "wine_save_failed"}))
            return respond(HTTPStatus.OK, json_bytes({"targetVersion": target}), wine_headers)
        try:
            snapshot = Snapshot.from_upload(body)
        except CatalogFormatError as error:
            return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": str(error)}))
        except (ValueError, RecursionError):
            return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": "目录 JSON 不符合发布格式。"}))
        try:
            store.publish(key, snapshot)
        except OSError:
            return send(start_response, HTTPStatus.INTERNAL_SERVER_ERROR, json_bytes({"error": "目录保存失败。"}))
        return send(start_response, HTTPStatus.OK, snapshot.revision,
                    [("X-OTA-Catalog-Target", target_name(key))])

    return application
