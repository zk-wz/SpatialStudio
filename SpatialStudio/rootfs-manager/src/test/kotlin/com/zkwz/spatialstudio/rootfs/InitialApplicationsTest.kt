package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InitialApplicationsTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val members = mapOf("spatial.db" to "db".toByteArray(), "spatial.db.sig" to "sig".toByteArray(), "example.pkg.tar.xz" to "package".toByteArray())
    private fun manifest(): JSONObject = JSONObject().put("schemaVersion", 1).put("revision", "initial-apps-v1")
        .put("releaseId", "initial-test").put("fingerprint", "A".repeat(40)).put("repositoryKeySha256", hash("key".toByteArray()))
        .put("targets", JSONArray(listOf("example")))
        .put("packages", JSONArray().put(JSONObject().put("name", "example").put("version", "1.0-1")))
        .put("apps", JSONArray().put(JSONObject().put("desktopId", "example.desktop").put("packageName", "example")))
        .put("files", JSONArray(members.map { (name, bytes) -> JSONObject().put("filename", name).put("size", bytes.size).put("sha256", hash(bytes)) }))
    private fun apps(body: JSONObject = manifest(), data: Map<String, ByteArray> = members) = InitialApplications(body.toString().toByteArray()) {
        if (it == "repository.asc") "key".byteInputStream() else checkNotNull(data[it.removePrefix("repo/")]).inputStream()
    }

    @Test fun `each installed target requires its desktop before upgrade protection completes`() {
        val root = temporary.newFolder()
        val apps = apps()
        assertThrows(IllegalArgumentException::class.java) { apps.verifyTarget(root, "example>=1.0-1") }
        val desktop = File(root, "usr/share/applications/example.desktop")
        desktop.parentFile.mkdirs()
        desktop.writeText("desktop")
        apps.verifyTarget(root, "example>=1.0-1")
        assertFalse(apps.isComplete(root))
        assertThrows(IllegalArgumentException::class.java) { apps.verifyTarget(root, "other>=1.0-1") }
    }

    @Test fun `staging reuses size matched cache repairs truncation and keeps package management separate`() {
        val root = temporary.newFolder(); val apps = apps()
        apps.stage(root)
        assertEquals("db", File(root, "var/lib/pacman/sync/spatial.db").readText())
        assertEquals("sig", File(root, "var/lib/pacman/sync/spatial.db.sig").readText())
        val payload = File(root, apps.guestRepository.removePrefix("/") + "/example.pkg.tar.xz")
        payload.writeText("corrupt")
        apps.stage(root)
        assertEquals("corrupt", payload.readText())
        payload.writeText("short")
        apps.stage(root)
        assertEquals("package", payload.readText())
        assertFalse(File(root, "var/lib/pacman/local").exists())
        assertFalse(apps.isComplete(root))
        assertThrows(IllegalArgumentException::class.java) { apps.complete(root) }
        File(root, "usr/share/applications/example.desktop").apply { parentFile.mkdirs(); writeText("desktop") }
        apps.complete(root)
        assertTrue(apps.isComplete(root))
        File(root, "usr/share/applications/example.desktop").delete()
        assertTrue(apps.isComplete(root)) // user uninstall is not an installation failure
        assertTrue(apps.targetsToPrepare(root).isEmpty())
        assertEquals(listOf("example>=1.0-1"), apps.targets)
    }

    @Test fun `truncated or extended payload never publishes or marks completion`() {
        for (bytes in listOf("packag".toByteArray(), "package-extra".toByteArray())) {
            val root = temporary.newFolder(); val apps = apps(data = members + ("example.pkg.tar.xz" to bytes))
            assertThrows(IllegalArgumentException::class.java) { apps.stage(root) }
            assertFalse(apps.isComplete(root))
            assertFalse(File(root, apps.guestRepository.removePrefix("/") + "/example.pkg.tar.xz").exists())
        }
    }

    @Test fun `adding a new default does not reinstall a previously removed application`() {
        val root = temporary.newFolder()
        val first = apps()
        val entry = File(root, "usr/share/applications/example.desktop").apply { parentFile.mkdirs(); writeText("entry") }
        first.complete(root)
        entry.delete()
        val next = manifest()
        next.getJSONArray("apps").put(JSONObject().put("desktopId", "second.desktop").put("packageName", "second"))
        next.getJSONArray("packages").put(JSONObject().put("name", "second").put("version", "2-1"))
        next.getJSONArray("targets").put("second")
        val upgraded = apps(next)
        assertFalse(upgraded.isComplete(root))
        assertEquals(listOf("second>=2-1"), upgraded.targetsToPrepare(root))
        File(root, "usr/share/applications/second.desktop").writeText("second")
        upgraded.complete(root)
        assertTrue(upgraded.isComplete(root))
        assertFalse(entry.exists())
    }

    @Test fun `redirected repository cannot write outside rootfs`() {
        val root = temporary.newFolder(); val other = temporary.newFolder()
        File(root, "usr/local/share/spatialdesktop/appcenter").mkdirs()
        Files.createSymbolicLink(File(root, "usr/local/share/spatialdesktop/appcenter/repos").toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { apps().stage(root) }
        assertTrue(other.listFiles()!!.isEmpty())
    }

    @Test fun `invalid targets paths duplicate files and key are rejected`() {
        for (name in listOf("../outside", "/tmp/outside", "file/name")) {
            val body = manifest(); body.getJSONArray("files").getJSONObject(0).put("filename", name)
            assertThrows(IllegalArgumentException::class.java) { apps(body) }
        }
        val duplicate = manifest(); duplicate.getJSONArray("files").put(duplicate.getJSONArray("files").getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { apps(duplicate) }
        val target = manifest().put("targets", JSONArray(listOf("other")))
        assertThrows(IllegalStateException::class.java) { apps(target) }
        val wrongKey = manifest().put("repositoryKeySha256", "0".repeat(64))
        apps(wrongKey) // Legacy key/hash fields are ignored.
    }
}
