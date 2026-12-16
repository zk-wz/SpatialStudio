"""Version selection against isolated WSGI state, without production credentials."""

from io import BytesIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from server import PUBLIC_CATALOG, UPLOAD, create_application


class CatalogVersions(unittest.TestCase):
    def setUp(self):
        state = TemporaryDirectory()
        self.addCleanup(state.cleanup)
        self.directory = Path(state.name)
        self.password = self.directory / "fixture"
        self.password.write_bytes(b"test")
        self.app = create_application(self.directory, self.password)

    def request(self, query="", release=None, tag="", password="test"):
        body = json.dumps({"releaseId": release, "apps": [], "files": []}).encode()
        env = {
            "REQUEST_METHOD": "GET" if release is None else "PUT",
            "PATH_INFO": PUBLIC_CATALOG if release is None else UPLOAD,
            "QUERY_STRING": query,
            "HTTP_X_OTA_PASSWORD": password,
            "HTTP_IF_NONE_MATCH": tag,
            "CONTENT_LENGTH": str(len(body)) if release is not None else "0",
            "wsgi.input": BytesIO(body if release is not None else b""),
        }
        response = []
        data = b"".join(self.app(env, lambda status, headers: response.extend([int(status[:3]), dict(headers)])))
        return response[0], response[1], json.loads(data) if data else None

    def publish(self, version, release):
        query = "" if version is None else "workbenchVersion=" + version
        self.assertEqual(self.request(query, release)[0], 200)

    def test_order_and_fallback(self):
        self.publish("1.10", "new")
        self.assertEqual(self.request()[0], 404)
        self.assertEqual(self.request("workbenchVersion=1.9")[0], 404)
        self.publish(None, "base")
        self.publish("1.9", "old")
        self.publish("1.10-environment-demo", "demo")
        for version, release in [("1.8", "base"), ("1.9.8", "old"), ("1.10", "new"), ("2", "new"),
                                 ("1.10-environment-demo", "demo"), ("1.11-environment-demo", "base")]:
            with self.subTest(version=version):
                self.assertEqual(self.request("workbenchVersion=" + version)[2]["releaseId"], release)

    def test_replace_restart_and_conditional_get(self):
        self.publish(None, "base")
        self.publish("1.0", "first")
        query = "workbenchVersion=1.1"
        previous = self.request(query)[1]["ETag"]
        self.publish("1.0.0", "second")
        self.publish(None, "updated-default")
        self.app = create_application(self.directory, self.password)
        status, headers, data = self.request(query, tag=previous)
        self.assertEqual((status, headers["X-OTA-Catalog-Target"], data["releaseId"]), (200, "1", "second"))
        status, unchanged, data = self.request(query, tag=headers["ETag"])
        self.assertEqual((status, unchanged["X-OTA-Catalog-Target"], data), (304, "1", None))
        self.assertEqual(self.request(tag=headers["ETag"])[2]["releaseId"], "updated-default")
        self.publish("1.1", "exact")
        self.assertEqual(self.request(query, tag=headers["ETag"])[2]["releaseId"], "exact")
        self.assertEqual(self.request("workbenchVersion=1")[2]["releaseId"], "second")

    def test_invalid_requests_do_not_read_or_replace_default(self):
        self.publish(None, "base")
        self.assertEqual(self.request("workbenchVersion=", "bad", password="wrong")[0], 403)
        for value in ("", "1..0", "1.0&workbenchVersion=2", "../1", "1-", "1.0-x..y", "1" * 65, "1%002"):
            for release in (None, "bad"):
                with self.subTest(value=value, release=release):
                    self.assertEqual(self.request("workbenchVersion=" + value, release)[0], 400)
        self.assertEqual(self.request("version=1")[0], 400)
        self.assertEqual(self.request()[2]["releaseId"], "base")
