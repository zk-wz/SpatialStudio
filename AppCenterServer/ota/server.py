"""WSGI application for the current SpatialStudio store catalog."""

from base64 import b64encode
from dataclasses import dataclass, field
from hashlib import sha256
from hmac import compare_digest
from http import HTTPStatus
import json
import os
from pathlib import Path
import re
from tempfile import NamedTemporaryFile
from threading import Lock


BASE = "/v1/store/"
PUBLIC_CATALOG = BASE + "catalog.json"
UPLOAD = BASE + "upload"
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
        return cls(json_bytes({"catalogRevision": document["catalogRevision"]}), json_bytes(document))

    @classmethod
    def from_saved(cls, body):
        revision = json.loads(body)["catalogRevision"]
        return cls(json_bytes({"catalogRevision": revision}), body)


class Store:
    def __init__(self, path):
        self.path = path
        self.lock = Lock()
        try:
            self.current = Snapshot.from_saved(path.read_bytes())
        except FileNotFoundError:
            self.current = None

    def publish(self, snapshot):
        with self.lock:
            temporary = NamedTemporaryFile(dir=self.path.parent, prefix=".catalog-", delete=False)
            staged = Path(temporary.name)
            try:
                with temporary:
                    temporary.write(snapshot.catalog)
                    temporary.flush()
                    os.fsync(temporary.fileno())
                staged.replace(self.path)
                self.current = snapshot
            finally:
                staged.unlink(missing_ok=True)


def send(start_response, status, body, headers=()):
    response_headers = [("Cache-Control", "no-store"), *headers]
    if status != HTTPStatus.NOT_MODIFIED:
        response_headers.extend([("Content-Type", JSON_TYPE), ("Content-Length", str(len(body)))])
    start_response(f"{status.value} {status.phrase}", response_headers)
    return [body]


def create_application(state_directory=None, password_file=None):
    directory = Path(state_directory if state_directory is not None else os.environ["STATE_DIRECTORY"])
    credentials = Path(password_file) if password_file is not None else Path(os.environ["CREDENTIALS_DIRECTORY"]) / "upload-password"
    password = credentials.read_bytes().rstrip(b"\r\n")
    if not password:
        raise ValueError("OTA upload password file is empty")
    store = Store(directory / "catalog.json")

    def application(environ, start_response):
        method = environ["REQUEST_METHOD"]
        path = environ["PATH_INFO"]
        if method == "GET" and path == PUBLIC_CATALOG:
            snapshot = store.current
            if snapshot is None:
                return send(start_response, HTTPStatus.NOT_FOUND, json_bytes({"error": "catalog_unpublished"}))
            provided_tags = environ.get("HTTP_IF_NONE_MATCH", "").split(",")
            if any(tag.strip().removeprefix("W/") in ("*", snapshot.etag) for tag in provided_tags):
                return send(start_response, HTTPStatus.NOT_MODIFIED, b"", [("ETag", snapshot.etag)])
            return send(start_response, HTTPStatus.OK, snapshot.catalog,
                        [("ETag", snapshot.etag), ("Content-Digest", snapshot.content_digest)])

        if method == "PUT" and path == UPLOAD:
            if not compare_digest(environ.get("HTTP_X_OTA_PASSWORD", "").encode("latin-1"), password):
                return send(start_response, HTTPStatus.FORBIDDEN, json_bytes({"error": "invalid_upload_password"}))
            try:
                length = int(environ.get("CONTENT_LENGTH", ""))
                if length <= 0:
                    raise ValueError
                body = environ["wsgi.input"].read(length)
                if len(body) != length:
                    raise ValueError
            except (OSError, ValueError):
                return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": "请上传完整的目录文件。"}))
            try:
                snapshot = Snapshot.from_upload(body)
            except CatalogFormatError as error:
                return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": str(error)}))
            except (ValueError, RecursionError):
                return send(start_response, HTTPStatus.BAD_REQUEST, json_bytes({"error": "目录 JSON 不符合发布格式。"}))
            try:
                store.publish(snapshot)
            except OSError:
                return send(start_response, HTTPStatus.INTERNAL_SERVER_ERROR, json_bytes({"error": "目录保存失败。"}))
            return send(start_response, HTTPStatus.OK, snapshot.revision)

        return send(start_response, HTTPStatus.NOT_FOUND, json_bytes({"error": "not_found"}))

    return application
