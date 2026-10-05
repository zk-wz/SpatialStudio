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

    /** Caller owns IO dispatch and the rootfs/runtime lease. Failure never exposes external cards. */
    @Synchronized fun refresh(): Boolean {
        return try {
            val body = fetch("/v1/releases/$releaseId/catalog", 1024 * 1024)
            val signature = fetch("/v1/releases/$releaseId/catalog.sig", 1024)
            val parsed = verify(body, signature)
            val apps = parsed.getJSONArray("apps")
            applications = (0 until apps.length()).map { index ->
                val app = apps.getJSONObject(index)
                exact(app, setOf("appId", "desktopId", "packageName", "version", "launchProfileId", "validationStatus"))
                require(app.getString("validationStatus") == "candidate")
                // APK-owned, versioned candidate contracts. The server cannot add launch policy.
                val profile = CandidateProfiles.all.single { it.appId == app.getString("appId") }
                val expected = listOf(profile.desktopId, profile.packageName, profile.version, profile.launchProfileId)
                require(listOf("desktopId", "packageName", "version", "launchProfileId").map(app::getString) == expected)
                ProjectApplication(app.getString("appId"), app.getString("desktopId"), profile.name,
                    app.getString("packageName"), app.getString("version"), app.getString("launchProfileId"))
            }
            require(applications.size in 1..CandidateProfiles.all.size && applications.map { it.appId }.toSet().size == applications.size)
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
            verified = parsed; verifiedSha = hash; error = null; true
        } catch (_: Exception) {
            applications = emptyList(); verified = null; verifiedSha = null
            error = "项目应用中心不可用或签名/版本不匹配；已安装应用仍可使用"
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
        exact(value, setOf("schemaVersion","channel","sequence","generatedAt","expiresAt","releaseId","runtimeId","architecture","minimumApkVersion","rootfsAssetSha256","overlayAssetSha256","apps","files","packages"))
        require(integer(value,"schemaVersion") == 3L && value.getString("channel") == "testing")
        require(value.getString("releaseId") == releaseId && value.getString("architecture") == "aarch64")
        require(value.getString("runtimeId") == "arch-arm-20260815-overlay-v1" && integer(value,"minimumApkVersion") == 1L)
        require(value.getString("rootfsAssetSha256") == config.getString("rootfsAssetSha256") &&
            value.getString("overlayAssetSha256") == config.getString("overlayAssetSha256"))
        val now = System.currentTimeMillis() / 1000
        require(integer(value,"generatedAt") <= now + 300 && integer(value,"expiresAt") > now)
        require(integer(value,"sequence") > 0)
        val files = value.getJSONArray("files"); require(files.length() in 2..2048)
        var total = 0L; val names = HashSet<String>()
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i); exact(f,setOf("filename","size","sha256","url"))
            downloadUrl(f.getString("url"))
            val name=f.getString("filename")
            require(name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}")) && !name.contains("..") && names.add(name))
            require(f.getString("sha256").matches(Regex("[a-f0-9]{64}")))
            val size=integer(f,"size");require(size in 1..1024L*1024*1024);total+=size
        }
        require(total <= 4L*1024*1024*1024 && names.containsAll(listOf("spatial.db","spatial.db.sig")))
        require(value.getJSONArray("packages").length() in 1..1024 && value.getJSONArray("apps").length() in 1..CandidateProfiles.all.size)
        val policyPackages = value.getJSONArray("packages")
        val packageNames = HashSet<String>()
        val packageFiles = HashSet<String>()
        for (i in 0 until policyPackages.length()) {
            val row = policyPackages.getJSONObject(i)
            val name = row.getString("name")
            val filename = row.getString("filename")
            require(name.matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")) && packageNames.add(name))
            require(packageFiles.add(filename) && (filename.endsWith(".pkg.tar.xz") || filename.endsWith(".pkg.tar.zst")))
            require(row.getString("architecture") in setOf("any", "aarch64"))
            require(row.getString("version").matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")))
            require(names.containsAll(listOf(filename, filename + ".sig")))
        }
        val policyRows = (0 until policyPackages.length()).map { policyPackages.getJSONObject(it) }
            .filter { it.optString("name") == CandidateProfiles.entryPolicyPackage }
        require(policyRows.size == 1)
        val policy = policyRows.single()
        require(policy.getString("version") == CandidateProfiles.entryPolicyVersion &&
            policy.getString("architecture") == "any" &&
            policy.getString("filename") == CandidateProfiles.entryPolicyFilename)
        require(names.containsAll(listOf(CandidateProfiles.entryPolicyFilename, CandidateProfiles.entryPolicyFilename + ".sig")))
        return value
    }

    /** Installation requests explicitly bind the APK-owned app ID and version to its signed link. */
    @Synchronized fun prepare(root: File, appId: String? = null, version: String? = null): Boolean {
        if (!refresh()) return false
        val catalog = checkNotNull(verified)
        if (appId != null) {
            require(applications.any { it.appId == appId && it.version == version })
            val profile = CandidateProfiles.all.single { it.appId == appId && it.version == version }
            val packageRow = packageRows(catalog).single { it.getString("name") == profile.packageName && it.getString("version") == version }
            val filename = packageRow.getString("filename")
            val row = fileRows(catalog).getValue(filename)
            val encodedId = URLEncoder.encode(appId, "UTF-8")
            val encodedVersion = URLEncoder.encode(version, "UTF-8")
            val path = "/v1/releases/$releaseId/applications/$encodedId/$encodedVersion/install"
            val body = fetch(path, 16384)
            val signature = fetch(path + ".sig", 1024)
            val response = signedObject(body, signature)
            exact(response, setOf("schemaVersion", "releaseId", "catalogSha256", "appId", "version", "filename", "url", "size", "sha256"))
            require(integer(response, "schemaVersion") == 3L && response.getString("releaseId") == releaseId &&
                response.getString("catalogSha256") == verifiedSha && response.getString("appId") == appId &&
                response.getString("version") == version && response.getString("filename") == filename)
            require(listOf("url", "sha256").all { response.getString(it) == row.getString(it) } &&
                integer(response, "size") == integer(row, "size"))
        } else require(version == null)
        val dir = repositoryDir(root)
        val deadline = System.nanoTime() + 20L*60*1_000_000_000
        val files = fileRows(catalog)
        // Dependency planning needs only the signed database, not unrelated application binaries.
        for (name in listOf("spatial.db", "spatial.db.sig")) download(files.getValue(name), checkedFile(dir, name), deadline)
        return true
    }

    /** Download only the standard packages selected by the actual libalpm plan. */
    @Synchronized fun preparePackages(root: File, plan: PkgPlan, cancelled: () -> Boolean = { false }) {
        val catalog = checkNotNull(verified)
        val packages = packageRows(catalog).associateBy { it.getString("name") }
        val files = fileRows(catalog)
        val dir = repositoryDir(root)
        val deadline = System.nanoTime() + 20L*60*1_000_000_000
        for (item in (plan.adds + plan.upgrades).distinctBy { it.name }) {
            val pkg = packages[item.name] ?: error("plan package missing from signed distribution")
            require(item.version == pkg.getString("version"))
            for (name in listOf(pkg.getString("filename"), pkg.getString("filename") + ".sig")) {
                check(!cancelled()) { "package download cancelled" }
                download(files.getValue(name), checkedFile(dir, name), deadline, cancelled)
            }
        }
    }

    private fun packageRows(catalog: JSONObject): List<JSONObject> = catalog.getJSONArray("packages").let { list ->
        (0 until list.length()).map(list::getJSONObject)
    }
    private fun fileRows(catalog: JSONObject): Map<String, JSONObject> = catalog.getJSONArray("files").let { list ->
        (0 until list.length()).associate { index -> list.getJSONObject(index).let { it.getString("filename") to it } }
    }
    private fun repositoryDir(root: File): File = File(root, guestRepository.removePrefix("/")).also {
        check(it.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
        it.mkdirs()
    }
    private fun signedObject(body: ByteArray, signature: ByteArray): JSONObject {
        require(body.size <= 16384 && signature.size == 384)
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
            val code = try { connection.responseCode } catch (e: Exception) { connection.disconnect(); throw e }
            if (code !in setOf(301,302,303,307,308)) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            require(attempt < 5 && location != null)
            uri = downloadUrl(uri.resolve(location).toString())
        }
        error("redirect budget")
    }

    private fun download(row: JSONObject, target: File, deadline: Long, cancelled: () -> Boolean = { false }) {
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
                        val n = input.read(buffer); if (n < 0) break
                        count += n; require(count <= size); output.write(buffer, 0, n)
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
            require(connection.responseCode == 200)
            return connection.inputStream.use { input ->
                val result=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while (true) {
                    val n=input.read(buffer);if(n<0)break
                    require(result.size()+n<=limit);result.write(buffer,0,n)
                }
                result.toByteArray()
            }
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
