package com.zkwz.spatialstudio.pkgman

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import javax.net.ssl.HttpsURLConnection

class ProjectRepositoryTest {
    private val key by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair() }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun signed(bytes: ByteArray)=Signature.getInstance("SHA256withRSA").run { initSign(key.private);update(bytes);sign() }
    private fun file(name: String, bytes: ByteArray = byteArrayOf(42))=JSONObject().put("filename",name)
        .put("size",bytes.size).put("sha256",hash(bytes)).put("url","https://127.0.0.1:10/files/$name")
    private fun application(profile: CandidateProfile) = JSONObject().put("appId",profile.appId).put("desktopId",profile.desktopId)
        .put("packageName",profile.packageName).put("version",profile.version).put("launchProfileId",profile.launchProfileId)
        .put("validationStatus","candidate")
    private val mousepad get() = CandidateProfiles.all.single { it.packageName == "mousepad" }
    private fun packageRow(name: String, version: String, arch: String = "aarch64")=JSONObject()
        .put("name",name).put("version",version).put("architecture",arch).put("filename","$name-$version-$arch.pkg.tar.xz")
    private fun body(): JSONObject {
        val packages = JSONArray().put(packageRow("mousepad", mousepad.version))
            .put(packageRow(CandidateProfiles.entryPolicyPackage,CandidateProfiles.entryPolicyVersion,"any"))
        val files = JSONArray().put(file("spatial.db")).put(file("spatial.db.sig"))
        for(i in 0 until packages.length()) {
            val name=packages.getJSONObject(i).getString("filename");files.put(file(name)).put(file(name+".sig"))
        }
        return JSONObject().put("schemaVersion",3).put("channel","testing").put("sequence",1)
            .put("generatedAt",System.currentTimeMillis()/1000).put("expiresAt",System.currentTimeMillis()/1000+3600)
            .put("releaseId","test-1").put("runtimeId","arch-arm-20260815-overlay-v1").put("architecture","aarch64")
            .put("minimumApkVersion",1).put("rootfsAssetSha256","base").put("overlayAssetSha256","overlay")
            .put("apps",JSONArray().put(application(mousepad))).put("packages",packages).put("files",files)
    }
    private fun repository(port: Int, directory: File): ProjectRepository = ProjectRepository(
        JSONObject().put("baseUrl","http://127.0.0.1:$port").put("releaseId","test-1")
            .put("fingerprint","A".repeat(40)).put("rootfsAssetSha256","base").put("overlayAssetSha256","overlay")
            .toString().toByteArray(),key.public.encoded,byteArrayOf(),File(directory,"state.json"))
    private fun withDirectory(block: (File)->Unit) {
        val dir=java.nio.file.Files.createTempDirectory("project-direct-files").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }
    private fun plan(vararg pairs: Pair<String,String>)=PkgPlan("tx",1,"hash",
        pairs.map { (name, version)->PkgInfo(name,version,"",false) },emptyList(),emptyList(),0,0)

    @Test fun signatureRuntimeExpiryUnsafePathsAndPolicyFailClosed()=withDirectory { dir ->
        val repo=repository(9,dir);val bytes=body().toString().toByteArray();repo.verify(bytes,signed(bytes))
        assertThrows(Exception::class.java){repo.verify(bytes,signed(bytes+1))}
        fun rejected(value: JSONObject) { val b=value.toString().toByteArray();assertThrows(Exception::class.java){repo.verify(b,signed(b))} }
        for((field,value) in listOf("rootfsAssetSha256" to "wrong","runtimeId" to "unknown","expiresAt" to 1,"sequence" to 0)) {
            rejected(body().put(field,value))
        }
        rejected(body().put("argv",JSONArray().put("sh")))
        for(url in listOf("http://host/x","file:///x","https://user:pass@host/x","https://host/x#bad","http://127.0.0.1:9/x")) {
            rejected(body().apply { getJSONArray("files").getJSONObject(0).put("url",url) })
        }
        rejected(body().apply { getJSONArray("files").getJSONObject(0).put("filename","../evil") })
        rejected(body().apply { getJSONArray("files").put(getJSONArray("files").getJSONObject(0)) })
        rejected(body().apply { getJSONArray("packages").getJSONObject(1).put("version","wrong") })
        val duplicate=bytes.toString(Charsets.UTF_8).replace("\"schemaVersion\":3","\"schemaVersion\":3,\"schemaVersion\":3").toByteArray()
        assertThrows(Exception::class.java){repo.verify(duplicate,signed(duplicate))}
    }

    @Test fun serverCannotChangeClientIdentityVersionDescriptionOrCommands()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();assertTrue(repo.refresh());assertEquals(mousepad.name,repo.applications.single().name)
            for((field,value) in listOf("version" to "99-1","desktopId" to "other.desktop","packageName" to "other",
                "launchProfileId" to "remote","validationStatus" to "verified")) {
                val app=server.json.getJSONArray("apps").getJSONObject(0);val old=app.getString(field)
                app.put(field,value);server.update();assertFalse(repo.refresh());assertTrue(repo.applications.isEmpty());app.put(field,old)
            }
            for(field in listOf("name","description","argv","installCommand")) {
                val app=server.json.getJSONArray("apps").getJSONObject(0);app.put(field,"remote-content");server.update()
                assertFalse(repo.refresh());app.remove(field)
            }
        }
    }

    @Test fun applicationRequestBindsExactVersionAndDownloadsOnlyPlannedPackages()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();assertTrue(repo.prepare(dir,mousepad.appId,mousepad.version))
            assertEquals(listOf(mousepad.appId to mousepad.version),server.installRequests)
            assertEquals(setOf("spatial.db","spatial.db.sig"),server.downloads.toSet())
            repo.preparePackages(dir,plan("mousepad" to mousepad.version,CandidateProfiles.entryPolicyPackage to CandidateProfiles.entryPolicyVersion))
            assertTrue(server.downloads.any { it.startsWith("mousepad-") })
            assertFalse(server.downloads.any { it.startsWith("unrelated-") })
            assertFalse(File(dir,repo.guestRepository.removePrefix("/")).listFiles()!!.any { it.name.endsWith(".zip") })
            assertEquals(0,server.metadataPayloadRequests)
            assertThrows(Exception::class.java){repo.prepare(dir,mousepad.appId,"wrong-version")}
            assertThrows(Exception::class.java){repo.preparePackages(dir,plan("mousepad" to "wrong-version"))}
        }
    }

    @Test fun mismatchedSignedLinkCannotDownloadAnApplication()=withDirectory { dir ->
        Fixture(dir).use { server ->
            for((field,value) in listOf("appId" to "other","version" to "wrong","catalogSha256" to "0".repeat(64),
                "url" to "https://other.example/package","filename" to "unrelated-1-1-aarch64.pkg.tar.xz")) {
                server.installMutation={it.put(field,value)}
                assertThrows(Exception::class.java){server.repo().prepare(dir,mousepad.appId,mousepad.version)}
                assertTrue(server.downloads.isEmpty())
            }
        }
    }

    @Test fun individualFileCacheRepairRangeResumeAndRollback()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();val planned=plan("mousepad" to mousepad.version)
            repo.prepare(dir,mousepad.appId,mousepad.version);repo.preparePackages(dir,planned)
            val count=server.downloads.size
            repo.prepare(dir,mousepad.appId,mousepad.version);repo.preparePackages(dir,planned);assertEquals(count,server.downloads.size)
            val cache=File(dir,repo.guestRepository.removePrefix("/"));File(cache,"spatial.db").writeText("damaged")
            repo.prepare(dir,mousepad.appId,mousepad.version);assertEquals(count+1,server.downloads.size)
            val filename="mousepad-${mousepad.version}-aarch64.pkg.tar.xz"
            File(cache,filename).delete();File(cache,filename+".part").writeBytes(server.payloads.getValue(filename).copyOfRange(0,40))
            repo.preparePackages(dir,planned);assertEquals(40,server.resumeOffset)
            server.json.put("sequence",2);server.update();assertTrue(repo.refresh())
            server.json.put("sequence",1);server.update();assertFalse(repo.refresh())
        }
    }

    @Test fun insecureRedirectChangedBytesCancellationAndUntrustedTlsFailClosed()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();repo.prepare(dir,mousepad.appId,mousepad.version)
            server.redirect="http://127.0.0.1:${server.metadata.localPort}/payload"
            assertThrows(Exception::class.java){repo.preparePackages(dir,plan("mousepad" to mousepad.version))}
            server.redirect=null
            assertThrows(Exception::class.java){repo.preparePackages(dir,plan("mousepad" to mousepad.version)){true}}
            val name="mousepad-${mousepad.version}-aarch64.pkg.tar.xz"
            val saved=server.payloads.getValue(name);server.payloads[name]="changed bytes".toByteArray()
            assertThrows(Exception::class.java){repo.preparePackages(dir,plan("mousepad" to mousepad.version))};server.payloads[name]=saved
            HttpsURLConnection.setDefaultSSLSocketFactory(server.originalTls)
            assertThrows(Exception::class.java){server.repo().prepare(File(dir,"untrusted"),mousepad.appId,mousepad.version)}
        }
    }

    private inner class Fixture(private val dir: File): AutoCloseable {
        val originalTls=HttpsURLConnection.getDefaultSSLSocketFactory()
        val metadata=ServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1"))
        val files: javax.net.ssl.SSLServerSocket
        var json=body()
        val payloads=mutableMapOf<String,ByteArray>()
        val downloads=mutableListOf<String>()
        val installRequests=mutableListOf<Pair<String,String>>()
        @Volatile var current=ByteArray(0)
        @Volatile var signature=ByteArray(0)
        @Volatile var metadataPayloadRequests=0
        @Volatile var resumeOffset=-1
        @Volatile var redirect: String?=null
        var installMutation: (JSONObject)->Unit={}
        private val workers=mutableListOf<Thread>()
        init {
            val extra=packageRow("unrelated","1-1");json.getJSONArray("packages").put(extra)
            json.getJSONArray("files").put(file(extra.getString("filename"))).put(file(extra.getString("filename")+".sig"))
            val store=File(dir,"tls.p12")
            val process=ProcessBuilder(File(System.getProperty("java.home"),"bin/keytool").path,"-genkeypair","-alias","test",
                "-keyalg","RSA","-keysize","2048","-dname","CN=localhost","-ext","SAN=IP:127.0.0.1","-validity","1",
                "-keystore",store.path,"-storetype","PKCS12","-storepass","test-fixture").redirectErrorStream(true).start()
            val diagnostic=process.inputStream.readBytes();check(process.waitFor()==0){diagnostic.toString(Charsets.UTF_8)}
            val keys=java.security.KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it,"test-fixture".toCharArray()) } }
            val manager=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys,"test-fixture".toCharArray()) }
            val trust=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
            val context=javax.net.ssl.SSLContext.getInstance("TLS").apply { init(manager.keyManagers,trust.trustManagers,null) }
            files=context.serverSocketFactory.createServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1")) as javax.net.ssl.SSLServerSocket
            HttpsURLConnection.setDefaultSSLSocketFactory(context.socketFactory)
            for(i in 0 until json.getJSONArray("files").length()) {
                val row=json.getJSONArray("files").getJSONObject(i);val name=row.getString("filename")
                val bytes=(name+" test payload ").repeat(20).toByteArray();payloads[name]=bytes
                row.put("size",bytes.size).put("sha256",hash(bytes)).put("url","https://127.0.0.1:${files.localPort}/files/$name")
            }
            update();serve(metadata,false);serve(files,true)
        }
        fun update(){current=json.toString().toByteArray();signature=signed(current)}
        fun repo()=repository(metadata.localPort,dir)
        private fun serve(server: ServerSocket, storage: Boolean) {
            workers += Thread {
                while(!server.isClosed) try { server.accept().use { socket ->
                    socket.soTimeout=3000;val reader=socket.getInputStream().bufferedReader()
                    val path=reader.readLine()?.split(" ")?.get(1) ?: return@use
                    var range: String?=null
                    while(true){val line=reader.readLine().orEmpty();if(line.isEmpty())break;if(line.startsWith("Range:",true))range=line.substringAfter(':').trim()}
                    val output=socket.getOutputStream()
                    fun response(code: String,data: ByteArray,headers: String="") {
                        output.write("HTTP/1.1 $code\r\nContent-Length: ${data.size}\r\nConnection: close\r\n$headers\r\n".toByteArray());output.write(data);output.flush()
                    }
                    when {
                        !storage && path.endsWith("/catalog") -> response("200 OK",current)
                        !storage && path.endsWith("/catalog.sig") -> response("200 OK",signature)
                        !storage && path.contains("/applications/") -> {
                            val pieces=path.substringAfter("/applications/").split('/')
                            val id=java.net.URLDecoder.decode(pieces[0],"UTF-8");val version=java.net.URLDecoder.decode(pieces[1],"UTF-8")
                            if(id!=mousepad.appId||version!=mousepad.version){response("404 Not Found",byteArrayOf());return@use}
                            val filename="mousepad-${mousepad.version}-aarch64.pkg.tar.xz"
                            val row=(0 until json.getJSONArray("files").length()).map{json.getJSONArray("files").getJSONObject(it)}.single{it.getString("filename")==filename}
                            val reply=JSONObject(row.toString()).put("schemaVersion",3).put("releaseId","test-1").put("catalogSha256",hash(current)).put("appId",id).put("version",version)
                            installMutation(reply);val b=reply.toString().toByteArray()
                            if(path.endsWith(".sig"))response("200 OK",signed(b)) else {installRequests+=id to version;response("200 OK",b)}
                        }
                        !storage -> {metadataPayloadRequests++;response("404 Not Found",byteArrayOf())}
                        redirect!=null -> response("302 Found",byteArrayOf(),"Location: $redirect\r\n")
                        else -> {
                            val name=path.substringAfter("/files/");val payload=payloads[name]
                            if(payload==null){response("404 Not Found",byteArrayOf());return@use}
                            downloads+=name
                            val offset=range?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull()?:0
                            if(offset>0){resumeOffset=offset;response("206 Partial Content",payload.copyOfRange(offset,payload.size),"Content-Range: bytes $offset-${payload.size-1}/${payload.size}\r\n")}
                            else response("200 OK",payload)
                        }
                    }
                } } catch(_:java.io.IOException){}
            }.apply{isDaemon=true;start()}
        }
        override fun close(){metadata.close();files.close();workers.forEach{it.join(4000)};HttpsURLConnection.setDefaultSSLSocketFactory(originalTls)}
    }
}
