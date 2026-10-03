package com.zkwz.spatialstudio.pkgman

import java.net.ServerSocket
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.nio.file.Files

class ProjectRepositoryTest {
    private val key by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair() }
    private fun body(): JSONObject = JSONObject()
        .put("schemaVersion",1).put("channel","testing").put("sequence",1)
        .put("generatedAt",System.currentTimeMillis()/1000).put("expiresAt",System.currentTimeMillis()/1000+3600)
        .put("releaseId","test-1").put("runtimeId","arch-arm-20260815-overlay-v1").put("architecture","aarch64")
        .put("minimumApkVersion",1).put("rootfsAssetSha256","base").put("overlayAssetSha256","overlay")
        .put("apps",JSONArray().put(JSONObject().put("appId","org.xfce.mousepad").put("desktopId","org.xfce.mousepad.desktop")
            .put("name","Mousepad").put("packageName","mousepad").put("version","0.7.0-1")
            .put("launchProfileId","mousepad-wayland-v1").put("validationStatus","candidate")))
        .put("packages",JSONArray().put(JSONObject()))
        .put("files",JSONArray().put(file("spatial.db")).put(file("spatial.db.sig")))
    private fun file(name: String)=JSONObject().put("filename",name).put("size",1)
        .put("sha256",MessageDigest.getInstance("SHA-256").digest(byteArrayOf(42)).joinToString("") { "%02x".format(it) })
    private fun signed(bytes: ByteArray)=Signature.getInstance("SHA256withRSA").run { initSign(key.private);update(bytes);sign() }
    private fun repository(port: Int, directory: File): ProjectRepository = ProjectRepository(
        JSONObject().put("baseUrl","http://127.0.0.1:$port").put("releaseId","test-1").put("fingerprint","A".repeat(40))
            .put("rootfsAssetSha256","base").put("overlayAssetSha256","overlay").toString().toByteArray(),
        key.public.encoded,byteArrayOf(),File(directory,"water.json"))
    private fun withDirectory(test: (File)->Unit) {
        val root=File("build/project-repository-tests");root.mkdirs()
        val dir=Files.createTempDirectory(root.toPath(),"case-").toFile()
        try { test(dir) } finally { dir.deleteRecursively() }
    }
    @Test fun signatureRuntimeExpiryAndUnsafeFilesFailClosed() = withDirectory { dir ->
        val repo=repository(1,dir)
        val good=body().toString().toByteArray();assertEquals("testing",repo.verify(good,signed(good)).getString("channel"))
        fun rejected(value: JSONObject) {
            val bytes=value.toString().toByteArray()
            org.junit.Assert.assertThrows(Exception::class.java) { repo.verify(bytes,signed(bytes)) }
        }
        org.junit.Assert.assertThrows(Exception::class.java) { repo.verify(good+byteArrayOf(32),signed(good)) }
        rejected(body().put("schemaVersion",1.5));rejected(body().put("sequence","1"));
        rejected(body().put("channel","stable"));rejected(body().put("architecture","x86_64"))
        rejected(body().put("rootfsAssetSha256","other"));rejected(body().put("expiresAt",1))
        rejected(body().put("argv",JSONArray().put("sh")))
        rejected(body().put("files",JSONArray().put(file("../evil")).put(file("spatial.db.sig"))))
        rejected(body().put("files",JSONArray().put(file("spatial.db")).put(file("spatial.db"))))
        val duplicate=good.toString(Charsets.UTF_8).replace("\"schemaVersion\":1","\"schemaVersion\":1,\"schemaVersion\":1").toByteArray()
        org.junit.Assert.assertThrows(Exception::class.java) { repo.verify(duplicate,signed(duplicate)) }
    }
    @Test fun realHttpDownloadCacheRepairAndRollback() = withDirectory { dir ->
        var json=body(); var current=json.toString().toByteArray(); var signature=signed(current)
        var downloads=0
        val server=ServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1"))
        val worker=Thread {
            while(!server.isClosed) {
                try { server.accept().use { socket ->
                    socket.soTimeout=3000
                    val reader=socket.getInputStream().bufferedReader()
                    val path=reader.readLine().split(" ")[1]
                    while(reader.readLine().orEmpty().isNotEmpty()) { }
                    val data=when {
                        path.endsWith("/catalog") -> current
                        path.endsWith("/catalog.sig") -> signature
                        else -> { downloads++;byteArrayOf(42) }
                    }
                    val output=socket.getOutputStream()
                    output.write("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    output.write(data);output.flush()
                } } catch (_: java.io.IOException) { if(server.isClosed) break else throw AssertionError("test server failed") }
            }
        }.apply { isDaemon=true;start() }
        try {
            val repo=repository(server.localPort,dir);assertTrue(repo.refresh());assertEquals(1,repo.applications.size)
            assertTrue(repo.prepare(dir));assertEquals(2,downloads)
            assertTrue(repo.prepare(dir));assertEquals(2,downloads)
            File(dir,repo.guestRepository.removePrefix("/")+"/spatial.db").writeBytes(byteArrayOf(43))
            assertTrue(repo.prepare(dir));assertEquals(3,downloads)
            json=json.put("sequence",2);current=json.toString().toByteArray();signature=signed(current);assertTrue(repo.refresh())
            json=json.put("sequence",1);current=json.toString().toByteArray();signature=signed(current);assertFalse(repo.refresh());assertTrue(repo.applications.isEmpty())
            json=body().put("sequence",3);json.getJSONArray("apps").getJSONObject(0).put("launchProfileId","remote-shell")
            current=json.toString().toByteArray();signature=signed(current);assertFalse(repo.refresh())
        } finally { server.close();worker.join(3000) }
    }
}
