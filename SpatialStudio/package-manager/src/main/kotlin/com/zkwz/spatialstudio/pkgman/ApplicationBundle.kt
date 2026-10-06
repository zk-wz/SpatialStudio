package com.zkwz.spatialstudio.pkgman

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/** Flat USTAR only: no links, directories, extensions, extra files or archive paths. */
internal object ApplicationBundle {
    fun extract(archive: File, staging: File, validate: (ByteArray) -> JSONObject,
                cancelled: () -> Boolean, deadline: Long): JSONObject {
        require(!staging.exists())
        check(staging.mkdirs())
        fun active() { check(!cancelled() && System.nanoTime() < deadline) { "bundle extraction cancelled or timed out" } }
        try {
            GZIPInputStream(archive.inputStream(), 256 * 1024).use { input ->
                fun header(): Pair<String, Long>? {
                    active()
                    val bytes = read(input, 512)
                    if (bytes.all { it == 0.toByte() }) {
                        require(read(input, 512).all { it == 0.toByte() })
                        // Validate gzip CRC and reject trailing nonzero archive records.
                        val tail = ByteArray(8192); var remaining = 1024 * 1024
                        while (true) {
                            active(); val n = input.read(tail); if (n < 0) break
                            remaining -= n; require(remaining >= 0 && (0 until n).all { tail[it] == 0.toByte() })
                        }
                        return null
                    }
                    fun octal(start: Int, length: Int): Long {
                        val text = bytes.copyOfRange(start, start + length).toString(Charsets.US_ASCII).trim('\u0000', ' ')
                        require(text.matches(Regex("[0-7]+")))
                        return text.toLong(8)
                    }
                    require(octal(148, 8) == bytes.indices.sumOf { if (it in 148..155) 32L else (bytes[it].toInt() and 255).toLong() })
                    require(bytes[156] == '0'.code.toByte() || bytes[156] == 0.toByte())
                    require(bytes.copyOfRange(157, 257).all { it == 0.toByte() } && bytes.copyOfRange(345, 500).all { it == 0.toByte() })
                    require(bytes.copyOfRange(257, 263).contentEquals("ustar\u0000".toByteArray()))
                    val field = bytes.copyOfRange(0, 100)
                    val end = field.indexOf(0).let { if (it < 0) 100 else it }
                    require(field.drop(end).all { it == 0.toByte() })
                    val name = field.copyOfRange(0, end).toString(Charsets.US_ASCII)
                    require(name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")) && !name.contains(".."))
                    return name to octal(124, 12)
                }
                val first = checkNotNull(header())
                require(first.first == "bundle.json" && first.second in 1..1024 * 1024)
                val manifest = validate(read(input, first.second.toInt()))
                padding(input, first.second)
                val rows = manifest.getJSONArray("files")
                val expected = (0 until rows.length()).associate { rows.getJSONObject(it).let { row -> row.getString("filename") to row } }
                val seen = HashSet<String>()
                var total = 0L
                while (true) {
                    val (name, size) = header() ?: break
                    val row = checkNotNull(expected[name])
                    require(seen.add(name) && size == row.getLong("size"))
                    total += size; require(total <= 4L * 1024 * 1024 * 1024)
                    val target = File(staging, name)
                    require(target.canonicalFile.parentFile == staging.canonicalFile && !target.exists())
                    val digest = MessageDigest.getInstance("SHA-256")
                    target.outputStream().use { out ->
                        val buffer = ByteArray(256 * 1024); var remaining = size
                        while (remaining > 0) {
                            active()
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            require(n > 0); remaining -= n; digest.update(buffer, 0, n); out.write(buffer, 0, n)
                        }
                        out.fd.sync()
                    }
                    require(digest.digest().joinToString("") { "%02x".format(it) } == row.getString("sha256"))
                    padding(input, size)
                }
                require(seen == expected.keys)
                return manifest
            }
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun read(input: InputStream, size: Int): ByteArray = ByteArray(size).also { bytes ->
        var at = 0
        while (at < size) { val n = input.read(bytes, at, size - at); require(n > 0); at += n }
    }
    private fun padding(input: InputStream, size: Long) {
        val length = ((512 - size % 512) % 512).toInt()
        require(read(input, length).all { it == 0.toByte() })
    }
}
