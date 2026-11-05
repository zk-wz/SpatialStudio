package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import org.json.JSONObject

/** APK-owned offline package repository. Stages the signed sync database, never guest code or the installed package database. */
class InitialApplications(manifest: ByteArray, private val openAsset: (String) -> InputStream) {
    private val body = JSONObject(manifest.toString(Charsets.UTF_8))
    val snapshot = hash(manifest)
    val revision = body.getString("revision")
    val fingerprint = body.getString("fingerprint")
    private val releaseId = body.getString("releaseId").also { require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}"))) }
    val guestRepository = "/usr/local/share/spatialdesktop/appcenter/repos/$releaseId/repo"
    val targets: List<String>
    val desktops: List<String>
    private val rows: List<JSONObject>
    private val packageDesktops: Map<String, Set<String>>
    private val marker = "usr/local/share/spatialdesktop/initial-apps-completed-v1"

    init {
        require(manifest.size <= 1024 * 1024 && body.getInt("schemaVersion") == 1)
        require(revision.matches(Regex("initial-apps-v[1-9][0-9]*")))
        require(fingerprint.matches(Regex("[A-F0-9]{40}")))
        val packages = body.getJSONArray("packages")
        val versions = (0 until packages.length()).associate {
            packages.getJSONObject(it).let { p -> p.getString("name") to p.getString("version") }
        }
        val names = body.getJSONArray("targets")
        require(names.length() in 1..32)
        targets = (0 until names.length()).map { i ->
            val name = names.getString(i)
            val version = checkNotNull(versions[name])
            require(name.matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")))
            require(version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")))
            "$name>=$version"
        }
        require(targets.distinct().size == targets.size)
        val apps = body.getJSONArray("apps")
        require(apps.length() in 1..16)
        desktops = (0 until apps.length()).map { i -> apps.getJSONObject(i).getString("desktopId").also {
            require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,159}\\.desktop")))
        } }
        packageDesktops = (0 until apps.length()).map { apps.getJSONObject(it) }
            .groupBy({ it.getString("packageName") }, { it.getString("desktopId") }).mapValues { it.value.toSet() }
        val files = body.getJSONArray("files")
        require(files.length() in 3..2048)
        rows = (0 until files.length()).map(files::getJSONObject)
        require(rows.map { it.getString("filename") }.distinct().size == rows.size)
        require(rows.sumOf { it.getLong("size").also { size -> require(size in 1..1024L * 1024 * 1024) } } <= 4L * 1024 * 1024 * 1024)
        for (row in rows) {
            require(row.getString("filename").matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,239}")))
            require(row.getString("sha256").matches(Regex("[a-f0-9]{64}")))
        }
        require(rows.any { it.getString("filename") == "spatial.db" } && rows.any { it.getString("filename") == "spatial.db.sig" })
    }

    // Track entries independently of versions and installed status, preserving later user removals
    // even when a future initial selection adds another application.
    private fun completed(root: File): Set<String> {
        val file = safe(root, marker)
        if (!file.exists()) return emptySet()
        require(file.isFile && file.length() <= 8192)
        val lines = file.readLines()
        if (lines.firstOrNull() != revision) return emptySet()
        return lines.drop(1).filter { it.isNotEmpty() }.toSet().also { values ->
            require(values.size <= 128 && values.all { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,159}\\.desktop")) })
        }
    }

    fun isComplete(root: File): Boolean = completed(root).containsAll(desktops)

    fun targetsToPrepare(root: File): List<String> {
        val completed = completed(root)
        return targets.filter { target ->
            packageDesktops[target.substringBefore(">=")]?.any { it !in completed } ?: true
        }
    }

    fun verifyTarget(root: File, target: String) {
        require(target in targets)
        require(packageDesktops[target.substringBefore(">=")].orEmpty().all {
            safe(root, "usr/share/applications/$it").isFile
        }) { "Installed application desktop missing" }
    }

    fun complete(root: File) {
        val completed = completed(root)
        require(desktops.filterNot { it in completed }.all { safe(root, "usr/share/applications/$it").isFile })
        val target = safe(root, marker)
        target.parentFile.mkdirs()
        val part = safe(root, "$marker.part")
        part.writeText("$revision\n" + (completed + desktops).sorted().joinToString("\n", postfix = "\n"))
        Files.move(part.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    fun key(): ByteArray = openAsset("repository.asc").use { input ->
        val bytes = input.readNBytes(65537)
        require(bytes.size <= 65536 && hash(bytes) == body.getString("repositoryKeySha256"))
        bytes
    }

    fun stage(root: File, progress: (Long, Long) -> Unit = { _, _ -> }) {
        val directory = safe(root, guestRepository.removePrefix("/"))
        directory.mkdirs()
        val missing = rows.filter { !matches(safe(root, "${guestRepository.removePrefix("/")}/${it.getString("filename")}"), it) }
        check(root.usableSpace >= missing.sumOf { it.getLong("size") } + 100L * 1024 * 1024)
        val total = missing.sumOf { it.getLong("size") }
        var completedBytes = 0L
        progress(0, total)
        for (row in missing) {
            val name = row.getString("filename")
            val target = safe(root, "${guestRepository.removePrefix("/")}/$name")
            val part = safe(root, "${guestRepository.removePrefix("/")}/$name.part")
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                openAsset("repo/$name").use { input -> part.outputStream().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= row.getLong("size"))
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        progress(completedBytes + copied, total)
                    }
                } }
                require(copied == row.getLong("size") && hex(digest.digest()) == row.getString("sha256"))
                Files.move(part.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                completedBytes += copied
            } finally { part.delete() }
        }
        // Publish the bundled signed sync database locally; pacman must never refresh it.
        for (name in listOf("spatial.db", "spatial.db.sig")) {
            val source = safe(root, "${guestRepository.removePrefix("/")}/$name")
            val target = safe(root, "var/lib/pacman/sync/$name")
            target.parentFile.mkdirs()
            val part = safe(root, "var/lib/pacman/sync/$name.part")
            try {
                Files.copy(source.toPath(), part.toPath(), REPLACE_EXISTING)
                Files.move(part.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { part.delete() }
        }
    }

    private fun matches(file: File, row: JSONObject): Boolean = file.isFile && file.length() == row.getLong("size") &&
        file.inputStream().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            hex(digest.digest()) == row.getString("sha256")
        }

    private fun safe(root: File, relative: String): File {
        require(!relative.startsWith('/') && relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." })
        require(!Files.isSymbolicLink(root.toPath()))
        var path = root.canonicalFile.toPath()
        for (part in relative.split('/')) {
            path = path.resolve(part)
            require(!Files.isSymbolicLink(path))
            if (Files.exists(path, NOFOLLOW_LINKS)) require(Files.isDirectory(path, NOFOLLOW_LINKS) || Files.isRegularFile(path, NOFOLLOW_LINKS))
        }
        return path.toFile()
    }

    companion object {
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        private fun hash(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
