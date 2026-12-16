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
    @Test fun confirmedRedownloadRemovesOnlyTheFailedBundleAndFetchesItAgain() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo = server.repo()
            assertTrue(repo.prepare(dir, mousepad.appId))
            val bundles = File(dir, "usr/local/share/spatialdesktop/appcenter/bundles/test-1")
            val damaged = File(bundles, bundleName)
            damaged.writeBytes(ByteArray(damaged.length().toInt()))
            val unrelated = File(bundles, "other.tar.gz").apply { writeText("preserved") }
            val home = File(dir, "home/user-data").apply { parentFile.mkdirs(); writeText("user data") }
            assertThrows(ProjectRepositoryArchiveException::class.java) { repo.prepare(dir, mousepad.appId) }
            assertThrows(IllegalStateException::class.java) { repo.discardFailedDownload(dir, "another-app") }
            assertTrue(damaged.exists())
            repo.discardFailedDownload(dir, mousepad.appId)
            assertFalse(damaged.exists())
            assertEquals("preserved", unrelated.readText())
            assertEquals("user data", home.readText())
            assertTrue(repo.prepare(dir, mousepad.appId))
            assertEquals(2, server.downloads.size)
            assertArrayEquals(server.payloads.getValue(bundleName), damaged.readBytes())
        }
    }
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
    private val bundleName = "mousepad-${mousepad.version}-test-aarch64.tar.gz"
    private fun manifest(profile: CandidateProfile = mousepad): JSONObject {
        val packages = JSONArray().put(packageRow(profile.packageName, profile.version))
            .put(packageRow(CandidateProfiles.entryPolicyPackage,CandidateProfiles.entryPolicyVersion,"any"))
        val files = JSONArray().put(file("spatial.db")).put(file("spatial.db.sig"))
        for(i in 0 until packages.length()) {
            val name=packages.getJSONObject(i).getString("filename");files.put(file(name)).put(file(name+".sig"))
        }
        for(i in 0 until files.length()) files.getJSONObject(i).remove("url")
        return JSONObject().put("schemaVersion",2).put("packageName",profile.packageName).put("version",profile.version)
            .put("runtimeId","arch-arm-20260815-overlay-v1").put("architecture","aarch64")
            .put("rootfsVersion","base").put("environmentVersion","overlay")
            .put("repositorySha256",hash(byteArrayOf(42))).put("repositorySignatureSha256",hash(byteArrayOf(42)))
            .put("packages",packages).put("files",files)
    }
    private fun body(): JSONObject = JSONObject().put("schemaVersion",5).put("channel","testing").put("sequence",1)
        .put("generatedAt",System.currentTimeMillis()/1000).put("expiresAt",System.currentTimeMillis()/1000+3600)
        .put("releaseId","test-1").put("runtimeId","arch-arm-20260815-overlay-v1").put("architecture","aarch64")
        .put("minimumApkVersion",1).put("rootfsVersion","base").put("environmentVersion","overlay")
        .put("repositorySha256",hash(byteArrayOf(42))).put("repositorySignatureSha256",hash(byteArrayOf(42)))
        .put("apps",JSONArray().put(application(mousepad)))
        .put("files",JSONArray().put(file(bundleName).put("packageName","mousepad").put("version",mousepad.version)))

    private fun archive(manifest: JSONObject, change: (MutableList<Pair<String, ByteArray>>) -> Unit = {}): ByteArray {
        val entries = mutableListOf("bundle.json" to manifest.toString().toByteArray())
        val rows = manifest.getJSONArray("files")
        for(i in 0 until rows.length()) entries += rows.getJSONObject(i).getString("filename") to byteArrayOf(42)
        change(entries)
        val result = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(result).use { gzip ->
            for ((name, bytes) in entries) {
                val h = ByteArray(512)
                fun text(at: Int, value: String) { value.toByteArray().copyInto(h, at) }
                text(0,name);text(100,"0000644\u0000");text(108,"0000000\u0000");text(116,"0000000\u0000")
                text(124,bytes.size.toString(8).padStart(11,'0')+"\u0000");text(136,"00000000000\u0000")
                for(i in 148..155) h[i]=32
                h[156]='0'.code.toByte();text(257,"ustar\u0000");text(263,"00")
                val checksum=h.sumOf { it.toInt() and 255 }
                text(148,checksum.toString(8).padStart(6,'0')+"\u0000 ")
                gzip.write(h);gzip.write(bytes);gzip.write(ByteArray((512-bytes.size%512)%512))
            }
            gzip.write(ByteArray(1024))
        }
        return result.toByteArray()
    }
    private fun repository(port: Int, packages: List<String>, catalog: () -> ByteArray): ProjectRepository = ProjectRepository(
        JSONObject().put("baseUrl","http://127.0.0.1:$port").put("releaseId","test-1")
            .put("debugPackages",JSONArray(packages)).toString().toByteArray(), catalog)
    private fun withDirectory(block: (File)->Unit) {
        val dir=java.nio.file.Files.createTempDirectory("project-direct-files").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }
    private fun plan(vararg pairs: Pair<String,String>)=PkgPlan("tx",1,"hash",
        pairs.map { (name, version)->PkgInfo(name,version,"",false) },emptyList(),emptyList(),0,0)

    @Test fun gpuPreparationDoesNotReplaceTheFailedInstallDownload() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo = ProjectRepository(null, { server.current })
            val imv = CandidateProfiles.all.single { it.packageName == "imv" }
            val failed = server.addApplication(imv)
            assertTrue(repo.prepare(dir, mousepad.appId))
            val bundles = File(dir, "usr/local/share/spatialdesktop/appcenter/bundles/test-1")
            val corrupt = File(bundles, failed).apply { writeBytes(ByteArray(server.payloads.getValue(failed).size)) }
            assertThrows(ProjectRepositoryHashMismatchException::class.java) { repo.prepare(dir, imv.appId) }
            assertEquals("/usr/local/share/spatialdesktop/appcenter/repos/test-1/repo", repo.prepareGpu(dir))
            repo.discardFailedDownload(dir, imv.appId)
            assertFalse(corrupt.exists())
            assertTrue(File(bundles, bundleName).isFile)
            assertTrue(repo.prepare(dir, imv.appId))
            assertEquals(listOf(bundleName, failed), server.downloads)
        }
    }

    @Test fun gpuPreparationDoesNotReplaceThePreparedInstallPlan() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo = ProjectRepository(null, { server.current })
            assertTrue(repo.prepare(dir, mousepad.appId))
            server.json.put("releaseId", "test-2")
            server.json.getJSONArray("apps").remove(0)
            server.json.getJSONArray("files").remove(0)
            server.addApplication(CandidateProfiles.all.single { it.packageName == "imv" })
            assertEquals("/usr/local/share/spatialdesktop/appcenter/repos/test-2/repo", repo.prepareGpu(dir))
            repo.validatePreparedPlan(dir, plan("mousepad" to mousepad.version))
            assertEquals("test-1", repo.releaseId)
        }
    }

    @Test fun publishedDirectoryUsesDirectLinkWithoutMetadataRequests() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo = ProjectRepository(null, { server.json.toString().toByteArray() })
            assertTrue(repo.prepare(dir, mousepad.appId))
            assertEquals(emptyList<Pair<String, String>>(), server.installRequests)
            assertEquals(1, server.downloads.size)
            assertEquals("test-1", repo.releaseId)
        }
    }

    @Test fun onlyMarkedPackageUsesLocalInstallResponse() = withDirectory { dir ->
        Fixture(dir).use { server ->
            val imv=CandidateProfiles.all.single { it.packageName == "imv" }
            server.addApplication(imv)
            val config=JSONObject().put("baseUrl","http://127.0.0.1:${server.metadata.localPort}")
                .put("releaseId","test-1").put("debugPackages",JSONArray().put(imv.packageName))
            val repo=ProjectRepository(config.toString().toByteArray(), { server.json.toString().toByteArray() })
            assertTrue(repo.prepare(dir, mousepad.appId))
            assertTrue(server.installRequests.isEmpty())
            assertTrue(repo.prepare(dir, imv.appId))
            assertEquals(listOf(imv.appId to imv.version),server.installRequests)
        }
    }

    @Test fun unavailableServerReportsConnectionFailure()=withDirectory { dir ->
        val port=ServerSocket(0).use { it.localPort }
        val repo=repository(port,listOf(mousepad.packageName)) { body().toString().toByteArray() }
        assertTrue(repo.refresh())
        assertThrows(ProjectRepositoryConnectionException::class.java) { repo.prepare(dir,mousepad.appId) }
    }

    @Test fun oldEnvironmentAndExpiredCatalogDoNotBlockDownloadsButPathsStayBounded()=withDirectory { dir ->
        val repo=repository(9,emptyList()) { body().toString().toByteArray() }
        val value=body().put("environmentVersion","older-than-apk").put("rootfsVersion","other-base")
            .put("runtimeId","legacy-runtime").put("expiresAt",1).put("sequence",0)
            .put("schemaVersion",99).put("minimumApkVersion",999).put("channel","other")
            .put("argv",JSONArray().put("ignored"))
        repo.parseCatalog(value.toString().toByteArray())
        for(url in listOf("http://host/x","file:///x","https://user:pass@host/x","https://host/x#bad","http://127.0.0.1:9/x")) {
            assertThrows(Exception::class.java) { repo.parseCatalog(body().apply {
                getJSONArray("files").getJSONObject(0).put("url",url)
            }.toString().toByteArray()) }
        }
        assertThrows(Exception::class.java) { repo.parseCatalog(body().apply {
            getJSONArray("files").getJSONObject(0).put("filename","../evil")
        }.toString().toByteArray()) }
    }

    @Test fun serverVersionAndExtraMetadataDoNotGateLocalLaunchPolicy()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val app=server.json.getJSONArray("apps").getJSONObject(0)
            app.put("version","99-1").put("desktopId","other.desktop").put("launchProfileId","remote")
                .put("argv",JSONArray().put("ignored")).put("name","remote-content")
            server.update()
            val repo=server.repo()
            assertTrue(repo.prepare(dir,mousepad.appId))
            assertEquals(mousepad.version,repo.applications.single().version)
            assertEquals(mousepad.desktopId,repo.applications.single().desktopId)
            assertEquals(mousepad.launchProfileId,repo.applications.single().launchProfileId)
            assertEquals(mousepad.name,repo.applications.single().name)
            assertEquals(listOf(mousepad.appId to "99-1"),server.installRequests)
        }
    }

    @Test fun missingPackageCanBePublishedWhileBothServicesRemainRunning()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val saved=server.payloads.remove(bundleName)!!
            assertThrows(ProjectRepositoryApplicationMissingException::class.java) { server.repo().prepare(dir,mousepad.appId) }
            server.payloads[bundleName]=saved
            assertTrue(server.repo().prepare(dir,mousepad.appId))
        }
    }

    @Test fun absentOrMismatchedOtherApplicationDoesNotBlockMatchingTarget()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val imv=CandidateProfiles.all.single { it.packageName == "imv" }
            server.addApplication(imv)
            server.json.getJSONArray("apps").getJSONObject(1).put("version","99-1")
            server.json.getJSONArray("files").getJSONObject(1).put("version","99-1")
            server.update()
            val repo=server.repo()
            assertTrue(repo.prepare(dir,mousepad.appId))
            assertTrue(repo.prepare(dir,imv.appId))
        }
    }

    @Test fun missingReleaseIsDifferentFromAnUnreachableService()=withDirectory { dir ->
        Fixture(dir).use { server ->
            server.metadataStatus="404 Not Found"
            val repo=server.repo()
            assertThrows(ProjectRepositoryApplicationMissingException::class.java) { repo.prepare(dir,mousepad.appId) }
            server.metadataStatus="503 Service Unavailable"
            assertThrows(ProjectRepositoryConnectionException::class.java) { repo.prepare(dir,mousepad.appId) }
        }
    }

    @Test fun signedEmptySourceReportsMissingTarget()=withDirectory { dir ->
        Fixture(dir).use { server ->
            server.json.put("apps",JSONArray()).put("files",JSONArray());server.update()
            val repo=server.repo()
            assertTrue(repo.refresh())
            assertTrue(repo.applications.isEmpty())
            assertThrows(ProjectRepositoryApplicationMissingException::class.java) { repo.prepare(dir,mousepad.appId) }
        }
    }

    @Test fun applicationRequestDownloadsOneBundleThenPlansEntirelyLocally()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();assertTrue(repo.prepare(dir,mousepad.appId))
            assertEquals(listOf(mousepad.appId to mousepad.version),server.installRequests)
            assertEquals(listOf(bundleName),server.downloads)
            repo.validatePreparedPlan(dir,plan("mousepad" to mousepad.version,CandidateProfiles.entryPolicyPackage to CandidateProfiles.entryPolicyVersion))
            assertEquals(listOf(bundleName),server.downloads)
            assertEquals(0,server.metadataPayloadRequests)
            assertThrows(Exception::class.java){repo.validatePreparedPlan(dir,plan("mousepad" to "wrong-version"))}
            assertThrows(Exception::class.java){repo.validatePreparedPlan(dir,plan("unrelated" to "1-1"))}
        }
    }

    @Test fun legacyIdentityVersionAndCatalogHashDoNotOverrideTheDownloadLink()=withDirectory { dir ->
        Fixture(dir).use { server ->
            server.installMutation={it.put("appId","legacy").put("version","legacy")
                .put("releaseId","legacy").put("schemaVersion",99)
                .put("catalogSha256","ignored")}
            val repo=server.repo()
            assertTrue(repo.prepare(dir,mousepad.appId))
            assertEquals(listOf(bundleName),server.downloads)
            assertArrayEquals(byteArrayOf(42),File(dir,repo.guestRepository.removePrefix("/")+"/spatial.db").readBytes())
        }
    }

    @Test fun fullUpgradeFetchesOtherApplicationAndRepairsTruncatedBundleBeforeCommit()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val imv=CandidateProfiles.all.single { it.packageName == "imv" }; val name=server.addApplication(imv)
            val repo=server.repo();val both=plan("mousepad" to mousepad.version,"imv" to imv.version)
            repo.prepare(dir,mousepad.appId)
            repo.validatePreparedPlan(dir,both)
            assertEquals(listOf(bundleName,name),server.downloads)
            assertTrue(server.installRequests.contains(imv.appId to imv.version))
            repo.prepare(dir,imv.appId)
            repo.validatePreparedPlan(dir,both)
            assertEquals(listOf(bundleName,name),server.downloads)
            val cache=File(dir,"usr/local/share/spatialdesktop/appcenter/bundles/test-1/$bundleName")
            cache.writeText("damaged")
            server.installMutation={it.put("sha256","0".repeat(64))}
            assertThrows(ProjectRepositoryHashMismatchException::class.java) { repo.validatePreparedPlan(dir,both) }
            assertEquals("damaged",cache.readText())
            server.installMutation={}
            repo.validatePreparedPlan(dir,both)
            assertEquals(listOf(bundleName,name,bundleName),server.downloads)
            assertThrows(Exception::class.java){repo.validatePreparedPlan(dir,plan("mousepad" to "wrong-version","imv" to imv.version))}
            assertThrows(Exception::class.java){repo.validatePreparedPlan(dir,both,cancelled={true})}
            server.json.put("sequence",2);server.update();assertTrue(repo.refresh())
            assertThrows(Exception::class.java){repo.validatePreparedPlan(dir,both)}
            assertEquals(listOf(bundleName,name,bundleName),server.downloads)
        }
    }

    @Test fun bundleCacheRepairRangeResumeAndRollback()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo();val planned=plan("mousepad" to mousepad.version)
            repo.prepare(dir,mousepad.appId);repo.validatePreparedPlan(dir,planned)
            val count=server.downloads.size
            repo.prepare(dir,mousepad.appId);repo.validatePreparedPlan(dir,planned);assertEquals(count,server.downloads.size)
            val cache=File(dir,repo.guestRepository.removePrefix("/"));File(cache,"spatial.db").writeText("damaged")
            repo.prepare(dir,mousepad.appId);assertEquals(count,server.downloads.size)
            assertArrayEquals(byteArrayOf(42),File(cache,"spatial.db").readBytes())
            val bundles=File(dir,"usr/local/share/spatialdesktop/appcenter/bundles/test-1")
            File(bundles,bundleName).delete();File(bundles,bundleName+".part").writeBytes(server.payloads.getValue(bundleName).copyOfRange(0,40))
            repo.prepare(dir,mousepad.appId);assertEquals(40,server.resumeOffset)
            server.json.put("sequence",2);server.update();assertTrue(repo.refresh())
            server.json.put("sequence",1);server.update();assertTrue(repo.refresh())
        }
    }

    @Test fun downloadHashIsRequiredBeforeRequestingPayloadAndDoesNotGateOtherApps()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val imv=CandidateProfiles.all.single { it.packageName == "imv" }
            server.addApplication(imv)
            server.json.getJSONArray("files").getJSONObject(1).remove("sha256")
            server.update()
            val repo=server.repo()
            assertTrue(repo.prepare(dir,mousepad.appId))
            val count=server.downloads.size
            server.installMutation={ it.remove("sha256") }
            assertThrows(ProjectRepositoryDownloadInfoException::class.java) { repo.prepare(dir,mousepad.appId) }
            assertEquals(count,server.downloads.size)
        }
    }

    @Test fun mismatchedDownloadNeverUnpacksOrPublishesPackageFiles()=withDirectory { dir ->
        Fixture(dir).use { server ->
            server.installMutation={ it.put("sha256","0".repeat(64)) }
            val repo=server.repo()
            val phases=mutableListOf<String>()
            assertThrows(ProjectRepositoryHashMismatchException::class.java) {
                repo.prepare(dir,mousepad.appId,progress={ phase,_,_ -> phases+=phase })
            }
            assertTrue(phases.contains("Verifying"))
            assertFalse(phases.contains("Unpacking"))
            assertFalse(File(dir,repo.guestRepository.removePrefix("/")).exists())
            val bundles=File(dir,"usr/local/share/spatialdesktop/appcenter/bundles/test-1")
            assertFalse(File(bundles,bundleName).exists())
            assertTrue(File(bundles,bundleName+".part").exists())
            // A complete partial is checked again against the fresh service response.
            assertThrows(ProjectRepositoryHashMismatchException::class.java) { repo.prepare(dir,mousepad.appId) }
            assertEquals(1,server.downloads.size)
            server.installMutation={}
            assertTrue(repo.prepare(dir,mousepad.appId))
            assertEquals(1,server.downloads.size)
        }
    }

    @Test fun sameLengthCorruptedCacheCannotOverwriteAlreadyPreparedRepository()=withDirectory { dir ->
        Fixture(dir).use { server ->
            val repo=server.repo()
            assertTrue(repo.prepare(dir,mousepad.appId))
            val database=File(dir,repo.guestRepository.removePrefix("/")+"/spatial.db")
            database.writeText("keep existing repository")
            val archive=File(dir,"usr/local/share/spatialdesktop/appcenter/bundles/test-1/$bundleName")
            archive.writeBytes(ByteArray(archive.length().toInt()))
            assertThrows(ProjectRepositoryHashMismatchException::class.java) { repo.prepare(dir,mousepad.appId) }
            assertEquals("keep existing repository",database.readText())
            assertEquals(1,server.downloads.size)
        }
    }

    @Test fun insecureRedirectChangedBytesCancellationAndUntrustedTlsFailClosed()=withDirectory { dir ->
        Fixture(dir).use { server ->
            server.redirect="http://127.0.0.1:${server.metadata.localPort}/payload"
            assertThrows(Exception::class.java){server.repo().prepare(dir,mousepad.appId)}
            server.redirect=null
            assertThrows(Exception::class.java){server.repo().prepare(dir,mousepad.appId,cancelled = {true})}
            val saved=server.payloads.getValue(bundleName);server.payloads[bundleName]="changed bytes".toByteArray()
            assertThrows(Exception::class.java){server.repo().prepare(dir,mousepad.appId)};server.payloads[bundleName]=saved
            HttpsURLConnection.setDefaultSSLSocketFactory(server.originalTls)
            assertThrows(Exception::class.java){server.repo().prepare(File(dir,"untrusted"),mousepad.appId)}
        }
    }

    @Test fun extractionRejectsTraversalDuplicateMissingCorruptAndLinksBeforePublishing()=withDirectory { dir ->
        val changes: List<(MutableList<Pair<String,ByteArray>>)->Unit> = listOf(
            { it[1]="../escape" to byteArrayOf(42) },
            { it += it[1] },
            { it.removeAt(1) },
            { it += "install.sh" to "unexpected".toByteArray() },
        )
        for ((index, change) in changes.withIndex()) {
            Fixture(File(dir,"fixture$index").apply { mkdirs() }).use { server ->
                val bytes=archive(manifest(),change);server.payloads[bundleName]=bytes
                server.json.getJSONArray("files").getJSONObject(0).put("size",bytes.size).put("sha256",hash(bytes));server.update()
                val root=File(dir,"root$index").apply { mkdirs() }
                assertThrows(Exception::class.java){server.repo().prepare(root,mousepad.appId)}
                assertFalse(File(root,server.repo().guestRepository.removePrefix("/")).exists())
                assertFalse(File(root,"usr/local/share/spatialdesktop/appcenter/bundles/test-1/unpacking").exists())
            }
        }
        val bad=manifest().apply { getJSONArray("packages").getJSONObject(1).put("version","wrong") }
        Fixture(File(dir,"bad-policy").apply { mkdirs() }).use { server ->
            val bytes=archive(bad);server.payloads[bundleName]=bytes
            server.json.getJSONArray("files").getJSONObject(0).put("size",bytes.size).put("sha256",hash(bytes));server.update()
            assertThrows(Exception::class.java){server.repo().prepare(File(dir,"bad-root"),mousepad.appId)}
        }
    }

    @Test fun tarLinksExtensionsChecksumAndGzipCorruptionAreRejected()=withDirectory { dir ->
        val original=archive(manifest())
        val tar=java.util.zip.GZIPInputStream(original.inputStream()).readBytes()
        val bodySize=manifest().toString().toByteArray().size
        val second=512+((bodySize+511)/512)*512
        for ((index,type) in listOf('2','1','x','5').withIndex()) {
            val bad=tar.copyOf();bad[second+156]=type.code.toByte()
            for(i in second+148..second+155)bad[i]=32
            val sum=(second until second+512).sumOf { bad[it].toInt() and 255 }
            (sum.toString(8).padStart(6,'0')+"\u0000 ").toByteArray().copyInto(bad,second+148)
            val out=java.io.ByteArrayOutputStream();java.util.zip.GZIPOutputStream(out).use { it.write(bad) }
            val file=File(dir,"type$index.tar.gz").apply { writeBytes(out.toByteArray()) }
            assertThrows(Exception::class.java){ApplicationBundle.extract(file,File(dir,"stage$index"),{manifest()},{false},Long.MAX_VALUE)}
            assertFalse(File(dir,"stage$index").exists())
        }
        val checksum=tar.copyOf().apply { this[second+148]='7'.code.toByte() }
        val out=java.io.ByteArrayOutputStream();java.util.zip.GZIPOutputStream(out).use { it.write(checksum) }
        val file=File(dir,"checksum.tar.gz").apply { writeBytes(out.toByteArray()) }
        assertThrows(Exception::class.java){ApplicationBundle.extract(file,File(dir,"checksum-stage"),{manifest()},{false},Long.MAX_VALUE)}
        val gzip=original.copyOf().apply { this[size-8]=(this[size-8].toInt() xor 1).toByte() }
        file.writeBytes(gzip)
        assertThrows(Exception::class.java){ApplicationBundle.extract(file,File(dir,"gzip-stage"),{manifest()},{false},Long.MAX_VALUE)}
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
        @Volatile var metadataStatus: String?=null
        var installMutation: (JSONObject)->Unit={}
        private val workers=mutableListOf<Thread>()
        init {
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
            val bytes=archive(manifest());payloads[bundleName]=bytes
            json.getJSONArray("files").getJSONObject(0).put("size",bytes.size).put("sha256",hash(bytes))
                .put("url","https://127.0.0.1:${files.localPort}/files/$bundleName")
            update();serve(metadata,false);serve(files,true)
        }
        fun update(){current=json.toString().toByteArray();signature=signed(current)}
        fun addApplication(profile: CandidateProfile): String {
            val name="${profile.packageName}-${profile.version}-test-aarch64.tar.gz"
            val bytes=archive(manifest(profile));payloads[name]=bytes
            json.getJSONArray("apps").put(application(profile))
            json.getJSONArray("files").put(file(name,bytes).put("packageName",profile.packageName).put("version",profile.version)
                .put("url","https://127.0.0.1:${files.localPort}/files/$name"))
            update();return name
        }
        fun repo(): ProjectRepository {
            val apps=json.getJSONArray("apps")
            val packages=(0 until apps.length()).map { apps.getJSONObject(it).getString("packageName") }.distinct()
            return repository(metadata.localPort, packages) { current }
        }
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
                        !storage && metadataStatus!=null -> response(metadataStatus!!,byteArrayOf())
                        !storage && path.endsWith("/catalog") -> response("200 OK",current)
                        !storage && path.endsWith("/catalog.sig") -> response("200 OK",signature)
                        !storage && path.contains("/applications/") -> {
                            val pieces=path.substringAfter("/applications/").split('/')
                            val id=java.net.URLDecoder.decode(pieces[0],"UTF-8");val version=java.net.URLDecoder.decode(pieces[1],"UTF-8")
                            val app=(0 until json.getJSONArray("apps").length()).map{json.getJSONArray("apps").getJSONObject(it)}
                                .singleOrNull{it.getString("appId")==id && it.getString("version")==version}
                            if(app==null){response("404 Not Found",byteArrayOf());return@use}
                            val row=(0 until json.getJSONArray("files").length()).map{json.getJSONArray("files").getJSONObject(it)}
                                .single{it.getString("packageName")==app.getString("packageName")}
                            val reply=JSONObject(row.toString()).put("schemaVersion",5).put("releaseId","test-1").put("catalogSha256",hash(current)).put("appId",id).put("version",version)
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
