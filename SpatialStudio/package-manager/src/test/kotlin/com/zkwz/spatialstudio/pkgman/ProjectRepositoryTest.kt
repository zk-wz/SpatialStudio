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
        .put("schemaVersion",2).put("channel","testing").put("sequence",1)
        .put("generatedAt",System.currentTimeMillis()/1000).put("expiresAt",System.currentTimeMillis()/1000+3600)
        .put("releaseId","test-1").put("runtimeId","arch-arm-20260815-overlay-v1").put("architecture","aarch64")
        .put("minimumApkVersion",1).put("rootfsAssetSha256","base").put("overlayAssetSha256","overlay")
        .put("apps",JSONArray().put(JSONObject().put("appId","org.xfce.mousepad").put("desktopId","org.xfce.mousepad.desktop")
            .put("name","Mousepad").put("packageName","mousepad").put("version","0.7.0-1")
            .put("launchProfileId","mousepad-wayland-v1").put("validationStatus","candidate")))
        .put("artifact",JSONObject().put("url","https://127.0.0.1:9/files/test.zip").put("format","zip").put("size",100).put("sha256","a".repeat(64)))
        .put("packages",JSONArray().put(JSONObject().put("name",CandidateProfiles.entryPolicyPackage)
            .put("version",CandidateProfiles.entryPolicyVersion).put("architecture","any")
            .put("filename",CandidateProfiles.entryPolicyFilename)))
        .put("files",JSONArray().put(file("spatial.db")).put(file("spatial.db.sig"))
            .put(file(CandidateProfiles.entryPolicyFilename)).put(file(CandidateProfiles.entryPolicyFilename + ".sig")))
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
        rejected(body().put("schemaVersion",2.5));rejected(body().put("sequence","1"));
        rejected(body().put("channel","stable"));rejected(body().put("architecture","x86_64"))
        rejected(body().put("rootfsAssetSha256","other"));rejected(body().put("expiresAt",1))
        rejected(body().put("argv",JSONArray().put("sh")))
        rejected(body().put("packages",JSONArray()))
        rejected(body().apply { getJSONArray("packages").getJSONObject(0).put("version","2.0-1") })
        rejected(body().apply { getJSONArray("packages").getJSONObject(0).put("architecture","aarch64") })
        rejected(body().apply { getJSONArray("packages").put(getJSONArray("packages").getJSONObject(0)) })
        for (profile in CandidateProfiles.all) {
            assertEquals(listOf(profile.packageName, CandidateProfiles.entryPolicyPackage), CandidateProfiles.installationPackages(profile))
        }
        for (url in listOf("http://127.0.0.1:9/x", "file:///x", "https://user:pass@host/x", "https://host/x#bad")) {
            rejected(body().apply { getJSONObject("artifact").put("url",url) })
        }
        rejected(body().put("files",JSONArray().put(file("../evil")).put(file("spatial.db.sig"))))
        rejected(body().put("files",JSONArray().put(file("spatial.db")).put(file("spatial.db"))))
        val duplicate=good.toString(Charsets.UTF_8).replace("\"schemaVersion\":2","\"schemaVersion\":2,\"schemaVersion\":2").toByteArray()
        org.junit.Assert.assertThrows(Exception::class.java) { repo.verify(duplicate,signed(duplicate)) }
    }
    private fun zip(vararg names: String): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { out ->
            for (name in names) { out.putNextEntry(java.util.zip.ZipEntry(name));out.write(byteArrayOf(42));out.closeEntry() }
        }
        return bytes.toByteArray()
    }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun twoCandidatesRemainLocalAndUnknownContractsFailClosed() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val browser = JSONObject().put("appId", "chromium").put("desktopId", "chromium.desktop")
                .put("name", "Chromium").put("packageName", "chromium").put("version", "153.0.8010.36-1")
                .put("launchProfileId", "chromium-wayland-v1").put("validationStatus", "candidate")
            val repo = server.repo()
            server.json.getJSONArray("apps").put(browser); server.update()
            assertTrue(repo.refresh())
            assertEquals(setOf("org.xfce.mousepad", "chromium"), repo.applications.map { it.appId }.toSet())
            for ((field, value) in listOf("version" to "154.0-1", "launchProfileId" to "remote-v1",
                "desktopId" to "other.desktop", "packageName" to "other", "validationStatus" to "verified")) {
                val old = browser.getString(field)
                browser.put(field, value); server.update()
                assertFalse(repo.refresh()); assertTrue(repo.applications.isEmpty())
                browser.put(field, old)
            }
            browser.put("argv", JSONArray().put("sh")); server.update()
            assertFalse(repo.refresh()); browser.remove("argv")
            server.json.put("apps", JSONArray().put(browser).put(browser)); server.update()
            assertFalse(repo.refresh())
            browser.put("appId", "unknown")
            server.json.put("apps", JSONArray().put(browser)); server.update()
            assertFalse(repo.refresh())
        }
    }

    @Test fun noteCandidatesSharePackagesButNeverBorrowAnotherDesktopOrVersion() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val apps = JSONArray()
            CandidateProfiles.all.forEach { p -> apps.put(JSONObject()
                .put("appId",p.appId).put("desktopId",p.desktopId).put("packageName",p.packageName)
                .put("version",p.version).put("launchProfileId",p.launchProfileId).put("name",p.name)
                .put("validationStatus","candidate")) }
            server.json.put("apps",apps);server.update()
            val repo=server.repo()
            assertTrue(repo.refresh())
            assertEquals(9,repo.applications.size)
            assertEquals(3,repo.applications.count { it.packageName == "libreoffice-fresh" })
            apps.getJSONObject(6).put("desktopId",apps.getJSONObject(7).getString("desktopId"));server.update()
            assertFalse(repo.refresh());assertTrue(repo.applications.isEmpty())
        }
    }

    /** Two actual ports and a generated CA; production TLS verification remains enabled. */
    private inner class Fixture(val dir: File): java.io.Closeable {
        val metadata = ServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1"))
        val originalTls = javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory()
        val files: javax.net.ssl.SSLServerSocket
        @Volatile var payload = zip("spatial.db", "spatial.db.sig", CandidateProfiles.entryPolicyFilename, CandidateProfiles.entryPolicyFilename + ".sig")
        var json = body()
        @Volatile var current = ByteArray(0)
        @Volatile var signature = ByteArray(0)
        @Volatile var downloads = 0
        @Volatile var metadataPayloadRequests = 0
        @Volatile var resumeOffset = -1
        @Volatile var redirect: String? = null
        private val workers = mutableListOf<Thread>()
        init {
            val store = File(dir, "tls.p12")
            val result = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path,
                "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1", "-validity", "1",
                "-keystore", store.path, "-storetype", "PKCS12", "-storepass", "test-fixture").redirectErrorStream(true).start()
            val diagnostic = result.inputStream.readBytes();check(result.waitFor() == 0) { diagnostic.toString(Charsets.UTF_8) }
            val keys = java.security.KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it,"test-fixture".toCharArray()) } }
            val manager = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys,"test-fixture".toCharArray()) }
            val trust = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
            val context = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(manager.keyManagers,trust.trustManagers,null) }
            files = context.serverSocketFactory.createServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1")) as javax.net.ssl.SSLServerSocket
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(context.socketFactory)
            update()
            serve(metadata,false);serve(files,true)
        }
        fun update() {
            json.put("artifact",JSONObject().put("url","https://127.0.0.1:${files.localPort}/files/test.zip")
                .put("format","zip").put("size",payload.size).put("sha256",hash(payload)))
            current=json.toString().toByteArray();signature=signed(current)
        }
        fun repo() = repository(metadata.localPort,dir)
        private fun serve(server: ServerSocket, artifact: Boolean) {
            workers += Thread {
                while(!server.isClosed) {
                    try { server.accept().use { socket ->
                        socket.soTimeout=3000
                        val reader=socket.getInputStream().bufferedReader()
                        val path=reader.readLine()?.split(" ")?.get(1) ?: return@use
                        var range: String? = null
                        while(true) {
                            val line=reader.readLine().orEmpty();if(line.isEmpty())break
                            if(line.startsWith("Range:",ignoreCase=true))range=line.substringAfter(':').trim()
                        }
                        val output=socket.getOutputStream()
                        fun response(code: String, data: ByteArray, headers: String="") {
                            output.write("HTTP/1.1 $code\r\nContent-Length: ${data.size}\r\nConnection: close\r\n$headers\r\n".toByteArray())
                            output.write(data);output.flush()
                        }
                        when {
                            !artifact && path.endsWith("/catalog") -> response("200 OK",current)
                            !artifact && path.endsWith("/catalog.sig") -> response("200 OK",signature)
                            !artifact -> { metadataPayloadRequests++;response("404 Not Found",ByteArray(0)) }
                            redirect != null && path == "/files/test.zip" -> response("302 Found",ByteArray(0),"Location: $redirect\r\n")
                            else -> {
                                downloads++
                                if(range != null) {
                                    resumeOffset=range!!.removePrefix("bytes=").removeSuffix("-").toInt()
                                    response("206 Partial Content",payload.copyOfRange(resumeOffset,payload.size),
                                        "Content-Range: bytes $resumeOffset-${payload.size-1}/${payload.size}\r\n")
                                } else response("200 OK",payload)
                            }
                        }
                    } } catch (_: java.io.IOException) { if(server.isClosed)break }
                }
            }.apply { isDaemon=true;start() }
        }
        override fun close() {
            metadata.close();files.close();workers.forEach { it.join(3000) }
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(originalTls)
        }
    }
    @Test fun directHttpsCacheRepairResumeAndRollback() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();assertTrue(repo.refresh());assertEquals(1,repo.applications.size)
            assertTrue(repo.prepare(dir));assertEquals(1,server.downloads)
            assertTrue(repo.prepare(dir));assertEquals(1,server.downloads)
            val cache=File(dir,repo.guestRepository.removePrefix("/"))
            File(cache,"spatial.db").writeBytes(byteArrayOf(43))
            assertTrue(repo.prepare(dir));assertEquals(1,server.downloads) // verified bundle repairs files offline
            File(cache,"spatial.db").delete();File(cache.parentFile,"snapshot.zip").delete()
            File(cache.parentFile,"snapshot.zip.part").writeBytes(server.payload.copyOfRange(0,40))
            assertTrue(repo.prepare(dir));assertEquals(40,server.resumeOffset);assertEquals(2,server.downloads)
            server.redirect="/cdn/test.zip"
            assertTrue(repo.prepare(File(dir,"redirect")));assertEquals(3,server.downloads)
            server.redirect=null
            assertEquals(0,server.metadataPayloadRequests)
            server.json.put("sequence",2);server.update();assertTrue(repo.refresh())
            server.json.put("sequence",1);server.update();assertFalse(repo.refresh());assertTrue(repo.applications.isEmpty())
            server.json=body().put("sequence",3);server.json.getJSONArray("apps").getJSONObject(0).put("launchProfileId","remote-shell")
            server.update();assertFalse(repo.refresh())
        }
    }
    @Test fun badArchivesTlsAndInsecureRedirectFailClosed() = withDirectory { dir ->
        Fixture(dir).use { server ->
            var sequence = 1
            for(names in listOf(arrayOf("../escape","spatial.db.sig"),arrayOf("spatial.db"),arrayOf("spatial.db","spatial.db.sig","unknown"))) {
                val destination=File(dir,"bad-${names.size}-${names.first().hashCode()}").apply { mkdirs() }
                server.payload=zip(*names);server.json.put("sequence",sequence++);server.update()
                assertThrows(Exception::class.java) { server.repo().prepare(destination) }
                assertFalse(File(destination,"escape").exists())
            }
            server.payload=zip("spatial.db","spatial.db.sig");server.json.put("sequence",sequence++);server.update()
            server.redirect="http://127.0.0.1:${server.metadata.localPort}/payload"
            assertThrows(Exception::class.java) { server.repo().prepare(File(dir,"downgrade")) }
            assertEquals(0,server.metadataPayloadRequests)
            server.redirect=null
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(server.originalTls)
            assertThrows(Exception::class.java) { server.repo().prepare(File(dir,"untrusted")) }
        }
    }
}
