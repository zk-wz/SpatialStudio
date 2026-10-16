package com.zkwz.spatialstudio.rootfs

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** APK-owned fonts, independent of pacman packages and the frozen guest-base overlay. */
class SharedFontProvisioner(private val openAsset: (String) -> InputStream) {
    companion object {
        const val DIRECTORY = "usr/local/share/fonts/spatialstudio"
        private val ALLOWED_NAMES = setOf(
            "NotoColorEmoji.ttf", "LICENSE.txt",
            "NotoSansCJKsc-Regular.otf", "OFL-NotoSansCJK.txt",
            "NotoSansSymbols2-Regular.ttf", "OFL-NotoSansSymbols2.txt",
        )
        private val SHA256 = Regex("[a-f0-9]{64}")
        private const val MAX_FILE_BYTES = 16L * 1024 * 1024
    }

    @Synchronized
    fun ensureInstalled(root: File) {
        val body = openAsset("manifest.json").use { it.readNBytes(65_537) }
        require(body.size <= 65_536) { "font manifest too large" }
        val manifest = JSONObject(body.toString(Charsets.UTF_8))
        require(manifest.getInt("schemaVersion") == 1) { "unsupported font manifest" }
        val files = manifest.getJSONArray("files")
        require(files.length() == ALLOWED_NAMES.size) { "invalid font asset count" }
        val seen = mutableSetOf<String>()
        val entries = (0 until files.length()).map { index ->
            val entry = files.getJSONObject(index)
            val name = entry.getString("name")
            val size = entry.getLong("bytes")
            val hash = entry.getString("sha256")
            require(name in ALLOWED_NAMES && seen.add(name)) { "invalid font asset name" }
            require(size in 1..MAX_FILE_BYTES && SHA256.matches(hash)) { "invalid font asset identity" }
            Triple(name, size, hash)
        }
        var directory = root.toPath()
        require(Files.isDirectory(directory, NOFOLLOW_LINKS)) { "invalid font root" }
        for (segment in DIRECTORY.split('/')) {
            directory = directory.resolve(segment)
            if (!Files.exists(directory, NOFOLLOW_LINKS)) Files.createDirectory(directory)
            require(Files.isDirectory(directory, NOFOLLOW_LINKS)) { "redirected font directory" }
        }
        for ((name, size, hash) in entries) {
            val target = directory.resolve(name)
            if (Files.exists(target, NOFOLLOW_LINKS)) {
                require(Files.isRegularFile(target, NOFOLLOW_LINKS)) { "redirected font asset" }
                if (Files.size(target) == size && digest(target.toFile()) == hash) continue
            }
            val temporary = Files.createTempFile(directory, ".font-", ".tmp")
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                openAsset(name).use { input ->
                    FileOutputStream(temporary.toFile()).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            written += count
                            require(written <= size) { "oversized font asset" }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                require(written == size && hex(digest.digest()) == hash) { "font asset integrity failed" }
                check(temporary.toFile().setReadable(true, false)) { "cannot set font permissions" }
                Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    private fun digest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
}
