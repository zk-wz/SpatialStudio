package com.zkwz.spatialstudio.pkgman

import com.zkwz.spatialstudio.download.ArtifactNetwork
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.CodingErrorAction

class ProjectRepositoryConnectionException : java.io.IOException()
class ProjectRepositoryApplicationMissingException : java.io.IOException()
open class ProjectRepositoryArchiveException(cause: Exception) : java.io.IOException("application archive unavailable", cause)
class ProjectRepositoryHashMismatchException : ProjectRepositoryArchiveException(java.io.IOException("application SHA-256 mismatch"))
class ProjectRepositoryDownloadInfoException : java.io.IOException("application SHA-256 missing or invalid")
class ProjectRepositorySpaceException : java.io.IOException("insufficient download space")

/** Download metadata. The active directory owns download names and launch metadata. */
data class ProjectApplication(
    val appId: String, val desktopId: String, val name: String,
    val packageName: String, val version: String, val launchProfileId: String,
)

class ProjectRepository(private val configBytes: ByteArray?, private val publishedCatalog: () -> ByteArray,
                        private val directoryOrigin: String? = null) {
    // Directory publication replaces the entire byte array, never its contents.
    val currentCatalog: ByteArray get() = publishedCatalog()
    private val config = configBytes?.let { JSONObject(it.toString(Charsets.UTF_8)) }
    private val baseUrl = config?.getString("baseUrl")?.also {
        val uri = URI(it)
        require(uri.userInfo == null && uri.query == null && uri.fragment == null && uri.path.isEmpty())
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1"))
    }
    private val localReleaseId = config?.getString("releaseId")?.let(::releaseName)
    val debugPackages = config?.optJSONArray("debugPackages")?.let { rows ->
        (0 until rows.length()).map(rows::getString).toSet()
    }.orEmpty()
    private fun releaseName(value: String) = value.also { require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}"))) }
    var releaseId: String = localReleaseId.orEmpty()
        private set
    private var localCatalog: JSONObject? = null
    private fun isLocal(application: ProjectApplication) = application.packageName in debugPackages
    val guestRepository: String get() = "/usr/local/share/spatialdesktop/appcenter/repos/$releaseId/repo"
    @Volatile var applications: List<ProjectApplication> = emptyList(); private set
    @Volatile var error: String? = "应用中心目录等待刷新"; private set
    private var catalog: JSONObject? = null
    private var preparedManifest: JSONObject? = null
    private data class DownloadAttempt(val appId: String?, val row: JSONObject, val archive: File)
    private var activeApplicationId: String? = null
    private var downloadAttempt: DownloadAttempt? = null

    // prepare and validatePreparedPlan hold the repository monitor throughout IO.
    // Cancellation must be able to reach the current connection without that monitor.
    private class Transfer(val cancelled: () -> Boolean) : ArtifactNetwork {
        @Volatile var connection: HttpURLConnection? = null
        override fun open(url: java.net.URL): HttpURLConnection {
            beforeRead()
            val next = url.openConnection() as HttpURLConnection
            connection = next
            beforeRead()
            return next
        }
        override fun beforeRead() {
            if (cancelled()) throw java.util.concurrent.CancellationException("download cancelled")
        }
        override fun retryInterrupted() = false
    }

    @Volatile private var activeTransfer: Transfer? = null

    private fun <T> withTransfer(cancelled: () -> Boolean, block: (Transfer) -> T): T {
        val transfer = Transfer(cancelled)
        activeTransfer = transfer
        return try {
            transfer.beforeRead()
            block(transfer)
        } finally {
            activeTransfer = null
        }
    }

    /** Called off the UI thread. A late callback cannot disconnect a new, active request. */
    fun interruptCancelledDownload() {
        val transfer = activeTransfer ?: return
        if (transfer.cancelled()) transfer.connection?.disconnect()
    }

    /** Caller owns IO dispatch and the rootfs/runtime lease. Failure never exposes external cards. */
    @Synchronized fun refresh(body: ByteArray? = null): Boolean {
        return try {
            val parsed = parseCatalog(body ?: currentCatalog)
            releaseId = releaseName(parsed.getString("releaseId"))
            localCatalog = null
            val apps = parsed.getJSONArray("apps")
            val direct = (0 until apps.length()).map { index ->
                val app = apps.getJSONObject(index)
                val profile = CandidateProfiles.all.firstOrNull { it.appId == app.getString("appId") &&
                    it.desktopId == app.getString("desktopId") && it.packageName == app.getString("packageName") }
                ProjectApplication(app.getString("appId"), profile?.desktopId ?: app.getString("desktopId"),
                    app.optString("name", app.getString("appId")),
                    app.getString("packageName"), app.getString("version"), profile?.launchProfileId.orEmpty())
            }
            applications = direct.filterNot { it.packageName in debugPackages } +
                    CandidateProfiles.all.filter { it.packageName in debugPackages }.map { profile ->
                        ProjectApplication(profile.appId, profile.desktopId, profile.name, profile.packageName,
                            profile.version, profile.launchProfileId)
                    }
            // The selected directory and release are pinned until the package plan is committed.
            preparedManifest = null
            catalog = parsed; error = null; true
        } catch (failure: Exception) {
            applications = emptyList(); catalog = null
            preparedManifest = null
            error = when (failure) {
                is ProjectRepositoryApplicationMissingException -> "应用缺失"
                is ProjectRepositoryConnectionException -> "尝试访问应用服务失败"
                else -> "应用中心下载信息解析失败"
            }
            false
        }
    }

    internal fun parseCatalog(body: ByteArray): JSONObject {
        require(body.size <= 1024 * 1024)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(body)).toString()
        PackageJsonBounds.check(text)
        rejectDuplicateKeys(text)
        val value = JSONObject(text)
        val files = value.getJSONArray("files")
        val names = HashSet<String>(); val packages = HashSet<String>()
        var total = 0L
        for (i in 0 until files.length()) {
            val row = files.getJSONObject(i)
            require(packages.add(row.getString("packageName")))
            require(row.getString("packageName").matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")))
            checkFileRow(row, bundle = true)
            require(names.add(row.getString("filename")))
            if (row.has("parts")) com.zkwz.spatialstudio.download.Artifact.parse(row, allowExtraFields = true).parts.forEach { part -> part.urls.forEach(::downloadUrl) }
            else downloadUrl(row.getString("url"))
            total += integer(row, "size")
        }
        require(total <= 64L * 1024 * 1024 * 1024)
        value.getJSONArray("apps")
        return value
    }

    /** GPU staging shares the disk cache and monitor, not the install's plan or failed download. */
    @Synchronized fun prepareGpu(root: File): String? {
        val gpu = ProjectRepository(configBytes, publishedCatalog, directoryOrigin)
        return if (gpu.prepare(root, null)) gpu.guestRepository else null
    }

    /** Download the selected application's link before local package planning. */
    @Synchronized fun prepare(root: File, appId: String?, catalogBody: ByteArray? = null,
                              cancelled: () -> Boolean = { false }, progress: (String, Long, Long) -> Unit = { _, _, _ -> }): Boolean = withTransfer(cancelled) { transfer ->
        activeApplicationId = appId
        if (!refresh(catalogBody)) return@withTransfer false
        val catalog = checkNotNull(this.catalog)
        val application = if (appId == null) {
            // GPU provisioning can reuse an installed bundle, or the first pinned application.
            applications.firstOrNull { !isLocal(it) &&
                File(bundleCache(root), bundleRow(catalog, it.packageName).getString("filename")).isFile }
                ?: applications.firstOrNull { !isLocal(it) }
                ?: applications.firstOrNull() ?: throw ProjectRepositoryApplicationMissingException()
        } else applications.firstOrNull { it.appId == appId }
            ?: throw ProjectRepositoryApplicationMissingException()
        if (isLocal(application)) releaseId = checkNotNull(localReleaseId)
        val response = installRow(application, transfer)
        val deadline = System.nanoTime() + 20L * 60 * 1_000_000_000
        val archive = checkedFile(bundleCache(root), response.getString("filename"))
        downloadAttempt = DownloadAttempt(appId, response, archive)
        download(response, archive, deadline, transfer, progress)
        transfer.beforeRead()
        progress("Unpacking", 0, 0)
        preparedManifest = extractBundle(root, archive, cancelled, deadline)
        true
    }

    fun debugDirectory(): ByteArray =
        fetch(Transfer { false }, "/v1/releases/$localReleaseId/directory", 1024 * 1024)

    private fun installRow(application: ProjectApplication, transfer: Transfer): JSONObject {
        val response = if (isLocal(application)) {
            val localRelease = checkNotNull(localReleaseId)
            val local = localCatalog ?: parseCatalog(fetch(transfer, "/v1/releases/$localRelease/catalog", 1024 * 1024)).also { localCatalog = it }
            val apps = local.getJSONArray("apps")
            val localApplication = (0 until apps.length()).map(apps::getJSONObject).firstOrNull {
                it.getString("appId") == application.appId
            } ?: throw ProjectRepositoryApplicationMissingException()
            val encodedId = URLEncoder.encode(application.appId, "UTF-8")
            val encodedVersion = URLEncoder.encode(localApplication.getString("version"), "UTF-8")
            parseObject(fetch(transfer, "/v1/releases/$localRelease/applications/$encodedId/$encodedVersion/install", 128 * 1024))
        } else {
            bundleRow(checkNotNull(catalog), application.packageName)
        }
        checkFileRow(response, bundle = true)
        expectedHash(response)
        response.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) expectedHash(parts.getJSONObject(i))
        }
        return response
    }

    private fun extractBundle(root: File, archive: File,
                              cancelled: () -> Boolean, deadline: Long, publishDatabase: Boolean = true): JSONObject {
        val staging = File(bundleCache(root), "unpacking")
        if (staging.exists()) check(staging.deleteRecursively())
        val manifest = try { ApplicationBundle.extract(archive, staging, ::parseManifest, cancelled, deadline)
        } catch (failure: Exception) {
            if (cancelled()) throw java.util.concurrent.CancellationException("download cancelled")
            if (failure is IllegalArgumentException || failure is IllegalStateException ||
                failure is java.util.zip.ZipException || failure is java.io.EOFException)
                throw ProjectRepositoryArchiveException(failure)
            throw failure
        }
        try {
            val dir = repositoryDir(root)
            val rows = manifest.getJSONArray("files")
            for (i in 0 until rows.length()) {
                check(!cancelled() && System.nanoTime() < deadline)
                val member = rows.getJSONObject(i)
                val name = member.getString("filename")
                if (!publishDatabase && name in setOf("spatial.db", "spatial.db.sig")) continue
                val target = checkedFile(dir, name)
                check(checkedFile(staging, name).renameTo(target))
            }
        } finally { staging.deleteRecursively() }
        return manifest
    }

    /** Prepare the local files actually required by the package manager's plan. */
    @Synchronized fun validatePreparedPlan(root: File, plan: PkgPlan, cancelled: () -> Boolean = { false }) = withTransfer(cancelled) { transfer ->
        checkNotNull(this.catalog)
        val packages = HashMap<String, JSONObject>()
        val files = HashMap<String, JSONObject>()
        fun merge(manifest: JSONObject, includeDatabase: Boolean = true) {
            for (field in listOf("packages", "files")) {
                val rows = manifest.getJSONArray(field)
                val target = if (field == "packages") packages else files
                val keys = if (field == "packages") listOf("name", "version", "architecture", "filename")
                    else listOf("filename", "size")
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i); val name = row.getString(keys.first())
                    if (!includeDatabase && field == "files" && name in setOf("spatial.db", "spatial.db.sig")) continue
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
                // A full sysupgrade can include another installed app. Fetch its
                // bundle before committing so the package service never needs network access.
                val application = checkNotNull(applications.firstOrNull {
                    it.packageName == item.name
                }) { "plan package missing from application bundles" }
                val row = installRow(application, transfer)
                val archive = checkedFile(bundleCache(root), row.getString("filename"))
                downloadAttempt = DownloadAttempt(activeApplicationId, row, archive)
                check(!cancelled() && System.nanoTime() < deadline)
                download(row, archive, deadline, transfer)
                val sourceRelease = if (isLocal(application)) localReleaseId else checkNotNull(catalog).getString("releaseId")
                val sameRepository = sourceRelease == releaseId
                merge(extractBundle(root, archive, cancelled, deadline, publishDatabase = sameRepository),
                    includeDatabase = sameRepository)
            }
            val row = checkNotNull(packages[item.name]) { "plan package missing from application bundle" }
            require(item.version == row.getString("version"))
            for (name in listOf(row.getString("filename"))) {
                check(!cancelled())
                val member = files.getValue(name); val file = checkedFile(dir, name)
                require(file.isFile && file.length() == integer(member, "size"))
            }
        }
    }

    /** Only the failed transaction's last bundle and its private volumes, after user confirmation. */
    @Synchronized fun discardFailedDownload(root: File, appId: String?) {
        val attempt = checkNotNull(downloadAttempt) { "No failed download recorded" }
        check(attempt.appId == appId)
        val archive = checkedFile(bundleCache(root), attempt.row.getString("filename"))
        check(archive == attempt.archive)
        if (attempt.row.has("parts")) com.zkwz.spatialstudio.download.ArtifactDownloader(File(archive.parentFile, ".volumes"))
            .discard(com.zkwz.spatialstudio.download.Artifact.parse(attempt.row, allowExtraFields = true))
        java.nio.file.Files.deleteIfExists(checkedFile(archive.parentFile, archive.name + ".part").toPath())
        java.nio.file.Files.deleteIfExists(archive.toPath())
        preparedManifest = null
    }

    private fun checkFileRow(row: JSONObject, bundle: Boolean = false) {
        val name = row.getString("filename")
        require(name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}")) && !name.contains(".."))
        if (bundle) require(name.endsWith(".tar.gz")) else require(name.length <= 100 &&
            (name in setOf("spatial.db", "spatial.db.sig") || name.endsWith(".pkg.tar.xz") || name.endsWith(".pkg.tar.xz.sig") ||
                name.endsWith(".pkg.tar.zst") || name.endsWith(".pkg.tar.zst.sig")))
        require(integer(row, "size") in 1..16L * 1024 * 1024 * 1024)
    }

    private fun parseManifest(bytes: ByteArray): JSONObject {
        require(bytes.size <= 1024 * 1024)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        PackageJsonBounds.check(text); rejectDuplicateKeys(text)
        val manifest = JSONObject(text)
        val files = manifest.getJSONArray("files"); require(files.length() in 2..2048)
        val names = HashSet<String>(); var total = 0L
        for (i in 0 until files.length()) {
            val row = files.getJSONObject(i); checkFileRow(row)
            require(names.add(row.getString("filename")))
            total += integer(row, "size")
        }
        require(total <= 16L * 1024 * 1024 * 1024 && names.contains("spatial.db"))
        val rows = manifest.getJSONArray("packages"); require(rows.length() in 1..1023)
        val packageNames = HashSet<String>(); val packageFiles = HashSet<String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i); val name = row.getString("name"); val filename = row.getString("filename")
            require(name.matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")) && packageNames.add(name))
            require((filename.endsWith(".pkg.tar.xz") || filename.endsWith(".pkg.tar.zst")) && packageFiles.add(filename))
            require(filename in names)
        }
        require(names.all { it in packageFiles || it.removeSuffix(".sig") in packageFiles || it in setOf("spatial.db", "spatial.db.sig") })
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
    private fun parseObject(body: ByteArray): JSONObject {
        require(body.size <= 128 * 1024)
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
        for (origin in listOfNotNull(baseUrl, directoryOrigin).map(::URI)) {
            require(it.host != origin.host || it.port != origin.port) { "目录服务不得传输安装包" }
        }
    }

    /** Bounded HTTPS redirects, no auth/cookie forwarding and no insecure downgrade. */
    private fun downloadConnection(url: String, offset: Long, transfer: Transfer): HttpURLConnection {
        var uri = downloadUrl(url)
        for (attempt in 0..5) {
            val connection = connection(uri, transfer)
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

    private fun expectedHash(row: JSONObject): String = row.optString("sha256", "").also {
        if (!it.matches(Regex("[a-f0-9]{64}"))) throw ProjectRepositoryDownloadInfoException()
    }

    private fun verifyDownload(file: File, expected: String, deadline: Long, cancelled: () -> Boolean,
                               progress: ((String, Long, Long) -> Unit)?) {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var count = 0L
        progress?.invoke("Verifying", count, file.length())
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                if (cancelled() || Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException("download cancelled")
                check(System.nanoTime() < deadline)
                val n = input.read(buffer); if (n < 0) break
                digest.update(buffer, 0, n); count += n
                progress?.invoke("Verifying", count, file.length())
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) throw ProjectRepositoryHashMismatchException()
    }

    private fun download(row: JSONObject, target: File, deadline: Long, transfer: Transfer,
                         progress: ((String, Long, Long) -> Unit)? = null) {
        val cancelled = transfer.cancelled
        transfer.beforeRead()
        check(System.nanoTime() < deadline)
        val expected = expectedHash(row)
        val size = row.getLong("size")
        if (target.isFile && target.length() == size) {
            verifyDownload(target, expected, deadline, cancelled, progress)
            return
        }
        val part = checkedFile(target.parentFile!!, target.name + ".part")
        if (row.has("parts")) {
            val artifact = com.zkwz.spatialstudio.download.Artifact.parse(row, verifyDigest = true, allowExtraFields = true)
            artifact.parts.forEach { volume -> volume.urls.forEach(::downloadUrl) }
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
                artifact, deadline, cancelled, urlPolicy = { downloadUrl(it) }, network = transfer) { value -> progress?.invoke(value.stage, value.bytes, value.total) }
            } catch (failure: com.zkwz.spatialstudio.download.ArtifactMissing) {
                throw ProjectRepositoryApplicationMissingException().also { it.initCause(failure) }
            } catch (failure: com.zkwz.spatialstudio.download.ArtifactHashMismatch) {
                throw ProjectRepositoryHashMismatchException().also { it.addSuppressed(failure) }
            } catch (failure: com.zkwz.spatialstudio.download.ArtifactIntegrityFailure) {
                throw ProjectRepositoryArchiveException(failure)
            } catch (_: com.zkwz.spatialstudio.download.ArtifactSpaceInsufficient) {
                throw ProjectRepositorySpaceException()
            } catch (failure: java.io.IOException) {
                throw ProjectRepositoryConnectionException().also { it.initCause(failure) }
            }
            transfer.beforeRead()
            file.inputStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        transfer.beforeRead()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            verifyDownload(part, expected, deadline, cancelled, progress)
            check(part.renameTo(target))
            return
        }
        if (part.isFile && part.length() == size) {
            verifyDownload(part, expected, deadline, cancelled, progress)
            check(part.renameTo(target)); return
        }
        if (part.exists() && part.length() >= size) check(part.delete())
        val offset = part.length()
        progress?.invoke("Downloading", offset, size)
        val connection = downloadConnection(row.getString("url"), offset, transfer)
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
                        count += n; require(count <= size); output.write(buffer, 0, n); progress?.invoke("Downloading", count, size)
                    }
                    output.fd.sync()
                }
            }
            require(count == size)
            verifyDownload(part, expected, deadline, cancelled, progress)
            check(part.renameTo(target))
        } finally { connection.disconnect() }
    }

    private fun connection(uri: URI, transfer: Transfer): HttpURLConnection = transfer.open(uri.toURL()).apply {
        instanceFollowRedirects=false;connectTimeout=15000;readTimeout=30000;useCaches=false
    }
    private fun fetch(transfer: Transfer, path: String, limit: Int): ByteArray {
        val connection = connection(URI(checkNotNull(baseUrl) + path), transfer)
        try {
            val status = connection.responseCode
            if (status == 404 || status == 410) throw ProjectRepositoryApplicationMissingException()
            if (status != 200) throw ProjectRepositoryConnectionException()
            return connection.inputStream.use { input ->
                val result=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while (true) {
                    transfer.beforeRead()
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
