package com.zkwz.spatialstudio.pkgman

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.nio.charset.CodingErrorAction

class ProjectRepositoryConnectionException : java.io.IOException()
class ProjectRepositoryApplicationMissingException : java.io.IOException()

/** Signed distribution metadata; launch commands deliberately do not belong to this contract. */
data class ProjectApplication(
    val appId: String, val desktopId: String, val name: String,
    val packageName: String, val version: String, val launchProfileId: String,
) {
    val profile: CandidateProfile get() = CandidateProfiles.all.single { it.appId == appId }
}

class ProjectRepository(
    configBytes: ByteArray,
    private val publicKey: ByteArray,
    val repositoryKey: ByteArray,
    private val stateFile: File,
) {
    private val config = JSONObject(configBytes.toString(Charsets.UTF_8))
    val fingerprint: String = config.getString("fingerprint").also { require(it.matches(Regex("[A-F0-9]{40}"))) }
    private val baseUrl = config.getString("baseUrl").also {
        val uri = URI(it)
        require(uri.userInfo == null && uri.query == null && uri.fragment == null && uri.path.isEmpty())
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1"))
    }
    val releaseId: String = config.getString("releaseId").also { require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}"))) }
    val guestRepository: String get() = "/usr/local/share/spatialdesktop/appcenter/repos/$releaseId/repo"
    @Volatile var applications: List<ProjectApplication> = emptyList(); private set
    @Volatile var error: String? = "应用中心目录等待刷新"; private set
    private var verified: JSONObject? = null
    private var verifiedSha: String? = null
    private var preparedManifest: JSONObject? = null
    private var preparedManifestCatalogSha: String? = null

    /** Caller owns IO dispatch and the rootfs/runtime lease. Failure never exposes external cards. */
    @Synchronized fun refresh(): Boolean {
        return try {
            val body = fetch("/v1/releases/$releaseId/catalog", 1024 * 1024)
            val signature = fetch("/v1/releases/$releaseId/catalog.sig", 1024)
            val parsed = verify(body, signature)
            val apps = parsed.getJSONArray("apps")
            require((0 until apps.length()).map { apps.getJSONObject(it).getString("appId") }.toSet().size == apps.length())
            applications = (0 until apps.length()).mapNotNull { index ->
                val app = apps.getJSONObject(index)
                exact(app, setOf("appId", "desktopId", "packageName", "version", "launchProfileId", "validationStatus"))
                require(app.getString("validationStatus") == "candidate")
                // APK-owned, versioned candidate contracts. The server cannot add launch policy.
                val profile = CandidateProfiles.all.singleOrNull { it.appId == app.getString("appId") }
                val expected = profile?.let { listOf(it.desktopId, it.packageName, it.version, it.launchProfileId) }
                if (profile == null || listOf("desktopId", "packageName", "version", "launchProfileId").map(app::getString) != expected) {
                    com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                        com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,
                        com.zkwz.spatialstudio.diagnostics.Component.RUNTIME_SUPERVISOR,
                        com.zkwz.spatialstudio.diagnostics.Events.PACKAGE_SOURCE_UNAVAILABLE,
                        result = "unavailable", fields = mapOf("stage" to "catalog-compatibility"))
                    return@mapNotNull null
                }
                ProjectApplication(app.getString("appId"), app.getString("desktopId"), profile.name,
                    app.getString("packageName"), app.getString("version"), app.getString("launchProfileId"))
            }
            val hash = sha(body)
            if (stateFile.isFile) {
                require(stateFile.length() <= 4096)
                val old = JSONObject(stateFile.readText())
                require(parsed.getLong("sequence") >= old.getLong("sequence"))
                if (parsed.getLong("sequence") == old.getLong("sequence")) require(hash == old.getString("sha256"))
            }
            stateFile.parentFile?.mkdirs()
            val tmp = File(stateFile.path + ".tmp")
            tmp.writeText(JSONObject().put("sequence",parsed.getLong("sequence")).put("sha256",hash).toString())
            check(tmp.renameTo(stateFile))
            if (verifiedSha != hash) { preparedManifest = null; preparedManifestCatalogSha = null }
            verified = parsed; verifiedSha = hash; error = null; true
        } catch (failure: Exception) {
            applications = emptyList(); verified = null; verifiedSha = null
            preparedManifest = null; preparedManifestCatalogSha = null
            error = when (failure) {
                is ProjectRepositoryApplicationMissingException -> "应用缺失"
                is ProjectRepositoryConnectionException -> "尝试访问应用服务失败"
                else -> "应用中心下载信息校验失败"
            }
            false
        }
    }

    internal fun verify(body: ByteArray, signature: ByteArray): JSONObject {
        require(body.size <= 1024 * 1024 && signature.size == 384)
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey)))
        verifier.update(body); require(verifier.verify(signature))
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(body)).toString()
        PackageJsonBounds.check(text)
        rejectDuplicateKeys(text)
        val value = JSONObject(text)
        exact(value, setOf("schemaVersion","channel","sequence","generatedAt","expiresAt","releaseId","runtimeId","architecture","minimumApkVersion","rootfsVersion","environmentVersion","apps","files","repositorySha256","repositorySignatureSha256"))
        require(integer(value,"schemaVersion") in setOf(5L, 6L) && value.getString("channel") == "testing")
        require(value.getString("releaseId") == releaseId && value.getString("architecture") == "aarch64")
        require(value.getString("runtimeId") == "arch-arm-20260815-overlay-v1" && integer(value,"minimumApkVersion") == 1L)
        require(value.getString("rootfsVersion") == config.getString("rootfsVersion") &&
            value.getString("environmentVersion") == config.getString("environmentVersion"))
        val now = System.currentTimeMillis() / 1000
        require(integer(value,"generatedAt") <= now + 300 && integer(value,"expiresAt") > now)
        require(integer(value,"sequence") > 0)
        val files = value.getJSONArray("files"); require(files.length() in 0..32)
        val names = HashSet<String>(); val packages = HashSet<String>()
        var total = 0L
        for (i in 0 until files.length()) {
            val row = files.getJSONObject(i)
            exact(row, setOf("packageName", "version", "filename", "size", "sha256") +
                if (integer(value, "schemaVersion") == 6L) setOf("parts") else setOf("url"))
            require(packages.add(row.getString("packageName")))
            require(row.getString("packageName").matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")))
            require(row.getString("version").matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")))
            checkFileRow(row, bundle = true)
            require(names.add(row.getString("filename")))
            if (row.has("parts")) com.zkwz.spatialstudio.download.Artifact.parse(row).parts.forEach { part -> part.urls.forEach(::downloadUrl) }
            else downloadUrl(row.getString("url"))
            total += integer(row, "size")
        }
        require(total <= 64L * 1024 * 1024 * 1024)
        for (field in listOf("repositorySha256", "repositorySignatureSha256")) require(value.getString(field).matches(Regex("[a-f0-9]{64}")))
        val apps = value.getJSONArray("apps"); require(apps.length() in 0..32)
        val appPackages = (0 until apps.length()).map { apps.getJSONObject(it).getString("packageName") }.toSet()
        require(appPackages == packages)
        for (i in 0 until apps.length()) {
            val app = apps.getJSONObject(i)
            require((0 until files.length()).map(files::getJSONObject).single { it.getString("packageName") == app.getString("packageName") }
                .getString("version") == app.getString("version"))
        }
        return value
    }

    /** One application payload is downloaded and fully verified before any package planning. */
    @Synchronized fun prepare(root: File, appId: String? = null, version: String? = null,
                              cancelled: () -> Boolean = { false }, progress: (String, Long, Long) -> Unit = { _, _, _ -> }): Boolean {
        preparedManifest = null
        preparedManifestCatalogSha = null
        if (!refresh()) return false
        val catalog = checkNotNull(verified)
        val application = if (appId == null) {
            require(version == null)
            // GPU provisioning can reuse an installed bundle, or the first pinned application.
            applications.firstOrNull { File(bundleCache(root), bundleRow(catalog, it.packageName).getString("filename")).isFile }
                ?: applications.firstOrNull() ?: throw ProjectRepositoryApplicationMissingException()
        } else applications.singleOrNull { it.appId == appId && it.version == version }
            ?: throw ProjectRepositoryApplicationMissingException()
        val row = bundleRow(catalog, application.packageName)
        val response = signedInstallRow(application, row)
        val deadline = System.nanoTime() + 20L * 60 * 1_000_000_000
        val archive = checkedFile(bundleCache(root), row.getString("filename"))
        progress("Downloading", 0, integer(row, "size"))
        download(response, archive, deadline, cancelled) { done, total -> progress("Downloading", done, total) }
        progress("Unpacking", 0, 0)
        preparedManifest = extractBundle(root, archive, catalog, application, cancelled, deadline)
        preparedManifestCatalogSha = verifiedSha
        return true
    }

    private fun signedInstallRow(application: ProjectApplication, row: JSONObject): JSONObject {
        val encodedId = URLEncoder.encode(application.appId, "UTF-8")
        val encodedVersion = URLEncoder.encode(application.version, "UTF-8")
        val path = "/v1/releases/$releaseId/applications/$encodedId/$encodedVersion/install"
        val response = signedObject(fetch(path, 128 * 1024), fetch(path + ".sig", 1024))
        exact(response, setOf("schemaVersion", "releaseId", "catalogSha256", "appId", "packageName", "version", "filename", "size", "sha256") +
            if (row.has("parts")) setOf("parts") else setOf("url"))
        require(integer(response, "schemaVersion") == checkNotNull(verified).getLong("schemaVersion") && response.getString("releaseId") == releaseId &&
            response.getString("catalogSha256") == verifiedSha && response.getString("appId") == application.appId)
        require(listOf("packageName", "version", "filename", "sha256").all { response.getString(it) == row.getString(it) } &&
            integer(response, "size") == integer(row, "size"))
        if (row.has("parts")) require(com.zkwz.spatialstudio.download.Artifact.parse(response) == com.zkwz.spatialstudio.download.Artifact.parse(row))
        else require(response.getString("url") == row.getString("url"))
        return response
    }

    private fun extractBundle(root: File, archive: File, catalog: JSONObject, application: ProjectApplication,
                              cancelled: () -> Boolean, deadline: Long): JSONObject {
        val staging = File(bundleCache(root), "unpacking")
        if (staging.exists()) check(staging.deleteRecursively())
        val manifest = ApplicationBundle.extract(archive, staging, { bytes -> validateManifest(bytes, catalog, application) }, cancelled, deadline)
        try {
            val dir = repositoryDir(root)
            val rows = manifest.getJSONArray("files")
            for (i in 0 until rows.length()) {
                check(!cancelled() && System.nanoTime() < deadline)
                val member = rows.getJSONObject(i)
                val name = member.getString("filename")
                val target = checkedFile(dir, name)
                if (target.isFile && target.length() == integer(member, "size") && sha(target) == member.getString("sha256")) continue
                check(checkedFile(staging, name).renameTo(target))
            }
        } finally { staging.deleteRecursively() }
        return manifest
    }

    /** Before commit, prepare every package selected by a full upgrade using signed application bundles. */
    @Synchronized fun validatePreparedPlan(root: File, plan: PkgPlan, cancelled: () -> Boolean = { false }) {
        val catalog = checkNotNull(verified)
        check(preparedManifestCatalogSha != null && preparedManifestCatalogSha == verifiedSha)
        val packages = HashMap<String, JSONObject>()
        val files = HashMap<String, JSONObject>()
        fun merge(manifest: JSONObject) {
            for (field in listOf("packages", "files")) {
                val rows = manifest.getJSONArray(field)
                val target = if (field == "packages") packages else files
                val keys = if (field == "packages") listOf("name", "version", "architecture", "filename")
                    else listOf("filename", "size", "sha256")
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i); val name = row.getString(keys.first())
                    target[name]?.let { old -> require(keys.all { old.get(it) == row.get(it) }) }
                    target[name] = row
                }
            }
        }
        merge(checkNotNull(preparedManifest))
        val deadline = System.nanoTime() + 20L * 60 * 1_000_000_000
        val dir = repositoryDir(root)
        for (item in (plan.adds + plan.upgrades).distinctBy { it.name }) {
            if (item.name !in packages) {
                // A full sysupgrade can include another installed app. Fetch its signed
                // bundle before committing so the package service never needs network access.
                val application = checkNotNull(applications.firstOrNull {
                    it.packageName == item.name && it.version == item.version
                }) { "plan package missing from application bundles" }
                val row = bundleRow(catalog, application.packageName)
                val archive = checkedFile(bundleCache(root), row.getString("filename"))
                check(!cancelled() && System.nanoTime() < deadline)
                if (!archive.isFile || archive.length() != integer(row, "size") || sha(archive) != row.getString("sha256")) {
                    val response = signedInstallRow(application, row)
                    download(response, archive, deadline, cancelled)
                }
                merge(extractBundle(root, archive, catalog, application, cancelled, deadline))
            }
            val row = checkNotNull(packages[item.name]) { "plan package missing from application bundle" }
            require(item.version == row.getString("version"))
            for (name in listOf(row.getString("filename"), row.getString("filename") + ".sig")) {
                check(!cancelled())
                val member = files.getValue(name); val file = checkedFile(dir, name)
                require(file.isFile && file.length() == integer(member, "size") && sha(file) == member.getString("sha256"))
            }
        }
    }

    private fun checkFileRow(row: JSONObject, bundle: Boolean = false) {
        val name = row.getString("filename")
        require(name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}")) && !name.contains(".."))
        if (bundle) require(name.endsWith(".tar.gz")) else require(name.length <= 100 &&
            (name in setOf("spatial.db", "spatial.db.sig") || name.endsWith(".pkg.tar.xz") || name.endsWith(".pkg.tar.xz.sig") ||
                name.endsWith(".pkg.tar.zst") || name.endsWith(".pkg.tar.zst.sig")))
        require(integer(row, "size") in 1..4L * 1024 * 1024 * 1024 && row.getString("sha256").matches(Regex("[a-f0-9]{64}")))
    }

    private fun validateManifest(bytes: ByteArray, catalog: JSONObject, app: ProjectApplication): JSONObject {
        require(bytes.size <= 1024 * 1024)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        PackageJsonBounds.check(text); rejectDuplicateKeys(text)
        val manifest = JSONObject(text)
        exact(manifest, setOf("schemaVersion", "packageName", "version", "runtimeId", "architecture", "rootfsVersion",
            "environmentVersion", "repositorySha256", "repositorySignatureSha256", "files", "packages"))
        require(integer(manifest, "schemaVersion") == 2L && manifest.getString("packageName") == app.packageName && manifest.getString("version") == app.version)
        for (field in listOf("runtimeId", "architecture", "rootfsVersion", "environmentVersion", "repositorySha256", "repositorySignatureSha256"))
            require(manifest.getString(field) == catalog.getString(field))
        val files = manifest.getJSONArray("files"); require(files.length() in 4..2048)
        val names = HashSet<String>(); val memberRows = HashMap<String, JSONObject>(); var total = 0L
        for (i in 0 until files.length()) {
            val row = files.getJSONObject(i); exact(row, setOf("filename", "size", "sha256")); checkFileRow(row)
            require(names.add(row.getString("filename"))); memberRows[row.getString("filename")] = row
            total += integer(row, "size")
        }
        require(total <= 4L * 1024 * 1024 * 1024 && names.containsAll(listOf("spatial.db", "spatial.db.sig")))
        require(memberRows.getValue("spatial.db").getString("sha256") == catalog.getString("repositorySha256") &&
            memberRows.getValue("spatial.db.sig").getString("sha256") == catalog.getString("repositorySignatureSha256"))
        val rows = manifest.getJSONArray("packages"); require(rows.length() in 1..1023)
        val packageNames = HashSet<String>(); val packageFiles = HashSet<String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i); val name = row.getString("name"); val filename = row.getString("filename")
            require(name.matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")) && packageNames.add(name))
            require(row.getString("architecture") in setOf("aarch64", "any") && row.getString("version").matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")))
            require((filename.endsWith(".pkg.tar.xz") || filename.endsWith(".pkg.tar.zst")) && packageFiles.add(filename))
            require(names.containsAll(listOf(filename, filename + ".sig")))
        }
        require(names == (packageFiles + packageFiles.map { "$it.sig" } + listOf("spatial.db", "spatial.db.sig")).toSet())
        val packages = (0 until rows.length()).map(rows::getJSONObject)
        require(packages.single { it.getString("name") == app.packageName }.getString("version") == app.version)
        val policy = packages.single { it.getString("name") == CandidateProfiles.entryPolicyPackage }
        require(policy.getString("version") == CandidateProfiles.entryPolicyVersion && policy.getString("architecture") == "any" &&
            policy.getString("filename") == CandidateProfiles.entryPolicyFilename)
        return manifest
    }

    private fun bundleRow(catalog: JSONObject, packageName: String): JSONObject = catalog.getJSONArray("files").let { rows ->
        (0 until rows.length()).map(rows::getJSONObject).single { it.getString("packageName") == packageName }
    }
    private fun bundleCache(root: File): File = File(root, "usr/local/share/spatialdesktop/appcenter/bundles/$releaseId").also {
        require(it.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())); checkParents(root, it); check(it.isDirectory || it.mkdirs())
    }

    private fun repositoryDir(root: File): File = File(root, guestRepository.removePrefix("/")).also {
        check(it.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
        checkParents(root, it); check(it.isDirectory || it.mkdirs())
    }
    private fun checkParents(root: File, child: File) {
        var path: File? = child
        while (path != null && path != root) {
            require(!java.nio.file.Files.isSymbolicLink(path.toPath()))
            path = path.parentFile
        }
        require(path == root)
    }
    private fun signedObject(body: ByteArray, signature: ByteArray): JSONObject {
        require(body.size <= 128 * 1024 && signature.size == 384)
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey)))
        verifier.update(body); require(verifier.verify(signature))
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(body)).toString()
        PackageJsonBounds.check(text); rejectDuplicateKeys(text)
        return JSONObject(text)
    }

    private fun checkedFile(dir: File, name: String): File = File(dir, name).also {
        require(it.canonicalFile.parentFile == dir.canonicalFile)
        require(!java.nio.file.Files.isSymbolicLink(it.toPath()))
    }

    private fun downloadUrl(value: String): URI = URI(value).also {
        require(value.length in 1..4096 && it.scheme == "https" && !it.host.isNullOrEmpty() &&
            it.userInfo == null && it.fragment == null)
        val origin = URI(baseUrl)
        require(it.host != origin.host || it.port != origin.port) { "目录服务不得传输安装包" }
    }

    /** Bounded HTTPS redirects, no auth/cookie forwarding and no insecure downgrade. */
    private fun downloadConnection(url: String, offset: Long): HttpURLConnection {
        var uri = downloadUrl(url)
        for (attempt in 0..5) {
            val connection = connection(uri)
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            val code = try { connection.responseCode } catch (_: java.io.IOException) {
                connection.disconnect(); throw ProjectRepositoryConnectionException()
            }
            if (code == 404 || code == 410) { connection.disconnect(); throw ProjectRepositoryApplicationMissingException() }
            if (code >= 400) { connection.disconnect(); throw ProjectRepositoryConnectionException() }
            if (code !in setOf(301,302,303,307,308)) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            require(attempt < 5 && location != null)
            uri = downloadUrl(uri.resolve(location).toString())
        }
        error("redirect budget")
    }

    private fun download(row: JSONObject, target: File, deadline: Long, cancelled: () -> Boolean = { false }, progress: (Long, Long) -> Unit = { _, _ -> }) {
        check(!cancelled() && System.nanoTime() < deadline)
        if (row.has("parts")) {
            val artifact = com.zkwz.spatialstudio.download.Artifact.parse(row)
            artifact.parts.forEach { part -> part.urls.forEach(::downloadUrl) }
            val file = try {
                com.zkwz.spatialstudio.download.ArtifactDownloader(File(target.parentFile, ".volumes"),
                    diagnostics = { diagnostic ->
                        val fields = diagnostic.fields().also { it["consumer"] = "application" }
                        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                            if (diagnostic.result == "error") com.zkwz.spatialstudio.diagnostics.LogLevel.WARN
                            else com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                            com.zkwz.spatialstudio.diagnostics.Component.RUNTIME_SUPERVISOR,
                            com.zkwz.spatialstudio.diagnostics.Events.ARTIFACT_TRANSFER,
                            durationMs = diagnostic.durationMs, result = diagnostic.result, fields = fields)
                    }).obtain(
                artifact, deadline, cancelled, urlPolicy = { downloadUrl(it) }) { value -> progress(value.bytes, value.total) }
            } catch (failure: com.zkwz.spatialstudio.download.ArtifactMissing) {
                throw ProjectRepositoryApplicationMissingException().also { it.initCause(failure) }
            } catch (failure: com.zkwz.spatialstudio.download.ArtifactIntegrityFailure) {
                throw IllegalArgumentException("artifact integrity failure", failure)
            } catch (failure: java.io.IOException) {
                throw ProjectRepositoryConnectionException().also { it.initCause(failure) }
            }
            java.nio.file.Files.copy(file.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            return
        }
        val size = row.getLong("size"); val expected = row.getString("sha256")
        if (target.isFile && target.length() == size && sha(target) == expected) return
        val part = checkedFile(target.parentFile, target.name + ".part")
        if (part.isFile && part.length() == size && sha(part) == expected) { check(part.renameTo(target)); return }
        if (part.exists() && part.length() >= size) check(part.delete())
        val offset = part.length()
        val connection = downloadConnection(row.getString("url"), offset)
        try {
            val code = connection.responseCode
            require(code == 200 || code == 206)
            val append = offset > 0 && code == 206
            if (code == 206) require(connection.getHeaderField("Content-Range") == "bytes $offset-${size-1}/$size")
            var count = if (append) offset else 0L
            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(256*1024)
                    while (true) {
                        check(System.nanoTime() < deadline && !cancelled())
                        val n = try { input.read(buffer) } catch (_: java.io.IOException) { throw ProjectRepositoryConnectionException() }; if (n < 0) break
                        count += n; require(count <= size); output.write(buffer, 0, n); progress(count, size)
                    }
                    output.fd.sync()
                }
            }
            require(count == size && sha(part) == expected)
            check(part.renameTo(target))
        } finally { connection.disconnect() }
    }

    private fun connection(uri: URI): HttpURLConnection = (uri.toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects=false;connectTimeout=15000;readTimeout=30000;useCaches=false
    }
    private fun open(path: String): HttpURLConnection = connection(URI(baseUrl+path))
    private fun fetch(path: String, limit: Int): ByteArray {
        val connection=open(path)
        try {
            val status = connection.responseCode
            if (status == 404 || status == 410) throw ProjectRepositoryApplicationMissingException()
            if (status != 200) throw ProjectRepositoryConnectionException()
            return connection.inputStream.use { input ->
                val result=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while (true) {
                    val n=input.read(buffer);if(n<0)break
                    require(result.size()+n<=limit);result.write(buffer,0,n)
                }
                result.toByteArray()
            }
        } catch (missing: ProjectRepositoryApplicationMissingException) {
            throw missing
        } catch (_: java.io.IOException) {
            throw ProjectRepositoryConnectionException()
        } finally { connection.disconnect() }
    }
    private fun integer(value: JSONObject, key: String): Long {
        val raw=value.get(key);require(raw is Int || raw is Long)
        return (raw as Number).toLong()
    }
    private fun exact(value: JSONObject, keys: Set<String>) { require(value.keys().asSequence().toSet()==keys) }
    private fun hex(bytes: ByteArray)=bytes.joinToString("") { "%02x".format(it) }
    private fun sha(bytes: ByteArray)=hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun sha(file: File): String {
        val hash=MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer=ByteArray(256*1024);while(true){val n=input.read(buffer);if(n<0)break;hash.update(buffer,0,n)} }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
    /** Depth already bounded. Parse quoted keys by JSON rules, including escaped duplicate names. */
    private fun rejectDuplicateKeys(text: String) {
        val stack=java.util.ArrayDeque<MutableSet<String>>();var i=0
        while(i<text.length) {
            when(text[i]) {
                '{' -> stack.push(HashSet())
                '[' -> stack.push(HashSet()) // array contents have no keys of their own
                '}',']' -> stack.pop()
                '"' -> {
                    val start=i++;while(i<text.length){if(text[i]=='\\'){i+=2;continue};if(text[i]=='"')break;i++}
                    var next=i+1;while(next<text.length&&text[next].isWhitespace())next++
                    if(next<text.length&&text[next]==':') {
                        val key=org.json.JSONTokener(text.substring(start,i+1)).nextValue() as String
                        require(stack.peek().add(key))
                    }
                }
            };i++
        }
    }
}
